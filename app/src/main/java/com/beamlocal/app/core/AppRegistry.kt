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
import com.beamlocal.app.features.transfer.ChatBackupManager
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

object AppRegistry {
    const val SERVER_PORT = 8080
    private const val SERVER_READ_TIMEOUT_MS = 30_000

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

    private val _sentFiles = MutableStateFlow<List<SentFileItem>>(emptyList())
    val sentFiles: StateFlow<List<SentFileItem>> = _sentFiles.asStateFlow()

    private val _transferProgress = MutableStateFlow(TransferProgress())
    val transferProgress: StateFlow<TransferProgress> = _transferProgress.asStateFlow()

    private val _pendingSendFiles = MutableStateFlow<List<IndexedFile>>(emptyList())
    val pendingSendFiles: StateFlow<List<IndexedFile>> = _pendingSendFiles.asStateFlow()

    private val _incomingRequest = MutableStateFlow<IncomingConnectionRequest?>(null)
    val incomingRequest: StateFlow<IncomingConnectionRequest?> = _incomingRequest.asStateFlow()

    private val requestLock = Any()
    private var pendingLatch: CountDownLatch? = null
    private val pendingApproved = AtomicBoolean(false)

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

    fun ensurePhoneShareReady(context: Context): Boolean {
        init(context)
        val app = context.applicationContext
        udpBeacon.start(app, SERVER_PORT)
        val hasLan = detectLocalIpv4() != null
        if (hasLan && !_serverState.value.isRunning) {
            runCatching { startPcLink(app) }
        } else if (hasLan) {
            udpBeacon.triggerBurst()
        }
        return hasLan
    }

    fun hasLocalLanIp(): Boolean = detectLocalIpv4() != null

    fun setPendingSendFiles(files: List<IndexedFile>) {
        _pendingSendFiles.value = files
    }

    fun markBrowserConnected(clientName: String) {
        val cur = _serverState.value
        if (cur.isRunning && clientName.isNotBlank() && cur.connectedClient != clientName) {
            _serverState.value = cur.copy(connectedClient = clientName)
        }
    }

    fun awaitIncomingConnectionApproval(
        senderId: String,
        senderAlias: String,
        senderIp: String,
        senderPort: Int
    ): Boolean {
        val latch: CountDownLatch
        val req = IncomingConnectionRequest(
            requestId = UUID.randomUUID().toString().take(8),
            senderId = senderId,
            senderAlias = senderAlias.ifBlank { "Nearby Phone" },
            senderIp = senderIp,
            senderPort = senderPort
        )
        synchronized(requestLock) {
            pendingApproved.set(false)
            pendingLatch?.countDown()
            latch = CountDownLatch(1)
            pendingLatch = latch
            _incomingRequest.value = req
        }

        val completed = runCatching { latch.await(35L, TimeUnit.SECONDS) }.getOrDefault(false)
        val accepted = completed && pendingApproved.get()

        synchronized(requestLock) {
            if (_incomingRequest.value?.requestId == req.requestId) {
                _incomingRequest.value = null
            }
            if (pendingLatch === latch) {
                pendingLatch = null
            }
        }
        return accepted
    }

    fun respondToIncomingRequest(accepted: Boolean) {
        synchronized(requestLock) {
            pendingApproved.set(accepted)
            _incomingRequest.value = null
            pendingLatch?.countDown()
        }
    }

    fun updateTransferProgress(progress: TransferProgress) {
        if (progress.isActive) {
            receiveHideJob?.cancel()
            receiveHideJob = null
        }
        _transferProgress.value = progress
    }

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
            delay(700L)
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
        val freshPeer = udpBeacon.peers.value.firstOrNull { it.deviceId == peer.deviceId } ?: peer
        ChunkedSender.cancelled = false

        transferScope.launch {
            updateTransferProgress(
                TransferProgress(
                    isActive = true,
                    fileName = files.first().name,
                    currentIndex = 1,
                    totalFiles = files.size,
                    progress = 0.02f,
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
                delay(650L)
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
                statusNote = "Connect to Wi-Fi or turn on Mobile Hotspot (0 KB mobile data)"
            )
            return false
        }

        val pin = Random.nextInt(1000, 10000).toString()
        return try {
            val server = LocalHttpServer(context.applicationContext, SERVER_PORT, pin)
            server.start(SERVER_READ_TIMEOUT_MS, false)
            httpServer = server
            activeIp = ip
            _serverState.value = ServerState(
                isRunning = true,
                url = "http://$ip:$SERVER_PORT",
                pin = pin,
                statusNote = "Local server active (0 KB mobile data)",
                connectedClient = ""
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
        respondToIncomingRequest(false)
        httpServer?.stop()
        httpServer = null
        activeIp = ""
        _serverState.value = ServerState(isRunning = false, statusNote = "Offline", connectedClient = "")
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
                mimeType = item.mimeType,
                senderType = "SELF"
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
                    mimeType = item.mimeType,
                    senderType = "SELF"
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
            mimeType = item.mimeType,
            senderType = "SELF"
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
        _receivedFiles.value.firstOrNull { it.id == id && it.uri != null }?.let { recv ->
            return SharedFileItem(
                id = recv.id,
                name = recv.name,
                sizeBytes = recv.sizeBytes,
                mimeType = recv.mimeType,
                uri = recv.uri!!
            )
        }
        val sent = _sentFiles.value.firstOrNull { it.id == id } ?: return null
        return SharedFileItem(
            id = sent.id,
            name = sent.name,
            sizeBytes = sent.sizeBytes,
            mimeType = sent.mimeType,
            uri = sent.uri
        )
    }

    @Synchronized
    fun recordReceivedFile(
        name: String,
        sizeBytes: Long,
        savedLocation: String,
        mimeType: String,
        uri: Uri?,
        senderAlias: String = ""
    ): ReceivedFileItem {
        val item = ReceivedFileItem(
            id = UUID.randomUUID().toString().take(8),
            name = name,
            sizeBytes = sizeBytes,
            savedLocation = savedLocation,
            timestamp = timeFormat.format(Date()),
            mimeType = mimeType,
            uri = uri,
            senderAlias = senderAlias
        )
        _receivedFiles.value = (listOf(item) + _receivedFiles.value).take(50)
        return item
    }

    @Synchronized
    fun recordSentFile(file: IndexedFile, peer: PeerDevice): SentFileItem {
        val item = SentFileItem(
            id = UUID.randomUUID().toString().take(8),
            name = file.name,
            sizeBytes = file.sizeBytes,
            peerAlias = peer.alias,
            peerDeviceId = peer.deviceId,
            timestamp = timeFormat.format(Date()),
            mimeType = file.mimeType,
            uri = file.uri
        )
        _sentFiles.value = (listOf(item) + _sentFiles.value).take(50)

        val chat = chatRelay.ensureDeviceChat(
            peerKey = "phone_${peer.deviceId}",
            displayName = peer.alias,
            deviceType = "PHONE",
            autoSwitch = true
        )
        chatRelay.addMessage(
            sender = "PHONE",
            rawText = "${file.name} (${formatBytes(file.sizeBytes)})",
            fileId = item.id,
            fileName = file.name,
            mimeType = file.mimeType,
            senderType = "SELF",
            targetChatId = chat.id
        )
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
                name.startsWith("softap") ||
                name.startsWith("p2p")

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