package com.beamlocal.app.features.indexer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.core.SharedFileItem
import com.beamlocal.app.core.SortMode
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class WhatsAppMediaEntry(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: String, // "docs", "photos", "videos", "audio", "statuses"
    val modifiedMs: Long,
    val uri: Uri
)

object WhatsAppMediaBridge {
    private const val MAX_ITEMS_PER_TYPE = 60
    private val resolvedCache = ConcurrentHashMap<String, SharedFileItem>()

    private val docExts = setOf(
        "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt", "csv", "md",
        "zip", "rar", "7z", "apk", "json", "xml", "html"
    )
    private val photoExts = setOf("jpg", "jpeg", "png", "webp", "gif", "heic")
    private val videoExts = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v")
    private val statusExts = photoExts + videoExts
    private val audioExts = setOf("opus", "ogg", "m4a", "mp3", "aac", "wav", "amr", "3gp")

    fun clearCache() {
        resolvedCache.clear()
    }

    fun removeFromCache(id: String) {
        resolvedCache.remove(id)
    }

    fun findWhatsAppFile(id: String): SharedFileItem? = resolvedCache[id]

    fun saveStatusToDownloads(context: Context, entry: WhatsAppMediaEntry): Result<String> {
        return runCatching {
            val ins = if (entry.uri.scheme == "file" && !entry.uri.path.isNullOrBlank()) {
                FileInputStream(File(entry.uri.path!!))
            } else {
                context.contentResolver.openInputStream(entry.uri)
            } ?: throw IllegalStateException("Cannot read status file")

            val safeName = entry.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
            ins.use { input ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, entry.mimeType)
                        put(
                            MediaStore.Downloads.RELATIVE_PATH,
                            "${Environment.DIRECTORY_DOWNLOADS}/GravitonDrop/Statuses"
                        )
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val outUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Could not save to Downloads")
                    try {
                        resolver.openOutputStream(outUri)?.use { out ->
                            input.copyTo(out, 64 * 1024)
                            out.flush()
                        } ?: throw IllegalStateException("Cannot open output stream")
                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(outUri, values, null, null)
                    } catch (e: Exception) {
                        runCatching { resolver.delete(outUri, null, null) }
                        throw e
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "GravitonDrop/Statuses"
                    ).apply { mkdirs() }
                    val outFile = File(dir, safeName)
                    FileOutputStream(outFile).use { out ->
                        input.copyTo(out, 64 * 1024)
                        out.flush()
                    }
                }
            }
            "Downloads/GravitonDrop/Statuses/$safeName"
        }
    }

    fun listMedia(context: Context, filter: String = "all", limit: Int = 100): List<WhatsAppMediaEntry> {
        val cleanFilter = filter.trim().lowercase(Locale.US)
        val wantsStatuses = cleanFilter == "statuses"
        val wantsDocs = cleanFilter == "all" || cleanFilter == "docs"
        val wantsPhotos = cleanFilter == "all" || cleanFilter == "photos"
        val wantsVideos = cleanFilter == "all" || cleanFilter == "videos"
        val wantsAudio = cleanFilter == "all" || cleanFilter == "audio"

        val entries = mutableListOf<WhatsAppMediaEntry>()
        val seenKeys = HashSet<String>()

        fun addEntry(entry: WhatsAppMediaEntry, dedupeKey: String) {
            if (entry.sizeBytes <= 0L) return
            if (!seenKeys.add(dedupeKey)) return
            entries.add(entry)
            resolvedCache[entry.id] = SharedFileItem(
                id = entry.id,
                name = entry.name,
                sizeBytes = entry.sizeBytes,
                mimeType = entry.mimeType,
                uri = entry.uri
            )
        }

        if (PermissionHelper.hasAllFilesAccess(context)) {
            val root = Environment.getExternalStorageDirectory()
            val docDirs = listOf(
                File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"),
                File(root, "WhatsApp/Media/WhatsApp Documents"),
                File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents")
            )
            val photoDirs = listOf(
                File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"),
                File(root, "WhatsApp/Media/WhatsApp Images"),
                File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images")
            )
            val videoDirs = listOf(
                File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video"),
                File(root, "WhatsApp/Media/WhatsApp Video"),
                File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Video")
            )
            val audioDirs = listOf(
                File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes"),
                File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio"),
                File(root, "WhatsApp/Media/WhatsApp Voice Notes"),
                File(root, "WhatsApp/Media/WhatsApp Audio"),
                File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes"),
                File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Audio")
            )
            val statusDirs = listOf(
                File(root, "Android/media/com.whatsapp/WhatsApp/Media/.Statuses"),
                File(root, "Android/media/com.whatsapp/WhatsApp/Media/.statuses"),
                File(root, "WhatsApp/Media/.Statuses"),
                File(root, "WhatsApp/Media/.statuses"),
                File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses"),
                File(root, "WhatsApp Business/Media/.Statuses")
            )

            if (wantsStatuses) {
                scanDirs(statusDirs, statusExts, "statuses", maxDepth = 0).forEach { (e, key) -> addEntry(e, key) }
            }
            if (wantsDocs) {
                scanDirs(docDirs, docExts, "docs", maxDepth = 2).forEach { (e, key) -> addEntry(e, key) }
            }
            if (wantsPhotos) {
                scanDirs(photoDirs, photoExts, "photos", maxDepth = 1).forEach { (e, key) -> addEntry(e, key) }
            }
            if (wantsVideos) {
                scanDirs(videoDirs, videoExts, "videos", maxDepth = 1).forEach { (e, key) -> addEntry(e, key) }
            }
            if (wantsAudio) {
                scanDirs(audioDirs, audioExts, "audio", maxDepth = 2).forEach { (e, key) -> addEntry(e, key) }
            }
        }

        if (wantsPhotos) {
            MediaIndexer.queryImages(context, "WhatsApp", SortMode.DATE)
                .take(MAX_ITEMS_PER_TYPE)
                .forEach { f ->
                    addEntry(fromIndexed(f, "photos"), "${f.name.lowercase(Locale.US)}_${f.sizeBytes}")
                }
        }
        if (wantsVideos) {
            MediaIndexer.queryVideos(context, SortMode.DATE)
                .filter { it.bucket.contains("whatsapp", ignoreCase = true) }
                .take(MAX_ITEMS_PER_TYPE)
                .forEach { f ->
                    addEntry(fromIndexed(f, "videos"), "${f.name.lowercase(Locale.US)}_${f.sizeBytes}")
                }
        }
        if (wantsAudio) {
            MediaIndexer.queryAudio(context, "WhatsApp", SortMode.DATE)
                .take(MAX_ITEMS_PER_TYPE)
                .forEach { f ->
                    addEntry(fromIndexed(f, "audio"), "${f.name.lowercase(Locale.US)}_${f.sizeBytes}")
                }
        }
        if (wantsDocs && !PermissionHelper.hasAllFilesAccess(context)) {
            DocumentScanner.scanDocuments(context, "All", SortMode.DATE)
                .filter { it.bucket.contains("whatsapp", ignoreCase = true) }
                .take(MAX_ITEMS_PER_TYPE)
                .forEach { f ->
                    addEntry(fromIndexed(f, "docs"), "${f.name.lowercase(Locale.US)}_${f.sizeBytes}")
                }
        }

        if (resolvedCache.size > 520) {
            val activeIds = entries.map { it.id }.toHashSet()
            resolvedCache.keys.removeIf { it !in activeIds }
        }

        return entries
            .sortedByDescending { it.modifiedMs }
            .take(limit.coerceIn(1, 180))
    }

    private fun fromIndexed(file: IndexedFile, category: String): WhatsAppMediaEntry {
        val stableId = "wa_${category}_${(file.uri.toString()).hashCode().toUInt().toString(16)}"
        return WhatsAppMediaEntry(
            id = stableId,
            name = file.name,
            sizeBytes = file.sizeBytes,
            mimeType = file.mimeType,
            category = category,
            modifiedMs = file.modifiedMs,
            uri = file.uri
        )
    }

    private fun scanDirs(
        dirs: List<File>,
        allowedExts: Set<String>,
        category: String,
        maxDepth: Int
    ): List<Pair<WhatsAppMediaEntry, String>> {
        val collected = mutableListOf<File>()

        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth || !dir.exists() || !dir.isDirectory) return
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (f in children) {
                val n = f.name
                if (n.startsWith(".") || n.equals("Private", ignoreCase = true)) continue
                if (f.isDirectory) {
                    walk(f, depth + 1)
                } else if (f.isFile && f.length() > 0L) {
                    val ext = n.substringAfterLast('.', "").lowercase(Locale.US)
                    if (ext in allowedExts) {
                        collected.add(f)
                    }
                }
            }
        }

        dirs.forEach { walk(it, 0) }
        return collected
            .sortedByDescending { it.lastModified() }
            .take(MAX_ITEMS_PER_TYPE)
            .map { f ->
                val ext = f.name.substringAfterLast('.', "").lowercase(Locale.US)
                val mime = resolveMime(ext, category)
                val id = "wa_${category}_${f.absolutePath.hashCode().toUInt().toString(16)}"
                val entry = WhatsAppMediaEntry(
                    id = id,
                    name = f.name,
                    sizeBytes = f.length(),
                    mimeType = mime,
                    category = category,
                    modifiedMs = f.lastModified(),
                    uri = Uri.fromFile(f)
                )
                entry to "${f.name.lowercase(Locale.US)}_${f.length()}"
            }
    }

    private fun resolveMime(ext: String, category: String): String {
        if (ext == "opus") return "audio/ogg"
        if (ext == "apk") return "application/vnd.android.package-archive"
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        return when {
            ext in photoExts || category == "photos" -> "image/jpeg"
            ext in videoExts || category == "videos" -> "video/mp4"
            category == "audio" -> "audio/ogg"
            else -> "application/octet-stream"
        }
    }
}