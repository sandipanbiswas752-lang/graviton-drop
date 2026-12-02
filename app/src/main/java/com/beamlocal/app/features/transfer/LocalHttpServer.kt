package com.beamlocal.app.features.transfer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.ChatRetention
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.TransferProgress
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
import java.net.URLEncoder
import java.util.Locale

class LocalHttpServer(
    private val context: Context,
    port: Int,
    private val pin: String
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        val method = session.method

        if (method == Method.OPTIONS) {
            return withCors(newFixedLengthResponse(Response.Status.OK, "text/plain", ""))
        }

        if (method == Method.GET && (uri == "/" || uri == "/index.html")) {
            val html = context.assets.open("web_ui.html").bufferedReader().use { it.readText() }
            return withCors(newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html))
        }

        if (method == Method.GET && uri == "/api/peer/info") {
            return jsonResponse(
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

        val suppliedPin = session.headers["x-beam-pin"] ?: session.parameters["pin"]?.firstOrNull()
        val peerId = session.headers["x-peer-id"]
        val peerToken = session.headers["x-peer-token"]
        val isPinValid = suppliedPin == pin
        val isTrustedPeer = AppRegistry.trustStore.verifyIncomingTrust(peerId, peerToken)

        if (!isPinValid && !isTrustedPeer) {
            return jsonResponse(
                Response.Status.UNAUTHORIZED,
                JSONObject().put("error", "Invalid PIN or untrusted peer"),
                closeConnection = true
            )
        }

        return when {
            method == Method.GET && uri == "/api/ping" -> handlePing(session)
            method == Method.POST && uri == "/api/peer/pair" -> handlePeerPair(session)
            method == Method.POST && uri == "/api/peer/receive" -> handlePeerReceive(session)
            method == Method.GET && uri == "/api/state" -> handleState(session)
            method == Method.POST && uri == "/api/chat" -> handleChatPost(session)
            method == Method.POST && uri == "/api/chat/new" -> handleNewChat(session)
            method == Method.POST && uri == "/api/chat/switch" -> handleSwitchChat(session)
            method == Method.POST && uri == "/api/chat/delete" -> handleDeleteChat(session)
            method == Method.POST && uri == "/api/chat/delete-msg" -> handleDeleteMsg(session)
            method == Method.POST && uri == "/api/chat/retention" -> handleRetention(session)
            method == Method.POST && uri == "/api/upload" -> handleUpload(session)
            method == Method.GET && uri == "/api/download" -> handleDownload(session)
            method == Method.GET && uri == "/api/export" -> handleExport(session)
            else -> jsonResponse(Response.Status.NOT_FOUND, JSONObject().put("error", "Not found"))
        }
    }

    private fun resolveBrowserIdentity(session: IHTTPSession): Pair<String, String> {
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
        // Pure ASCII separator prevents header encoding replacement characters
        val fallbackName = "$browserName - $osName"
        val rawClient = session.headers["x-client-name"]?.trim().orEmpty()
        val sanitized = rawClient
            .replace("\uFFFD", "-")
            .replace("·", "-")
            .replace(Regex("[^\\x20-\\x7E]"), "-")
            .replace(Regex("\\s*-\\s*"), " - ")
            .trim()
        val clientName = sanitized.ifEmpty { fallbackName }.take(38)
        val rawId = session.headers["x-client-id"]?.trim().orEmpty()
        val remoteIp = session.remoteIpAddress ?: "lan"
        val peerKey = if (rawId.isNotEmpty()) {
            "web_$rawId"
        } else {
            "web_${(remoteIp + "_" + clientName).hashCode()}"
        }
        return peerKey to clientName
    }

    private fun ensureBrowserActiveChat(session: IHTTPSession, explicitChatId: String? = null): String {
        val (peerKey, clientName) = resolveBrowserIdentity(session)
        AppRegistry.markBrowserConnected(clientName)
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

    private fun handlePing(session: IHTTPSession): Response {
        val (peerKey, clientName) = resolveBrowserIdentity(session)
        AppRegistry.markBrowserConnected(clientName)
        val chat = AppRegistry.chatRelay.ensureDeviceChat(
            peerKey = peerKey,
            displayName = clientName,
            deviceType = "LAPTOP",
            autoSwitch = true
        )
        return jsonResponse(
            Response.Status.OK,
            JSONObject()
                .put("ok", true)
                .put("device", AppRegistry.trustStore.deviceAlias.value)
                .put("clientName", clientName)
                .put("activeChatId", chat.id)
        )
    }

    private fun handlePeerConnect(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: JSONObject()
        val senderId = body.optString("senderId", "").trim()
        val senderAlias = body.optString("senderAlias", "Nearby Phone").trim().ifEmpty { "Nearby Phone" }
        val senderPort = body.optInt("senderPort", AppRegistry.SERVER_PORT)
        val advertisedIp = body.optString("senderIp", "").trim()
        val remoteIp = advertisedIp.ifEmpty { session.remoteIpAddress ?: "" }

        if (senderId.isEmpty()) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "Missing senderId"),
                closeConnection = true
            )
        }

        val existing = AppRegistry.trustStore.findTrusted(senderId)
        val mutualToken: String = if (existing != null) {
            existing.token
        } else {
            val accepted = AppRegistry.awaitIncomingConnectionApproval(
                senderId = senderId,
                senderAlias = senderAlias,
                senderIp = remoteIp,
                senderPort = senderPort
            )
            if (!accepted) {
                return jsonResponse(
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
            issuedToken = AppRegistry.trustStore.findTrusted(senderId)?.token
                ?: AppRegistry.trustStore.generateTrustToken().also {
                    AppRegistry.trustStore.saveTrustedPeer(senderId, senderAlias, it)
                }
            AppRegistry.udpBeacon.refreshTrustBadges()
        }
        return jsonResponse(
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
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "Missing Content-Length"),
                closeConnection = true
            )
        }

        val rawName = session.parameters["name"]?.firstOrNull() ?: "peer_${System.currentTimeMillis()}.bin"
        val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(140)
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
                Response.Status.OK,
                JSONObject().put("ok", true).put("name", safeName).put("saved", savedPath),
                closeConnection = true
            )
        } catch (e: Exception) {
            if (AppRegistry.transferProgress.value.isReceiving) {
                AppRegistry.updateTransferProgress(TransferProgress(isActive = false))
            }
            jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put("error", e.message ?: "Write failed"),
                closeConnection = true
            )
        }
    }

    private fun handleState(session: IHTTPSession): Response {
        val (_, clientName) = resolveBrowserIdentity(session)
        AppRegistry.markBrowserConnected(clientName)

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
                    .put("saved", r.savedLocation)
                    .put("timestamp", r.timestamp)
                    .put("senderAlias", r.senderAlias)
            )
        }

        val payload = JSONObject()
            .put("device", AppRegistry.trustStore.deviceAlias.value)
            .put("activeChatId", AppRegistry.chatRelay.activeChatId.value)
            .put("activeChatTitle", activeSummary?.title ?: "Main Chat")
            .put("activeChatDeviceType", activeSummary?.deviceType ?: "GENERAL")
            .put("retention", AppRegistry.chatRelay.retention.value.name)
            .put("chats", chatsArr)
            .put("messages", msgArray)
            .put("phoneFiles", phoneFiles)
            .put("receivedFiles", received)

        return jsonResponse(Response.Status.OK, payload)
    }

    private fun handleChatPost(session: IHTTPSession): Response {
        val body = readJsonBody(session, maxBytes = 2_000_000L)
            ?: return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Invalid or oversized payload"))
        val explicitChat = body.optString("chatId", "").ifBlank { session.headers["x-chat-id"] }
        val targetChatId = ensureBrowserActiveChat(session, explicitChat)
        AppRegistry.chatRelay.addMessage(
            sender = "LAPTOP",
            rawText = body.optString("text", ""),
            senderType = "LAPTOP",
            targetChatId = targetChatId
        )
        return jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleNewChat(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: JSONObject()
        val created = AppRegistry.chatRelay.createNewChat(body.optString("title", ""))
        return jsonResponse(Response.Status.OK, JSONObject().put("ok", true).put("id", created.id))
    }

    private fun handleSwitchChat(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val ok = AppRegistry.chatRelay.switchChat(body.optString("id", ""))
        return jsonResponse(Response.Status.OK, JSONObject().put("ok", ok))
    }

    private fun handleDeleteChat(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val id = body.optString("id", AppRegistry.chatRelay.activeChatId.value)
        AppRegistry.chatRelay.deleteChat(id)
        return jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleDeleteMsg(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        AppRegistry.chatRelay.deleteMessage(body.optString("id", ""))
        return jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleRetention(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Bad JSON"))
        val mode = runCatching { ChatRetention.valueOf(body.optString("retention", "")) }.getOrNull()
            ?: return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Invalid retention"))
        AppRegistry.chatRelay.setRetention(mode)
        return jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun handleUpload(session: IHTTPSession): Response {
        val contentLength = session.headers["content-length"]?.toLongOrNull() ?: -1L
        if (contentLength <= 0L) {
            return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Missing Content-Length"))
        }

        val rawName = session.parameters["name"]?.firstOrNull() ?: "drop_${System.currentTimeMillis()}.bin"
        val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(140)
        val mime = session.headers["content-type"] ?: "application/octet-stream"
        val explicitChat = session.headers["x-chat-id"] ?: session.parameters["chatId"]?.firstOrNull()
        val (_, clientName) = resolveBrowserIdentity(session)
        AppRegistry.markBrowserConnected(clientName)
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
            jsonResponse(Response.Status.OK, JSONObject().put("ok", true).put("name", safeName).put("saved", savedPath))
        } catch (e: Exception) {
            if (AppRegistry.transferProgress.value.isReceiving) {
                AppRegistry.updateTransferProgress(TransferProgress(isActive = false))
            }
            jsonResponse(Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "Write failed"))
        }
    }

    private fun handleDownload(session: IHTTPSession): Response {
        val id = session.parameters["id"]?.firstOrNull()
            ?: return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Missing id"))
        val isInline = session.parameters["inline"]?.firstOrNull() == "1"
        val item = AppRegistry.findAnyFile(id)
            ?: return jsonResponse(Response.Status.NOT_FOUND, JSONObject().put("error", "File unavailable"))

        val input: InputStream = try {
            if (item.uri.scheme == "file") {
                FileInputStream(File(item.uri.path!!))
            } else {
                context.contentResolver.openInputStream(item.uri)
                    ?: return jsonResponse(Response.Status.NOT_FOUND, JSONObject().put("error", "Cannot open file"))
            }
        } catch (_: Exception) {
            return jsonResponse(Response.Status.NOT_FOUND, JSONObject().put("error", "File unreadable"))
        }

        val encoded = URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
        val disposition = if (isInline) "inline; filename=\"${item.name}\""
        else "attachment; filename=\"${item.name}\"; filename*=UTF-8''$encoded"

        val rangeHeader = session.headers["range"]
        if (rangeHeader != null && rangeHeader.startsWith("bytes=") && item.sizeBytes > 0L) {
            val parts = rangeHeader.removePrefix("bytes=").split("-")
            val start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
            val end = parts.getOrNull(1)?.toLongOrNull()?.coerceAtMost(item.sizeBytes - 1) ?: (item.sizeBytes - 1)
            if (start in 0..end) {
                skipExact(input, start)
                val len = end - start + 1
                val partial = newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, item.mimeType, input, len)
                partial.addHeader("Content-Range", "bytes $start-$end/${item.sizeBytes}")
                partial.addHeader("Accept-Ranges", "bytes")
                partial.addHeader("Content-Disposition", disposition)
                return withCors(partial)
            }
        }

        val resp = if (item.sizeBytes > 0L) {
            newFixedLengthResponse(Response.Status.OK, item.mimeType, input, item.sizeBytes)
        } else {
            newChunkedResponse(Response.Status.OK, item.mimeType, input)
        }
        resp.addHeader("Accept-Ranges", "bytes")
        resp.addHeader("Content-Disposition", disposition)
        return withCors(resp)
    }

    private fun handleExport(session: IHTTPSession): Response {
        val format = session.parameters["format"]?.firstOrNull()?.lowercase() ?: "txt"
        val title = AppRegistry.chatRelay.activeChatTitle()
        val messages = AppRegistry.chatRelay.messages.value
        val (body, mime, ext) = if (format == "html") {
            Triple(ChatExporter.buildHtml(title, messages), "text/html; charset=utf-8", "html")
        } else {
            Triple(ChatExporter.buildTxt(title, messages), "text/plain; charset=utf-8", "txt")
        }
        val resp = newFixedLengthResponse(Response.Status.OK, mime, body)
        resp.addHeader("Content-Disposition", "attachment; filename=\"graviton_chat.$ext\"")
        return withCors(resp)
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
            val outFile = File(dir, fileName)
            try {
                FileOutputStream(outFile).use { out ->
                    copyExact(input, out, contentLength, onBytesCopied)
                }
                return "Downloads/GravitonDrop/$fileName" to Uri.fromFile(outFile)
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
        status: Response.Status,
        json: JSONObject,
        closeConnection: Boolean = false
    ): Response {
        val resp = withCors(newFixedLengthResponse(status, "application/json; charset=utf-8", json.toString()))
        if (closeConnection) resp.addHeader("Connection", "close")
        return resp
    }

    private fun withCors(response: Response): Response {
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader(
            "Access-Control-Allow-Headers",
            "Content-Type, X-Beam-Pin, X-Peer-Id, X-Peer-Token, X-Sender-Id, X-Sender-Alias, X-Client-Id, X-Client-Name, X-Chat-Id, X-File-Index, X-File-Total, Range"
        )
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        return response
    }
}