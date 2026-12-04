package com.beamlocal.app.features.discovery

import android.content.Context
import android.net.wifi.WifiManager
import com.beamlocal.app.core.AppRegistry
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.Locale
import kotlin.concurrent.thread

class MdnsResponder {
    companion object {
        private const val MDNS_GROUP = "224.0.0.251"
        private const val MDNS_PORT = 5353
        private const val RECORD_TTL_SECONDS = 10
    }

    @Volatile
    private var running = false
    @Volatile
    private var socket: MulticastSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Synchronized
    fun start(context: Context) {
        if (running) {
            announce()
            return
        }
        running = true
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        multicastLock = wm?.createMulticastLock("GravitonDrop:mDNS")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
        thread(name = "GravitonMdns", isDaemon = true) { listenLoop() }
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
        runCatching { if (multicastLock?.isHeld == true) multicastLock?.release() }
        multicastLock = null
    }

    fun announce() {
        if (!running) return
        thread(name = "GravitonMdnsAnnounce", isDaemon = true) {
            val sock = socket ?: return@thread
            if (sock.isClosed) return@thread
            rejoinGroups(sock)
            val ipBytes = currentIpv4Bytes() ?: return@thread
            val host = AppRegistry.mdnsHostName()
            val group = runCatching { InetAddress.getByName(MDNS_GROUP) }.getOrNull() ?: return@thread
            val pktBytes = buildAResponse(host, ipBytes, txId = 0, cacheFlush = true)
            repeat(2) {
                if (!running || sock.isClosed) return@thread
                runCatching { sock.send(DatagramPacket(pktBytes, pktBytes.size, group, MDNS_PORT)) }
                runCatching { Thread.sleep(200L) }
            }
        }
    }

    private fun listenLoop() {
        val group = runCatching { InetAddress.getByName(MDNS_GROUP) }.getOrNull() ?: return
        while (running) {
            try {
                val sock = MulticastSocket(null).apply {
                    reuseAddress = true
                    timeToLive = 255
                    soTimeout = 2500
                    bind(InetSocketAddress(MDNS_PORT))
                }
                socket = sock
                rejoinGroups(sock)

                currentIpv4Bytes()?.let { ipBytes ->
                    val announceBytes = buildAResponse(AppRegistry.mdnsHostName(), ipBytes, txId = 0, cacheFlush = true)
                    runCatching { sock.send(DatagramPacket(announceBytes, announceBytes.size, group, MDNS_PORT)) }
                }

                val buf = ByteArray(1500)
                while (running && !sock.isClosed) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        sock.receive(packet)
                        handleIncomingQuery(sock, group, packet)
                    } catch (_: SocketTimeoutException) {
                    } catch (_: Exception) {
                        if (!running || sock.isClosed) break
                    }
                }
                runCatching { sock.close() }
            } catch (_: Exception) {
                if (!running) break
                runCatching { Thread.sleep(1500L) }
            }
        }
    }

    private fun rejoinGroups(sock: MulticastSocket) {
        val group = runCatching { InetAddress.getByName(MDNS_GROUP) }.getOrNull() ?: return
        val groupAddr = InetSocketAddress(group, MDNS_PORT)
        val blocked = listOf("rmnet", "ccmni", "pdp", "wwan", "clat", "tun", "ppp", "dummy")
        var joinedAny = false
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                val name = intf.name.lowercase(Locale.US)
                if (!intf.isUp || intf.isLoopback || !intf.supportsMulticast()) continue
                if (blocked.any { name.startsWith(it) }) continue
                val hasV4 = intf.inetAddresses.asSequence().any { it is Inet4Address && !it.isLoopbackAddress }
                if (!hasV4) continue
                runCatching {
                    sock.joinGroup(groupAddr, intf)
                    joinedAny = true
                }
            }
        }
        if (!joinedAny) {
            @Suppress("DEPRECATION")
            runCatching { sock.joinGroup(group) }
        }
    }

    private fun handleIncomingQuery(sock: MulticastSocket, group: InetAddress, packet: DatagramPacket) {
        val len = packet.length
        val data = packet.data
        if (len < 12) return

        val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        if ((flags and 0x8000) != 0) return

        val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        if (qdCount <= 0 || qdCount > 32) return

        val myHost = AppRegistry.mdnsHostName()
        var offset = 12
        var matched = false
        var wantUnicast = false

        for (i in 0 until qdCount) {
            val parsed = readDnsName(data, len, offset) ?: break
            val qName = parsed.first.trimEnd('.')
            offset = parsed.second
            if (offset + 4 > len) break

            val qType = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
            val qClass = ((data[offset + 2].toInt() and 0xFF) shl 8) or (data[offset + 3].toInt() and 0xFF)
            offset += 4

            if (qName == myHost && (qType == 1 || qType == 255)) {
                matched = true
                if ((qClass and 0x8000) != 0) wantUnicast = true
                break
            }
        }

        if (!matched) return
        val ipBytes = currentIpv4Bytes() ?: return

        if (packet.port != MDNS_PORT) {
            val txId = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
            val resp = buildAResponse(myHost, ipBytes, txId = txId, cacheFlush = false)
            runCatching { sock.send(DatagramPacket(resp, resp.size, packet.address, packet.port)) }
        } else {
            val resp = buildAResponse(myHost, ipBytes, txId = 0, cacheFlush = true)
            if (wantUnicast && packet.address != null) {
                runCatching { sock.send(DatagramPacket(resp, resp.size, packet.address, MDNS_PORT)) }
            }
            runCatching { sock.send(DatagramPacket(resp, resp.size, group, MDNS_PORT)) }
        }
    }

    private fun readDnsName(data: ByteArray, length: Int, startOffset: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var offset = startOffset
        var jumped = false
        var nextAfter = -1
        var safety = 0
        while (offset < length && safety++ < 64) {
            val labelLen = data[offset].toInt() and 0xFF
            if (labelLen == 0) {
                if (!jumped) nextAfter = offset + 1
                return sb.toString().lowercase(Locale.US) to nextAfter
            }
            if ((labelLen and 0xC0) == 0xC0) {
                if (offset + 1 >= length) return null
                val ptr = ((labelLen and 0x3F) shl 8) or (data[offset + 1].toInt() and 0xFF)
                if (!jumped) nextAfter = offset + 2
                jumped = true
                offset = ptr
            } else {
                offset++
                if (offset + labelLen > length) return null
                if (sb.isNotEmpty()) sb.append('.')
                for (j in 0 until labelLen) {
                    sb.append((data[offset + j].toInt() and 0xFF).toChar())
                }
                offset += labelLen
            }
        }
        return null
    }

    private fun currentIpv4Bytes(): ByteArray? {
        val ip = AppRegistry.currentLocalIp().trim()
        if (ip.isEmpty() || ip.contains(":")) return null
        val addr = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return null
        val bytes = addr.address
        return if (bytes.size == 4) bytes else null
    }

    private fun buildAResponse(hostName: String, ipBytes: ByteArray, txId: Int, cacheFlush: Boolean): ByteArray {
        val out = ByteArrayOutputStream(64)
        out.write((txId shr 8) and 0xFF)
        out.write(txId and 0xFF)
        out.write(0x84)
        out.write(0x00)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)

        for (lbl in hostName.split('.')) {
            val b = lbl.toByteArray(Charsets.US_ASCII)
            out.write(b.size)
            out.write(b)
        }
        out.write(0x00)

        out.write(0x00); out.write(0x01)
        out.write(if (cacheFlush) 0x80 else 0x00); out.write(0x01)
        out.write((RECORD_TTL_SECONDS shr 24) and 0xFF)
        out.write((RECORD_TTL_SECONDS shr 16) and 0xFF)
        out.write((RECORD_TTL_SECONDS shr 8) and 0xFF)
        out.write(RECORD_TTL_SECONDS and 0xFF)
        out.write(0x00); out.write(0x04)
        out.write(ipBytes)
        return out.toByteArray()
    }
}