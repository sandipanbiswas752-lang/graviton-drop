package com.beamlocal.app.features.discovery

import android.content.Context
import android.net.wifi.WifiManager
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.PeerDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.Locale
import kotlin.concurrent.thread

class UdpBeacon(private val trustStore: TrustStore) {
    companion object {
        const val DISCOVERY_PORT = 53317
        const val MULTICAST_GROUP = "224.0.0.167"
        private const val PEER_TIMEOUT_MS = 12_000L
    }

    private val _peers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val peers: StateFlow<List<PeerDevice>> = _peers.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    @Volatile
    private var running = false
    @Volatile
    private var listenSocket: MulticastSocket? = null
    @Volatile
    private var lastKnownIp: String = ""

    private var multicastLock: WifiManager.MulticastLock? = null
    private var serverPort = 8080

    @Synchronized
    fun start(context: Context, httpPort: Int) {
        if (running) {
            rejoinMulticastIfNeeded(force = true)
            triggerBurst()
            return
        }
        serverPort = httpPort
        running = true
        _isScanning.value = true
        lastKnownIp = AppRegistry.currentLocalIp()

        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        multicastLock = wm?.createMulticastLock("GravitonDrop:Radar")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }

        thread(name = "GravitonUdpListen", isDaemon = true) { listenLoop() }
        thread(name = "GravitonUdpSend", isDaemon = true) { broadcastLoop() }
    }

    @Synchronized
    fun stop() {
        running = false
        _isScanning.value = false
        runCatching { listenSocket?.close() }
        listenSocket = null
        runCatching { if (multicastLock?.isHeld == true) multicastLock?.release() }
        multicastLock = null
        _peers.value = emptyList()
    }

    fun triggerBurst() {
        if (!running) return
        thread(name = "GravitonUdpBurst", isDaemon = true) {
            repeat(3) {
                if (!running) return@thread
                sendBeaconPacket(isReply = false, directTarget = null)
                runCatching { Thread.sleep(160L) }
            }
        }
    }

    fun addManualPeer(peer: PeerDevice) {
        val trusted = trustStore.findTrusted(peer.deviceId) != null
        val updated = peer.copy(isTrusted = trusted, isReady = true, lastSeenMs = System.currentTimeMillis())
        _peers.value = sortPeers(
            listOf(updated) + _peers.value.filterNot { it.deviceId == updated.deviceId || it.ip == updated.ip }
        )
    }

    fun refreshTrustBadges() {
        _peers.value = sortPeers(
            _peers.value.map { p ->
                p.copy(isTrusted = trustStore.findTrusted(p.deviceId) != null)
            }
        )
    }

    private fun sortPeers(list: List<PeerDevice>): List<PeerDevice> {
        return list.sortedWith(
            compareByDescending<PeerDevice> { it.isTrusted && it.isReady }
                .thenByDescending { it.isReady }
                .thenBy { it.alias.lowercase(Locale.US) }
        )
    }

    private fun joinMulticastGroups(socket: MulticastSocket) {
        val group = runCatching { InetAddress.getByName(MULTICAST_GROUP) }.getOrNull() ?: return
        val groupSockAddr = InetSocketAddress(group, DISCOVERY_PORT)
        var joinedSpecific = false
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback || !intf.supportsMulticast()) continue
                val hasIpv4 = intf.inetAddresses.asSequence().any { it is Inet4Address && !it.isLoopbackAddress }
                if (!hasIpv4) continue
                runCatching {
                    socket.joinGroup(groupSockAddr, intf)
                    joinedSpecific = true
                }
            }
        }
        if (!joinedSpecific) {
            @Suppress("DEPRECATION")
            runCatching { socket.joinGroup(group) }
        }
    }

    private fun rejoinMulticastIfNeeded(force: Boolean = false) {
        val currentIp = AppRegistry.currentLocalIp()
        if (!force && currentIp == lastKnownIp) return
        lastKnownIp = currentIp
        val sock = listenSocket ?: return
        if (!sock.isClosed) {
            joinMulticastGroups(sock)
        }
    }

    private fun listenLoop() {
        while (running) {
            try {
                val socket = MulticastSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 1800
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                listenSocket = socket
                joinMulticastGroups(socket)

                val buf = ByteArray(1024)
                while (running && !socket.isClosed) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val senderAddr = packet.address ?: continue
                        val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val obj = JSONObject(raw)
                        if (obj.optString("type") != "GDROP_BEACON") continue

                        val peerId = obj.optString("id", "")
                        if (peerId.isEmpty() || peerId == trustStore.deviceId.value) continue

                        val advertisedIp = obj.optString("ip", "").trim()
                        val ip = when {
                            senderAddr is Inet4Address && !senderAddr.hostAddress.isNullOrBlank() -> senderAddr.hostAddress!!
                            advertisedIp.isNotEmpty() && !advertisedIp.contains(":") -> advertisedIp
                            else -> continue
                        }

                        val alias = obj.optString("alias", "Graviton Phone")
                        val port = obj.optInt("port", 8080)
                        val isReply = obj.optBoolean("isReply", false)
                        val isReady = obj.optBoolean("ready", true)
                        val now = System.currentTimeMillis()
                        val isTrusted = trustStore.findTrusted(peerId) != null

                        val incoming = PeerDevice(
                            deviceId = peerId,
                            alias = alias,
                            ip = ip,
                            port = port,
                            lastSeenMs = now,
                            isTrusted = isTrusted,
                            isReady = isReady
                        )
                        val fresh = sortPeers(
                            (_peers.value.filterNot { it.deviceId == peerId } + incoming)
                                .filter { now - it.lastSeenMs <= PEER_TIMEOUT_MS }
                        )
                        _peers.value = fresh

                        if (!isReply) {
                            sendBeaconPacket(isReply = true, directTarget = senderAddr)
                        }
                    } catch (_: SocketTimeoutException) {
                        pruneStalePeers()
                    } catch (_: Exception) {
                        if (!running || socket.isClosed) break
                    }
                }
                runCatching { socket.close() }
            } catch (_: Exception) {
                if (!running) break
                runCatching { Thread.sleep(1000L) }
            }
        }
    }

    private fun broadcastLoop() {
        repeat(3) {
            if (!running) return
            sendBeaconPacket(isReply = false, directTarget = null)
            runCatching { Thread.sleep(160L) }
        }
        while (running) {
            val currentIp = AppRegistry.currentLocalIp()
            if (currentIp.isNotEmpty() && currentIp != lastKnownIp) {
                rejoinMulticastIfNeeded(force = true)
            }
            sendBeaconPacket(isReply = false, directTarget = null)
            pruneStalePeers()
            runCatching { Thread.sleep(1200L) }
        }
    }

    private fun sendBeaconPacket(isReply: Boolean, directTarget: InetAddress?) {
        val serverReady = AppRegistry.serverState.value.isRunning
        val localIp = AppRegistry.currentLocalIp()
        val payload = JSONObject()
            .put("type", "GDROP_BEACON")
            .put("id", trustStore.deviceId.value)
            .put("alias", trustStore.deviceAlias.value)
            .put("port", serverPort)
            .put("ip", localIp)
            .put("ready", serverReady)
            .put("isReply", isReply)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val sock = listenSocket ?: return
        if (sock.isClosed) return
        if (directTarget != null) {
            runCatching { sock.send(DatagramPacket(payload, payload.size, directTarget, DISCOVERY_PORT)) }
            return
        }

        val targets = mutableSetOf<InetAddress>()
        runCatching { targets.add(InetAddress.getByName(MULTICAST_GROUP)) }
        runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                for (ia in intf.interfaceAddresses) {
                    ia.broadcast?.let { targets.add(it) }
                }
            }
        }

        for (target in targets) {
            runCatching {
                sock.send(DatagramPacket(payload, payload.size, target, DISCOVERY_PORT))
            }
        }
    }

    private fun pruneStalePeers() {
        val now = System.currentTimeMillis()
        val kept = _peers.value.filter { now - it.lastSeenMs <= PEER_TIMEOUT_MS }
        if (kept.size != _peers.value.size) {
            _peers.value = kept
        }
    }
}