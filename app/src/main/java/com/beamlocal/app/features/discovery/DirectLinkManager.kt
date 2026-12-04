package com.beamlocal.app.features.discovery

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.DirectHostState
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.features.transfer.ChunkedSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address

class DirectLinkManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _hostState = MutableStateFlow(DirectHostState())
    val hostState: StateFlow<DirectHostState> = _hostState.asStateFlow()

    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var directNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var appContextRef: Context? = null

    @SuppressLint("MissingPermission")
    fun startOfflineHost(
        context: Context,
        onError: (String) -> Unit
    ) {
        val app = context.applicationContext
        appContextRef = app

        if (_hostState.value.isHosting && hotspotReservation != null) {
            return
        }
        if (!PermissionHelper.hasDirectHostPermissions(app)) {
            onError("Allow Nearby Wi-Fi / Location permission first")
            return
        }
        if (PermissionHelper.isLocationRequiredForDirect() && !PermissionHelper.isLocationEnabled(app)) {
            onError("Turn ON Android Location (GPS) to start Offline Direct on Android 12 or older")
            return
        }

        disconnectDirectClient(app)

        val wm = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm == null) {
            onError("Wi-Fi hardware unavailable")
            return
        }

        _hostState.value = DirectHostState(
            isHosting = false,
            statusText = "Starting offline direct hotspot..."
        )

        try {
            wm.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                        hotspotReservation = reservation
                        val (ssid, pass) = extractCredentials(reservation)
                        _hostState.value = DirectHostState(
                            isHosting = true,
                            ssid = ssid,
                            passphrase = pass,
                            statusText = "Preparing local receiver..."
                        )

                        scope.launch {
                            // Wait briefly for the temporary AP interface to acquire its IPv4 address
                            var readyIp = AppRegistry.detectHotspotIpv4()
                            var tries = 0
                            while (readyIp == null && tries < 22 && hotspotReservation != null) {
                                delay(150L)
                                readyIp = AppRegistry.detectHotspotIpv4()
                                tries++
                            }

                            if (hotspotReservation == null) return@launch

                            runCatching { AppRegistry.startPcLink(app) }
                            val bleOk = AppRegistry.bleDiscovery.startAdvertising(app, ssid, pass)
                            _hostState.value = _hostState.value.copy(
                                isHosting = true,
                                ssid = ssid,
                                passphrase = pass,
                                bleAdvertising = bleOk,
                                statusText = if (bleOk) {
                                    "Visible on nearby radar (No Wi-Fi needed)"
                                } else {
                                    "Offline hotspot active · Turn on Bluetooth for auto-radar"
                                }
                            )
                        }
                    }

                    override fun onStopped() {
                        stopHostOnly()
                    }

                    override fun onFailed(reason: Int) {
                        stopHostOnly()
                        val msg = when (reason) {
                            ERROR_INCOMPATIBLE_MODE -> "Turn off your regular Mobile Hotspot first, then tap again"
                            ERROR_NO_CHANNEL -> "Turn Wi-Fi ON briefly and retry Offline Direct"
                            ERROR_TETHERING_DISALLOWED -> "Hotspot mode restricted by device policy"
                            else -> "Could not start Offline Direct hotspot (code $reason)"
                        }
                        onError(msg)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (e: SecurityException) {
            stopHostOnly()
            onError("Permission required to start Offline Direct")
        } catch (e: Exception) {
            stopHostOnly()
            onError(e.message ?: "Failed to start Offline Direct")
        }
    }

    fun stopHostOnly() {
        AppRegistry.bleDiscovery.stopAdvertising()
        runCatching { hotspotReservation?.close() }
        hotspotReservation = null
        val cur = _hostState.value
        if (cur.isHosting || cur.bleAdvertising || cur.ssid.isNotEmpty()) {
            _hostState.value = cur.copy(
                isHosting = false,
                ssid = "",
                passphrase = "",
                bleAdvertising = false,
                statusText = if (cur.connectedDirectIp.isNotEmpty()) cur.statusText else ""
            )
        }
    }

    fun joinDirectHotspot(
        context: Context,
        peer: PeerDevice,
        onConnected: (PeerDevice) -> Unit,
        onError: (String) -> Unit
    ) {
        val app = context.applicationContext
        appContextRef = app

        if (peer.directSsid.isBlank() || peer.directPass.length < 8) {
            onError("Incomplete direct hotspot credentials from ${peer.alias}")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onError("Join Wi-Fi \"${peer.directSsid}\" (Pass: ${peer.directPass}) in Android Settings")
            return
        }

        stopHostOnly()
        disconnectDirectClient(app)

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            onError("Connectivity manager unavailable")
            return
        }

        _hostState.value = _hostState.value.copy(
            isJoining = true,
            statusText = "Tap Connect in Android popup for ${peer.alias}..."
        )

        val specifier = WifiNetworkSpecifier.Builder()
            .setSsid(peer.directSsid)
            .setWpa2Passphrase(peer.directPass)
            .build()

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                AppRegistry.activeDirectNetwork = network
                runCatching { cm.bindProcessToNetwork(network) }

                scope.launch {
                    var hostIp: String? = null
                    var attempts = 0
                    while (hostIp == null && attempts < 20) {
                        hostIp = resolveHostGatewayIp(cm, network)
                        if (hostIp == null) {
                            delay(150L)
                            attempts++
                        }
                    }

                    if (hostIp == null) {
                        withContext(Dispatchers.Main) {
                            _hostState.value = _hostState.value.copy(isJoining = false, statusText = "")
                            onError("Joined ${peer.alias} hotspot, but could not locate host IP")
                        }
                        return@launch
                    }

                    // Verify the host's HTTP server and pull its full deviceId & alias
                    var infoResult: Result<Pair<String, String>> = Result.failure(IllegalStateException("Unreachable"))
                    for (retry in 0..4) {
                        infoResult = ChunkedSender.fetchPeerInfo(hostIp, AppRegistry.SERVER_PORT)
                        if (infoResult.isSuccess) break
                        delay(350L)
                    }

                    val resolvedId = infoResult.getOrNull()?.first ?: peer.deviceId
                    val resolvedAlias = infoResult.getOrNull()?.second?.ifBlank { peer.alias } ?: peer.alias

                    val resolvedPeer = PeerDevice(
                        deviceId = resolvedId,
                        alias = resolvedAlias,
                        ip = hostIp,
                        port = AppRegistry.SERVER_PORT,
                        lastSeenMs = System.currentTimeMillis(),
                        isTrusted = AppRegistry.trustStore.findTrusted(resolvedId) != null,
                        isReady = true,
                        isDirectHotspot = true,
                        directSsid = peer.directSsid,
                        directPass = peer.directPass
                    )

                    AppRegistry.udpBeacon.addManualPeer(resolvedPeer)
                    runCatching { AppRegistry.startPcLink(app) }

                    _hostState.value = _hostState.value.copy(
                        isJoining = false,
                        connectedDirectIp = hostIp,
                        statusText = "Direct link active with $resolvedAlias"
                    )

                    withContext(Dispatchers.Main) {
                        onConnected(resolvedPeer)
                    }
                }
            }

            override fun onUnavailable() {
                scope.launch(Dispatchers.Main) {
                    disconnectDirectClient(app)
                    onError("Direct connection cancelled or timed out")
                }
            }

            override fun onLost(network: Network) {
                if (AppRegistry.activeDirectNetwork == network) {
                    AppRegistry.activeDirectNetwork = null
                    runCatching { cm.bindProcessToNetwork(null) }
                    _hostState.value = _hostState.value.copy(
                        isJoining = false,
                        connectedDirectIp = "",
                        statusText = ""
                    )
                }
            }
        }

        directNetworkCallback = callback
        try {
            cm.requestNetwork(request, callback, 35_000)
        } catch (e: Exception) {
            disconnectDirectClient(app)
            onError(e.message ?: "Could not request direct Wi-Fi connection")
        }
    }

    fun disconnectDirectClient(context: Context? = appContextRef) {
        val app = context?.applicationContext ?: appContextRef
        val cm = app?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val cb = directNetworkCallback
        directNetworkCallback = null
        if (cb != null && cm != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        if (AppRegistry.activeDirectNetwork != null && cm != null) {
            runCatching { cm.bindProcessToNetwork(null) }
        }
        AppRegistry.activeDirectNetwork = null
        val cur = _hostState.value
        if (cur.isJoining || cur.connectedDirectIp.isNotEmpty()) {
            _hostState.value = cur.copy(
                isJoining = false,
                connectedDirectIp = "",
                statusText = if (cur.isHosting) cur.statusText else ""
            )
        }
    }

    fun stopAll(context: Context? = appContextRef) {
        stopHostOnly()
        disconnectDirectClient(context)
    }

    private fun extractCredentials(reservation: WifiManager.LocalOnlyHotspotReservation): Pair<String, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cfg = reservation.softApConfiguration
            val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cfg.wifiSsid?.bytes?.toString(Charsets.UTF_8)?.trim('"')
                    ?: @Suppress("DEPRECATION") cfg.ssid?.trim('"')
                    ?: ""
            } else {
                @Suppress("DEPRECATION")
                cfg.ssid?.trim('"') ?: ""
            }
            val pass = cfg.passphrase?.trim('"') ?: ""
            return ssid to pass
        }
        @Suppress("DEPRECATION")
        val legacy = reservation.wifiConfiguration
        val ssid = legacy?.SSID?.trim('"') ?: ""
        val pass = legacy?.preSharedKey?.trim('"') ?: ""
        return ssid to pass
    }

    private fun resolveHostGatewayIp(cm: ConnectivityManager, network: Network): String? {
        val lp = cm.getLinkProperties(network) ?: return null

        // 1. Direct IPv4 gateway from route table
        lp.routes.forEach { route ->
            val gw = route.gateway
            if (gw is Inet4Address && !gw.isAnyLocalAddress && !gw.isLoopbackAddress) {
                return gw.hostAddress
            }
        }

        // 2. DHCP server address (Android 11+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val dhcp = lp.dhcpServerAddress
            if (dhcp != null && !dhcp.isAnyLocalAddress && !dhcp.isLoopbackAddress) {
                return dhcp.hostAddress
            }
        }

        // 3. Derive .1 gateway from our assigned IPv4 subnet on this direct link
        val selfV4 = lp.linkAddresses.map { it.address }.firstOrNull {
            it is Inet4Address && !it.isLoopbackAddress
        }?.hostAddress
        if (!selfV4.isNullOrBlank()) {
            val parts = selfV4.split(".")
            if (parts.size == 4) {
                return "${parts[0]}.${parts[1]}.${parts[2]}.1"
            }
        }
        return null
    }
}