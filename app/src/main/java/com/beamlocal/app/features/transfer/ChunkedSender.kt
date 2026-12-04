package com.beamlocal.app.features.transfer

import android.content.Context
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.TransferProgress
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder

object ChunkedSender {

    @Volatile
    var cancelled: Boolean = false

    private fun openHttpConnection(url: URL): HttpURLConnection {
        val directNet = AppRegistry.activeDirectNetwork
        val conn = if (directNet != null) {
            runCatching { directNet.openConnection(url) }.getOrElse { url.openConnection() }
        } else {
            url.openConnection()
        }
        return conn as HttpURLConnection
    }

    fun fetchPeerInfo(peerIp: String, peerPort: Int): Result<Pair<String, String>> {
        return runCatching {
            val url = URL("http://$peerIp:$peerPort/api/peer/info")
            val conn = openHttpConnection(url).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 4000
                useCaches = false
                setRequestProperty("Connection", "close")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) throw IllegalStateException("Peer info HTTP $code")
                val respText = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(respText)
                val id = json.optString("deviceId", "peer_$peerIp")
                val alias = json.optString("alias", peerIp)
                id to alias
            } finally {
                conn.disconnect()
            }
        }
    }

    fun requestOneTapConnect(
        peerIp: String,
        peerPort: Int,
        existingToken: String? = null
    ): Result<Triple<String, String, String>> {
        return runCatching {
            val url = URL("http://$peerIp:$peerPort/api/peer/connect")
            val conn = openHttpConnection(url).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 40_000
                useCaches = false
                doOutput = true
                setRequestProperty("Connection", "close")
                setRequestProperty("Content-Type", "application/json")
                if (!existingToken.isNullOrBlank()) {
                    setRequestProperty("X-Peer-Id", AppRegistry.trustStore.deviceId.value)
                    setRequestProperty("X-Peer-Token", existingToken)
                }
            }
            val body = JSONObject()
                .put("senderId", AppRegistry.trustStore.deviceId.value)
                .put("senderAlias", AppRegistry.trustStore.deviceAlias.value)
                .put("senderIp", AppRegistry.currentLocalIp())
                .put("senderPort", AppRegistry.SERVER_PORT)
                .toString()

            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = stream?.bufferedReader()?.use { it.readText() } ?: ""

                when {
                    code == 403 -> throw IllegalStateException("Connection declined on the other phone")
                    code == 429 -> throw IllegalStateException("Please wait a few seconds before trying again")
                    code !in 200..299 -> throw IllegalStateException("Could not connect (HTTP $code)")
                }

                val json = JSONObject(respText)
                val peerId = json.optString("deviceId", "peer_$peerIp")
                val peerAlias = json.optString("alias", peerIp)
                val token = json.optString("token", "")
                if (token.isEmpty()) throw IllegalStateException("Empty session token returned")
                Triple(peerId, peerAlias, token)
            } finally {
                conn.disconnect()
            }
        }.recoverCatching { err ->
            when (err) {
                is ConnectException, is NoRouteToHostException ->
                    throw IllegalStateException("Open Phone Share on the other phone (same Wi-Fi or Offline Direct)")
                is SocketTimeoutException ->
                    throw IllegalStateException("No response — ask the other phone to tap ACCEPT")
                else -> throw err
            }
        }
    }

    fun pairWithPeer(
        peerIp: String,
        peerPort: Int,
        pin: String,
        wantTrust: Boolean
    ): Result<Triple<String, String, String>> {
        return runCatching {
            val url = URL("http://$peerIp:$peerPort/api/peer/pair")
            val conn = openHttpConnection(url).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 10_000
                useCaches = false
                doOutput = true
                setRequestProperty("Connection", "close")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Beam-Pin", pin)
            }
            val body = JSONObject()
                .put("senderId", AppRegistry.trustStore.deviceId.value)
                .put("senderAlias", AppRegistry.trustStore.deviceAlias.value)
                .put("wantTrust", wantTrust)
                .toString()

            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = stream?.bufferedReader()?.use { it.readText() } ?: ""

                if (code !in 200..299) {
                    throw IllegalStateException("PIN rejected — verify the 4-digit PIN on the other phone")
                }
                val json = JSONObject(respText)
                val peerId = json.optString("deviceId", "peer_$peerIp")
                val peerAlias = json.optString("alias", peerIp)
                val token = json.optString("token", "")
                Triple(peerId, peerAlias, token)
            } finally {
                conn.disconnect()
            }
        }.recoverCatching { err ->
            when (err) {
                is ConnectException, is SocketTimeoutException, is NoRouteToHostException ->
                    throw IllegalStateException("Open Phone Share on the other phone (same Wi-Fi or Offline Direct)")
                else -> throw err
            }
        }
    }

    fun sendFilesToPeer(
        context: Context,
        peer: PeerDevice,
        files: List<IndexedFile>,
        pinOverride: String? = null,
        onProgress: (TransferProgress) -> Unit
    ): Result<Int> {
        cancelled = false

        return runCatching {
            var resolvedPeer = peer
            var activeToken = AppRegistry.trustStore.findTrusted(resolvedPeer.deviceId)?.token

            if (activeToken == null && pinOverride.isNullOrBlank()) {
                onProgress(
                    TransferProgress(
                        isActive = true,
                        fileName = files.first().name,
                        currentIndex = 1,
                        totalFiles = files.size,
                        progress = 0.04f,
                        speedMbps = 0f,
                        statusText = "Waiting for ${resolvedPeer.alias} to accept...",
                        isReceiving = false
                    )
                )
                val (id, peerAlias, token) = requestOneTapConnect(resolvedPeer.ip, resolvedPeer.port).getOrThrow()
                AppRegistry.trustStore.saveTrustedPeer(id, peerAlias, token)
                AppRegistry.udpBeacon.refreshTrustBadges()
                resolvedPeer = resolvedPeer.copy(deviceId = id, alias = peerAlias, isTrusted = true, isReady = true)
                activeToken = token
            }

            var sentCount = 0
            files.forEachIndexed { idx, file ->
                if (cancelled) throw IllegalStateException("Cancelled by user")

                var reauthed = false
                var attempt = 0

                while (true) {
                    if (cancelled) throw IllegalStateException("Cancelled by user")
                    try {
                        val code = uploadSingleFile(
                            context = context,
                            peer = resolvedPeer,
                            file = file,
                            index = idx + 1,
                            total = files.size,
                            token = activeToken,
                            pinOverride = pinOverride,
                            onProgress = onProgress
                        )

                        if (code in 200..299) {
                            AppRegistry.recordSentFile(file, resolvedPeer)
                            onProgress(
                                TransferProgress(
                                    isActive = true,
                                    fileName = file.name,
                                    currentIndex = idx + 1,
                                    totalFiles = files.size,
                                    progress = 1f,
                                    speedMbps = AppRegistry.transferProgress.value.speedMbps,
                                    statusText = "Delivered to ${resolvedPeer.alias}",
                                    isReceiving = false
                                )
                            )
                            sentCount++
                            break
                        }

                        if (code == 401 && !reauthed && pinOverride.isNullOrBlank()) {
                            reauthed = true
                            AppRegistry.trustStore.removeTrustedPeer(resolvedPeer.deviceId)
                            AppRegistry.udpBeacon.refreshTrustBadges()
                            onProgress(
                                TransferProgress(
                                    isActive = true,
                                    fileName = file.name,
                                    currentIndex = idx + 1,
                                    totalFiles = files.size,
                                    progress = 0.05f,
                                    speedMbps = 0f,
                                    statusText = "Waiting for ${resolvedPeer.alias} to accept...",
                                    isReceiving = false
                                )
                            )
                            val (id, peerAlias, freshToken) = requestOneTapConnect(resolvedPeer.ip, resolvedPeer.port).getOrThrow()
                            AppRegistry.trustStore.saveTrustedPeer(id, peerAlias, freshToken)
                            AppRegistry.udpBeacon.refreshTrustBadges()
                            resolvedPeer = resolvedPeer.copy(deviceId = id, alias = peerAlias, isTrusted = true, isReady = true)
                            activeToken = freshToken
                            continue
                        }

                        if (code == 401) {
                            AppRegistry.trustStore.removeTrustedPeer(resolvedPeer.deviceId)
                            AppRegistry.udpBeacon.refreshTrustBadges()
                            throw IllegalStateException("Tap ${resolvedPeer.alias} again to reconnect")
                        }
                        throw IllegalStateException("Rejected by ${resolvedPeer.alias} (HTTP $code)")
                    } catch (io: IOException) {
                        if (cancelled) throw IllegalStateException("Cancelled by user")
                        if (attempt < 1) {
                            attempt++
                            runCatching { Thread.sleep(350L) }
                            continue
                        }
                        throw io
                    }
                }
            }
            sentCount
        }.recoverCatching { err ->
            when (err) {
                is ConnectException, is SocketTimeoutException, is NoRouteToHostException ->
                    throw IllegalStateException("${peer.alias} is unreachable. Keep Phone Share open on both phones.")
                else -> throw err
            }
        }
    }

    private fun uploadSingleFile(
        context: Context,
        peer: PeerDevice,
        file: IndexedFile,
        index: Int,
        total: Int,
        token: String?,
        pinOverride: String?,
        onProgress: (TransferProgress) -> Unit
    ): Int {
        val encodedName = URLEncoder.encode(file.name, "UTF-8")
        val url = URL("http://${peer.ip}:${peer.port}/api/peer/receive?name=$encodedName")
        val conn = openHttpConnection(url).apply {
            requestMethod = "POST"
            connectTimeout = 6000
            readTimeout = 60_000
            useCaches = false
            doOutput = true
            setRequestProperty("Connection", "close")
            setRequestProperty("Content-Type", file.mimeType)
            setRequestProperty("X-Sender-Id", AppRegistry.trustStore.deviceId.value)
            setRequestProperty("X-Sender-Alias", AppRegistry.trustStore.deviceAlias.value)
            setRequestProperty("X-File-Index", index.toString())
            setRequestProperty("X-File-Total", total.toString())
            if (!token.isNullOrBlank()) {
                setRequestProperty("X-Peer-Id", AppRegistry.trustStore.deviceId.value)
                setRequestProperty("X-Peer-Token", token)
            } else {
                setRequestProperty("X-Beam-Pin", pinOverride ?: "")
            }
            if (file.sizeBytes > 0L) {
                setFixedLengthStreamingMode(file.sizeBytes)
            } else {
                setChunkedStreamingMode(64 * 1024)
            }
        }

        val input: InputStream = if (file.uri.scheme == "file") {
            FileInputStream(File(file.uri.path!!))
        } else {
            context.contentResolver.openInputStream(file.uri)
                ?: throw IllegalStateException("Cannot open ${file.name}")
        }

        val startNs = System.nanoTime()
        var sentBytes = 0L
        var lastEmitMs = 0L
        var lastMbps = 0f
        val buf = ByteArray(64 * 1024)

        try {
            input.use { ins ->
                conn.outputStream.use { out ->
                    while (true) {
                        if (cancelled) throw IllegalStateException("Cancelled by user")
                        val read = ins.read(buf)
                        if (read == -1) break
                        out.write(buf, 0, read)
                        sentBytes += read

                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastEmitMs >= 65L || sentBytes >= file.sizeBytes) {
                            lastEmitMs = nowMs
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                            lastMbps = ((sentBytes / 1_048_576.0) / elapsedSec).toFloat()
                            val pct = if (file.sizeBytes > 0L) {
                                (sentBytes.toFloat() / file.sizeBytes).coerceIn(0f, 0.95f)
                            } else 0.5f
                            onProgress(
                                TransferProgress(
                                    isActive = true,
                                    fileName = file.name,
                                    currentIndex = index,
                                    totalFiles = total,
                                    progress = pct,
                                    speedMbps = lastMbps,
                                    statusText = if (sentBytes >= file.sizeBytes) {
                                        "Saving on ${peer.alias}..."
                                    } else {
                                        "Sending to ${peer.alias}..."
                                    },
                                    isReceiving = false
                                )
                            )
                        }
                    }
                    out.flush()
                }
            }
            val code = conn.responseCode
            runCatching {
                val respStream = if (code in 200..299) conn.inputStream else conn.errorStream
                respStream?.use { it.readBytes() }
            }
            return code
        } finally {
            conn.disconnect()
        }
    }
}