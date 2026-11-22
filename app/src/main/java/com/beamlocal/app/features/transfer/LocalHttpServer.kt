package com.beamlocal.app.features.transfer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.ChatRetention
import com.beamlocal.app.core.TransferProgress
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder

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
                    .put("port", AppRegistry.SERVER_PORT)
            )
        }

        // Authenticate via 4-digit PIN OR saved Trusted Peer token
        val suppliedPin = session.headers["x-beam-pin"] ?: session.parameters["pin"]?.firstOrNull()
        val peerId = session.headers["x-peer-id"]
        val peerToken = session.headers["x-peer-token"]
        val isPinValid = suppliedPin == pin
        val isTrustedPeer = AppRegistry.trustStore.verifyIncomingTrust(peerId, peerToken)

        if (!isPinValid && !isTrustedPeer) {
            return jsonResponse(Response.Status.UNAUTHORIZED, JSONObject().put("error", "Invalid PIN or untrusted peer"))
        }

        return when {
            method == Method.GET && uri == "/api/ping" -> {
                jsonResponse(
                    Response.Status.OK,
                    JSONObject()
                        .put("ok", true)
                        .put("device", AppRegistry.trustStore.deviceAlias.value)
                )
            }

            method == Method.POST && uri == "/api/peer/pair" -> handlePeerPair(session)
            method == Method.POST && uri == "/api/peer/receive" -> handlePeerReceive(session)
            method == Method.GET && uri == "/api/state" -> handleState()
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

    private fun handlePeerPair(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: JSONObject()
        val senderId = body.optString("senderId", "")
        val senderAlias = body.optString("senderAlias", "Peer Phone")
        val wantTrust = body.optBoolean("wantTrust", true)

        var issuedToken = ""
        if (wantTrust && senderId.isNotBlank()) {
            issuedToken = AppRegistry.trustStore.generateTrustToken()
            AppRegistry.trustStore.saveTrustedPeer(senderId, senderAlias, issuedToken)
            AppRegistry.udpBeacon.refreshTrustBadges()
        }
        return jsonResponse(
            Response.Status.OK,
            JSONObject()
                .put("ok", true)
                .put("deviceId", AppRegistry.trustStore.deviceId.value)
                .put("alias", AppRegistry.trustStore.deviceAlias.value)
                .put("token", issuedToken)
        )
    }

    private fun handlePeerReceive(session: IHTTPSession): Response {
        val contentLength = session.headers["content-length"]?.toLongOrNull() ?: -1L
        if (contentLength <= 0L) {
            return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Missing Content-Length"))
        }

        val rawName = session.parameters["name"]?.firstOrNull() ?: "peer_${System.currentTimeMillis()}.bin"
        val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(140)
        val mime = session.headers["content-type"] ?: "application/octet-stream"
        val senderAlias = session.headers["x-sender-alias"] ?: "NEARBY PHONE"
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
                progress = 0.05f,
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
                    val pct = (receivedBytes.toFloat() / contentLength).coerceIn(0f, 1f)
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
            val rec = AppRegistry.recordReceivedFile(safeName, contentLength, savedPath, mime, savedUri)
            AppRegistry.chatRelay.addMessage(
                sender = senderAlias.uppercase(),
                rawText = "$safeName (${AppRegistry.formatBytes(contentLength)})",
                fileId = rec.id,
                fileName = safeName,
                mimeType = mime
            )
            AppRegistry.finishReceiveProgress(safeName, fileIndex, fileTotal, lastMbps)
            jsonResponse(
                Response.Status.OK,
                JSONObject().put("ok", true).put("name", safeName).put("saved", savedPath)
            )
        } catch (e: Exception) {
            if (AppRegistry.transferProgress.value.isReceiving) {
                AppRegistry.updateTransferProgress(TransferProgress(isActive = false))
            }
            jsonResponse(Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "Write failed"))
        }
    }

    private fun handleState(): Response {
        val chatsArr = JSONArray()
        AppRegistry.chatRelay.chats.value.forEach { c ->
            chatsArr.put(JSONObject().put("id", c.id).put("title", c.title).put("updatedAt", c.updatedAt))
        }

        val msgArray = JSONArray()
        AppRegistry.chatRelay.messages.value.forEach { m ->
            msgArray.put(
                JSONObject()
                    .put("id", m.id)
                    .put("sender", m.sender)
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
            )
        }

        val payload = JSONObject()
            .put("device", AppRegistry.trustStore.deviceAlias.value)
            .put("activeChatId", AppRegistry.chatRelay.activeChatId.value)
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
        AppRegistry.chatRelay.addMessage("LAPTOP", body.optString("text", ""))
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
        val startNs = System.nanoTime()
        var lastEmitMs = 0L
        var lastMbps = 0f

        AppRegistry.updateTransferProgress(
            TransferProgress(
                isActive = true,
                fileName = safeName,
                currentIndex = 1,
                totalFiles = 1,
                progress = 0.05f,
                speedMbps = 0f,
                statusText = "Receiving from Laptop...",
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
                    val pct = (receivedBytes.toFloat() / contentLength).coerceIn(0f, 1f)
                    AppRegistry.updateTransferProgress(
                        TransferProgress(
                            isActive = true,
                            fileName = safeName,
                            currentIndex = 1,
                            totalFiles = 1,
                            progress = pct,
                            speedMbps = lastMbps,
                            statusText = "Receiving from Laptop...",
                            isReceiving = true
                        )
                    )
                }
            }
            val rec = AppRegistry.recordReceivedFile(safeName, contentLength, savedPath, mime, savedUri)
            AppRegistry.chatRelay.addMessage(
                sender = "LAPTOP",
                rawText = "$safeName (${AppRegistry.formatBytes(contentLength)})",
                fileId = rec.id,
                fileName = safeName,
                mimeType = mime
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

            resolver.openOutputStream(itemUri)?.use { out ->
                copyExact(input, out, contentLength, onBytesCopied)
            } ?: throw IllegalStateException("Cannot open output stream")

            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
            return "Downloads/GravitonDrop/$fileName" to itemUri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "GravitonDrop"
            )
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { out ->
                copyExact(input, out, contentLength, onBytesCopied)
            }
            return "Downloads/GravitonDrop/$fileName" to Uri.fromFile(outFile)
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
    }

    private fun jsonResponse(status: Response.Status, json: JSONObject): Response {
        return withCors(newFixedLengthResponse(status, "application/json; charset=utf-8", json.toString()))
    }

    private fun withCors(response: Response): Response {
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader(
            "Access-Control-Allow-Headers",
            "Content-Type, X-Beam-Pin, X-Peer-Id, X-Peer-Token, X-Sender-Alias, X-File-Index, X-File-Total, Range"
        )
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        return response
    }
}