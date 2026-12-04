package com.beamlocal.app.ui.screens

import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.beamlocal.app.R
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.ChatRetention
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.features.quicktile.ReceiveTileService
import com.beamlocal.app.features.transfer.AutoBackupMode
import com.beamlocal.app.features.transfer.ChatBackupManager
import com.beamlocal.app.ui.components.CraftIcons
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.GravitonTitle
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import com.beamlocal.app.ui.theme.tickHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SUPPORT_EMAIL = "gravitonusarch@gmail.com"

@Composable
fun SettingsScreen(onOpenDrawer: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = context as? LifecycleOwner
    val scope = rememberCoroutineScope()

    val appVersionName = remember {
        runCatching {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pi.versionName ?: "1.4.0"
        }.getOrDefault("1.4.0")
    }

    val deviceId by AppRegistry.trustStore.deviceId.collectAsState()
    val savedAlias by AppRegistry.trustStore.deviceAlias.collectAsState()
    val darkGraphite by AppRegistry.trustStore.useDarkGraphite.collectAsState()
    val startOnPcLink by AppRegistry.trustStore.startOnPcLink.collectAsState()
    val autoStartPcLink by AppRegistry.trustStore.autoStartPcLink.collectAsState()
    val autoHideUrl by AppRegistry.trustStore.autoHideUrlOnConnect.collectAsState()
    val shareWhatsAppToPc by AppRegistry.trustStore.shareWhatsAppToPc.collectAsState()
    val chatWallpaper by AppRegistry.trustStore.chatWallpaper.collectAsState()
    val trustedPeers by AppRegistry.trustStore.trustedPeers.collectAsState()
    val trustedBrowsers by AppRegistry.trustStore.trustedBrowsers.collectAsState()
    val retention by AppRegistry.chatRelay.retention.collectAsState()
    val chats by AppRegistry.chatRelay.chats.collectAsState()

    val backupMode by ChatBackupManager.mode.collectAsState()
    val lastBackupMs by ChatBackupManager.lastBackupMs.collectAsState()
    val detectedBackups by ChatBackupManager.detectedBackups.collectAsState()
    val backupWorking by ChatBackupManager.isWorking.collectAsState()

    var aliasDraft by remember(savedAlias) { mutableStateOf(savedAlias) }
    var aliasSavedFlash by remember { mutableStateOf(false) }
    var emailCopiedFlash by remember { mutableStateOf(false) }
    var sharingApk by remember { mutableStateOf(false) }
    var showRetDropdown by remember { mutableStateOf(false) }
    var hasAllFiles by remember { mutableStateOf(PermissionHelper.hasAllFilesAccess(context)) }

    var feedbackType by remember { mutableStateOf("IDEA") }
    var feedbackText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        ChatBackupManager.refreshDetectedBackups(context)
    }
    LaunchedEffect(aliasSavedFlash) {
        if (aliasSavedFlash) { delay(1300L); aliasSavedFlash = false }
    }
    LaunchedEffect(emailCopiedFlash) {
        if (emailCopiedFlash) { delay(1300L); emailCopiedFlash = false }
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        ChatBackupManager.refreshDetectedBackups(context)
    }

    val saveDriveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val json = AppRegistry.chatRelay.exportBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Cannot write selected file")
                }
                withContext(Dispatchers.Main) {
                    res.onSuccess {
                        Toast.makeText(context, "Backup saved cleanly!", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(context, "Backup failed: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    val restoreDriveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Cannot read selected file")
                    AppRegistry.chatRelay.importBackupJson(raw)
                }
                withContext(Dispatchers.Main) {
                    res.onSuccess { stats ->
                        Toast.makeText(
                            context,
                            "Restored ${stats.chatsCount} chat(s) (+${stats.addedMessages} msgs)",
                            Toast.LENGTH_LONG
                        ).show()
                    }.onFailure {
                        Toast.makeText(context, "Restore failed: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    val colors = MaterialTheme.colorScheme
    val fmtTime = remember { SimpleDateFormat("MMM dd · HH:mm", Locale.getDefault()) }

    fun requestQuickTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = context.getSystemService(StatusBarManager::class.java)
            if (sbm != null) {
                sbm.requestAddTileService(
                    ComponentName(context, ReceiveTileService::class.java),
                    "Graviton Drop",
                    android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_launcher_foreground),
                    context.mainExecutor
                ) { result ->
                    val msg = when (result) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Graviton Drop tile added!"
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Tile is already in Quick Settings"
                        else -> "Tile not added"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                return
            }
        }
        Toast.makeText(context, "Swipe down Quick Settings -> Edit -> drag Graviton Drop tile", Toast.LENGTH_LONG).show()
    }

    fun shareOfflineApk() {
        if (sharingApk) return
        view.confirmHaptic()
        sharingApk = true
        scope.launch {
            val exportFileName = "GravitonDrop-v$appVersionName.apk"
            val apkUri = withContext(Dispatchers.IO) {
                runCatching {
                    val srcPath = context.applicationInfo.sourceDir
                    val srcFile = File(srcPath)
                    val exportDir = File(context.cacheDir, "shared_export").apply { mkdirs() }
                    val outFile = File(exportDir, exportFileName)
                    FileInputStream(srcFile).use { ins ->
                        FileOutputStream(outFile).use { out -> ins.copyTo(out) }
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                }.getOrNull()
            }
            sharingApk = false
            if (apkUri == null) {
                Toast.makeText(context, "Could not prepare APK for sharing", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, apkUri)
                clipData = ClipData.newRawUri(exportFileName, apkUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching {
                context.startActivity(Intent.createChooser(intent, "Share Graviton Drop APK"))
            }.onFailure {
                Toast.makeText(context, "No app available to share APK", Toast.LENGTH_SHORT).show()
            }
        }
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
                    GravitonTitle("Settings")
                }
                Text(
                    text = "v$appVersionName",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier
                        .background(colors.surface, CraftShapes.Pill)
                        .border(1.dp, colors.outline, CraftShapes.Pill)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            // 1. Share Graviton Drop (Offline APK Only)
            SettingsCard(
                icon = CraftIcons.Share,
                title = "Share Graviton Drop",
                badgeText = "OFFLINE",
                badgePositive = true
            ) {
                Text(
                    text = "Send the offline APK directly to family & friends.",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = !sharingApk,
                    onClick = { shareOfflineApk() },
                    shape = CraftShapes.Button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(CraftIcons.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (sharingApk) "PREPARING..." else "SHARE APK",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            // 2. Device Identity
            SettingsCard(
                icon = CraftIcons.Phone,
                title = "Device Identity",
                badgeText = "ID $deviceId"
            ) {
                Text(
                    text = "This name appears to nearby phones and in your laptop browser.",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = aliasDraft,
                        onValueChange = { if (it.length <= 36) aliasDraft = it },
                        singleLine = true,
                        shape = CraftShapes.Input,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (aliasDraft.isNotBlank()) {
                                view.confirmHaptic()
                                AppRegistry.trustStore.setAlias(aliasDraft)
                                AppRegistry.udpBeacon.triggerBurst()
                                aliasSavedFlash = true
                            }
                        },
                        shape = CraftShapes.Button,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (aliasSavedFlash) Color(0xFF16A34A) else colors.primary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp)
                    ) {
                        Text(
                            text = if (aliasSavedFlash) "SAVED" else "SAVE",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // 3. Appearance & PC Link Behavior
            SettingsCard(icon = CraftIcons.Sun, title = "Appearance & PC Link") {
                SettingsToggleRow(
                    title = "Dark Theme (Matte Graphite)",
                    subtitle = if (darkGraphite) "Matte Graphite + Amber active" else "Warm Paper Daylight active",
                    checked = darkGraphite,
                    onCheckedChange = {
                        view.confirmHaptic()
                        AppRegistry.trustStore.setDarkGraphite(it)
                    }
                )
                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 8.dp))
                SettingsToggleRow(
                    title = "Auto-Start PC Link on App Open",
                    subtitle = if (autoStartPcLink) {
                        "Starts automatically on Wi-Fi / Hotspot and auto-recovers after drops"
                    } else {
                        "Manual only — tap START inside PC Link"
                    },
                    checked = autoStartPcLink,
                    onCheckedChange = {
                        view.confirmHaptic()
                        AppRegistry.trustStore.setAutoStartPcLink(it)
                    }
                )
                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 8.dp))
                SettingsToggleRow(
                    title = "Auto-Hide URL & PIN When Connected",
                    subtitle = "Keeps chat spacious while typing; tap PIN anytime to show",
                    checked = autoHideUrl,
                    onCheckedChange = {
                        view.tickHaptic()
                        AppRegistry.trustStore.setAutoHideUrlOnConnect(it)
                    }
                )
                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 8.dp))
                SettingsToggleRow(
                    title = "WhatsApp Media Bridge (PC Link)",
                    subtitle = if (shareWhatsAppToPc) {
                        "ON — Laptop browser can pull recent WhatsApp Docs, Photos, Videos & Voice Notes offline"
                    } else {
                        "OFF (Private) — Turn ON to browse & download WhatsApp media on PC without WhatsApp Web"
                    },
                    checked = shareWhatsAppToPc,
                    onCheckedChange = {
                        view.confirmHaptic()
                        AppRegistry.trustStore.setShareWhatsAppToPc(it)
                    }
                )
                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 8.dp))
                Text("Chat Wallpaper", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(2.dp))
                Text("Pick the background canvas behind your chat bubbles", fontSize = 11.5.sp, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(9.dp))
                val wallpaperOptions = listOf(
                    Triple("SAND", "Warm", if (darkGraphite) Color(0xFF1E1C18) else Color(0xFFE6DFD2)),
                    Triple("MINT", "Mint", if (darkGraphite) Color(0xFF122319) else Color(0xFFDCE8DF)),
                    Triple("SKY", "Sky", if (darkGraphite) Color(0xFF121C2A) else Color(0xFFDFE7F0)),
                    Triple("MINIMAL", "Flat", if (darkGraphite) Color(0xFF181917) else Color(0xFFEFECE4))
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    wallpaperOptions.forEach { (key, label, swatch) ->
                        val active = chatWallpaper.equals(key, ignoreCase = true)
                        val border by animateColorAsState(
                            targetValue = if (active) colors.primary else colors.outline,
                            animationSpec = tween(160),
                            label = "wpBorder"
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .tactileClickable(pressedScale = 0.94f) {
                                    AppRegistry.trustStore.setChatWallpaper(key)
                                }
                                .background(colors.background, CraftShapes.Button)
                                .border(if (active) 1.6.dp else 1.dp, border, CraftShapes.Button)
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .background(swatch, CircleShape)
                                    .border(1.dp, colors.outline, CircleShape)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = label,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 9.5.sp,
                                color = if (active) colors.primary else colors.onSurface
                            )
                        }
                    }
                }
                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 10.dp))
                SettingsToggleRow(
                    title = "Open Directly to PC Link",
                    subtitle = if (startOnPcLink) "Launches straight into PC Link" else "Launches on Home dashboard",
                    checked = startOnPcLink,
                    onCheckedChange = {
                        view.tickHaptic()
                        AppRegistry.trustStore.setStartOnPcLink(it)
                    }
                )
                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Quick Settings Tile", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "Toggle background receiving from your notification shade",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            view.tickHaptic()
                            requestQuickTile()
                        },
                        shape = CraftShapes.Pill,
                        border = BorderStroke(1.dp, colors.primary),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("ADD TILE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp, color = colors.primary)
                    }
                }
            }

            // 4. Chat Auto-Delete
            SettingsCard(
                icon = CraftIcons.Timer,
                title = "Chat Auto-Delete",
                badgeText = retention.label.uppercase()
            ) {
                Text(
                    text = "Automatically clean up older PC Link messages after your chosen window (pinned messages stay safe).",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactileClickable(pressedScale = 0.98f) { showRetDropdown = true }
                            .background(colors.background, CraftShapes.Input)
                            .border(1.dp, colors.outline, CraftShapes.Input)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(CraftIcons.Timer, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                            Text(retention.fullLabel, fontWeight = FontWeight.Medium, fontSize = 13.5.sp)
                        }
                        Text("▾", fontSize = 14.sp, color = colors.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = showRetDropdown, onDismissRequest = { showRetDropdown = false }) {
                        ChatRetention.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (mode == retention) "● ${mode.fullLabel}" else mode.fullLabel,
                                        fontWeight = if (mode == retention) FontWeight.Bold else FontWeight.Normal,
                                        color = if (mode == retention) colors.primary else colors.onSurface
                                    )
                                },
                                onClick = {
                                    view.tickHaptic()
                                    AppRegistry.chatRelay.setRetention(mode)
                                    showRetDropdown = false
                                }
                            )
                        }
                    }
                }
            }

            // 5. Chat Backup & Restore
            SettingsCard(
                icon = CraftIcons.Refresh,
                title = "Chat Backup & Restore",
                badgeText = if (backupMode == AutoBackupMode.OFF) "MANUAL" else backupMode.label
            ) {
                Text(
                    text = "Auto-saves ${chats.size} chat thread(s) to Downloads/GravitonDrop so reinstalls recover cleanly.",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutoBackupMode.entries.forEach { m ->
                        val active = m == backupMode
                        val bg by animateColorAsState(if (active) colors.primary else colors.background, tween(170), label = "bakBg")
                        val fg by animateColorAsState(if (active) colors.onPrimary else colors.onSurface, tween(170), label = "bakFg")
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .tactileClickable(pressedScale = 0.94f) { ChatBackupManager.setMode(m) }
                                .background(bg, CraftShapes.Pill)
                                .border(1.dp, if (active) colors.primary else colors.outline, CraftShapes.Pill)
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(m.label, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp, color = fg)
                        }
                    }
                }
                if (lastBackupMs > 0L) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Last auto-backup: ${fmtTime.format(Date(lastBackupMs))}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !backupWorking,
                        onClick = {
                            view.confirmHaptic()
                            scope.launch {
                                val res = ChatBackupManager.backupNow(context)
                                res.onSuccess { path ->
                                    Toast.makeText(context, "Saved: $path", Toast.LENGTH_LONG).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "Backup failed", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        shape = CraftShapes.Button,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (backupWorking) "..." else "BACKUP NOW", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                    }
                    OutlinedButton(
                        enabled = !backupWorking,
                        onClick = {
                            view.confirmHaptic()
                            scope.launch {
                                val res = ChatBackupManager.restoreLatest(context)
                                res.onSuccess { (entry, stats) ->
                                    Toast.makeText(
                                        context,
                                        "Restored ${stats.chatsCount} chat(s) from ${entry.fileName}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "No local backup found", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        shape = CraftShapes.Button,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("RESTORE LATEST", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                    }
                }

                if (detectedBackups.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val latest = detectedBackups.first()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.background, CraftShapes.InnerCard)
                            .border(1.dp, colors.outline, CraftShapes.InnerCard)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = latest.fileName,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${latest.chatsCount} chat(s) · ${latest.messagesCount} msgs · ${fmtTime.format(Date(latest.exportedAtMs))}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "RESTORE",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clickable {
                                    scope.launch {
                                        val res = ChatBackupManager.restoreFromEntry(context, latest)
                                        res.onSuccess { stats ->
                                            Toast.makeText(context, "Restored ${stats.chatsCount} chat(s)", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                            saveDriveLauncher.launch("GravitonDrop_Backup_$stamp.json")
                        },
                        shape = CraftShapes.Button,
                        border = BorderStroke(1.dp, colors.primary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("SAVE TO DRIVE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp, color = colors.primary)
                    }
                    OutlinedButton(
                        onClick = { restoreDriveLauncher.launch(arrayOf("application/json", "*/*")) },
                        shape = CraftShapes.Button,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("FROM DRIVE / FILE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }
            }

            // 6. Permissions & Storage
            SettingsCard(
                icon = CraftIcons.Folder,
                title = "Permissions & Storage",
                badgeText = if (hasAllFiles) "ALL SET" else "ACTION",
                badgePositive = hasAllFiles
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("All Files Access", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                text = if (hasAllFiles) "GRANTED" else "NEEDED",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                color = if (hasAllFiles) Color(0xFF16A34A) else colors.primary,
                                modifier = Modifier
                                    .background(
                                        (if (hasAllFiles) Color(0xFF16A34A) else colors.primary).copy(alpha = 0.12f),
                                        CraftShapes.Pill
                                    )
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Required for browsing PDFs, Docs, WhatsApp Media Bridge & past backups",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { runCatching { allFilesLauncher.launch(PermissionHelper.allFilesAccessIntent(context)) } },
                        shape = CraftShapes.Pill,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("MANAGE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }

                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Temporary Media Cache", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "Clears temporary camera snaps, thumbnails, voice clips & shared cache",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            view.confirmHaptic()
                            val freed = AppRegistry.clearTempCache(context)
                            Toast.makeText(context, "Freed ${AppRegistry.formatBytes(freed)}", Toast.LENGTH_SHORT).show()
                        },
                        shape = CraftShapes.Pill,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("CLEAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }
            }

            // 7. Trusted PCs (Zero-PIN Auto-Reconnect)
            SettingsCard(
                icon = CraftIcons.Laptop,
                title = "Trusted PCs (Zero-PIN)",
                badgeText = "${trustedBrowsers.size} TRUSTED",
                badgePositive = trustedBrowsers.isNotEmpty()
            ) {
                if (trustedBrowsers.isEmpty()) {
                    Text(
                        text = "No trusted PC browsers yet. All browsers require the 4-digit PIN until you toggle Trusted ON in PC Link.",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        trustedBrowsers.forEach { browser ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.background, CraftShapes.InnerCard)
                                    .border(1.dp, colors.outline, CraftShapes.InnerCard)
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(browser.name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Browser ID: ${browser.clientId}", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = colors.onSurfaceVariant)
                                }
                                Text(
                                    text = "REVOKE",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                    color = Color(0xFFDC2626),
                                    modifier = Modifier
                                        .tactileClickable {
                                            view.confirmHaptic()
                                            AppRegistry.setBrowserTrusted(
                                                clientId = browser.clientId,
                                                clientName = browser.name,
                                                trusted = false,
                                                revokeActiveSession = true
                                            )
                                            Toast.makeText(context, "Revoked ${browser.name} (PIN required)", Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 8. Trusted Phones
            SettingsCard(
                icon = CraftIcons.Shield,
                title = "Trusted Phones",
                badgeText = "${trustedPeers.size} PAIRED",
                badgePositive = trustedPeers.isNotEmpty()
            ) {
                if (trustedPeers.isEmpty()) {
                    Text(
                        text = "No paired phones yet. Tap any nearby phone on Phone Share to connect two-way.",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        trustedPeers.forEach { peer ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.background, CraftShapes.InnerCard)
                                    .border(1.dp, colors.outline, CraftShapes.InnerCard)
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.alias, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("ID: ${peer.deviceId}", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = colors.onSurfaceVariant)
                                }
                                Text(
                                    text = "REMOVE",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                    color = Color(0xFFDC2626),
                                    modifier = Modifier
                                        .tactileClickable {
                                            view.confirmHaptic()
                                            AppRegistry.trustStore.removeTrustedPeer(peer.deviceId)
                                            AppRegistry.udpBeacon.refreshTrustBadges()
                                            Toast.makeText(context, "Removed ${peer.alias}", Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 9. Support & Feedback
            SettingsCard(icon = CraftIcons.Mail, title = "Support & Feedback") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactileClickable(pressedScale = 0.985f) {
                            val emailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL"))
                                .putExtra(Intent.EXTRA_SUBJECT, "Graviton Drop v$appVersionName Support")
                            runCatching { context.startActivity(emailIntent) }
                        }
                        .background(colors.background, CraftShapes.InnerCard)
                        .border(1.dp, colors.outline, CraftShapes.InnerCard)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        Icon(CraftIcons.Mail, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                        Column {
                            Text(SUPPORT_EMAIL, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.primary)
                            Text("Tap to email directly", fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            view.confirmHaptic()
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Support Email", SUPPORT_EMAIL))
                            emailCopiedFlash = true
                        },
                        shape = CraftShapes.Pill,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(if (emailCopiedFlash) "COPIED" else "COPY", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("BUG", "IDEA", "HELP").forEach { tag ->
                        val active = feedbackType == tag
                        Text(
                            text = tag,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = if (active) colors.onPrimary else colors.onSurface,
                            modifier = Modifier
                                .tactileClickable(pressedScale = 0.92f) { feedbackType = tag }
                                .background(if (active) colors.primary else colors.background, CraftShapes.Pill)
                                .border(1.dp, if (active) colors.primary else colors.outline, CraftShapes.Pill)
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = feedbackText,
                    onValueChange = { feedbackText = it },
                    placeholder = { Text("Share a bug report, feature idea, or question...", fontSize = 12.5.sp) },
                    minLines = 3,
                    maxLines = 5,
                    shape = CraftShapes.Input,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))

                Button(
                    onClick = {
                        view.confirmHaptic()
                        val body = "${feedbackText.trim()}\n\n---\nApp: Graviton Drop v$appVersionName\nDevice: $savedAlias (Android ${Build.VERSION.RELEASE})"
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL")).apply {
                            putExtra(Intent.EXTRA_SUBJECT, "[$feedbackType] Graviton Drop v$appVersionName")
                            putExtra(Intent.EXTRA_TEXT, body)
                        }
                        runCatching { context.startActivity(intent) }.onFailure {
                            Toast.makeText(context, "No email app found — email $SUPPORT_EMAIL", Toast.LENGTH_LONG).show()
                        }
                    },
                    shape = CraftShapes.Button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("SUBMIT FEEDBACK", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    icon: ImageVector,
    title: String,
    badgeText: String? = null,
    badgePositive: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        shape = CraftShapes.Card,
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Chip)
                            .border(1.dp, colors.primary.copy(alpha = 0.28f), CraftShapes.Chip),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(17.dp))
                    }
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                }
                if (badgeText != null) {
                    val accent = if (badgePositive) Color(0xFF16A34A) else colors.onSurfaceVariant
                    Text(
                        text = badgeText,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                        color = accent,
                        modifier = Modifier
                            .background(if (badgePositive) accent.copy(alpha = 0.12f) else colors.background, CraftShapes.Pill)
                            .border(1.dp, if (badgePositive) accent.copy(alpha = 0.45f) else colors.outline, CraftShapes.Pill)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, fontSize = 11.5.sp, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary,
                checkedTrackColor = colors.primary
            )
        )
    }
}