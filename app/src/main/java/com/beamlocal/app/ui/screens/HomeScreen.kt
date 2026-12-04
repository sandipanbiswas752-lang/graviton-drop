package com.beamlocal.app.ui.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.features.transfer.ChunkedSender
import com.beamlocal.app.ui.components.CraftIcons
import com.beamlocal.app.ui.components.DotMatrixRadar
import com.beamlocal.app.ui.components.FileThumbnailBox
import com.beamlocal.app.ui.components.QuickFilePreviewDialog
import com.beamlocal.app.ui.components.openFileExternal
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.GravitonTitle
import com.beamlocal.app.ui.theme.LiveStatusDot
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import com.beamlocal.app.ui.theme.tickHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private data class TransferPreviewTarget(
    val name: String,
    val uri: Uri,
    val mimeType: String,
    val sizeBytes: Long,
    val bucket: String
)

@Composable
fun HomeScreen(
    onOpenDrawer: () -> Unit,
    onOpenPicker: () -> Unit,
    onPickFilesForPeer: (PeerDevice) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = context as? LifecycleOwner
    val scope = rememberCoroutineScope()

    val serverState by AppRegistry.serverState.collectAsState()
    val udpPeers by AppRegistry.udpBeacon.peers.collectAsState()
    val blePeers by AppRegistry.bleDiscovery.blePeers.collectAsState()
    val isScanning by AppRegistry.udpBeacon.isScanning.collectAsState()
    val isBleScanning by AppRegistry.bleDiscovery.isScanning.collectAsState()
    val directState by AppRegistry.directLinkManager.hostState.collectAsState()

    val alias by AppRegistry.trustStore.deviceAlias.collectAsState()
    val pendingFiles by AppRegistry.pendingSendFiles.collectAsState()
    val receivedFiles by AppRegistry.receivedFiles.collectAsState()
    val sentFiles by AppRegistry.sentFiles.collectAsState()

    var connectingPeerId by remember { mutableStateOf<String?>(null) }
    var hasLan by remember { mutableStateOf(AppRegistry.hasLocalLanIp()) }
    var previewTarget by remember { mutableStateOf<TransferPreviewTarget?>(null) }
    var pendingDirectAction by remember { mutableStateOf<String?>(null) }

    // Deduplicated unified peer list: Wi-Fi / connected peers + BLE Offline Direct hosts
    val peers = remember(udpPeers, blePeers) {
        val knownSsids = udpPeers.mapNotNull { it.directSsid.takeIf { s -> s.isNotBlank() } }.toSet()
        val knownAliases = udpPeers.map { it.alias.trim().lowercase(Locale.US) }
        val extraBle = blePeers.filter { bp ->
            val bAlias = bp.alias.trim().lowercase(Locale.US)
            bp.directSsid !in knownSsids &&
                knownAliases.none { it == bAlias || (bAlias.length >= 4 && it.startsWith(bAlias)) }
        }
        udpPeers + extraBle
    }

    // 0 = RECEIVED, 1 = SENT
    var historyTab by remember { mutableIntStateOf(0) }
    var prevSentCount by remember { mutableIntStateOf(sentFiles.size) }
    var prevRecvCount by remember { mutableIntStateOf(receivedFiles.size) }

    LaunchedEffect(sentFiles.size) {
        if (sentFiles.size > prevSentCount) historyTab = 1
        prevSentCount = sentFiles.size
    }
    LaunchedEffect(receivedFiles.size) {
        if (receivedFiles.size > prevRecvCount) historyTab = 0
        prevRecvCount = receivedFiles.size
    }

    var showManualDialog by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf("") }

    fun launchBluetoothEnable() {
        runCatching {
            context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }.onFailure {
            runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        }
    }

    fun startOfflineHostNow() {
        if (PermissionHelper.isLocationRequiredForDirect() && !PermissionHelper.isLocationEnabled(context)) {
            Toast.makeText(context, "Turn ON Location (GPS) to start Offline Direct", Toast.LENGTH_LONG).show()
            runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            return
        }
        AppRegistry.directLinkManager.startOfflineHost(context) { err ->
            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
        }
    }

    fun startBleScanNow() {
        if (!PermissionHelper.isBluetoothEnabled(context)) {
            Toast.makeText(context, "Turn ON Bluetooth to discover Offline Direct phones", Toast.LENGTH_SHORT).show()
            launchBluetoothEnable()
            return
        }
        val started = AppRegistry.bleDiscovery.startScanning(context)
        if (started) {
            Toast.makeText(context, "Scanning for nearby Offline Direct phones...", Toast.LENGTH_SHORT).show()
        }
    }

    val directPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val action = pendingDirectAction
        pendingDirectAction = null
        when (action) {
            "HOST" -> {
                if (PermissionHelper.hasDirectHostPermissions(context)) {
                    startOfflineHostNow()
                } else {
                    Toast.makeText(context, "Nearby Wi-Fi / Location permission is required for Offline Direct", Toast.LENGTH_LONG).show()
                }
            }
            "SCAN" -> {
                if (PermissionHelper.hasBleScanPermissions(context)) {
                    startBleScanNow()
                } else {
                    Toast.makeText(context, "Bluetooth scan permission is required to spot Offline Direct phones", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        hasLan = AppRegistry.ensurePhoneShareReady(context)
    }

    fun requestOfflineHost() {
        view.confirmHaptic()
        if (!PermissionHelper.hasAllDirectPairingPermissions(context)) {
            pendingDirectAction = "HOST"
            directPermLauncher.launch(PermissionHelper.requiredDirectPairingPermissions())
            return
        }
        startOfflineHostNow()
    }

    fun requestOfflineScan() {
        view.tickHaptic()
        if (!PermissionHelper.hasBleScanPermissions(context)) {
            pendingDirectAction = "SCAN"
            directPermLauncher.launch(PermissionHelper.requiredDirectPairingPermissions())
            return
        }
        startBleScanNow()
    }

    fun activatePhoneShareAuto() {
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotif) {
            AppRegistry.startRadarOnly(context)
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            hasLan = AppRegistry.ensurePhoneShareReady(context)
        }
    }

    LaunchedEffect(Unit) {
        activatePhoneShareAuto()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasLan = AppRegistry.ensurePhoneShareReady(context)
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
            // Stop BLE scanning when leaving Phone Share to conserve battery (keep active direct hotspot/link alive for file picking)
            AppRegistry.bleDiscovery.stopScanning()
        }
    }

    fun openWifiSettings() {
        runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
    }

    fun handlePeerTap(peer: PeerDevice) {
        if (connectingPeerId != null) return

        // Xender-style 1-tap Offline Direct join for BLE-discovered hotspots (no common Wi-Fi needed!)
        if (peer.isDirectHotspot && peer.ip.isBlank()) {
            view.confirmHaptic()
            connectingPeerId = peer.deviceId
            Toast.makeText(context, "Tap Connect in Android popup for ${peer.alias}...", Toast.LENGTH_LONG).show()
            AppRegistry.directLinkManager.joinDirectHotspot(
                context = context,
                peer = peer,
                onConnected = { resolvedPeer ->
                    connectingPeerId = null
                    hasLan = true
                    handlePeerTap(resolvedPeer)
                },
                onError = { err ->
                    connectingPeerId = null
                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                }
            )
            return
        }

        if (!peer.isReady) {
            view.tickHaptic()
            AppRegistry.udpBeacon.triggerBurst()
            Toast.makeText(
                context,
                "Open Phone File Share on ${peer.alias} so it's ready",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        view.confirmHaptic()
        hasLan = AppRegistry.ensurePhoneShareReady(context)

        if (peer.isTrusted) {
            val batch = AppRegistry.pendingSendFiles.value
            if (batch.isNotEmpty()) {
                AppRegistry.startPeerTransfer(context, peer, batch)
            } else {
                onPickFilesForPeer(peer)
            }
            return
        }

        connectingPeerId = peer.deviceId
        Toast.makeText(context, "Tap ACCEPT on ${peer.alias}...", Toast.LENGTH_SHORT).show()
        scope.launch(Dispatchers.IO) {
            val existingToken = AppRegistry.trustStore.findTrusted(peer.deviceId)?.token
            val res = ChunkedSender.requestOneTapConnect(peer.ip, peer.port, existingToken)
            withContext(Dispatchers.Main) {
                connectingPeerId = null
                res.onSuccess { (id, peerAlias, token) ->
                    AppRegistry.trustStore.saveTrustedPeer(id, peerAlias, token)
                    AppRegistry.chatRelay.ensureDeviceChat(
                        peerKey = "phone_$id",
                        displayName = peerAlias,
                        deviceType = "PHONE",
                        autoSwitch = true
                    )
                    AppRegistry.udpBeacon.refreshTrustBadges()
                    val linkedPeer = peer.copy(
                        deviceId = id,
                        alias = peerAlias,
                        isTrusted = true,
                        isReady = true
                    )
                    view.confirmHaptic()
                    Toast.makeText(context, "Connected two-way with $peerAlias!", Toast.LENGTH_SHORT).show()
                    val queued = AppRegistry.pendingSendFiles.value
                    if (queued.isNotEmpty()) {
                        AppRegistry.startPeerTransfer(context, linkedPeer, queued)
                    } else {
                        onPickFilesForPeer(linkedPeer)
                    }
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Could not connect to ${peer.alias}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val directBlue = Color(0xFF2563EB)

    previewTarget?.let { target ->
        QuickFilePreviewDialog(
            fileName = target.name,
            uri = target.uri,
            mimeType = target.mimeType,
            sizeBytes = target.sizeBytes,
            bucket = target.bucket,
            onDismiss = { previewTarget = null }
        )
    }

    if (showManualDialog) {
        val myIp = AppRegistry.currentLocalIp()
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            shape = CraftShapes.Dialog,
            title = {
                Text(
                    "Direct IP Connect",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "If a campus/office Wi-Fi router blocks auto-discovery, enter the other phone's local IP. They will get an instant ACCEPT popup.",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant
                    )
                    if (myIp.isNotBlank()) {
                        Text(
                            text = "YOUR IP: $myIp",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = colors.primary
                        )
                    }
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text("Other Phone IP (e.g. 192.168.10.35)", fontSize = 11.sp) },
                        singleLine = true,
                        shape = CraftShapes.Input,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    shape = CraftShapes.Button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    onClick = {
                        val cleanIp = manualIp.trim()
                            .removePrefix("http://")
                            .removePrefix("https://")
                            .substringBefore(":")
                            .substringBefore("/")
                        if (cleanIp.isEmpty()) {
                            Toast.makeText(context, "Enter the other phone's IP address", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        view.confirmHaptic()
                        hasLan = AppRegistry.ensurePhoneShareReady(context)
                        showManualDialog = false
                        manualIp = ""
                        Toast.makeText(context, "Sending request to $cleanIp...", Toast.LENGTH_SHORT).show()
                        scope.launch(Dispatchers.IO) {
                            val res = ChunkedSender.requestOneTapConnect(cleanIp, AppRegistry.SERVER_PORT)
                            withContext(Dispatchers.Main) {
                                res.onSuccess { (id, peerAlias, token) ->
                                    AppRegistry.trustStore.saveTrustedPeer(id, peerAlias, token)
                                    AppRegistry.chatRelay.ensureDeviceChat(
                                        peerKey = "phone_$id",
                                        displayName = peerAlias,
                                        deviceType = "PHONE",
                                        autoSwitch = true
                                    )
                                    val manualPeer = PeerDevice(
                                        deviceId = id,
                                        alias = peerAlias,
                                        ip = cleanIp,
                                        port = AppRegistry.SERVER_PORT,
                                        lastSeenMs = System.currentTimeMillis(),
                                        isTrusted = true,
                                        isReady = true
                                    )
                                    AppRegistry.udpBeacon.addManualPeer(manualPeer)
                                    Toast.makeText(context, "Connected two-way with $peerAlias!", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        err.message ?: "Could not reach $cleanIp. Verify same Wi-Fi or Offline Direct.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                ) {
                    Text("CONNECT", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text("CANCEL", fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    Scaffold(containerColor = colors.background) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .tactileClickable(pressedScale = 0.90f, onClick = onOpenDrawer)
                            .background(colors.surface, CraftShapes.Button)
                            .border(1.dp, colors.outline, CraftShapes.Button)
                            .padding(8.dp)
                    ) {
                        Icon(CraftIcons.Menu, contentDescription = "Menu", tint = colors.onSurface, modifier = Modifier.size(18.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveStatusDot(isLive = serverState.isRunning || directState.isHosting, size = 8.dp)
                        Spacer(Modifier.size(4.dp))
                        GravitonTitle("Phone Share")
                    }
                }

                Box(
                    modifier = Modifier
                        .tactileClickable(pressedScale = 0.90f) {
                            hasLan = AppRegistry.ensurePhoneShareReady(context)
                            AppRegistry.udpBeacon.triggerBurst()
                            if (PermissionHelper.hasBleScanPermissions(context) && PermissionHelper.isBluetoothEnabled(context)) {
                                AppRegistry.bleDiscovery.startScanning(context)
                            }
                            Toast.makeText(context, "Refreshing nearby phones...", Toast.LENGTH_SHORT).show()
                        }
                        .background(colors.surface, CraftShapes.Button)
                        .border(1.dp, colors.outline, CraftShapes.Button)
                        .padding(8.dp)
                ) {
                    Icon(CraftIcons.Refresh, contentDescription = "Rescan", tint = colors.onSurface, modifier = Modifier.size(16.dp))
                }
            }

            // Unified Animated Radar (Wi-Fi + Offline Direct BLE phones)
            DotMatrixRadar(
                isScanning = isScanning || serverState.isRunning,
                peerCount = peers.size,
                alias = alias,
                peers = peers,
                connectingPeerId = connectingPeerId,
                isHostingDirect = directState.isHosting,
                isBleScanning = isBleScanning,
                onPeerClick = ::handlePeerTap
            )

            // Xender-Style Auto-Connect (No Common Wi-Fi Needed) Control Card
            Surface(
                color = colors.surface,
                shape = CraftShapes.Card,
                border = BorderStroke(
                    1.2.dp,
                    when {
                        directState.isHosting || directState.connectedDirectIp.isNotEmpty() -> directBlue.copy(alpha = 0.7f)
                        !hasLan -> colors.primary.copy(alpha = 0.6f)
                        else -> colors.outline
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                directState.isHosting -> "OFFLINE DIRECT HOST ACTIVE"
                                directState.connectedDirectIp.isNotEmpty() -> "OFFLINE DIRECT LINKED"
                                else -> "NO COMMON WI-FI? AUTO-PAIR DIRECT"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = if (directState.isHosting || directState.connectedDirectIp.isNotEmpty()) directBlue else colors.primary
                        )
                        if (isBleScanning && !directState.isHosting) {
                            Text(
                                text = "BLE LIVE",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                color = directBlue,
                                modifier = Modifier
                                    .background(directBlue.copy(alpha = 0.12f), CraftShapes.Pill)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    when {
                        directState.isHosting -> {
                            Text(
                                text = directState.statusText.ifBlank { "Other phone opens Phone Share -> taps your phone on radar -> taps Connect." },
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                                lineHeight = 17.sp
                            )
                            if (directState.ssid.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.background, CraftShapes.InnerCard)
                                        .border(1.dp, colors.outline, CraftShapes.InnerCard)
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "HOTSPOT: ${directState.ssid}",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.5.sp,
                                            color = colors.onSurface
                                        )
                                        Text(
                                            text = "PASS: ${directState.passphrase}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                    if (!directState.bleAdvertising) {
                                        Text(
                                            text = "ENABLE BT",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.5.sp,
                                            color = directBlue,
                                            modifier = Modifier
                                                .tactileClickable { launchBluetoothEnable() }
                                                .background(directBlue.copy(alpha = 0.12f), CraftShapes.Pill)
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    view.confirmHaptic()
                                    AppRegistry.directLinkManager.stopHostOnly()
                                },
                                shape = CraftShapes.Button,
                                border = BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "STOP OFFLINE DIRECT",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                    color = Color(0xFFDC2626)
                                )
                            }
                        }

                        directState.connectedDirectIp.isNotEmpty() -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = directState.statusText.ifBlank { "Connected directly (${directState.connectedDirectIp})" },
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "DISCONNECT",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = Color(0xFFDC2626),
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .tactileClickable {
                                            view.confirmHaptic()
                                            AppRegistry.directLinkManager.disconnectDirectClient(context)
                                        }
                                        .background(Color(0xFFDC2626).copy(alpha = 0.10f), CraftShapes.Pill)
                                        .border(1.dp, Color(0xFFDC2626).copy(alpha = 0.45f), CraftShapes.Pill)
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        else -> {
                            Text(
                                text = "Tap RECEIVE OFFLINE on Phone 1 — Phone 2 spots it automatically on the radar and joins in 1 tap (0 KB data).",
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                                lineHeight = 17.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { requestOfflineHost() },
                                    shape = CraftShapes.Button,
                                    colors = ButtonDefaults.buttonColors(containerColor = directBlue),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1.15f)
                                ) {
                                    Text(
                                        "RECEIVE OFFLINE",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (!isBleScanning) requestOfflineScan() else openWifiSettings()
                                    },
                                    shape = CraftShapes.Button,
                                    border = BorderStroke(1.dp, colors.outline),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(0.85f)
                                ) {
                                    Text(
                                        text = if (!isBleScanning) "SCAN OFFLINE" else "WI-FI",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live Two-Way Status Pill Bar
            if (serverState.isRunning) {
                Surface(
                    color = colors.surface,
                    shape = CraftShapes.Card,
                    border = BorderStroke(1.dp, colors.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "TWO-WAY READY · 0 KB DATA",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                color = Color(0xFF16A34A)
                            )
                            Text(
                                text = "IP ${serverState.url.removePrefix("http://")} · Auto-discoverable",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "STOP",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = colors.onSurface,
                            modifier = Modifier
                                .tactileClickable(pressedScale = 0.92f) {
                                    view.confirmHaptic()
                                    AppRegistry.directLinkManager.stopAll(context)
                                    AppRegistry.stopPcLink(context)
                                }
                                .background(colors.background, CraftShapes.Pill)
                                .border(1.dp, colors.outline, CraftShapes.Pill)
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Queued Files Banner (when coming from Smart Files)
            AnimatedVisibility(
                visible = pendingFiles.isNotEmpty(),
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(140)) + shrinkVertically()
            ) {
                Surface(
                    color = colors.surfaceVariant,
                    shape = CraftShapes.Card,
                    border = BorderStroke(1.5.dp, colors.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "READY TO BEAM: ${pendingFiles.size} FILE(S)",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = colors.primary
                            )
                            Text(
                                text = "Tap a phone on the radar above to send instantly",
                                fontSize = 11.5.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "CLEAR",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .tactileClickable { AppRegistry.setPendingSendFiles(emptyList()) }
                                .background(colors.surface, CraftShapes.Pill)
                                .border(1.dp, colors.outline, CraftShapes.Pill)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Nearby Phones Quick Action List
            AnimatedVisibility(
                visible = peers.isNotEmpty(),
                enter = fadeIn(tween(200)) + expandVertically(),
                exit = fadeOut(tween(150)) + shrinkVertically()
            ) {
                Surface(
                    color = colors.surface,
                    shape = CraftShapes.Card,
                    border = BorderStroke(1.dp, colors.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "NEARBY PHONES (${peers.size})",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = colors.onSurfaceVariant
                        )
                        peers.forEach { peer ->
                            val isConnecting = connectingPeerId == peer.deviceId
                            val isBleOnly = peer.isDirectHotspot && peer.ip.isBlank()
                            val connected = peer.isTrusted && peer.isReady && !isBleOnly
                            val accent = when {
                                connected -> Color(0xFF16A34A)
                                isBleOnly -> directBlue
                                else -> colors.primary
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tactileClickable(pressedScale = 0.98f) { handlePeerTap(peer) }
                                    .background(colors.background, CraftShapes.InnerCard)
                                    .border(
                                        1.dp,
                                        if (connected || isBleOnly) accent.copy(alpha = 0.55f) else colors.outline,
                                        CraftShapes.InnerCard
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .background(accent.copy(alpha = 0.12f), CraftShapes.Button)
                                        .border(1.dp, accent.copy(alpha = 0.35f), CraftShapes.Button),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = CraftIcons.Phone,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = peer.alias,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = when {
                                            isBleOnly -> "Offline Direct · No Wi-Fi needed"
                                            connected -> "${peer.ip} · Connected two-way"
                                            else -> peer.ip
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                Button(
                                    enabled = !isConnecting,
                                    onClick = { handlePeerTap(peer) },
                                    shape = CraftShapes.Pill,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = when {
                                            isBleOnly -> directBlue
                                            connected -> colors.primary
                                            else -> colors.secondary
                                        }
                                    ),
                                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = when {
                                            isConnecting && isBleOnly -> "JOINING..."
                                            isConnecting -> "ASKING..."
                                            !peer.isReady -> "STANDBY"
                                            isBleOnly -> "JOIN DIRECT"
                                            connected && pendingFiles.isNotEmpty() -> "SEND (${pendingFiles.size})"
                                            connected -> "SEND FILES"
                                            else -> "CONNECT"
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    view.tickHaptic()
                    onOpenPicker()
                },
                shape = CraftShapes.Button,
                border = BorderStroke(1.dp, colors.onSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(CraftIcons.Folder, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                Text("PICK FILES / APKS TO SEND", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            // Animated RECEIVED | SENT History Card
            Surface(
                color = colors.surface,
                shape = CraftShapes.Card,
                border = BorderStroke(1.dp, colors.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.background, CraftShapes.Pill)
                            .border(1.dp, colors.outline, CraftShapes.Pill)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HistorySegmentTab(
                            label = "RECEIVED (${receivedFiles.size})",
                            selected = historyTab == 0,
                            activeColor = Color(0xFF16A34A),
                            modifier = Modifier.weight(1f),
                            onClick = { historyTab = 0 }
                        )
                        HistorySegmentTab(
                            label = "SENT (${sentFiles.size})",
                            selected = historyTab == 1,
                            activeColor = colors.primary,
                            modifier = Modifier.weight(1f),
                            onClick = { historyTab = 1 }
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    AnimatedContent(
                        targetState = historyTab,
                        transitionSpec = {
                            val forward = targetState > initialState
                            val slideSpec = spring<IntOffset>(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            val enter = fadeIn(tween(190)) + slideInHorizontally(slideSpec) { w ->
                                if (forward) w / 6 else -w / 6
                            }
                            val exit = fadeOut(tween(130)) + slideOutHorizontally(slideSpec) { w ->
                                if (forward) -w / 6 else w / 6
                            }
                            enter togetherWith exit
                        },
                        label = "historyTabContent"
                    ) { tab ->
                        if (tab == 0) {
                            if (receivedFiles.isEmpty()) {
                                Text(
                                    text = "Files received from nearby phones or PC Link appear right here for 1-tap preview or opening.",
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    receivedFiles.take(10).forEach { item ->
                                        val fromLabel = if (item.senderAlias.isNotBlank()) "From ${item.senderAlias} · " else ""
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tactileClickable(pressedScale = 0.985f) {
                                                    val uri = item.uri ?: return@tactileClickable
                                                    if (item.mimeType.startsWith("video/")) {
                                                        openFileExternal(context, uri, item.mimeType)
                                                    } else {
                                                        previewTarget = TransferPreviewTarget(
                                                            name = item.name,
                                                            uri = uri,
                                                            mimeType = item.mimeType,
                                                            sizeBytes = item.sizeBytes,
                                                            bucket = "Downloads/GravitonDrop"
                                                        )
                                                    }
                                                }
                                                .background(colors.background, CraftShapes.InnerCard)
                                                .border(1.dp, colors.outline, CraftShapes.InnerCard)
                                                .padding(9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            FileThumbnailBox(
                                                cacheKey = "ps_recv_${item.id}",
                                                fileName = item.name,
                                                mimeType = item.mimeType,
                                                uri = item.uri,
                                                size = 40.dp
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = item.name,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "$fromLabel${AppRegistry.formatBytes(item.sizeBytes)} · ${item.timestamp}",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 9.5.sp,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = "OPEN",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF16A34A),
                                                modifier = Modifier
                                                    .background(Color(0xFF16A34A).copy(alpha = 0.12f), CraftShapes.Pill)
                                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            if (sentFiles.isEmpty()) {
                                Text(
                                    text = "Files you send to nearby phones appear right here with recipient details and 1-tap preview.",
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    sentFiles.take(10).forEach { item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tactileClickable(pressedScale = 0.985f) {
                                                    if (item.mimeType.startsWith("video/")) {
                                                        openFileExternal(context, item.uri, item.mimeType)
                                                    } else {
                                                        previewTarget = TransferPreviewTarget(
                                                            name = item.name,
                                                            uri = item.uri,
                                                            mimeType = item.mimeType,
                                                            sizeBytes = item.sizeBytes,
                                                            bucket = "Sent to ${item.peerAlias}"
                                                        )
                                                    }
                                                }
                                                .background(colors.background, CraftShapes.InnerCard)
                                                .border(1.dp, colors.outline, CraftShapes.InnerCard)
                                                .padding(9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            FileThumbnailBox(
                                                cacheKey = "ps_sent_${item.id}",
                                                fileName = item.name,
                                                mimeType = item.mimeType,
                                                uri = item.uri,
                                                size = 40.dp
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = item.name,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "To ${item.peerAlias} · ${AppRegistry.formatBytes(item.sizeBytes)} · ${item.timestamp}",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 9.5.sp,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = "SENT",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = colors.primary,
                                                modifier = Modifier
                                                    .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Pill)
                                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "Direct IP fallback",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = colors.primary,
                    modifier = Modifier.clickable {
                        view.tickHaptic()
                        showManualDialog = true
                    }
                )
            }
        }
    }
}

@Composable
private fun HistorySegmentTab(
    label: String,
    selected: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) activeColor else Color.Transparent,
        animationSpec = tween(190),
        label = "histTabBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) Color.White else colors.onSurfaceVariant,
        animationSpec = tween(190),
        label = "histTabFg"
    )
    Box(
        modifier = modifier
            .tactileClickable(pressedScale = 0.95f, onClick = onClick)
            .background(bg, CraftShapes.Pill)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            color = fg,
            maxLines = 1
        )
    }
}