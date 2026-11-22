package com.beamlocal.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.ReceivedFileItem
import com.beamlocal.app.features.transfer.ChunkedSender
import com.beamlocal.app.ui.components.CraftIcons
import com.beamlocal.app.ui.components.DotMatrixRadar
import com.beamlocal.app.ui.components.FileThumbnailBox
import com.beamlocal.app.ui.components.QuickImagePreviewDialog
import com.beamlocal.app.ui.components.openFileExternal
import com.beamlocal.app.ui.theme.GravitonTitle
import com.beamlocal.app.ui.theme.LiveStatusDot
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import com.beamlocal.app.ui.theme.tickHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    onOpenDrawer: () -> Unit,
    onOpenPicker: () -> Unit,
    onPickFilesForPeer: (PeerDevice) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val serverState by AppRegistry.serverState.collectAsState()
    val peers by AppRegistry.udpBeacon.peers.collectAsState()
    val isScanning by AppRegistry.udpBeacon.isScanning.collectAsState()
    val alias by AppRegistry.trustStore.deviceAlias.collectAsState()
    val pendingFiles by AppRegistry.pendingSendFiles.collectAsState()
    val receivedFiles by AppRegistry.receivedFiles.collectAsState()

    val inlinePins = remember { mutableStateMapOf<String, String>() }
    var pairingDeviceId by remember { mutableStateOf<String?>(null) }
    var previewItem by remember { mutableStateOf<ReceivedFileItem?>(null) }

    var showManualDialog by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf("") }
    var manualPin by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        AppRegistry.startRadarOnly(context)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { AppRegistry.startPcLink(context) }

    fun startScanAndReceive() {
        view.confirmHaptic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            AppRegistry.startPcLink(context)
        }
        AppRegistry.udpBeacon.triggerBurst()
    }

    // Automatically turns on this phone's receiver server when pairing or sharing so both phones stay two-way ready
    fun ensureTwoWayServerActive() {
        if (!AppRegistry.serverState.value.isRunning) {
            AppRegistry.startPcLink(context)
        }
        AppRegistry.udpBeacon.triggerBurst()
    }

    fun handleShareTap(peer: PeerDevice) {
        if (!peer.isReady) {
            view.tickHaptic()
            Toast.makeText(
                context,
                "Tap START SCAN on ${peer.alias} first so it can receive files",
                Toast.LENGTH_LONG
            ).show()
            AppRegistry.udpBeacon.triggerBurst()
            return
        }
        view.confirmHaptic()
        ensureTwoWayServerActive()
        val batch = AppRegistry.pendingSendFiles.value
        if (batch.isNotEmpty()) {
            AppRegistry.startPeerTransfer(context, peer, batch)
        } else {
            onPickFilesForPeer(peer)
        }
    }

    fun pairInline(peer: PeerDevice, enteredPin: String) {
        if (!peer.isReady) {
            view.tickHaptic()
            Toast.makeText(
                context,
                "Tap START SCAN on ${peer.alias} first to get its 4-digit PIN",
                Toast.LENGTH_LONG
            ).show()
            AppRegistry.udpBeacon.triggerBurst()
            return
        }
        if (enteredPin.length != 4) {
            view.tickHaptic()
            Toast.makeText(context, "Enter the 4-digit PIN shown on ${peer.alias}", Toast.LENGTH_SHORT).show()
            return
        }
        view.confirmHaptic()
        ensureTwoWayServerActive()
        pairingDeviceId = peer.deviceId
        scope.launch(Dispatchers.IO) {
            val res = ChunkedSender.pairWithPeer(peer.ip, peer.port, enteredPin, true)
            withContext(Dispatchers.Main) {
                pairingDeviceId = null
                res.onSuccess { (id, peerAlias, token) ->
                    inlinePins.remove(peer.deviceId)
                    if (token.isNotEmpty()) {
                        AppRegistry.trustStore.saveTrustedPeer(id, peerAlias, token)
                        AppRegistry.udpBeacon.refreshTrustBadges()
                    }
                    ensureTwoWayServerActive()
                    val updatedPeer = peer.copy(deviceId = id, alias = peerAlias, isTrusted = true, isReady = true)
                    view.confirmHaptic()
                    Toast.makeText(context, "Paired two-way with $peerAlias!", Toast.LENGTH_SHORT).show()
                    val queued = AppRegistry.pendingSendFiles.value
                    if (queued.isNotEmpty()) {
                        AppRegistry.startPeerTransfer(context, updatedPeer, queued)
                    }
                }.onFailure {
                    Toast.makeText(context, it.message ?: "Wrong PIN or phone offline", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val sharp = RoundedCornerShape(4.dp)

    previewItem?.let { item ->
        val uri = item.uri
        if (uri != null) {
            QuickImagePreviewDialog(
                fileName = item.name,
                uri = uri,
                mimeType = item.mimeType,
                onDismiss = { previewItem = null }
            )
        }
    }

    if (showManualDialog) {
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = {
                Text("Manual IP Fallback", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Both phones must be on the SAME Wi-Fi or Hotspot (not 4G/5G cellular data). Enter the other phone's IP and PIN:",
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text("Phone IP (e.g. 192.168.10.35)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = manualPin,
                        onValueChange = { if (it.length <= 4) manualPin = it.filter(Char::isDigit) },
                        label = { Text("4-Digit PIN", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleanIp = manualIp.trim()
                            .removePrefix("http://")
                            .removePrefix("https://")
                            .substringBefore(":")
                            .substringBefore("/")
                        val cleanPin = manualPin.trim()
                        if (cleanIp.isEmpty() || cleanPin.length != 4) {
                            Toast.makeText(context, "Enter both IP address and 4-digit PIN", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        view.confirmHaptic()
                        ensureTwoWayServerActive()
                        showManualDialog = false
                        manualIp = ""
                        manualPin = ""
                        scope.launch(Dispatchers.IO) {
                            val res = ChunkedSender.pairWithPeer(cleanIp, 8080, cleanPin, true)
                            withContext(Dispatchers.Main) {
                                res.onSuccess { (id, peerAlias, token) ->
                                    if (token.isNotEmpty()) {
                                        AppRegistry.trustStore.saveTrustedPeer(id, peerAlias, token)
                                    }
                                    val manualPeer = PeerDevice(
                                        deviceId = id,
                                        alias = peerAlias,
                                        ip = cleanIp,
                                        port = 8080,
                                        lastSeenMs = System.currentTimeMillis(),
                                        isTrusted = true,
                                        isReady = true
                                    )
                                    AppRegistry.udpBeacon.addManualPeer(manualPeer)
                                    ensureTwoWayServerActive()
                                    Toast.makeText(context, "Connected two-way with $peerAlias!", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(
                                        context,
                                        "Could not reach $cleanIp. Tap START SCAN on that phone and verify same Wi-Fi/Hotspot.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                ) {
                    Text("CONNECT", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.primary)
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
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                            .tactileClickable(pressedScale = 0.92f, onClick = onOpenDrawer)
                            .background(colors.surface, sharp)
                            .border(1.dp, colors.outline, sharp)
                            .padding(7.dp)
                    ) {
                        Icon(CraftIcons.Menu, contentDescription = "Menu", tint = colors.onSurface, modifier = Modifier.size(18.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveStatusDot(isLive = serverState.isRunning, size = 8.dp)
                        Spacer(Modifier.size(4.dp))
                        GravitonTitle("Phone Share")
                    }
                }

                Box(
                    modifier = Modifier
                        .tactileClickable(pressedScale = 0.92f) {
                            AppRegistry.udpBeacon.triggerBurst()
                            Toast.makeText(context, "Scanning nearby phones...", Toast.LENGTH_SHORT).show()
                        }
                        .background(colors.surface, sharp)
                        .border(1.dp, colors.outline, sharp)
                        .padding(7.dp)
                ) {
                    Icon(CraftIcons.Refresh, contentDescription = "Rescan", tint = colors.onSurface, modifier = Modifier.size(16.dp))
                }
            }

            // Interactive Scanning & Nearby Devices Box
            if (peers.isEmpty()) {
                DotMatrixRadar(
                    isScanning = isScanning || serverState.isRunning,
                    peerCount = 0,
                    alias = alias
                )
            } else {
                Surface(
                    color = colors.surface,
                    shape = sharp,
                    border = BorderStroke(1.5.dp, colors.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "NEARBY PHONES FOUND (${peers.size})",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = colors.primary
                            )
                            Text(
                                text = alias,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        peers.forEach { peer ->
                            val pinDraft = inlinePins[peer.deviceId] ?: ""
                            val isPairing = pairingDeviceId == peer.deviceId

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.background, sharp)
                                    .border(
                                        1.dp,
                                        if (peer.isReady && peer.isTrusted) colors.primary else colors.outline,
                                        sharp
                                    )
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            CraftIcons.Phone,
                                            contentDescription = null,
                                            tint = if (peer.isReady) colors.primary else colors.onSurfaceVariant,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Column {
                                            Text(
                                                text = peer.alias,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = peer.ip,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = colors.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (!peer.isReady) {
                                        Text(
                                            text = "STANDBY",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.5.sp,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier
                                                .border(1.dp, colors.outline, sharp)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    } else if (peer.isTrusted) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(CraftIcons.Shield, contentDescription = "Paired", tint = colors.primary, modifier = Modifier.size(14.dp))
                                            Text(
                                                text = "PAIRED",
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                color = colors.primary
                                            )
                                        }
                                    }
                                }

                                if (!peer.isReady) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tactileClickable(pressedScale = 0.985f) {
                                                AppRegistry.udpBeacon.triggerBurst()
                                                Toast.makeText(
                                                    context,
                                                    "Tap ENABLE RECEIVING or START SCAN on ${peer.alias}",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                            .background(colors.surface, sharp)
                                            .border(1.dp, colors.outline, sharp)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Tap START SCAN / ENABLE RECEIVING on ${peer.alias}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.5.sp,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "REFRESH",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            color = colors.primary,
                                            modifier = Modifier.padding(start = 8.dp)
                                        )
                                    }
                                } else if (peer.isTrusted) {
                                    Button(
                                        onClick = { handleShareTap(peer) },
                                        shape = sharp,
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                        contentPadding = PaddingValues(vertical = 8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(CraftIcons.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (pendingFiles.isNotEmpty()) {
                                                "SEND ${pendingFiles.size} FILE(S) NOW"
                                            } else {
                                                "SHARE FILES WITH THIS PHONE"
                                            },
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .background(colors.surface, sharp)
                                                .border(1.dp, colors.outline, sharp)
                                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                        ) {
                                            if (pinDraft.isEmpty()) {
                                                Text(
                                                    text = "Enter 4-digit PIN from other phone",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.5.sp,
                                                    color = colors.onSurfaceVariant
                                                )
                                            }
                                            BasicTextField(
                                                value = pinDraft,
                                                onValueChange = { txt ->
                                                    inlinePins[peer.deviceId] = txt.filter(Char::isDigit).take(4)
                                                },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                textStyle = TextStyle(
                                                    color = colors.onSurface,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    letterSpacing = 2.sp
                                                ),
                                                cursorBrush = SolidColor(colors.primary),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        Button(
                                            enabled = !isPairing,
                                            onClick = { pairInline(peer, pinDraft) },
                                            shape = sharp,
                                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
                                        ) {
                                            Text(
                                                text = if (isPairing) "..." else "PAIR",
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Unified SCAN / Two-Way Receiver Button + Prominent PIN
            Surface(
                color = colors.surface,
                shape = sharp,
                border = BorderStroke(1.dp, if (serverState.isRunning) colors.primary else colors.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (serverState.isRunning) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    view.confirmHaptic()
                                    AppRegistry.udpBeacon.triggerBurst()
                                    Toast.makeText(context, "Refreshing nearby scan...", Toast.LENGTH_SHORT).show()
                                },
                                shape = sharp,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("SCAN AGAIN", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    view.confirmHaptic()
                                    AppRegistry.stopPcLink(context)
                                },
                                shape = sharp,
                                border = BorderStroke(1.dp, colors.onSurface)
                            ) {
                                Text("STOP", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.background, sharp)
                                .border(1.dp, colors.outline, sharp)
                                .padding(vertical = 8.dp, horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "YOUR PAIRING PIN",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = colors.onSurfaceVariant,
                                    letterSpacing = 1.sp
                                )
                                Text(
                                    text = serverState.pin,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 28.sp,
                                    letterSpacing = 6.sp,
                                    color = colors.primary
                                )
                                Text(
                                    text = serverState.url.removePrefix("http://"),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Button(
                            onClick = { startScanAndReceive() },
                            shape = sharp,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (peers.isNotEmpty()) "ENABLE RECEIVING (TWO-WAY)" else "START SCAN",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (peers.isNotEmpty()) {
                                "You can send now — tap above so nearby phones can also send files back to you"
                            } else {
                                "Connect both phones to the same Wi-Fi or Hotspot (0 KB mobile data)"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }

            if (pendingFiles.isNotEmpty()) {
                Surface(
                    color = colors.surfaceVariant,
                    shape = sharp,
                    border = BorderStroke(1.dp, colors.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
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
                                text = "Tap SEND inside the phone card above",
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "CLEAR",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                view.tickHaptic()
                                AppRegistry.setPendingSendFiles(emptyList())
                            }
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    view.tickHaptic()
                    onOpenPicker()
                },
                shape = sharp,
                border = BorderStroke(1.dp, colors.onSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(CraftIcons.Folder, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(15.dp))
                Spacer(Modifier.size(6.dp))
                Text("PICK FILES / APKS TO SEND", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            // Received Files Shown Right Inside Phone Share
            Surface(
                color = colors.surface,
                shape = sharp,
                border = BorderStroke(1.dp, colors.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "RECEIVED FILES (${receivedFiles.size})",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    if (receivedFiles.isEmpty()) {
                        Text(
                            text = "Files received from nearby phones appear right here for 1-tap opening.",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            receivedFiles.take(8).forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tactileClickable(pressedScale = 0.985f) {
                                            val uri = item.uri ?: return@tactileClickable
                                            if (item.mimeType.startsWith("image/")) {
                                                previewItem = item
                                            } else {
                                                openFileExternal(context, uri, item.mimeType)
                                            }
                                        }
                                        .background(colors.background, sharp)
                                        .border(1.dp, colors.outline, sharp)
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    FileThumbnailBox(
                                        cacheKey = "ps_recv_${item.id}",
                                        fileName = item.name,
                                        mimeType = item.mimeType,
                                        uri = item.uri,
                                        size = 38.dp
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
                                            text = "${AppRegistry.formatBytes(item.sizeBytes)} · ${item.timestamp}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "OPEN",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.primary
                                    )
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
                    text = "Manual IP fallback",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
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