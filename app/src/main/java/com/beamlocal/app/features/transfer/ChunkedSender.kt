package com.beamlocal.app.features.transfer

import android.content.Context
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.TransferProgress
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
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

    fun pairWithPeer(
        peerIp: String,
        peerPort: Int,
        pin: String,
        wantTrust: Boolean
    ): Result<Triple<String, String, String>> {
        return runCatching {
            val url = URL("http://$peerIp:$peerPort/api/peer/pair")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Beam-Pin", pin)
            }
            val body = JSONObject()
                .put("senderId", AppRegistry.trustStore.deviceId.value)
                .put("senderAlias", AppRegistry.trustStore.deviceAlias.value)
                .put("wantTrust", wantTrust)
                .toString()

            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val respText = stream?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()

            if (code !in 200..299) {
                throw IllegalStateException("PIN rejected — double check the 4-digit PIN on the other phone")
            }
            val json = JSONObject(respText)
            val peerId = json.optString("deviceId", "peer_$peerIp")
            val peerAlias = json.optString("alias", peerIp)
            val token = json.optString("token", "")
            Triple(peerId, peerAlias, token)
        }.recoverCatching { err ->
            when (err) {
                is ConnectException, is SocketTimeoutException, is NoRouteToHostException ->
                    throw IllegalStateException("Tap START SCAN on the other phone first (and verify same Wi-Fi/Hotspot)")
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
        val trusted = AppRegistry.trustStore.findTrusted(peer.deviceId)
        if (trusted == null && pinOverride.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Pair with 4-digit PIN first"))
        }

        return runCatching {
            var sentCount = 0
            files.forEachIndexed { idx, file ->
                if (cancelled) throw IllegalStateException("Cancelled by user")

                val encodedName = URLEncoder.encode(file.name, "UTF-8")
                val url = URL("http://${peer.ip}:${peer.port}/api/peer/receive?name=$encodedName")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 6000
                    readTimeout = 30_000
                    doOutput = true
                    setRequestProperty("Content-Type", file.mimeType)
                    setRequestProperty("X-Sender-Alias", AppRegistry.trustStore.deviceAlias.value)
                    setRequestProperty("X-File-Index", (idx + 1).toString())
                    setRequestProperty("X-File-Total", files.size.toString())
                    if (trusted != null) {
                        setRequestProperty("X-Peer-Id", AppRegistry.trustStore.deviceId.value)
                        setRequestProperty("X-Peer-Token", trusted.token)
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
                val buf = ByteArray(64 * 1024)

                input.use { ins ->
                    conn.outputStream.use { out ->
                        while (true) {
                            if (cancelled) throw IllegalStateException("Cancelled")
                            val read = ins.read(buf)
                            if (read == -1) break
                            out.write(buf, 0, read)
                            sentBytes += read

                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastEmitMs >= 65L || sentBytes >= file.sizeBytes) {
                                lastEmitMs = nowMs
                                val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                val mbps = ((sentBytes / 1_048_576.0) / elapsedSec).toFloat()
                                val pct = if (file.sizeBytes > 0L) (sentBytes.toFloat() / file.sizeBytes).coerceIn(0f, 1f) else 0f
                                onProgress(
                                    TransferProgress(
                                        isActive = true,
                                        fileName = file.name,
                                        currentIndex = idx + 1,
                                        totalFiles = files.size,
                                        progress = pct,
                                        speedMbps = mbps,
                                        statusText = "Sending to ${peer.alias}...",
                                        isReceiving = false
                                    )
                                )
                            }
                        }
                        out.flush()
                    }
                }

                val code = conn.responseCode
                conn.disconnect()
                if (code == 401) {
                    throw IllegalStateException("Trust expired — re-pair with ${peer.alias}'s 4-digit PIN")
                }
                if (code !in 200..299) {
                    throw IllegalStateException("Rejected by ${peer.alias} (HTTP $code)")
                }
                sentCount++
            }
            sentCount
        }.recoverCatching { err ->
            when (err) {
                is ConnectException, is SocketTimeoutException, is NoRouteToHostException ->
                    throw IllegalStateException("${peer.alias} is not receiving. Tap START SCAN on ${peer.alias} first.")
                else -> throw err
            }
        }
    }
}