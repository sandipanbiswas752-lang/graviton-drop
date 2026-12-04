package com.beamlocal.app.core

import android.content.Context
import android.content.Intent
import android.net.Network
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.beamlocal.app.features.discovery.BleDiscovery
import com.beamlocal.app.features.discovery.DirectLinkManager
import com.beamlocal.app.features.discovery.MdnsResponder
import com.beamlocal.app.features.discovery.TrustStore
import com.beamlocal.app.features.discovery.UdpBeacon
import com.beamlocal.app.features.indexer.WhatsAppMediaBridge
import com.beamlocal.app.features.transfer.ChatBackupManager
import com.beamlocal.app.features.transfer.ChatExporter
import com.beamlocal.app.features.transfer.ChatRelay
import com.beamlocal.app.features.transfer.ChunkedSender
import com.beamlocal.app.features.transfer.LocalHttpServer
import com.beamlocal.app.features.transfer.ScreenMirrorEngine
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
import java.security.SecureRandom
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object AppRegistry {
    const val SERVER_PORT = 8080
    fun mdnsHostName(): String {
        val slug = trustStore.deviceId.value
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]"), "")
            .take(4)
            .ifEmpty { "drop" }
        return "graviton-$slug.local"
    }

    fun stableUrl(): String = "http://${mdnsHostName()}:$SERVER_PORT"
    private const val SERVER_READ_TIMEOUT_MS = 30_000
    private const val BROWSER_OFFLINE_TIMEOUT_MS = 12_000L

    val trustStore = TrustStore()
    val udpBeacon = UdpBeacon(trustStore)
    val bleDiscovery = BleDiscovery(trustStore)
    val directLinkManager = DirectLinkManager()
    val mdnsResponder = MdnsResponder()
    val chatRelay = ChatRelay()

    val stateVersion = AtomicLong(1L)

    @Volatile
    var activeDirectNetwork: Network? = null

    @Volatile
    var lastPcActivityMs: Long = 0L

    private var appContextRef: Context? = null

    private val secureRandom = SecureRandom()
    // Maps ephemeral sessionToken -> browser clientId
    private val browserSessions = ConcurrentHashMap<String, String>()
    private val transferScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var receiveHideJob: Job? = null

    private val _serverState = MutableStateFlow(ServerState())
    val serverState: StateFlow<ServerState> = _serverState.asStateFlow()

    private val _connectedBrowsers = MutableStateFlow<List<ConnectedBrowser>>(emptyList())
    val connectedBrowsers: StateFlow<List<ConnectedBrowser>> = _connectedBrowsers.asStateFlow()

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
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
    private val clipStampFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HHmmss", Locale.US)

    fun bumpStateVersion(): Long = stateVersion.incrementAndGet()

    fun touchPcActivity() {
        lastPcActivityMs = System.currentTimeMillis()
    }

    fun init(context: Context) {
        val app = context.applicationContext
        appContextRef = app
        trustStore.init(app)
        chatRelay.init(app)
        chatRelay.onStateChanged = { bumpStateVersion() }
        ChatBackupManager.init(app, chatRelay)
    }

    fun issueBrowserSessionToken(clientId: String = ""): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        if (browserSessions.size >= 16) {
            browserSessions.keys.firstOrNull()?.let { browserSessions.remove(it) }
        }
        browserSessions[token] = clientId.trim()
        return token
    }

    fun verifyBrowserSessionToken(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return browserSessions.containsKey(token)
    }

    fun revokeBrowserSessionsForClient(clientId: String) {
        val clean = clientId.trim()
        if (clean.isEmpty()) return
        browserSessions.entries.removeIf { it.value == clean }
    }

    fun clearBrowserSessions() {
        browserSessions.clear()
    }

    @Synchronized
    fun recordBrowserSeen(clientId: String, clientName: String, ip: String) {
        touchPcActivity()
        val cleanId = clientId.trim()
        val cleanName = clientName.trim().ifEmpty { "PC Browser" }
        markBrowserConnected(cleanName)
        if (cleanId.isEmpty()) return

        val now = System.currentTimeMillis()
        val trusted = trustStore.isBrowserTrusted(cleanId)
        val entry = ConnectedBrowser(
            clientId = cleanId,
            name = cleanName,
            ip = ip,
            lastSeenMs = now,
            isTrusted = trusted,
            isOnline = true
        )
        val updated = (listOf(entry) + _connectedBrowsers.value.filterNot { it.clientId == cleanId })
            .filter { now - it.lastSeenMs <= 30L * 60_000L || trustStore.isBrowserTrusted(it.clientId) }
            .take(12)
        _connectedBrowsers.value = updated
    }

    @Synchronized
    fun removeBrowserRecord(clientId: String) {
        val clean = clientId.trim()
        if (clean.isEmpty()) return
        trustStore.untrustBrowser(clean)
        revokeBrowserSessionsForClient(clean)
        _connectedBrowsers.value = _connectedBrowsers.value.filterNot { it.clientId == clean }
        val activeName = _connectedBrowsers.value.firstOrNull { it.isOnline }?.name.orEmpty()
        if (_serverState.value.connectedClient != activeName) {
            _serverState.value = _serverState.value.copy(connectedClient = activeName)
        }
        bumpStateVersion()
    }
    @Synchronized
    fun markBrowserDisconnected(clientId: String) {
        val cleanId = clientId.trim()
        if (cleanId.isEmpty()) return
        val updated = _connectedBrowsers.value.map { b ->
            if (b.clientId == cleanId) b.copy(isOnline = false, lastSeenMs = 0L) else b
        }
        _connectedBrowsers.value = updated
        val nextOnline = updated.firstOrNull { it.isOnline }?.name.orEmpty()
        val cur = _serverState.value
        if (cur.connectedClient != nextOnline) {
            _serverState.value = cur.copy(connectedClient = nextOnline)
            bumpStateVersion()
        }
        if (nextOnline.isEmpty()) {
            ScreenMirrorEngine.stop(appContextRef, "PC disconnected")
        }
    }

    @Synchronized
    fun pruneDisconnectedBrowsers(timeoutMs: Long = BROWSER_OFFLINE_TIMEOUT_MS) {
        val cur = _serverState.value
        if (!cur.isRunning) return
        val now = System.currentTimeMillis()
        var changed = false
        val updated = _connectedBrowsers.value.map { b ->
            val onlineNow = b.isOnline && b.lastSeenMs > 0L && (now - b.lastSeenMs) <= timeoutMs
            if (onlineNow != b.isOnline) {
                changed = true
                b.copy(isOnline = onlineNow)
            } else {
                b
            }
        }
        if (changed) {
            _connectedBrowsers.value = updated
        }
        val activeName = updated.firstOrNull { it.isOnline }?.name.orEmpty()
        if (cur.connectedClient != activeName) {
            _serverState.value = cur.copy(connectedClient = activeName)
            bumpStateVersion()
        }
        if (activeName.isEmpty() && cur.connectedClient.isNotEmpty()) {
            ScreenMirrorEngine.stop(appContextRef, "PC disconnected")
        }
    }

    @Synchronized
    fun setBrowserTrusted(
        clientId: String,
        clientName: String,
        trusted: Boolean,
        revokeActiveSession: Boolean = false
    ): String? {
        val cleanId = clientId.trim()
        if (cleanId.isEmpty()) return null
        val token = if (trusted) {
            trustStore.trustBrowser(cleanId, clientName).token
        } else {
            trustStore.untrustBrowser(cleanId)
            if (revokeActiveSession) {
                revokeBrowserSessionsForClient(cleanId)
            }
            null
        }
        _connectedBrowsers.value = _connectedBrowsers.value.map { b ->
            if (b.clientId == cleanId) b.copy(isTrusted = trusted, name = clientName.ifBlank { b.name }) else b
        }
        bumpStateVersion()
        return token
    }

    fun startPcLink(context: Context) {
        val intent = Intent(context, TransferService::class.java).setAction(TransferService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopPcLink(context: Context) {
        ScreenMirrorEngine.stop(context.applicationContext, "PC Link stopped")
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
        if (PermissionHelper.hasBleScanPermissions(app) && PermissionHelper.isBluetoothEnabled(app)) {
            bleDiscovery.startScanning(app)
        }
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
            bumpStateVersion()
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

    private fun nextPinOrExisting(): String {
        val existing = _serverState.value.pin
        return if (_serverState.value.isRunning && existing.length == 4) {
            existing
        } else {
            String.format(Locale.US, "%04d", 1000 + secureRandom.nextInt(9000))
        }
    }

    @Synchronized
    fun startServerInternal(context: Context, allowWaiting: Boolean = false): Boolean {
        val app = context.applicationContext
        appContextRef = app
        val ip = detectLocalIpv4()
        val cur = _serverState.value

        if (httpServer != null && httpServer!!.isAlive) {
            if (ip != null) {
                if (ip != activeIp || cur.isWaitingForNetwork || cur.url != "http://$ip:$SERVER_PORT") {
                    activeIp = ip
                    _serverState.value = cur.copy(
                        isRunning = true,
                        url = "http://$ip:$SERVER_PORT",
                        stableUrl = stableUrl(),
                        statusNote = "Local server active (0 KB mobile data)",
                        isWaitingForNetwork = false
                    )
                    bumpStateVersion()
                }
                mdnsResponder.start(app)
                udpBeacon.start(app, SERVER_PORT)
                udpBeacon.triggerBurst()
                return true
            }
            if (allowWaiting) {
                activeIp = ""
                ScreenMirrorEngine.stop(app, "Wi-Fi disconnected")
                _connectedBrowsers.value = _connectedBrowsers.value.map { it.copy(isOnline = false) }
                _serverState.value = cur.copy(
                    isRunning = true,
                    url = "",
                    stableUrl = "",
                    connectedClient = "",
                    statusNote = "Waiting for Wi-Fi / Hotspot...",
                    isWaitingForNetwork = true
                )
                bumpStateVersion()
                return true
            }
            return false
        }

        val pin = nextPinOrExisting()
        if (ip == null) {
            if (allowWaiting) {
                activeIp = ""
                _connectedBrowsers.value = _connectedBrowsers.value.map { it.copy(isOnline = false) }
                _serverState.value = ServerState(
                    isRunning = true,
                    url = "",
                    stableUrl = "",
                    pin = pin,
                    statusNote = "Waiting for Wi-Fi / Hotspot...",
                    connectedClient = "",
                    isWaitingForNetwork = true
                )
                bumpStateVersion()
                return true
            }
            _serverState.value = ServerState(
                isRunning = false,
                statusNote = "Connect to Wi-Fi or turn on Offline Direct (0 KB mobile data)"
            )
            return false
        }

        return try {
            if (!cur.isRunning) {
                clearBrowserSessions()
            }
            val server = LocalHttpServer(app, SERVER_PORT, pin)
            server.start(SERVER_READ_TIMEOUT_MS, false)
            httpServer = server
            activeIp = ip
            _serverState.value = ServerState(
                isRunning = true,
                url = "http://$ip:$SERVER_PORT",
                stableUrl = stableUrl(),
                pin = pin,
                statusNote = "Local server active (0 KB mobile data)",
                connectedClient = "",
                isWaitingForNetwork = false
            )
            bumpStateVersion()
            mdnsResponder.start(app)
            udpBeacon.start(app, SERVER_PORT)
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
    fun refreshServerNetwork(context: Context): Boolean {
        val cur = _serverState.value
        if (!cur.isRunning) return false

        val app = context.applicationContext
        appContextRef = app
        val ip = detectLocalIpv4()
        if (ip == null) {
            ScreenMirrorEngine.stop(app, "Wi-Fi disconnected")
            _connectedBrowsers.value = _connectedBrowsers.value.map { it.copy(isOnline = false) }
            if (!cur.isWaitingForNetwork || cur.url.isNotEmpty() || cur.connectedClient.isNotEmpty()) {
                activeIp = ""
                _serverState.value = cur.copy(
                    url = "",
                    stableUrl = "",
                    connectedClient = "",
                    statusNote = "Waiting for Wi-Fi / Hotspot...",
                    isWaitingForNetwork = true
                )
                bumpStateVersion()
            }
            return false
        }

        val serverAlive = httpServer != null && httpServer!!.isAlive
        if (!serverAlive) {
            val pin = nextPinOrExisting()
            return try {
                runCatching { httpServer?.stop() }
                val server = LocalHttpServer(app, SERVER_PORT, pin)
                server.start(SERVER_READ_TIMEOUT_MS, false)
                httpServer = server
                activeIp = ip
                _serverState.value = cur.copy(
                    isRunning = true,
                    url = "http://$ip:$SERVER_PORT",
                    stableUrl = stableUrl(),
                    pin = pin,
                    statusNote = "Local server active (0 KB mobile data)",
                    isWaitingForNetwork = false
                )
                bumpStateVersion()
                mdnsResponder.start(app)
                udpBeacon.start(app, SERVER_PORT)
                udpBeacon.triggerBurst()
                true
            } catch (_: Exception) {
                false
            }
        }

        if (ip != activeIp || cur.isWaitingForNetwork || cur.url != "http://$ip:$SERVER_PORT") {
            activeIp = ip
            _serverState.value = cur.copy(
                isRunning = true,
                url = "http://$ip:$SERVER_PORT",
                stableUrl = stableUrl(),
                statusNote = "Local server active (0 KB mobile data)",
                isWaitingForNetwork = false
            )
            bumpStateVersion()
            mdnsResponder.start(app)
            mdnsResponder.announce()
            udpBeacon.start(app, SERVER_PORT)
            udpBeacon.triggerBurst()
        }
        return true
    }

    @Synchronized
    fun stopServerInternal() {
        ScreenMirrorEngine.stop(appContextRef, "PC Link stopped")
        mdnsResponder.stop()
        respondToIncomingRequest(false)
        clearBrowserSessions()
        _connectedBrowsers.value = _connectedBrowsers.value.map { it.copy(isOnline = false) }
        directLinkManager.stopHostOnly()
        runCatching { httpServer?.stop() }
        httpServer = null
        activeIp = ""
        _serverState.value = ServerState(isRunning = false, statusNote = "Offline", connectedClient = "", isWaitingForNetwork = false)
        bumpStateVersion()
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
        bumpStateVersion()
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
        bumpStateVersion()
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
            val stamp = LocalTime.now().format(clipStampFormatter)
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
        bumpStateVersion()
        chatRelay.addMessage(
            sender = "PHONE",
            rawText = "$label: ${file.name} (${formatBytes(file.length())})",
            fileId = item.id,
            fileName = item.name,
            mimeType = item.mimeType,
            senderType = "SELF"
        )
    }

    fun deleteFilesByIds(context: Context, ids: List<String>): Pair<Int, List<String>> {
        var deletedCount = 0
        val failed = mutableListOf<String>()

        for (rawId in ids.distinct()) {
            val id = rawId.trim()
            if (id.isEmpty()) continue

            val sharedMatch = _sharedFiles.value.firstOrNull { it.id == id }
            if (sharedMatch != null) {
                _sharedFiles.value = _sharedFiles.value.filterNot { it.id == id }
                deletedCount++
                continue
            }

            val recvMatch = _receivedFiles.value.firstOrNull { it.id == id }
            if (recvMatch != null) {
                val uri = recvMatch.uri
                if (uri != null) {
                    deleteUriQuietly(context, uri)
                }
                _receivedFiles.value = _receivedFiles.value.filterNot { it.id == id }
                deletedCount++
                continue
            }

            val waMatch = if (trustStore.shareWhatsAppToPc.value) {
                WhatsAppMediaBridge.findWhatsAppFile(id)
            } else null
            if (waMatch != null) {
                val ok = deleteUriQuietly(context, waMatch.uri)
                if (ok) {
                    WhatsAppMediaBridge.removeFromCache(id)
                    deletedCount++
                } else {
                    failed.add(waMatch.name)
                }
                continue
            }

            failed.add(id)
        }

        if (deletedCount > 0) {
            bumpStateVersion()
        }
        return deletedCount to failed
    }

    private fun deleteUriQuietly(context: Context, uri: Uri): Boolean {
        return runCatching {
            if (uri.scheme == "file") {
                val f = File(uri.path ?: return@runCatching false)
                !f.exists() || f.delete()
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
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
        bumpStateVersion()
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
            timestamp = LocalTime.now().format(timeFormatter),
            mimeType = mimeType,
            uri = uri,
            senderAlias = senderAlias
        )
        _receivedFiles.value = (listOf(item) + _receivedFiles.value).take(50)
        bumpStateVersion()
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
            timestamp = LocalTime.now().format(timeFormatter),
            mimeType = file.mimeType,
            uri = file.uri
        )
        _sentFiles.value = (listOf(item) + _sentFiles.value).take(50)
        bumpStateVersion()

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

    internal fun detectHotspotIpv4(): String? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
            ?.toList()
            ?.sortedBy { it.name.lowercase(Locale.US) }
            ?: return null
        for (intf in interfaces) {
            if (!intf.isUp || intf.isLoopback) continue
            val name = intf.name.lowercase(Locale.US)
            val isAp = name.startsWith("swlan") ||
                name.startsWith("ap") ||
                name.startsWith("softap") ||
                name == "wlan1" ||
                name.startsWith("p2p")
            if (!isAp) continue
            for (addr in intf.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    return addr.hostAddress
                }
            }
        }
        return null
    }

    internal fun detectLocalIpv4(): String? {
        if (directLinkManager.hostState.value.isHosting) {
            detectHotspotIpv4()?.let { return it }
        }
        val blockedPrefixes = listOf("rmnet", "ccmni", "pdp", "wwan", "clat", "tun", "ppp", "dummy")
        var primaryWlanIp: String? = null
        var otherWifiIp: String? = null
        var hotspotIp: String? = null
        var lanFallback: String? = null
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
            ?.toList()
            ?.sortedBy { it.name.lowercase(Locale.US) }
            ?: return null
        for (intf in interfaces) {
            if (!intf.isUp || intf.isLoopback) continue
            val name = intf.name.lowercase(Locale.US)
            if (blockedPrefixes.any { name.startsWith(it) }) continue

            val isHotspot = name.startsWith("swlan") || name.startsWith("ap") || name.startsWith("softap") || name == "wlan1"
            val isPrimaryWlan = name == "wlan0"
            val isOtherWifi = name.startsWith("wlan") || name.startsWith("p2p")

            for (addr in intf.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    val host = addr.hostAddress ?: continue
                    when {
                        isPrimaryWlan && primaryWlanIp == null -> primaryWlanIp = host
                        isHotspot && hotspotIp == null -> hotspotIp = host
                        isOtherWifi && otherWifiIp == null -> otherWifiIp = host
                        lanFallback == null && (name.startsWith("eth") || name.startsWith("rndis")) -> lanFallback = host
                    }
                }
            }
        }
        return primaryWlanIp ?: otherWifiIp ?: hotspotIp ?: lanFallback
    }
}