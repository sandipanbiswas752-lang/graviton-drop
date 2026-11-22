package com.beamlocal.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.beamlocal.app.features.discovery.QrPairing
import com.beamlocal.app.features.discovery.TrustStore
import com.beamlocal.app.features.discovery.UdpBeacon
import com.beamlocal.app.features.transfer.ChatExporter
import com.beamlocal.app.features.transfer.ChatRelay
import com.beamlocal.app.features.transfer.ChunkedSender
import com.beamlocal.app.features.transfer.LocalHttpServer
import com.beamlocal.app.features.transfer.TransferService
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
import java.io.File
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.random.Random
import com.beamlocal.app.features.transfer.ChatBackupManager

object AppRegistry {
    const val SERVER_PORT = 8080

    val trustStore = TrustStore()
    val udpBeacon = UdpBeacon(trustStore)
    val chatRelay = ChatRelay()

    private val transferScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var receiveHideJob: Job? = null

    private val _serverState = MutableStateFlow(ServerState())
    val serverState: StateFlow<ServerState> = _serverState.asStateFlow()

    private val _sharedFiles = MutableStateFlow<List<SharedFileItem>>(emptyList())
    val sharedFiles: StateFlow<List<SharedFileItem>> = _sharedFiles.asStateFlow()

    private val _receivedFiles = MutableStateFlow<List<ReceivedFileItem>>(emptyList())
    val receivedFiles: StateFlow<List<ReceivedFileItem>> = _receivedFiles.asStateFlow()

    private val _transferProgress = MutableStateFlow(TransferProgress())
    val transferProgress: StateFlow<TransferProgress> = _transferProgress.asStateFlow()

    private val _pendingSendFiles = MutableStateFlow<List<IndexedFile>>(emptyList())
    val pendingSendFiles: StateFlow<List<IndexedFile>> = _pendingSendFiles.asStateFlow()

    private var httpServer: LocalHttpServer? = null
    private var activeIp: String = ""
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun init(context: Context) {
    val app = context.applicationContext
    trustStore.init(app)
    chatRelay.init(app)
    ChatBackupManager.init(app, chatRelay)
}

    fun startPcLink(context: Context) {
        val intent = Intent(context, TransferService::class.java).setAction(TransferService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopPcLink(context: Context) {
        val intent = Intent(context, TransferService::class.java).setAction(TransferService.ACTION_STOP)
        context.startService(intent)
    }

    fun startRadarOnly(context: Context) {
        init(context)
        udpBeacon.start(context.applicationContext, SERVER_PORT)
    }

    fun setPendingSendFiles(files: List<IndexedFile>) {
        _pendingSendFiles.value = files
    }

    fun updateTransferProgress(progress: TransferProgress) {
        if (progress.isActive) {
            receiveHideJob?.cancel()
            receiveHideJob = null
        }
        _transferProgress.value = progress
    }

    // Holds 100% RECEIVING briefly so even tiny fast files confirm visibly and multi-file batches don't flicker
    fun finishReceiveProgress(
        fileName: String,
        currentIndex: Int,
        totalFiles: Int,
        speedMbps: Float
    ) {
        receiveHideJob?.cancel()
        _transferProgress.value = TransferProgress(
            isActive = true,
            fileName = fileName,
            currentIndex = currentIndex,
            totalFiles = totalFiles,
            progress = 1f,
            speedMbps = speedMbps,
            statusText = "Received!",
            isReceiving = true
        )
        receiveHideJob = transferScope.launch {
            delay(650L)
            if (_transferProgress.value.isReceiving) {
                _transferProgress.value = TransferProgress(isActive = false)
            }
        }
    }

    fun startPeerTransfer(
        context: Context,
        peer: PeerDevice,
        files: List<IndexedFile>,
        pinOverride: String? = null
    ) {
        if (files.isEmpty()) return
        val appCtx = context.applicationContext
        // Use the freshest discovered IP/port for this peer if available
        val freshPeer = udpBeacon.peers.value.firstOrNull { it.deviceId == peer.deviceId } ?: peer
        ChunkedSender.cancelled = false
        transferScope.launch {
            updateTransferProgress(
                TransferProgress(
                    isActive = true,
                    fileName = files.first().name,
                    currentIndex = 1,
                    totalFiles = files.size,
                    progress = 0f,
                    speedMbps = 0f,
                    statusText = "Connecting to ${freshPeer.alias}...",
                    isReceiving = false
                )
            )
            val result = ChunkedSender.sendFilesToPeer(
                context = appCtx,
                peer = freshPeer,
                files = files,
                pinOverride = pinOverride
            ) { tp ->
                updateTransferProgress(tp.copy(isReceiving = false))
            }
            if (result.isSuccess) {
                updateTransferProgress(
                    TransferProgress(
                        isActive = true,
                        fileName = files.last().name,
                        currentIndex = files.size,
                        totalFiles = files.size,
                        progress = 1f,
                        speedMbps = _transferProgress.value.speedMbps,
                        statusText = "Sent!",
                        isReceiving = false
                    )
                )
                delay(500L)
            }
            updateTransferProgress(TransferProgress(isActive = false))
            withContext(Dispatchers.Main) {
                result.onSuccess { count ->
                    setPendingSendFiles(emptyList())
                    Toast.makeText(appCtx, "Sent $count file(s) to ${freshPeer.alias}!", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(appCtx, err.message ?: "Transfer failed", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun cancelActiveTransfer() {
        ChunkedSender.cancelled = true
    }

    fun currentLocalIp(): String {
        return detectLocalIpv4() ?: activeIp
    }

    fun currentPairingCode(): String {
        val s = _serverState.value
        if (!s.isRunning || activeIp.isEmpty()) return ""
        return QrPairing.encode(
            ip = activeIp,
            port = SERVER_PORT,
            pin = s.pin,
            deviceId = trustStore.deviceId.value,
            alias = trustStore.deviceAlias.value
        )
    }

    @Synchronized
    fun startServerInternal(context: Context): Boolean {
        val ip = detectLocalIpv4()
        if (httpServer != null) {
            if (ip != null && ip != activeIp) {
                activeIp = ip
                _serverState.value = _serverState.value.copy(url = "http://$ip:$SERVER_PORT")
            }
            udpBeacon.start(context.applicationContext, SERVER_PORT)
            udpBeacon.triggerBurst()
            return true
        }
        if (ip == null) {
            _serverState.value = ServerState(
                isRunning = false,
                statusNote = "Turn on Wi-Fi or Mobile Hotspot first (4G/5G alone cannot transfer locally)"
            )
            return false
        }

        val pin = Random.nextInt(1000, 10000).toString()
        return try {
            val server = LocalHttpServer(context.applicationContext, SERVER_PORT, pin)
            server.start(fi.iki.elonen.NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            httpServer = server
            activeIp = ip
            _serverState.value = ServerState(
                isRunning = true,
                url = "http://$ip:$SERVER_PORT",
                pin = pin,
                statusNote = "Local server active (0 KB mobile data)"
            )
            udpBeacon.start(context.applicationContext, SERVER_PORT)
            udpBeacon.triggerBurst()
            true
        } catch (e: Exception) {
            _serverState.value = ServerState(
                isRunning = false,
                statusNote = "Failed to start server: ${e.message}"
            )
            false
        }
    }

    @Synchronized
    fun stopServerInternal() {
        httpServer?.stop()
        httpServer = null
        activeIp = ""
        _serverState.value = ServerState(isRunning = false, statusNote = "Offline")
        udpBeacon.stop()
    }

    fun addIndexedFilesToPcLink(files: List<IndexedFile>) {
        val converted = files.map { f ->
            SharedFileItem(
                id = UUID.randomUUID().toString().take(8),
                name = f.name,
                sizeBytes = f.sizeBytes,
                mimeType = f.mimeType,
                uri = f.uri
            )
        }
        _sharedFiles.value = converted + _sharedFiles.value
        converted.forEach { item ->
            chatRelay.addMessage(
                sender = "PHONE",
                rawText = "${item.name} (${formatBytes(item.sizeBytes)})",
                fileId = item.id,
                fileName = item.name,
                mimeType = item.mimeType
            )
        }
    }

    fun addSharedUris(context: Context, uris: List<Uri>, announceInChat: Boolean = true) {
        val resolver = context.contentResolver
        val added = uris.mapNotNull { uri ->
            var name = "file_${System.currentTimeMillis()}"
            var size = 0L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                        if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                    }
                }
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            SharedFileItem(
                id = UUID.randomUUID().toString().take(8),
                name = name,
                sizeBytes = size,
                mimeType = mime,
                uri = uri
            )
        }
        _sharedFiles.value = added + _sharedFiles.value
        if (announceInChat) {
            added.forEach { item ->
                chatRelay.addMessage(
                    sender = "PHONE",
                    rawText = "${item.name} (${formatBytes(item.sizeBytes)})",
                    fileId = item.id,
                    fileName = item.name,
                    mimeType = item.mimeType
                )
            }
        }
    }

    fun addClipboardImageUri(context: Context, uri: Uri): Boolean {
        return try {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri) ?: "image/png"
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "png"
            val stamp = SimpleDateFormat("HHmmss", Locale.getDefault()).format(Date())
            val dir = File(context.cacheDir, "pasted_clips").apply { mkdirs() }
            val outFile = File(dir, "clip_$stamp.$ext")
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            } ?: return false
            addLocalFile(outFile, mime, label = "Pasted image")
            true
        } catch (_: Exception) {
            false
        }
    }

    fun addLocalFile(file: File, mimeType: String, label: String = "Shared file") {
        val item = SharedFileItem(
            id = UUID.randomUUID().toString().take(8),
            name = file.name,
            sizeBytes = file.length(),
            mimeType = mimeType,
            uri = Uri.fromFile(file)
        )
        _sharedFiles.value = listOf(item) + _sharedFiles.value
        chatRelay.addMessage(
            sender = "PHONE",
            rawText = "$label: ${file.name} (${formatBytes(file.length())})",
            fileId = item.id,
            fileName = item.name,
            mimeType = item.mimeType
        )
    }

    fun clearTempCache(context: Context): Long {
        var freed = 0L
        context.cacheDir.listFiles()?.forEach { f ->
            freed += deleteRecursive(f)
        }
        return freed
    }

    private fun deleteRecursive(file: File): Long {
        var bytes = 0L
        if (file.isDirectory) {
            file.listFiles()?.forEach { bytes += deleteRecursive(it) }
        } else {
            bytes += file.length()
        }
        runCatching { file.delete() }
        return bytes
    }

    fun exportChat(context: Context, format: String): String {
        return ChatExporter.exportToDownloads(
            context,
            chatRelay.activeChatTitle(),
            chatRelay.messages.value,
            format
        )
    }

    fun removeSharedFile(id: String) {
        _sharedFiles.value = _sharedFiles.value.filterNot { it.id == id }
    }

    fun findAnyFile(id: String): SharedFileItem? {
        _sharedFiles.value.firstOrNull { it.id == id }?.let { return it }
        val recv = _receivedFiles.value.firstOrNull { it.id == id && it.uri != null } ?: return null
        return SharedFileItem(
            id = recv.id,
            name = recv.name,
            sizeBytes = recv.sizeBytes,
            mimeType = recv.mimeType,
            uri = recv.uri!!
        )
    }

    @Synchronized
    fun recordReceivedFile(
        name: String,
        sizeBytes: Long,
        savedLocation: String,
        mimeType: String,
        uri: Uri?
    ): ReceivedFileItem {
        val item = ReceivedFileItem(
            id = UUID.randomUUID().toString().take(8),
            name = name,
            sizeBytes = sizeBytes,
            savedLocation = savedLocation,
            timestamp = timeFormat.format(Date()),
            mimeType = mimeType,
            uri = uri
        )
        _receivedFiles.value = (listOf(item) + _receivedFiles.value).take(50)
        return item
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    private fun detectLocalIpv4(): String? {
        val blockedPrefixes = listOf("rmnet", "ccmni", "pdp", "wwan", "clat", "tun", "ppp", "dummy")
        var lanFallback: String? = null
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        for (intf in interfaces) {
            if (!intf.isUp || intf.isLoopback) continue
            val name = intf.name.lowercase(Locale.US)
            if (blockedPrefixes.any { name.startsWith(it) }) continue

            val isWifiOrHotspot = name.startsWith("wlan") ||
                name.startsWith("swlan") ||
                name.startsWith("ap") ||
                name.startsWith("softap")

            for (addr in intf.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    val host = addr.hostAddress ?: continue
                    if (isWifiOrHotspot) return host
                    if (lanFallback == null && (name.startsWith("eth") || name.startsWith("rndis"))) {
                        lanFallback = host
                    }
                }
            }
        }
        return lanFallback
    }
}