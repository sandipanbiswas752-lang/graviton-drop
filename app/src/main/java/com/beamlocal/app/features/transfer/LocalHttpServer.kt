package com.beamlocal.app.features.transfer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.ChatRetention
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.core.SharedFileItem
import com.beamlocal.app.core.TransferProgress
import com.beamlocal.app.features.indexer.WhatsAppMediaBridge
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class LocalHttpServer(
    private val context: Context,
    port: Int,
    private val pin: String
) : NanoHTTPD(port) {

    companion object {
        private const val MAX_PIN_FAILURES = 5
        private const val PIN_LOCKOUT_MS = 30_000L
        private const val CONNECT_COOLDOWN_MS = 4_000L
        private const val THUMB_TARGET_PX = 260
        private const val MAX_THUMB_CACHE_FILES = 320
        private const val AUTH_COOKIE_NAME = "gdrop_auth"
        private const val COOKIE_MAX_AGE_SEC = 31_536_000L

        private val STATUS_TOO_MANY_REQUESTS = object : Response.IStatus {
            override fun getDescription(): String = "429 Too Many Requests"
            override fun getRequestStatus(): Int = 429
        }
    }

    private data class AuthAttemptState(var failures: Int = 0, var lockedUntilMs: Long = 0L)

    private val authAttempts = ConcurrentHashMap<String, AuthAttemptState>()
    private val connectCooldowns = ConcurrentHashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val thumbCacheDir: File by lazy {
        File(context.cacheDir, "pc_thumbs").apply { mkdirs() }
    }

    private val cachedWebUi: String by lazy {
        context.assets.open("web_ui.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun parseAuthCookie(session: IHTTPSession): Pair<String, String>? {
        val raw = session.headers["cookie"] ?: return null
        for (part in raw.split(";")) {
            val trimmed = part.trim()
            if (trimmed.startsWith("$AUTH_COOKIE_NAME=")) {
                val value = trimmed.removePrefix("$AUTH_COOKIE_NAME=").trim()
                val dot = value.indexOf('.')
                if (dot > 0 && dot < value.length - 1) {
                    val cid = value.substring(0, dot).trim()
                    val tok = value.substring(dot + 1).trim()
                    if (cid.isNotEmpty() && tok.isNotEmpty()) return cid to tok
                }
            }
        }
        return null
    }

    private fun attachTrustCookie(resp: Response, clientId: String, trustToken: String?) {
        if (!trustToken.isNullOrBlank() && clientId.isNotBlank()) {
            resp.addHeader(
                "Set-Cookie",
                "$AUTH_COOKIE_NAME=${clientId}.${trustToken}; Path=/; Max-Age=$COOKIE_MAX_AGE_SEC; SameSite=Lax"
            )
        }
    }

    private fun clearTrustCookie(resp: Response) {
        resp.addHeader("Set-Cookie", "$AUTH_COOKIE_NAME=; Path=/; Max-Age=0; SameSite=Lax")
    }

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        val method = session.method

        if (method == Method.OPTIONS) {
            return withCors(session, newFixedLengthResponse(Response.Status.OK, "text/plain", ""))
        }

        if (method == Method.GET && (uri == "/" || uri == "/index.html")) {
            val resp = newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", cachedWebUi)
            resp.addHeader("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0")
            resp.addHeader("Pragma", "no-cache")
            return withCors(session, resp)
        }

        if (method == Method.GET && uri == "/api/peer/info") {
            return jsonResponse(
                session,
                Response.Status.OK,
                JSONObject()
                    .put("deviceId", AppRegistry.trustStore.deviceId.value)
                    .put("alias", AppRegistry.trustStore.deviceAlias.value)
                    .put("port", AppRegistry.SERVER_PORT),
                closeConnection = true
            )
        }

        if (method == Method.POST && uri == "/api/peer/connect") {
            return handlePeerConnect(session)
        }

        val remoteIp = session.remoteIpAddress ?: "unknown"
        val cookieAuth = parseAuthCookie(session)
        val suppliedSession = session.headers["x-session-token"]?.trim()?.ifEmpty { null }
            ?: session.parameters["token"]?.firstOrNull()?.trim()?.ifEmpty { null }
        val suppliedPin = session.headers["x-beam-pin"]?.trim()?.ifEmpty { null }
            ?: session.parameters["pin"]?.firstOrNull()?.trim()?.ifEmpty { null }
        val suppliedClientId = session.headers["x-client-id"]?.trim()?.ifEmpty { null }
            ?: session.parameters["cid"]?.firstOrNull()?.trim()?.ifEmpty { null }
            ?: cookieAuth?.first
        val suppliedTrust = session.headers["x-trust-token"]?.trim()?.ifEmpty { null }
            ?: session.parameters["trust"]?.firstOrNull()?.trim()?.ifEmpty { null }
            ?: cookieAuth?.second
        val peerId = session.headers["x-peer-id"]
        val peerToken = session.headers["x-peer-token"]

        val isSessionValid = AppRegistry.verifyBrowserSessionToken(suppliedSession)
        val isTrustedBrowser = AppRegistry.trustStore.verifyTrustedBrowser(suppliedClientId, suppliedTrust) ||
            (cookieAuth != null && AppRegistry.trustStore.verifyTrustedBrowser(cookieAuth.first, cookieAuth.second))
        val isTrustedPeer = AppRegistry.trustStore.verifyIncomingTrust(peerId, peerToken)

        var isPinValid = false
        if (!isSessionValid && !isTrustedBrowser && !isTrustedPeer) {
            val now = System.currentTimeMillis()
            val attempt = authAttempts[remoteIp]
            if (attempt != null && now < attempt.lockedUntilMs) {
                val waitSec = ((attempt.lockedUntilMs - now + 999L) / 1000L).coerceAtLeast(1L)
                return jsonResponse(
                    session,
                    STATUS_TOO_MANY_REQUESTS,
                    JSONObject().put("error", "Too many wrong PIN attempts. Wait ${waitSec}s."),
                    closeConnection = true
                )
            }
            if (!suppliedPin.isNullOrEmpty()) {
                if (suppliedPin == pin) {
                    isPinValid = true
                    authAttempts.remove(remoteIp)
                } else {
                    val state = authAttempts.computeIfAbsent(remoteIp) { AuthAttemptState() }
                    synchronized(state) {
                        state.failures++
                        if (state.failures >= MAX_PIN_FAILURES) {
                            state.failures = 0
                            state.lockedUntilMs = now + PIN_LOCKOUT_MS
                        }
                    }
                }
            }
        }

        if (!isSessionValid && !isTrustedBrowser && !isPinValid && !isTrustedPeer) {
            return jsonResponse(
                session,
                Response.Status.UNAUTHORIZED,
                JSONObject().put("error", "Invalid PIN, session, or untrusted peer"),
                closeConnection = true
            )
        }

        return when {
            method == Method.GET && uri == "/api/ping" -> handlePing(session, suppliedSession)
            method == Method.POST && uri == "/api/trust" -> handleTrustToggle(session)
            method == Method.POST && uri == "/api/disconnect" -> handleDisconnect(session)
            method == Method.POST && uri == "/api/peer/pair" -> handlePeerPair(session)
            method == Method.POST && uri == "/api/peer/receive" -> handlePeerReceive(session)
            method == Method.GET && uri == "/api/state" -> handleState(session, isSessionValid, isTrustedBrowser)
            method == Method.POST && uri == "/api/chat" -> handleChatPost(session)
            method == Method.POST && uri == "/api/chat/new" -> handleNewChat(session)
            method == Method.POST && uri == "/api/chat/switch" -> handleSwitchChat(session)
            method == Method.POST && uri == "/api/chat/delete" -> handleDeleteChat(session)
            method == Method.POST && uri == "/api/chat/delete-msg" -> handleDeleteMsg(session)
            method == Method.POST && uri == "/api/chat/pin" -> handlePinMsg(session)
            method == Method.POST && uri == "/api/chat/retention" -> handleRetention(session)
            method == Method.POST && uri == "/api/upload" -> handleUpload(session)
            method == Method.GET && uri == "/api/download" -> handleDownload(session)
            method == Method.GET && uri == "/api/download-zip" -> handleDownloadZip(session)
            method == Method.GET && uri == "/api/thumb" -> handleThumb(session)
            method == Method.POST && uri == "/api/files/delete" -> handleDeleteFiles(session)
            method == Method.GET && uri == "/api/screen/stream" -> handleScreenStream(session)
            method == Method.GET && uri == "/api/screen/frame" -> handleScreenFrame(session)
            method == Method.POST && uri == "/api/screen/stop" -> handleScreenStop(session)
            method == Method.POST && uri == "/api/clipboard/push" -> handleClipboardPush(session)
            method == Method.GET && uri == "/api/whatsapp-media" -> handleWhatsAppMedia(session)
            method == Method.GET && uri == "/api/whatsapp-download" -> handleWhatsAppDownload(session)
            method == Method.GET && uri == "/api/export" -> handleExport(session)
            else -> jsonResponse(session, Response.Status.NOT_FOUND, JSONObject().put("error", "Not found"))
        }
    }

    private fun resolveClientId(session: IHTTPSession, fallbackName: String): String {
        val rawId = session.headers["x-client-id"]?.trim()?.ifEmpty { null }
            ?: session.parameters["cid"]?.firstOrNull()?.trim()?.ifEmpty { null }
            ?: parseAuthCookie(session)?.first
        if (!rawId.isNullOrEmpty()) return rawId.take(40)
        val remoteIp = session.remoteIpAddress ?: "lan"
        return "anon_${(remoteIp + "_" + fallbackName).hashCode().toUInt().toString(16)}"
    }

    private fun resolveBrowserIdentity(session: IHTTPSession): Triple<String, String, String> {
        val ua = session.headers["user-agent"].orEmpty()
        val browserName = when {
            ua.contains("Edg/", ignoreCase = true) -> "Edge"
            ua.contains("OPR/", ignoreCase = true) || ua.contains("Opera", ignoreCase = true) -> "Opera"
            ua.contains("Firefox/", ignoreCase = true) -> "Firefox"
            ua.contains("Chrome/", ignoreCase = true) -> "Chrome"
            ua.contains("Safari/", ignoreCase = true) -> "Safari"
            else -> "Browser"
        }
        val osName = when {
            ua.contains("Windows", ignoreCase = true) -> "Windows PC"
            ua.contains("Macintosh", ignoreCase = true) || ua.contains("Mac OS", ignoreCase = true) -> "Mac"
            ua.contains("CrOS", ignoreCase = true) -> "Chromebook"
            ua.contains("Android", ignoreCase = true) -> "Android Browser"
            ua.contains("iPhone", ignoreCase = true) || ua.contains("iPad", ignoreCase = true) -> "iOS Browser"
            ua.contains("Linux", ignoreCase = true) -> "Linux PC"
            else -> "PC"
        }
        val fallbackName = "$browserName - $osName"
        val rawClient = session.headers["x-client-name"]?.trim().orEmpty()
        val sanitized = rawClient
            .replace("\uFFFD", "-")
            .replace("·", "-")
            .replace(Regex("[^\\x20-\\x7E]"), "-")
            .replace(Regex("\\s*-\\s*"), " - ")
            .trim()
        val clientName = sanitized.ifEmpty { fallbackName }.take(38)
        val clientId = resolveClientId(session, clientName)
        val peerKey = "web_$clientId"
        return Triple(peerKey, clientName, clientId)
    }

    private fun ensureBrowserActiveChat(session: IHTTPSession, explicitChatId: String? = null): String {
        val (peerKey, clientName, clientId) = resolveBrowserIdentity(session)
        AppRegistry.recordBrowserSeen(clientId, clientName, session.remoteIpAddress ?: "")
        if (!explicitChatId.isNullOrBlank() && AppRegistry.chatRelay.chats.value.any { it.id == explicitChatId }) {
            if (AppRegistry.chatRelay.activeChatId.value != explicitChatId) {
                AppRegistry.chatRelay.switchChat(explicitChatId)
            }
            return explicitChatId
        }
        val active = AppRegistry.chatRelay.activeChatSummary()
        val shouldAutoSwitch = active == null ||
            (active.peerKey != null && active.peerKey != peerKey) ||
            (active.peerKey == null && active.title == "Main Chat")
        return if (shouldAutoSwitch) {
            AppRegistry.chatRelay.ensureDeviceChat(peerKey, clientName, "LAPTOP", autoSwitch = true).id
        } else {
            active.id
        }
    }

    private fun handlePing(session: IHTTPSession, existingSession: String?): Response {
        val (peerKey, clientName, clientId) = resolveBrowserIdentity(session)
        AppRegistry.recordBrowserSeen(clientId, clientName, session.remoteIpAddress ?: "")
        val chat = AppRegistry.chatRelay.ensureDeviceChat(
            peerKey = peerKey,
            displayName = clientName,
            deviceType = "LAPTOP",
            autoSwitch = true
        )
        val sessionToken = if (AppRegistry.verifyBrowserSessionToken(existingSession)) {
            existingSession!!
        } else {
            AppRegistry.issueBrowserSessionToken(clientId)
        }
        val trustedEntry = AppRegistry.trustStore.findTrustedBrowser(clientId)
        val payload = JSONObject()
            .put("ok", true)
            .put("device", AppRegistry.trustStore.deviceAlias.value)
            .put("clientId", clientId)
            .put("clientName", clientName)
            .put("isTrusted", trustedEntry != null)
            .put("trustToken", trustedEntry?.token ?: "")
            .put("screenMirrorActive", ScreenMirrorEngine.isMirroring.value)
            .put("activeChatId", chat.id)
            .put("sessionToken", sessionToken)

        val resp = jsonResponse(session, Response.Status.OK, payload)
        if (trustedEntry != null) {
            attachTrustCookie(resp, clientId, trustedEntry.token)
        }
        return resp
    }

    private fun handleDisconnect(session: IHTTPSession): Response {
        val (_, _, clientId) = resolveBrowserIdentity(session)
        AppRegistry.markBrowserDisconnected(clientId)
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true), closeConnection = true)
    }

    private fun handleTrustToggle(session: IHTTPSession): Response {
        val body = readJsonBody(session)
            ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val (_, clientName, clientId) = resolveBrowserIdentity(session)
        val wantTrusted = body.optBoolean("trusted", false)
        val token = AppRegistry.setBrowserTrusted(
            clientId = clientId,
            clientName = clientName,
            trusted = wantTrusted,
            revokeActiveSession = false
        )
        val resp = jsonResponse(
            session,
            Response.Status.OK,
            JSONObject()
                .put("ok", true)
                .put("clientId", clientId)
                .put("trusted", wantTrusted)
                .put("trustToken", token ?: "")
        )
        if (wantTrusted && !token.isNullOrBlank()) {
            attachTrustCookie(resp, clientId, token)
        } else {
            clearTrustCookie(resp)
        }
        return resp
    }

    private fun handleScreenStream(session: IHTTPSession): Response {
        if (!ScreenMirrorEngine.isMirroring.value) {
            return jsonResponse(
                session,
                Response.Status.NOT_FOUND,
                JSONObject().put("error", "Screen mirror is not active on phone")
            )
        }

        val pipedIn = PipedInputStream(128 * 1024)
        val pipedOut = PipedOutputStream(pipedIn)

        thread(name = "GravitonMjpegStream", isDaemon = true) {
            ScreenMirrorEngine.registerViewer()
            try {
                var lastSeq = -1L
                while (ScreenMirrorEngine.isMirroring.value) {
                    val (seq, frame) = ScreenMirrorEngine.awaitNextFrame(lastSeq, 1500L)
                    if (!ScreenMirrorEngine.isMirroring.value) break
                    if (frame != null && frame.isNotEmpty()) {
                        lastSeq = seq
                        AppRegistry.touchPcActivity()
                        val header = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.size}\r\n\r\n"
                        pipedOut.write(header.toByteArray(Charsets.US_ASCII))
                        pipedOut.write(frame)
                        pipedOut.write("\r\n".toByteArray(Charsets.US_ASCII))
                        pipedOut.flush()
                    }
                }
            } catch (_: Exception) {
            } finally {
                ScreenMirrorEngine.unregisterViewer()
                runCatching { pipedOut.close() }
            }
        }

        val resp = newChunkedResponse(
            Response.Status.OK,
            "multipart/x-mixed-replace; boundary=frame",
            pipedIn
        )
        resp.addHeader("Cache-Control", "no-store, no-cache, must-revalidate")
        resp.addHeader("Pragma", "no-cache")
        return withCors(session, resp)
    }

    private fun handleScreenFrame(session: IHTTPSession): Response {
        if (!ScreenMirrorEngine.isMirroring.value) {
            return withCors(session, newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", ""))
        }
        AppRegistry.touchPcActivity()
        val frame = ScreenMirrorEngine.currentFrame()
            ?: return withCors(session, newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", ""))
        val resp = newFixedLengthResponse(Response.Status.OK, "image/jpeg", frame.inputStream(), frame.size.toLong())
        resp.addHeader("Cache-Control", "no-store")
        return withCors(session, resp)
    }

    private fun handleScreenStop(session: IHTTPSession): Response {
        ScreenMirrorEngine.stop(context.applicationContext, "Stopped from PC Link")
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleClipboardPush(session: IHTTPSession): Response {
        val body = readJsonBody(session, maxBytes = 512_000L)
            ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val text = body.optString("text", "")
        val openWhatsApp = body.optBoolean("openWhatsApp", false)
        if (text.isBlank()) {
            return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Empty text"))
        }

        mainHandler.post {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Graviton Drop PC", text))
            }
            if (openWhatsApp) {
                val launched = runCatching {
                    val waIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                        setPackage("com.whatsapp")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(waIntent)
                    true
                }.getOrDefault(false)
                if (!launched) {
                    Toast.makeText(context, "Copied to phone clipboard — paste into WhatsApp", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(context, "Copied from PC to phone clipboard", Toast.LENGTH_SHORT).show()
            }
        }
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handlePeerConnect(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: JSONObject()
        val senderId = body.optString("senderId", "").trim()
        val senderAlias = body.optString("senderAlias", "Nearby Phone").trim().ifEmpty { "Nearby Phone" }
        val senderPort = body.optInt("senderPort", AppRegistry.SERVER_PORT)
        val advertisedIp = body.optString("senderIp", "").trim()
        val actualRemoteIp = session.remoteIpAddress ?: ""
        val remoteIp = advertisedIp.ifEmpty { actualRemoteIp }

        if (senderId.isEmpty()) {
            return jsonResponse(
                session,
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "Missing senderId"),
                closeConnection = true
            )
        }

        val cooldownKey = actualRemoteIp.ifEmpty { senderId }
        val now = System.currentTimeMillis()
        val lockedUntil = connectCooldowns[cooldownKey] ?: 0L
        if (now < lockedUntil) {
            return jsonResponse(
                session,
                STATUS_TOO_MANY_REQUESTS,
                JSONObject().put("ok", false).put("error", "Please wait a moment before retrying"),
                closeConnection = true
            )
        }

        val existing = AppRegistry.trustStore.findTrusted(senderId)
        val suppliedToken = session.headers["x-peer-token"]?.trim().orEmpty()
        val provenExisting = existing != null && suppliedToken.isNotEmpty() && existing.token == suppliedToken

        val mutualToken: String = if (provenExisting) {
            existing!!.token
        } else {
            val accepted = AppRegistry.awaitIncomingConnectionApproval(
                senderId = senderId,
                senderAlias = senderAlias,
                senderIp = remoteIp,
                senderPort = senderPort
            )
            if (!accepted) {
                connectCooldowns[cooldownKey] = System.currentTimeMillis() + CONNECT_COOLDOWN_MS
                return jsonResponse(
                    session,
                    Response.Status.FORBIDDEN,
                    JSONObject().put("ok", false).put("accepted", false).put("error", "Declined"),
                    closeConnection = true
                )
            }
            AppRegistry.trustStore.generateTrustToken().also { token ->
                AppRegistry.trustStore.saveTrustedPeer(senderId, senderAlias, token)
            }
        }

        AppRegistry.chatRelay.ensureDeviceChat(
            peerKey = "phone_$senderId",
            displayName = senderAlias,
            deviceType = "PHONE",
            autoSwitch = true
        )

        if (remoteIp.isNotEmpty() && !remoteIp.contains(":")) {
            AppRegistry.udpBeacon.addManualPeer(
                PeerDevice(
                    deviceId = senderId,
                    alias = senderAlias,
                    ip = remoteIp,
                    port = senderPort,
                    lastSeenMs = System.currentTimeMillis(),
                    isTrusted = true,
                    isReady = true
                )
            )
        }
        AppRegistry.udpBeacon.refreshTrustBadges()
        AppRegistry.udpBeacon.triggerBurst()

        return jsonResponse(
            session,
            Response.Status.OK,
            JSONObject()
                .put("ok", true)
                .put("accepted", true)
                .put("deviceId", AppRegistry.trustStore.deviceId.value)
                .put("alias", AppRegistry.trustStore.deviceAlias.value)
                .put("token", mutualToken),
            closeConnection = true
        )
    }

    private fun handlePeerPair(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: JSONObject()
        val senderId = body.optString("senderId", "")
        val senderAlias = body.optString("senderAlias", "Peer Phone")
        val wantTrust = body.optBoolean("wantTrust", true)

        var issuedToken = ""
        if (wantTrust && senderId.isNotBlank()) {
            issuedToken = AppRegistry.trustStore.generateTrustToken().also {
                AppRegistry.trustStore.saveTrustedPeer(senderId, senderAlias, it)
            }
            AppRegistry.udpBeacon.refreshTrustBadges()
        }
        return jsonResponse(
            session,
            Response.Status.OK,
            JSONObject()
                .put("ok", true)
                .put("deviceId", AppRegistry.trustStore.deviceId.value)
                .put("alias", AppRegistry.trustStore.deviceAlias.value)
                .put("token", issuedToken),
            closeConnection = true
        )
    }

    private fun handlePeerReceive(session: IHTTPSession): Response {
        val contentLength = session.headers["content-length"]?.toLongOrNull() ?: -1L
        if (contentLength <= 0L) {
            return jsonResponse(
                session,
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "Missing Content-Length"),
                closeConnection = true
            )
        }

        val rawName = session.parameters["name"]?.firstOrNull() ?: "peer_${System.currentTimeMillis()}.bin"
        val safeName = sanitizeFileName(rawName)
        val mime = session.headers["content-type"] ?: "application/octet-stream"
        val senderAlias = session.headers["x-sender-alias"]?.trim().orEmpty().ifEmpty { "Nearby Phone" }
        val senderId = session.headers["x-peer-id"]?.trim().orEmpty()
            .ifEmpty { session.headers["x-sender-id"]?.trim().orEmpty() }
        val fileIndex = session.headers["x-file-index"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val fileTotal = session.headers["x-file-total"]?.toIntOrNull()?.coerceAtLeast(fileIndex) ?: 1

        val startNs = System.nanoTime()
        var lastEmitMs = 0L
        var lastMbps = 0f

        AppRegistry.updateTransferProgress(
            TransferProgress(
                isActive = true,
                fileName = safeName,
                currentIndex = fileIndex,
                totalFiles = fileTotal,
                progress = 0.04f,
                speedMbps = 0f,
                statusText = "Receiving from $senderAlias...",
                isReceiving = true
            )
        )

        return try {
            val (savedPath, savedUri) = saveStreamToDownloads(safeName, mime, session.inputStream, contentLength) { receivedBytes ->
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastEmitMs >= 65L || receivedBytes >= contentLength) {
                    lastEmitMs = nowMs
                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    lastMbps = ((receivedBytes / 1_048_576.0) / elapsedSec).toFloat()
                    val pct = (receivedBytes.toFloat() / contentLength).coerceIn(0f, 0.99f)
                    AppRegistry.updateTransferProgress(
                        TransferProgress(
                            isActive = true,
                            fileName = safeName,
                            currentIndex = fileIndex,
                            totalFiles = fileTotal,
                            progress = pct,
                            speedMbps = lastMbps,
                            statusText = "Receiving from $senderAlias...",
                            isReceiving = true
                        )
                    )
                }
            }
            val rec = AppRegistry.recordReceivedFile(
                name = safeName,
                sizeBytes = contentLength,
                savedLocation = savedPath,
                mimeType = mime,
                uri = savedUri,
                senderAlias = senderAlias
            )
            val peerKey = if (senderId.isNotEmpty()) {
                "phone_$senderId"
            } else {
                "phone_${senderAlias.lowercase(Locale.US)}"
            }
            val peerChat = AppRegistry.chatRelay.ensureDeviceChat(
                peerKey = peerKey,
                displayName = senderAlias,
                deviceType = "PHONE",
                autoSwitch = true
            )
            AppRegistry.chatRelay.addMessage(
                sender = senderAlias.uppercase(Locale.US),
                rawText = "$safeName (${AppRegistry.formatBytes(contentLength)})",
                fileId = rec.id,
                fileName = safeName,
                mimeType = mime,
                senderType = "PHONE",
                targetChatId = peerChat.id
            )
            AppRegistry.finishReceiveProgress(safeName, fileIndex, fileTotal, lastMbps)
            jsonResponse(
                session,
                Response.Status.OK,
                JSONObject().put("ok", true).put("name", safeName).put("saved", savedPath),
                closeConnection = true
            )
        } catch (e: Exception) {
            if (AppRegistry.transferProgress.value.isReceiving) {
                AppRegistry.updateTransferProgress(TransferProgress(isActive = false))
            }
            jsonResponse(
                session,
                Response.Status.INTERNAL_ERROR,
                JSONObject().put("error", e.message ?: "Write failed"),
                closeConnection = true
            )
        }
    }

    private fun handleState(
        session: IHTTPSession,
        isSessionValid: Boolean,
        isTrustedBrowser: Boolean
    ): Response {
        val (_, clientName, clientId) = resolveBrowserIdentity(session)
        AppRegistry.recordBrowserSeen(clientId, clientName, session.remoteIpAddress ?: "")

        val freshSessionToken = if (!isSessionValid && isTrustedBrowser) {
            AppRegistry.issueBrowserSessionToken(clientId)
        } else null

        val currentVer = AppRegistry.stateVersion.get()
        val clientVer = session.parameters["v"]?.firstOrNull()?.toLongOrNull()
        val trustedEntry = AppRegistry.trustStore.findTrustedBrowser(clientId)
        val isTrusted = trustedEntry != null
        val mirrorActive = ScreenMirrorEngine.isMirroring.value

        if (clientVer != null && clientVer == currentVer && freshSessionToken == null) {
            val quick = JSONObject()
                .put("unchanged", true)
                .put("version", currentVer)
                .put("isTrusted", isTrusted)
                .put("trustToken", trustedEntry?.token ?: "")
                .put("screenMirrorActive", mirrorActive)
            val resp = jsonResponse(session, Response.Status.OK, quick)
            if (trustedEntry != null) attachTrustCookie(resp, clientId, trustedEntry.token)
            return resp
        }

        val activeSummary = AppRegistry.chatRelay.activeChatSummary()
        val chatsArr = JSONArray()
        AppRegistry.chatRelay.chats.value.forEach { c ->
            chatsArr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("title", c.title)
                    .put("updatedAt", c.updatedAt)
                    .put("peerKey", c.peerKey ?: "")
                    .put("deviceType", c.deviceType)
            )
        }

        val msgArray = JSONArray()
        AppRegistry.chatRelay.messages.value.forEach { m ->
            msgArray.put(
                JSONObject()
                    .put("id", m.id)
                    .put("sender", m.sender)
                    .put("senderType", m.senderType)
                    .put("text", m.text)
                    .put("timestamp", m.timestamp)
                    .put("epochMs", m.epochMs)
                    .put("fileId", m.fileId ?: "")
                    .put("fileName", m.fileName ?: "")
                    .put("mimeType", m.mimeType ?: "")
                    .put("isPinned", m.isPinned)
            )
        }

        val phoneFiles = JSONArray()
        AppRegistry.sharedFiles.value.forEach { f ->
            phoneFiles.put(JSONObject().put("id", f.id).put("name", f.name).put("size", f.sizeBytes).put("mime", f.mimeType))
        }

        val received = JSONArray()
        AppRegistry.receivedFiles.value.forEach { r ->
            received.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("size", r.sizeBytes)
                    .put("mime", r.mimeType)
                    .put("saved", r.savedLocation)
                    .put("timestamp", r.timestamp)
                    .put("senderAlias", r.senderAlias)
            )
        }

        val payload = JSONObject()
            .put("version", currentVer)
            .put("device", AppRegistry.trustStore.deviceAlias.value)
            .put("clientId", clientId)
            .put("isTrusted", isTrusted)
            .put("trustToken", trustedEntry?.token ?: "")
            .put("screenMirrorActive", mirrorActive)
            .put("screenMirrorStatus", ScreenMirrorEngine.statusText.value)
            .put("whatsAppBridgeEnabled", AppRegistry.trustStore.shareWhatsAppToPc.value)
            .put("activeChatId", AppRegistry.chatRelay.activeChatId.value)
            .put("activeChatTitle", activeSummary?.title ?: "Main Chat")
            .put("activeChatDeviceType", activeSummary?.deviceType ?: "GENERAL")
            .put("retention", AppRegistry.chatRelay.retention.value.name)
            .put("chats", chatsArr)
            .put("messages", msgArray)
            .put("phoneFiles", phoneFiles)
            .put("receivedFiles", received)

        if (!freshSessionToken.isNullOrBlank()) {
            payload.put("sessionToken", freshSessionToken)
        }

        val resp = jsonResponse(session, Response.Status.OK, payload)
        if (trustedEntry != null) {
            attachTrustCookie(resp, clientId, trustedEntry.token)
        }
        return resp
    }

    private fun handleChatPost(session: IHTTPSession): Response {
        val body = readJsonBody(session, maxBytes = 2_000_000L)
            ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Invalid or oversized payload"))
        val explicitChat = body.optString("chatId", "").ifBlank { session.headers["x-chat-id"] }
        val targetChatId = ensureBrowserActiveChat(session, explicitChat)
        AppRegistry.chatRelay.addMessage(
            sender = "LAPTOP",
            rawText = body.optString("text", ""),
            senderType = "LAPTOP",
            targetChatId = targetChatId
        )
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleNewChat(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: JSONObject()
        val created = AppRegistry.chatRelay.createNewChat(body.optString("title", ""))
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true).put("id", created.id))
    }

    private fun handleSwitchChat(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val ok = AppRegistry.chatRelay.switchChat(body.optString("id", ""))
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", ok))
    }

    private fun handleDeleteChat(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val id = body.optString("id", AppRegistry.chatRelay.activeChatId.value)
        AppRegistry.chatRelay.deleteChat(id)
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleDeleteMsg(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        AppRegistry.chatRelay.deleteMessage(body.optString("id", ""))
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handlePinMsg(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val pinned = AppRegistry.chatRelay.togglePinMessage(body.optString("id", ""))
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true).put("isPinned", pinned))
    }

    private fun handleRetention(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val mode = runCatching { ChatRetention.valueOf(body.optString("retention", "")) }.getOrNull()
            ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Invalid retention"))
        AppRegistry.chatRelay.setRetention(mode)
        return jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleDeleteFiles(session: IHTTPSession): Response {
        val body = readJsonBody(session)
            ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val idsArr = body.optJSONArray("ids") ?: JSONArray()
        val ids = mutableListOf<String>()
        for (i in 0 until idsArr.length()) {
            val s = idsArr.optString(i, "").trim()
            if (s.isNotEmpty()) ids.add(s)
        }
        val (deletedCount, failed) = AppRegistry.deleteFilesByIds(context, ids)
        val failArr = JSONArray()
        failed.forEach { failArr.put(it) }
        return jsonResponse(
            session,
            Response.Status.OK,
            JSONObject()
                .put("ok", true)
                .put("deleted", deletedCount)
                .put("failed", failArr)
        )
    }

    private fun handleUpload(session: IHTTPSession): Response {
        val contentLength = session.headers["content-length"]?.toLongOrNull() ?: -1L
        if (contentLength <= 0L) {
            return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Missing Content-Length"))
        }

        val rawName = session.parameters["name"]?.firstOrNull() ?: "drop_${System.currentTimeMillis()}.bin"
        val safeName = sanitizeFileName(rawName)
        val mime = session.headers["content-type"] ?: "application/octet-stream"
        val explicitChat = session.headers["x-chat-id"] ?: session.parameters["chatId"]?.firstOrNull()
        val (_, clientName, clientId) = resolveBrowserIdentity(session)
        AppRegistry.recordBrowserSeen(clientId, clientName, session.remoteIpAddress ?: "")
        val startNs = System.nanoTime()
        var lastEmitMs = 0L
        var lastMbps = 0f

        AppRegistry.updateTransferProgress(
            TransferProgress(
                isActive = true,
                fileName = safeName,
                currentIndex = 1,
                totalFiles = 1,
                progress = 0.04f,
                speedMbps = 0f,
                statusText = "Receiving from $clientName...",
                isReceiving = true
            )
        )

        return try {
            val (savedPath, savedUri) = saveStreamToDownloads(safeName, mime, session.inputStream, contentLength) { receivedBytes ->
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastEmitMs >= 65L || receivedBytes >= contentLength) {
                    lastEmitMs = nowMs
                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    lastMbps = ((receivedBytes / 1_048_576.0) / elapsedSec).toFloat()
                    val pct = (receivedBytes.toFloat() / contentLength).coerceIn(0f, 0.99f)
                    AppRegistry.updateTransferProgress(
                        TransferProgress(
                            isActive = true,
                            fileName = safeName,
                            currentIndex = 1,
                            totalFiles = 1,
                            progress = pct,
                            speedMbps = lastMbps,
                            statusText = "Receiving from $clientName...",
                            isReceiving = true
                        )
                    )
                }
            }
            val rec = AppRegistry.recordReceivedFile(
                name = safeName,
                sizeBytes = contentLength,
                savedLocation = savedPath,
                mimeType = mime,
                uri = savedUri,
                senderAlias = clientName
            )
            val targetChatId = ensureBrowserActiveChat(session, explicitChat)
            AppRegistry.chatRelay.addMessage(
                sender = "LAPTOP",
                rawText = "$safeName (${AppRegistry.formatBytes(contentLength)})",
                fileId = rec.id,
                fileName = safeName,
                mimeType = mime,
                senderType = "LAPTOP",
                targetChatId = targetChatId
            )
            AppRegistry.finishReceiveProgress(safeName, 1, 1, lastMbps)
            jsonResponse(session, Response.Status.OK, JSONObject().put("ok", true).put("name", safeName).put("saved", savedPath))
        } catch (e: Exception) {
            if (AppRegistry.transferProgress.value.isReceiving) {
                AppRegistry.updateTransferProgress(TransferProgress(isActive = false))
            }
            jsonResponse(session, Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "Write failed"))
        }
    }

    private fun handleDownload(session: IHTTPSession): Response {
        val id = session.parameters["id"]?.firstOrNull()
            ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Missing id"))
        val isInline = session.parameters["inline"]?.firstOrNull() == "1"
        val item = AppRegistry.findAnyFile(id)
            ?: return jsonResponse(session, Response.Status.NOT_FOUND, JSONObject().put("error", "File unavailable"))
        return serveFileItem(session, item, isInline)
    }

    private fun handleThumb(session: IHTTPSession): Response {
        val id = session.parameters["id"]?.firstOrNull()?.trim()
            ?: return withCors(session, newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", ""))
        val src = session.parameters["src"]?.firstOrNull()?.lowercase(Locale.US) ?: "file"

        val item = if (src == "wa") {
            if (!AppRegistry.trustStore.shareWhatsAppToPc.value) {
                return withCors(session, newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", ""))
            }
            WhatsAppMediaBridge.findWhatsAppFile(id)
        } else {
            AppRegistry.findAnyFile(id)
                ?: if (AppRegistry.trustStore.shareWhatsAppToPc.value) WhatsAppMediaBridge.findWhatsAppFile(id) else null
        } ?: return withCors(session, newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", ""))

        val safeKey = "${src}_${id}_${item.sizeBytes}".replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        val cacheFile = File(thumbCacheDir, "$safeKey.jpg")
        if (!cacheFile.exists() || cacheFile.length() == 0L) {
            val bytes = generateThumbnailBytes(item)
                ?: return withCors(session, newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", ""))
            runCatching {
                cacheFile.writeBytes(bytes)
                pruneThumbCacheIfNeeded()
            }
            val resp = newFixedLengthResponse(Response.Status.OK, "image/jpeg", bytes.inputStream(), bytes.size.toLong())
            resp.addHeader("Cache-Control", "private, max-age=86400")
            return withCors(session, resp)
        }

        val fis = runCatching { FileInputStream(cacheFile) }.getOrNull()
            ?: return withCors(session, newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", ""))
        val resp = newFixedLengthResponse(Response.Status.OK, "image/jpeg", fis, cacheFile.length())
        resp.addHeader("Cache-Control", "private, max-age=86400")
        return withCors(session, resp)
    }

    private fun generateThumbnailBytes(item: SharedFileItem): ByteArray? {
        val mime = item.mimeType.lowercase(Locale.US)
        val ext = item.name.substringAfterLast('.', "").lowercase(Locale.US)
        val bmp: Bitmap? = when {
            mime.startsWith("image/") -> decodeImageThumb(item)
            mime.startsWith("video/") -> decodeVideoThumb(item)
            mime == "application/pdf" || ext == "pdf" -> decodePdfThumb(item)
            else -> null
        }
        if (bmp == null) return null
        return try {
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
            out.toByteArray()
        } finally {
            runCatching { bmp.recycle() }
        }
    }

    private fun decodeImageThumb(item: SharedFileItem): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openFileInputStream(item)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / (sample * 2) >= THUMB_TARGET_PX) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = openFileInputStream(item)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return@runCatching null

            val rotation = readExifRotation(item)
            if (rotation == 0) return@runCatching raw
            val m = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            if (rotated !== raw) raw.recycle()
            rotated
        }.getOrNull()
    }

    private fun readExifRotation(item: SharedFileItem): Int {
        return runCatching {
            val exif = openFileInputStream(item)?.use { ExifInterface(it) } ?: return@runCatching 0
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
    }

    private fun decodeVideoThumb(item: SharedFileItem): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            if (item.uri.scheme == "file" && !item.uri.path.isNullOrBlank()) {
                mmr.setDataSource(item.uri.path)
            } else {
                mmr.setDataSource(context, item.uri)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                mmr.getScaledFrameAtTime(
                    500_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    THUMB_TARGET_PX,
                    THUMB_TARGET_PX
                ) ?: mmr.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    THUMB_TARGET_PX,
                    THUMB_TARGET_PX
                )
            } else {
                val frame = mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.getFrameAtTime(0L)
                    ?: return null
                val scale = (THUMB_TARGET_PX.toFloat() / maxOf(frame.width, frame.height)).coerceAtMost(1f)
                if (scale >= 0.99f) {
                    frame
                } else {
                    val w = (frame.width * scale).toInt().coerceAtLeast(1)
                    val h = (frame.height * scale).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(frame, w, h, true)
                    if (scaled !== frame) frame.recycle()
                    scaled
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun decodePdfThumb(item: SharedFileItem): Bitmap? {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        return try {
            pfd = if (item.uri.scheme == "file" && !item.uri.path.isNullOrBlank()) {
                ParcelFileDescriptor.open(File(item.uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                context.contentResolver.openFileDescriptor(item.uri, "r")
            } ?: return null

            renderer = PdfRenderer(pfd)
            if (renderer.pageCount <= 0) return null
            page = renderer.openPage(0)
            val ratio = (THUMB_TARGET_PX.toFloat() / page.width.coerceAtLeast(1)).coerceAtMost(1.5f)
            val w = (page.width * ratio).toInt().coerceIn(80, THUMB_TARGET_PX)
            val h = (page.height * ratio).toInt().coerceIn(80, (THUMB_TARGET_PX * 1.5f).toInt())
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        } catch (_: Exception) {
            null
        } finally {
            runCatching { page?.close() }
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    private fun pruneThumbCacheIfNeeded() {
        val files = thumbCacheDir.listFiles() ?: return
        if (files.size <= MAX_THUMB_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - (MAX_THUMB_CACHE_FILES - 60))
            .forEach { runCatching { it.delete() } }
    }

    private fun handleWhatsAppMedia(session: IHTTPSession): Response {
        if (!AppRegistry.trustStore.shareWhatsAppToPc.value) {
            return jsonResponse(
                session,
                Response.Status.FORBIDDEN,
                JSONObject()
                    .put("enabled", false)
                    .put("error", "Enable WhatsApp Media Bridge on your phone first")
            )
        }
        val filter = session.parameters["type"]?.firstOrNull() ?: "all"
        val limit = session.parameters["limit"]?.firstOrNull()?.toIntOrNull() ?: 100
        val items = WhatsAppMediaBridge.listMedia(context, filter, limit)
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("size", it.sizeBytes)
                    .put("mime", it.mimeType)
                    .put("category", it.category)
                    .put("modifiedMs", it.modifiedMs)
            )
        }
        return jsonResponse(
            session,
            Response.Status.OK,
            JSONObject()
                .put("enabled", true)
                .put("hasAllFiles", PermissionHelper.hasAllFilesAccess(context))
                .put("items", arr)
        )
    }

    private fun handleWhatsAppDownload(session: IHTTPSession): Response {
        if (!AppRegistry.trustStore.shareWhatsAppToPc.value) {
            return jsonResponse(
                session,
                Response.Status.FORBIDDEN,
                JSONObject().put("error", "WhatsApp Media Bridge is turned OFF on your phone")
            )
        }
        val id = session.parameters["id"]?.firstOrNull()
            ?: return jsonResponse(session, Response.Status.BAD_REQUEST, JSONObject().put("error", "Missing id"))
        val isInline = session.parameters["inline"]?.firstOrNull() == "1"
        val item = WhatsAppMediaBridge.findWhatsAppFile(id)
            ?: return jsonResponse(session, Response.Status.NOT_FOUND, JSONObject().put("error", "WhatsApp file unavailable — refresh tab"))
        return serveFileItem(session, item, isInline)
    }

    private fun handleDownloadZip(session: IHTTPSession): Response {
        val rawIds = session.parameters["ids"]?.firstOrNull().orEmpty()
        val source = session.parameters["source"]?.firstOrNull().orEmpty()
        val allowWhatsApp = AppRegistry.trustStore.shareWhatsAppToPc.value

        val resolved: List<SharedFileItem> = when {
            rawIds.isNotBlank() -> {
                rawIds.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .take(120)
                    .mapNotNull { id ->
                        AppRegistry.findAnyFile(id)
                            ?: if (allowWhatsApp) WhatsAppMediaBridge.findWhatsAppFile(id) else null
                    }
            }
            source == "all_phone" -> AppRegistry.sharedFiles.value
            else -> emptyList()
        }

        if (resolved.isEmpty()) {
            return jsonResponse(
                session,
                Response.Status.NOT_FOUND,
                JSONObject().put("error", "No matching files available to zip")
            )
        }

        val pipedIn = PipedInputStream(64 * 1024)
        val pipedOut = PipedOutputStream(pipedIn)

        thread(name = "GravitonZipStream", isDaemon = true) {
            try {
                ZipOutputStream(pipedOut).use { zos ->
                    zos.setLevel(Deflater.NO_COMPRESSION)
                    val usedNames = HashSet<String>()
                    val buf = ByteArray(64 * 1024)

                    for (item in resolved) {
                        val ins = openFileInputStream(item) ?: continue
                        val entryName = uniqueZipEntryName(sanitizeFileName(item.name), usedNames)
                        try {
                            ins.use { stream ->
                                zos.putNextEntry(ZipEntry(entryName))
                                while (true) {
                                    val r = stream.read(buf)
                                    if (r == -1) break
                                    zos.write(buf, 0, r)
                                }
                                zos.closeEntry()
                            }
                        } catch (io: IOException) {
                            throw io
                        } catch (_: Exception) {
                            runCatching { zos.closeEntry() }
                        }
                    }
                    zos.flush()
                }
            } catch (_: Exception) {
                runCatching { pipedOut.close() }
            }
        }

        val zipName = "GravitonDrop_${resolved.size}_files.zip"
        val resp = newChunkedResponse(Response.Status.OK, "application/zip", pipedIn)
        resp.addHeader("Content-Disposition", "attachment; filename=\"$zipName\"")
        return withCors(session, resp)
    }

    private fun uniqueZipEntryName(cleanName: String, usedNames: MutableSet<String>): String {
        val baseKey = cleanName.lowercase(Locale.US)
        if (usedNames.add(baseKey)) return cleanName
        val hasExt = cleanName.contains('.') && !cleanName.endsWith('.')
        val stem = if (hasExt) cleanName.substringBeforeLast('.') else cleanName
        val ext = if (hasExt) cleanName.substringAfterLast('.') else ""
        var idx = 1
        while (idx < 1000) {
            val candidate = if (ext.isNotEmpty()) "$stem ($idx).$ext" else "$stem ($idx)"
            if (usedNames.add(candidate.lowercase(Locale.US))) return candidate
            idx++
        }
        return "${System.currentTimeMillis()}_$cleanName"
    }

    private fun openFileInputStream(item: SharedFileItem): InputStream? {
        return runCatching {
            if (item.uri.scheme == "file") {
                FileInputStream(File(item.uri.path!!))
            } else {
                context.contentResolver.openInputStream(item.uri)
            }
        }.getOrNull()
    }

    private fun serveFileItem(session: IHTTPSession, item: SharedFileItem, isInline: Boolean): Response {
        val input = openFileInputStream(item)
            ?: return jsonResponse(session, Response.Status.NOT_FOUND, JSONObject().put("error", "Cannot open file"))

        val headerSafeName = item.name
            .replace(Regex("[\\r\\n\"\\\\;]"), "_")
            .replace(Regex("[\\x00-\\x1F\\x7F]"), "")
            .take(140)
            .ifBlank { "file" }
        val encoded = URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
        val disposition = if (isInline) "inline; filename=\"$headerSafeName\""
        else "attachment; filename=\"$headerSafeName\"; filename*=UTF-8''$encoded"

        val rangeHeader = session.headers["range"]
        if (rangeHeader != null && rangeHeader.startsWith("bytes=") && item.sizeBytes > 0L) {
            val parts = rangeHeader.removePrefix("bytes=").split("-")
            val start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
            val end = parts.getOrNull(1)?.toLongOrNull()?.coerceAtMost(item.sizeBytes - 1) ?: (item.sizeBytes - 1)
            if (start in 0..end && end < item.sizeBytes) {
                try {
                    skipExact(input, start)
                    val len = end - start + 1
                    val partial = newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, item.mimeType, input, len)
                    partial.addHeader("Content-Range", "bytes $start-$end/${item.sizeBytes}")
                    partial.addHeader("Accept-Ranges", "bytes")
                    partial.addHeader("Content-Disposition", disposition)
                    return withCors(session, partial)
                } catch (_: Exception) {
                    runCatching { input.close() }
                    return jsonResponse(session, Response.Status.INTERNAL_ERROR, JSONObject().put("error", "Range seek failed"))
                }
            }
        }

        val resp = if (item.sizeBytes > 0L) {
            newFixedLengthResponse(Response.Status.OK, item.mimeType, input, item.sizeBytes)
        } else {
            newChunkedResponse(Response.Status.OK, item.mimeType, input)
        }
        resp.addHeader("Accept-Ranges", "bytes")
        resp.addHeader("Content-Disposition", disposition)
        return withCors(session, resp)
    }

    private fun handleExport(session: IHTTPSession): Response {
        val format = session.parameters["format"]?.firstOrNull()?.lowercase(Locale.US) ?: "txt"
        val title = AppRegistry.chatRelay.activeChatTitle()
        val messages = AppRegistry.chatRelay.messages.value
        val (body, mime, ext) = if (format == "html") {
            Triple(ChatExporter.buildHtml(title, messages), "text/html; charset=utf-8", "html")
        } else {
            Triple(ChatExporter.buildTxt(title, messages), "text/plain; charset=utf-8", "txt")
        }
        val resp = newFixedLengthResponse(Response.Status.OK, mime, body)
        resp.addHeader("Content-Disposition", "attachment; filename=\"graviton_chat.$ext\"")
        return withCors(session, resp)
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\x00-\\x1F]"), "_")
            .trim()
            .trimStart('.')
            .take(140)
        return cleaned.ifBlank { "file_${System.currentTimeMillis()}.bin" }
    }

    private fun readJsonBody(session: IHTTPSession, maxBytes: Long = 64_000L): JSONObject? {
        val len = session.headers["content-length"]?.toLongOrNull() ?: 0L
        if (len == 0L) return JSONObject()
        if (len < 0L || len > maxBytes) return null
        return try {
            val bytes = ByteArrayOutputStream()
            copyExact(session.inputStream, bytes, len)
            JSONObject(bytes.toString("UTF-8"))
        } catch (_: Exception) {
            null
        }
    }

    private fun saveStreamToDownloads(
        fileName: String,
        mimeType: String,
        input: InputStream,
        contentLength: Long,
        onBytesCopied: ((Long) -> Unit)? = null
    ): Pair<String, Uri> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/GravitonDrop")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore insert failed")

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    copyExact(input, out, contentLength, onBytesCopied)
                } ?: throw IllegalStateException("Cannot open output stream")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                return "Downloads/GravitonDrop/$fileName" to itemUri
            } catch (e: Exception) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "GravitonDrop"
            )
            if (!dir.exists()) dir.mkdirs()
            var outFile = File(dir, fileName)
            if (outFile.exists()) {
                val hasExt = fileName.contains('.') && !fileName.endsWith('.')
                val base = if (hasExt) fileName.substringBeforeLast('.') else fileName
                val ext = if (hasExt) fileName.substringAfterLast('.') else ""
                var idx = 1
                while (outFile.exists() && idx < 500) {
                    val candidate = if (ext.isNotEmpty()) "$base ($idx).$ext" else "$base ($idx)"
                    outFile = File(dir, candidate)
                    idx++
                }
            }
            try {
                FileOutputStream(outFile).use { out ->
                    copyExact(input, out, contentLength, onBytesCopied)
                }
                return "Downloads/GravitonDrop/${outFile.name}" to Uri.fromFile(outFile)
            } catch (e: Exception) {
                runCatching { outFile.delete() }
                throw e
            }
        }
    }

    private fun skipExact(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped <= 0L) {
                if (input.read() == -1) break
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private fun copyExact(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long,
        onBytesCopied: ((Long) -> Unit)? = null
    ) {
        val buffer = ByteArray(64 * 1024)
        var remaining = totalBytes
        var copied = 0L
        while (remaining > 0L) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read == -1) break
            output.write(buffer, 0, read)
            remaining -= read
            copied += read
            onBytesCopied?.invoke(copied)
        }
        output.flush()
        if (remaining > 0L) {
            throw IOException("Incomplete stream ($copied / $totalBytes bytes)")
        }
    }

    private fun jsonResponse(
        session: IHTTPSession,
        status: Response.IStatus,
        json: JSONObject,
        closeConnection: Boolean = false
    ): Response {
        val resp = withCors(
            session,
            newFixedLengthResponse(status, "application/json; charset=utf-8", json.toString())
        )
        if (closeConnection) resp.addHeader("Connection", "close")
        return resp
    }

    private fun withCors(session: IHTTPSession, response: Response): Response {
        val origin = session.headers["origin"]
        val host = session.headers["host"]
        if (!origin.isNullOrBlank() && !host.isNullOrBlank()) {
            if (origin.equals("http://$host", ignoreCase = true)) {
                response.addHeader("Access-Control-Allow-Origin", origin)
                response.addHeader("Vary", "Origin")
            }
        }
        response.addHeader(
            "Access-Control-Allow-Headers",
            "Content-Type, X-Beam-Pin, X-Session-Token, X-Trust-Token, X-Peer-Id, X-Peer-Token, X-Sender-Id, X-Sender-Alias, X-Client-Id, X-Client-Name, X-Chat-Id, X-File-Index, X-File-Total, Range"
        )
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        response.addHeader("X-Content-Type-Options", "nosniff")
        return response
    }
}