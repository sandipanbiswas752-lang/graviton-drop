package com.beamlocal.app.features.transfer

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import com.beamlocal.app.core.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class AutoBackupMode(val label: String, val desc: String) {
    OFF("OFF", "Manual backup only"),
    DAILY("DAILY", "Auto-saves once every 24 hours"),
    ON_CHANGE("ON CHANGE", "Auto-saves whenever chats change")
}

data class LocalBackupEntry(
    val id: String,
    val fileName: String,
    val locationLabel: String,
    val exportedAtMs: Long,
    val chatsCount: Int,
    val messagesCount: Int,
    val sizeBytes: Long,
    val filePath: String? = null,
    val contentUri: Uri? = null
)

object ChatBackupManager {
    private const val PREFS_NAME = "graviton_prefs"
    private const val KEY_MODE = "auto_backup_mode"
    private const val KEY_LAST_BACKUP_MS = "last_auto_backup_ms"
    private const val KEY_SILENT_RESTORE_DONE = "silent_fresh_restore_done"
    private const val AUTO_BACKUP_NAME = "GravitonDrop_AutoBackup.json"
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var appContext: Context? = null
    private var relayRef: ChatRelay? = null
    private var debounceJob: Job? = null

    private val _mode = MutableStateFlow(AutoBackupMode.OFF)
    val mode: StateFlow<AutoBackupMode> = _mode.asStateFlow()

    private val _lastBackupMs = MutableStateFlow(0L)
    val lastBackupMs: StateFlow<Long> = _lastBackupMs.asStateFlow()

    private val _detectedBackups = MutableStateFlow<List<LocalBackupEntry>>(emptyList())
    val detectedBackups: StateFlow<List<LocalBackupEntry>> = _detectedBackups.asStateFlow()

    private val _isWorking = MutableStateFlow(false)
    val isWorking: StateFlow<Boolean> = _isWorking.asStateFlow()

    @Synchronized
    fun init(context: Context, relay: ChatRelay) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        relayRef = relay

        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedMode = prefs.getString(KEY_MODE, AutoBackupMode.OFF.name)
        _mode.value = runCatching { AutoBackupMode.valueOf(savedMode ?: "") }.getOrDefault(AutoBackupMode.OFF)
        _lastBackupMs.value = prefs.getLong(KEY_LAST_BACKUP_MS, 0L)

        relay.onDataChanged = { onChatsChanged() }

        scope.launch {
            val found = scanLocalBackupsInternal(app)
            _detectedBackups.value = found

            // On a fresh reinstall (0 messages), quietly sync the newest backup once with no pop-up
            val alreadyRestored = prefs.getBoolean(KEY_SILENT_RESTORE_DONE, false)
            if (!alreadyRestored && relay.isEmptyFreshState() && found.isNotEmpty()) {
                val latest = found.first()
                val res = restoreFromEntryInternal(app, relay, latest)
                if (res.isSuccess) {
                    prefs.edit().putBoolean(KEY_SILENT_RESTORE_DONE, true).apply()
                    val stats = res.getOrNull()
                    if (stats != null && stats.addedMessages > 0) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                app,
                                "Auto-restored ${stats.chatsCount} chat(s) from previous backup",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            } else if (!relay.isEmptyFreshState() && !alreadyRestored) {
                prefs.edit().putBoolean(KEY_SILENT_RESTORE_DONE, true).apply()
            }

            // If DAILY mode is enabled and 24h passed, silently refresh backup
            if (_mode.value == AutoBackupMode.DAILY && !relay.isEmptyFreshState()) {
                val now = System.currentTimeMillis()
                if (now - _lastBackupMs.value >= DAY_MS) {
                    writeAutoBackupInternal(app, relay)
                }
            }
        }
    }

    fun setMode(newMode: AutoBackupMode) {
        _mode.value = newMode
        val app = appContext ?: return
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, newMode.name).apply()

        val relay = relayRef ?: return
        if (newMode != AutoBackupMode.OFF && !relay.isEmptyFreshState()) {
            scope.launch {
                writeAutoBackupInternal(app, relay)
                _detectedBackups.value = scanLocalBackupsInternal(app)
            }
        }
    }

    fun onChatsChanged() {
        val app = appContext ?: return
        val relay = relayRef ?: return
        when (_mode.value) {
            AutoBackupMode.OFF -> return
            AutoBackupMode.DAILY -> {
                val now = System.currentTimeMillis()
                if (now - _lastBackupMs.value < DAY_MS) return
                debounceJob?.cancel()
                debounceJob = scope.launch {
                    delay(2500L)
                    writeAutoBackupInternal(app, relay)
                    _detectedBackups.value = scanLocalBackupsInternal(app)
                }
            }
            AutoBackupMode.ON_CHANGE -> {
                debounceJob?.cancel()
                debounceJob = scope.launch {
                    delay(2500L)
                    writeAutoBackupInternal(app, relay)
                    _detectedBackups.value = scanLocalBackupsInternal(app)
                }
            }
        }
    }

    fun refreshDetectedBackups(context: Context) {
        val app = context.applicationContext
        val relay = relayRef
        scope.launch {
            val found = scanLocalBackupsInternal(app)
            _detectedBackups.value = found
            // If user just granted All Files Access on a fresh install, auto-sync once silently
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val alreadyRestored = prefs.getBoolean(KEY_SILENT_RESTORE_DONE, false)
            if (!alreadyRestored && relay != null && relay.isEmptyFreshState() && found.isNotEmpty()) {
                val res = restoreFromEntryInternal(app, relay, found.first())
                if (res.isSuccess) {
                    prefs.edit().putBoolean(KEY_SILENT_RESTORE_DONE, true).apply()
                    val stats = res.getOrNull()
                    if (stats != null && stats.addedMessages > 0) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                app,
                                "Auto-restored ${stats.chatsCount} chat(s) from backup",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }
    }

    suspend fun backupNow(context: Context): Result<String> {
        val app = context.applicationContext
        val relay = relayRef ?: return Result.failure(IllegalStateException("Chat relay not ready"))
        _isWorking.value = true
        return try {
            val res = withContext(Dispatchers.IO) {
                val writeRes = writeAutoBackupInternal(app, relay)
                _detectedBackups.value = scanLocalBackupsInternal(app)
                writeRes
            }
            res
        } finally {
            _isWorking.value = false
        }
    }

    suspend fun restoreFromEntry(context: Context, entry: LocalBackupEntry): Result<ChatRestoreStats> {
        val app = context.applicationContext
        val relay = relayRef ?: return Result.failure(IllegalStateException("Chat relay not ready"))
        _isWorking.value = true
        return try {
            withContext(Dispatchers.IO) {
                val res = restoreFromEntryInternal(app, relay, entry)
                if (res.isSuccess) {
                    app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_SILENT_RESTORE_DONE, true).apply()
                }
                res
            }
        } finally {
            _isWorking.value = false
        }
    }

    suspend fun restoreLatest(context: Context): Result<Pair<LocalBackupEntry, ChatRestoreStats>> {
        val app = context.applicationContext
        val relay = relayRef ?: return Result.failure(IllegalStateException("Chat relay not ready"))
        _isWorking.value = true
        return try {
            withContext(Dispatchers.IO) {
                val found = scanLocalBackupsInternal(app)
                _detectedBackups.value = found
                val latest = found.firstOrNull()
                    ?: return@withContext Result.failure(IllegalStateException("No local backup found in Downloads"))
                val res = restoreFromEntryInternal(app, relay, latest)
                res.map { stats ->
                    app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_SILENT_RESTORE_DONE, true).apply()
                    latest to stats
                }
            }
        } finally {
            _isWorking.value = false
        }
    }

    private fun writeAutoBackupInternal(context: Context, relay: ChatRelay): Result<String> {
        return runCatching {
            val json = relay.exportBackupJson()
            val bytes = json.toByteArray(Charsets.UTF_8)

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || PermissionHelper.hasAllFilesAccess(context)) {
                @Suppress("DEPRECATION")
                val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val dir = File(dl, "GravitonDrop").apply { mkdirs() }
                val target = File(dir, AUTO_BACKUP_NAME)
                val tmp = File(dir, "$AUTO_BACKUP_NAME.tmp")
                tmp.writeBytes(bytes)
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeBytes(bytes)
                    runCatching { tmp.delete() }
                }
            } else {
                writeViaMediaStore(context, bytes)
            }

            val now = System.currentTimeMillis()
            _lastBackupMs.value = now
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putLong(KEY_LAST_BACKUP_MS, now).apply()
            "Downloads/GravitonDrop/$AUTO_BACKUP_NAME"
        }
    }

    private fun writeViaMediaStore(context: Context, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        // Try overwriting our existing auto-backup row in place so duplicate (1)/(2) files never pile up
        val existingUri: Uri? = runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                arrayOf(AUTO_BACKUP_NAME, "%GravitonDrop%"),
                "${MediaStore.Downloads.DATE_MODIFIED} DESC"
            )?.use { c ->
                if (c.moveToFirst()) ContentUris.withAppendedId(collection, c.getLong(0)) else null
            }
        }.getOrNull()

        if (existingUri != null) {
            val overwritten = runCatching {
                resolver.openOutputStream(existingUri, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                } != null
            }.getOrDefault(false)
            if (overwritten) return
        }

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, AUTO_BACKUP_NAME)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/GravitonDrop")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Could not create backup in Downloads")
        resolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: throw IllegalStateException("Could not open backup stream")
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }

    private fun scanLocalBackupsInternal(context: Context): List<LocalBackupEntry> {
        val found = mutableListOf<LocalBackupEntry>()
        val seenKeys = HashSet<String>()

        // 1. Direct filesystem scan (works across uninstalls when All Files Access is granted)
        @Suppress("DEPRECATION")
        val dlRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dirs = listOf(
            File(dlRoot, "GravitonDrop") to "Downloads/GravitonDrop",
            dlRoot to "Downloads"
        )
        for ((dir, label) in dirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (f in children) {
                if (!f.isFile || !f.canRead()) continue
                val lower = f.name.lowercase(Locale.US)
                if (!lower.endsWith(".json") || !lower.contains("graviton")) continue
                val key = "${f.name.lowercase(Locale.US)}_${f.length()}"
                if (!seenKeys.add(key)) continue
                val parsed = parseBackupFile(f, label) ?: continue
                found.add(parsed)
            }
        }

        // 2. MediaStore Downloads fallback (works even without All Files Access for app-owned backups)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val proj = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.DATE_MODIFIED,
                    MediaStore.Downloads.RELATIVE_PATH
                )
                context.contentResolver.query(
                    collection,
                    proj,
                    "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
                    arrayOf("%Graviton%.json"),
                    "${MediaStore.Downloads.DATE_MODIFIED} DESC"
                )?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameCol = c.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    val sizeCol = c.getColumnIndex(MediaStore.Downloads.SIZE)
                    val dateCol = c.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
                    val pathCol = c.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)

                    while (c.moveToNext()) {
                        val name = if (nameCol >= 0) c.getString(nameCol) ?: continue else continue
                        val size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L
                        val key = "${name.lowercase(Locale.US)}_$size"
                        if (!seenKeys.add(key)) continue

                        val uri = ContentUris.withAppendedId(collection, c.getLong(idCol))
                        val relPath = (if (pathCol >= 0) c.getString(pathCol) else null)
                            ?.trimEnd('/') ?: "Downloads"
                        val modMs = (if (dateCol >= 0) c.getLong(dateCol) else 0L) * 1000L
                        val raw = runCatching {
                            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        }.getOrNull() ?: continue
                        val entry = parseBackupJsonMetadata(
                            id = "uri_${uri.lastPathSegment}",
                            fileName = name,
                            locationLabel = relPath,
                            fallbackTimeMs = modMs,
                            sizeBytes = if (size > 0L) size else raw.length.toLong(),
                            rawJson = raw,
                            filePath = null,
                            contentUri = uri
                        ) ?: continue
                        found.add(entry)
                    }
                }
            }
        }

        return found.sortedByDescending { it.exportedAtMs }.take(8)
    }

    private fun parseBackupFile(file: File, locationLabel: String): LocalBackupEntry? {
        if (file.length() <= 0L || file.length() > 15 * 1024 * 1024L) return null
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return parseBackupJsonMetadata(
            id = "file_${file.absolutePath.hashCode()}",
            fileName = file.name,
            locationLabel = locationLabel,
            fallbackTimeMs = file.lastModified(),
            sizeBytes = file.length(),
            rawJson = raw,
            filePath = file.absolutePath,
            contentUri = null
        )
    }

    private fun parseBackupJsonMetadata(
        id: String,
        fileName: String,
        locationLabel: String,
        fallbackTimeMs: Long,
        sizeBytes: Long,
        rawJson: String,
        filePath: String?,
        contentUri: Uri?
    ): LocalBackupEntry? {
        return runCatching {
            val root = JSONObject(rawJson)
            if (root.optString("app") != "GravitonDrop") return null
            val chats = root.optJSONArray("chats") ?: return null
            var msgCount = 0
            for (i in 0 until chats.length()) {
                val c = chats.optJSONObject(i) ?: continue
                msgCount += c.optJSONArray("messages")?.length() ?: 0
            }
            val exportedAt = root.optLong("exportedAt", fallbackTimeMs).takeIf { it > 0L } ?: fallbackTimeMs
            LocalBackupEntry(
                id = id,
                fileName = fileName,
                locationLabel = locationLabel,
                exportedAtMs = exportedAt,
                chatsCount = chats.length(),
                messagesCount = msgCount,
                sizeBytes = sizeBytes,
                filePath = filePath,
                contentUri = contentUri
            )
        }.getOrNull()
    }

    private fun restoreFromEntryInternal(
        context: Context,
        relay: ChatRelay,
        entry: LocalBackupEntry
    ): Result<ChatRestoreStats> {
        return runCatching {
            val raw = when {
                entry.filePath != null -> File(entry.filePath).readText(Charsets.UTF_8)
                entry.contentUri != null -> context.contentResolver.openInputStream(entry.contentUri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: throw IllegalStateException("Cannot read backup file")
                else -> throw IllegalStateException("Invalid backup location")
            }
            relay.importBackupJson(raw)
        }
    }
}