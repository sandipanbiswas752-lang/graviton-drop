package com.beamlocal.app.ui.screens

import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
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
import com.beamlocal.app.ui.theme.GravitonTitle
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import com.beamlocal.app.ui.theme.tickHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    val deviceId by AppRegistry.trustStore.deviceId.collectAsState()
    val savedAlias by AppRegistry.trustStore.deviceAlias.collectAsState()
    val darkGraphite by AppRegistry.trustStore.useDarkGraphite.collectAsState()
    val startOnPcLink by AppRegistry.trustStore.startOnPcLink.collectAsState()
    val trustedPeers by AppRegistry.trustStore.trustedPeers.collectAsState()
    val retention by AppRegistry.chatRelay.retention.collectAsState()
    val chats by AppRegistry.chatRelay.chats.collectAsState()

    val autoBackupMode by ChatBackupManager.mode.collectAsState()
    val lastBackupMs by ChatBackupManager.lastBackupMs.collectAsState()
    val detectedBackups by ChatBackupManager.detectedBackups.collectAsState()
    val managerWorking by ChatBackupManager.isWorking.collectAsState()

    var aliasDraft by remember(savedAlias) { mutableStateOf(savedAlias) }
    var aliasJustSaved by remember { mutableStateOf(false) }
    var emailJustCopied by remember { mutableStateOf(false) }
    var hasAllFiles by remember { mutableStateOf(PermissionHelper.hasAllFilesAccess(context)) }
    var showRetentionMenu by remember { mutableStateOf(false) }
    var externalBusy by remember { mutableStateOf(false) }
    var feedbackTag by remember { mutableStateOf("Idea") }
    var feedbackText by remember { mutableStateOf("") }

    val backupBusy = managerWorking || externalBusy
    val stampFmt = remember { SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()) }

    val colors = MaterialTheme.colorScheme
    val sharp = RoundedCornerShape(6.dp)
    val chipShape = RoundedCornerShape(4.dp)
    val healthyGreen = if (darkGraphite) Color(0xFF4ADE80) else Color(0xFF15803D)

    LaunchedEffect(aliasJustSaved) {
        if (aliasJustSaved) {
            delay(1350L)
            aliasJustSaved = false
        }
    }

    LaunchedEffect(emailJustCopied) {
        if (emailJustCopied) {
            delay(1350L)
            emailJustCopied = false
        }
    }

    val saveBtnBg by animateColorAsState(
        targetValue = if (aliasJustSaved) Color(0xFF16A34A) else colors.primary,
        animationSpec = tween(200),
        label = "saveAliasBg"
    )
    val copyEmailBorder by animateColorAsState(
        targetValue = if (emailJustCopied) healthyGreen else colors.outline,
        animationSpec = tween(180),
        label = "copyEmailBorder"
    )
    val copyEmailBg by animateColorAsState(
        targetValue = if (emailJustCopied) healthyGreen.copy(alpha = 0.13f) else Color.Transparent,
        animationSpec = tween(180),
        label = "copyEmailBg"
    )
    val copyEmailFg by animateColorAsState(
        targetValue = if (emailJustCopied) healthyGreen else colors.onSurface,
        animationSpec = tween(180),
        label = "copyEmailFg"
    )

    val brandedSwitchColors = SwitchDefaults.colors(
        checkedThumbColor = colors.onPrimary,
        checkedTrackColor = colors.primary,
        checkedBorderColor = colors.primary,
        uncheckedThumbColor = colors.onSurfaceVariant,
        uncheckedTrackColor = colors.surfaceVariant,
        uncheckedBorderColor = colors.outline
    )

    val brandedFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = colors.outline,
        cursorColor = colors.primary,
        focusedContainerColor = colors.background,
        unfocusedContainerColor = colors.background
    )

    LaunchedEffect(Unit) {
        ChatBackupManager.refreshDetectedBackups(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
                ChatBackupManager.refreshDetectedBackups(context)
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        ChatBackupManager.refreshDetectedBackups(context)
    }

    val driveBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        externalBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = AppRegistry.chatRelay.exportBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Could not write backup file")
                }
            }
            externalBusy = false
            result.onSuccess {
                view.confirmHaptic()
                Toast.makeText(
                    context,
                    "Saved ${plural(chats.size, "chat")} to Drive/Storage!",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(context, "Save failed: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val driveRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        externalBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: throw IllegalStateException("Cannot read selected file")
                    AppRegistry.chatRelay.importBackupJson(raw)
                }
            }
            externalBusy = false
            result.onSuccess { stats ->
                view.confirmHaptic()
                Toast.makeText(
                    context,
                    "Restored ${plural(stats.chatsCount, "chat")} (${plural(stats.addedMessages, "new message")})!",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(context, "Restore failed: ${err.message}", Toast.LENGTH_LONG).show()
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
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .tactileClickable(pressedScale = 0.92f, onClick = onOpenDrawer)
                            .background(colors.surface, sharp)
                            .border(1.dp, colors.outline, sharp)
                            .padding(8.dp)
                    ) {
                        Icon(CraftIcons.Menu, contentDescription = "Menu", tint = colors.onSurface, modifier = Modifier.size(18.dp))
                    }
                    GravitonTitle("Settings")
                }

                StatusPill(text = "v1.0.0", accent = colors.onSurfaceVariant, neutral = true)
            }

            // 1. Device Identity (with inline SAVED morph)
            SettingsCard(
                icon = CraftIcons.Phone,
                title = "Device Identity",
                badgeText = "ID $deviceId",
                badgeNeutral = true
            ) {
                Text(
                    text = "This name appears to nearby phones and in your laptop browser.",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = aliasDraft,
                        onValueChange = { aliasDraft = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface
                        ),
                        colors = brandedFieldColors,
                        shape = chipShape,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            view.confirmHaptic()
                            AppRegistry.trustStore.setAlias(aliasDraft)
                            aliasJustSaved = true
                        },
                        shape = chipShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = saveBtnBg,
                            contentColor = if (aliasJustSaved) Color.White else colors.onPrimary
                        )
                    ) {
                        if (aliasJustSaved) {
                            Icon(CraftIcons.Check, contentDescription = "Saved", modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = if (aliasJustSaved) "SAVED" else "SAVE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 2. Appearance & Start Screen (+ 1-tap Quick Settings Tile on Android 13+)
            SettingsCard(
                icon = if (darkGraphite) CraftIcons.Moon else CraftIcons.Sun,
                title = "Appearance & Behavior"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Dark Theme (Matte Graphite)", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text(
                            text = if (darkGraphite) "Matte Graphite + Amber active" else "Warm Paper Daylight active",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = darkGraphite,
                        onCheckedChange = {
                            view.confirmHaptic()
                            AppRegistry.trustStore.setDarkGraphite(it)
                        },
                        colors = brandedSwitchColors
                    )
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = colors.outline.copy(alpha = 0.55f))
                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Open Directly to PC Link", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text(
                            text = if (startOnPcLink) "Launches straight into PC Link & Chat" else "Launches on Home dashboard",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = startOnPcLink,
                        onCheckedChange = {
                            view.tickHaptic()
                            AppRegistry.trustStore.setStartOnPcLink(it)
                        },
                        colors = brandedSwitchColors
                    )
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.55f))
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text("Quick Settings Tile", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text(
                                text = "Toggle background receiving from your notification shade",
                                fontSize = 11.5.sp,
                                color = colors.onSurfaceVariant,
                                lineHeight = 15.sp
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                view.confirmHaptic()
                                requestQuickSettingsTile(context)
                            },
                            shape = chipShape,
                            border = BorderStroke(1.dp, colors.primary),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "ADD TILE",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = colors.primary
                            )
                        }
                    }
                }
            }

            // 3. Chat Auto-Delete
            SettingsCard(
                icon = CraftIcons.Timer,
                title = "Chat Auto-Delete",
                badgeText = retention.label.uppercase(),
                badgeNeutral = retention == ChatRetention.NEVER
            ) {
                Text(
                    text = "Automatically clean up older PC Link messages after your chosen window.",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactileClickable(pressedScale = 0.985f) { showRetentionMenu = true }
                            .background(colors.background, chipShape)
                            .border(1.dp, colors.outline, chipShape)
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(CraftIcons.Timer, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                            Text(
                                text = retention.fullLabel,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                                color = colors.onSurface
                            )
                        }
                        Text(text = "▾", fontSize = 16.sp, color = colors.onSurfaceVariant)
                    }

                    DropdownMenu(
                        expanded = showRetentionMenu,
                        onDismissRequest = { showRetentionMenu = false }
                    ) {
                        ChatRetention.entries.forEach { mode ->
                            val isSelected = mode == retention
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isSelected) "● ${mode.fullLabel}" else mode.fullLabel,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) colors.primary else colors.onSurface,
                                        fontSize = 13.5.sp
                                    )
                                },
                                onClick = {
                                    view.tickHaptic()
                                    AppRegistry.chatRelay.setRetention(mode)
                                    showRetentionMenu = false
                                    Toast.makeText(context, "Auto-delete: ${mode.fullLabel}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }
            }

            // 4. Optional Auto-Backup & Restore
            SettingsCard(
                icon = CraftIcons.Refresh,
                title = "Chat Backup & Restore",
                badgeText = if (autoBackupMode == AutoBackupMode.OFF) "MANUAL" else "AUTO · ${autoBackupMode.label}",
                badgeAccent = if (autoBackupMode == AutoBackupMode.OFF) colors.onSurfaceVariant else healthyGreen,
                badgeNeutral = autoBackupMode == AutoBackupMode.OFF
            ) {
                Text(
                    text = "Auto-saves ${plural(chats.size, "chat thread")} to Downloads/GravitonDrop so reinstalls recover cleanly.",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutoBackupMode.entries.forEach { mode ->
                        val active = autoBackupMode == mode
                        val pillBg by animateColorAsState(
                            targetValue = if (active) colors.primary else colors.background,
                            animationSpec = tween(180),
                            label = "backupModeBg"
                        )
                        val pillBorder by animateColorAsState(
                            targetValue = if (active) colors.primary else colors.outline,
                            animationSpec = tween(180),
                            label = "backupModeBorder"
                        )
                        val pillFg by animateColorAsState(
                            targetValue = if (active) colors.onPrimary else colors.onSurface,
                            animationSpec = tween(180),
                            label = "backupModeFg"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .tactileClickable(pressedScale = 0.96f) {
                                    ChatBackupManager.setMode(mode)
                                    Toast.makeText(context, "Auto-backup: ${mode.desc}", Toast.LENGTH_SHORT).show()
                                }
                                .background(pillBg, chipShape)
                                .border(1.dp, pillBorder, chipShape)
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = pillFg
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = autoBackupMode.desc,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (lastBackupMs > 0L) {
                                "Last saved ${stampFmt.format(Date(lastBackupMs))}"
                            } else {
                                "No local snapshot yet"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        enabled = !backupBusy,
                        onClick = {
                            view.confirmHaptic()
                            scope.launch {
                                val res = ChatBackupManager.backupNow(context)
                                res.onSuccess { path ->
                                    Toast.makeText(context, "Saved: $path", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Backup failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        shape = chipShape,
                        border = BorderStroke(1.dp, colors.outline),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (backupBusy) "..." else "BACK UP NOW",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = colors.outline.copy(alpha = 0.55f))
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DETECTED BACKUPS (${detectedBackups.size})",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = colors.primary
                    )
                    Text(
                        text = "RESCAN",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = colors.onSurface,
                        modifier = Modifier.clickable {
                            view.tickHaptic()
                            ChatBackupManager.refreshDetectedBackups(context)
                            Toast.makeText(context, "Scanning Downloads for backups...", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                Spacer(Modifier.height(8.dp))

                if (detectedBackups.isEmpty()) {
                    Text(
                        text = if (hasAllFiles) {
                            "No backup files found in Downloads/GravitonDrop yet."
                        } else {
                            "Grant All Files Access below to detect past backups automatically, or pick a file from Google Drive."
                        },
                        fontSize = 11.5.sp,
                        color = colors.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                } else {
                    val latest = detectedBackups.first()
                    Button(
                        enabled = !backupBusy,
                        onClick = {
                            view.confirmHaptic()
                            scope.launch {
                                val res = ChatBackupManager.restoreLatest(context)
                                res.onSuccess { (entry, stats) ->
                                    Toast.makeText(
                                        context,
                                        "Restored ${plural(stats.chatsCount, "chat")} (${plural(stats.addedMessages, "new msg")}) from ${entry.fileName}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Restore failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        shape = chipShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(CraftIcons.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "RESTORE LATEST (${plural(latest.chatsCount, "CHAT").uppercase()} · ${plural(latest.messagesCount, "MSG").uppercase()})",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        detectedBackups.take(4).forEachIndexed { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tactileClickable(enabled = !backupBusy, pressedScale = 0.985f) {
                                        scope.launch {
                                            val res = ChatBackupManager.restoreFromEntry(context, entry)
                                            res.onSuccess { stats ->
                                                view.confirmHaptic()
                                                Toast.makeText(
                                                    context,
                                                    "Restored ${plural(stats.chatsCount, "chat")} (${plural(stats.addedMessages, "new message")})!",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }.onFailure { err ->
                                                Toast.makeText(context, "Restore failed: ${err.message}", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                    .background(colors.background, chipShape)
                                    .border(1.dp, if (idx == 0) colors.primary.copy(alpha = 0.6f) else colors.outline, chipShape)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.fileName,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${stampFmt.format(Date(entry.exportedAtMs))} · ${plural(entry.chatsCount, "chat")} · ${plural(entry.messagesCount, "msg")}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill(
                                    text = if (idx == 0) "LATEST" else "RESTORE",
                                    accent = colors.primary,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !backupBusy,
                        onClick = {
                            view.tickHaptic()
                            val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                            driveBackupLauncher.launch("GravitonDrop_Backup_$stamp.json")
                        },
                        shape = chipShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                        border = BorderStroke(1.dp, colors.primary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(CraftIcons.Export, contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "SAVE TO DRIVE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        enabled = !backupBusy,
                        onClick = {
                            view.tickHaptic()
                            driveRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        shape = chipShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                        border = BorderStroke(1.dp, colors.onSurface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(CraftIcons.Folder, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "FROM DRIVE / FILE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }

            // 5. Permissions & Storage
            SettingsCard(
                icon = CraftIcons.Folder,
                title = "Permissions & Storage",
                badgeText = if (hasAllFiles) "ALL SET" else "ACTION NEEDED",
                badgeAccent = if (hasAllFiles) healthyGreen else colors.primary
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("All Files Access", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            StatusPill(
                                text = if (hasAllFiles) "GRANTED" else "OFF",
                                accent = if (hasAllFiles) healthyGreen else colors.primary
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Required for browsing PDFs, Docs & past backup snapshots",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant,
                            lineHeight = 15.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            view.tickHaptic()
                            allFilesLauncher.launch(PermissionHelper.allFilesAccessIntent(context))
                        },
                        shape = chipShape,
                        border = BorderStroke(1.dp, colors.outline),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (hasAllFiles) "MANAGE" else "GRANT",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = colors.outline.copy(alpha = 0.55f))
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Temporary Media Cache", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Clears temporary camera snaps, voice clips & clipboard images",
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant,
                            lineHeight = 15.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            view.confirmHaptic()
                            val freed = AppRegistry.clearTempCache(context)
                            Toast.makeText(context, "Cleared ${AppRegistry.formatBytes(freed)}", Toast.LENGTH_SHORT).show()
                        },
                        shape = chipShape,
                        border = BorderStroke(1.dp, colors.outline),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("CLEAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }
            }

            // 6. Trusted Phones
            SettingsCard(
                icon = CraftIcons.Shield,
                title = "Trusted Phones",
                badgeText = "${trustedPeers.size} PAIRED",
                badgeAccent = if (trustedPeers.isNotEmpty()) healthyGreen else colors.onSurfaceVariant,
                badgeNeutral = trustedPeers.isEmpty()
            ) {
                if (trustedPeers.isEmpty()) {
                    Text(
                        text = "No paired phones yet. Pair once with a 4-digit PIN on Phone Share to skip future PIN prompts automatically.",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        trustedPeers.forEach { peer ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.background, chipShape)
                                    .border(1.dp, colors.outline, chipShape)
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.alias, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(
                                        text = "ID: ${peer.deviceId}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "REMOVE",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFDC2626),
                                    modifier = Modifier
                                        .clickable {
                                            view.confirmHaptic()
                                            AppRegistry.trustStore.removeTrustedPeer(peer.deviceId)
                                            AppRegistry.udpBeacon.refreshTrustBadges()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 7. Support & Feedback (with inline COPIED morph)
            SettingsCard(
                icon = CraftIcons.Mail,
                title = "Support & Feedback"
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.background, chipShape)
                        .border(1.dp, colors.outline, chipShape)
                        .clickable {
                            view.tickHaptic()
                            launchSupportEmail(
                                context = context,
                                subject = "Graviton Drop Support",
                                body = "\n\n---\nDevice: ${Build.MODEL} (Android ${Build.VERSION.RELEASE})"
                            )
                        }
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(CraftIcons.Mail, contentDescription = "Email", tint = colors.primary, modifier = Modifier.size(16.dp))
                        Column {
                            Text(
                                text = SUPPORT_EMAIL,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = colors.primary
                            )
                            Text(
                                text = "Tap to email directly",
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .tactileClickable(pressedScale = 0.94f, haptic = false) {
                                view.confirmHaptic()
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Support Email", SUPPORT_EMAIL))
                                emailJustCopied = true
                            }
                            .background(copyEmailBg, chipShape)
                            .border(1.dp, copyEmailBorder, chipShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        if (emailJustCopied) {
                            Icon(CraftIcons.Check, contentDescription = "Copied", tint = copyEmailFg, modifier = Modifier.size(12.dp))
                        }
                        Text(
                            text = if (emailJustCopied) "COPIED" else "COPY",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = copyEmailFg
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Bug", "Idea", "Help").forEach { tag ->
                        val active = feedbackTag == tag
                        val tagBg by animateColorAsState(
                            targetValue = if (active) colors.primary else colors.background,
                            animationSpec = tween(160),
                            label = "tagBg"
                        )
                        val tagBorder by animateColorAsState(
                            targetValue = if (active) colors.primary else colors.outline,
                            animationSpec = tween(160),
                            label = "tagBorder"
                        )
                        val tagFg by animateColorAsState(
                            targetValue = if (active) colors.onPrimary else colors.onSurface,
                            animationSpec = tween(160),
                            label = "tagFg"
                        )
                        Text(
                            text = tag.uppercase(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = tagFg,
                            modifier = Modifier
                                .tactileClickable(pressedScale = 0.94f) { feedbackTag = tag }
                                .background(tagBg, chipShape)
                                .border(1.dp, tagBorder, chipShape)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = feedbackText,
                    onValueChange = { feedbackText = it },
                    placeholder = { Text("Share a bug report, feature idea, or question...", fontSize = 12.5.sp) },
                    textStyle = TextStyle(fontSize = 13.sp, color = colors.onSurface),
                    colors = brandedFieldColors,
                    shape = chipShape,
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (feedbackText.isBlank()) {
                            view.tickHaptic()
                            Toast.makeText(context, "Write a short message first", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        view.confirmHaptic()
                        val fullBody = "${feedbackText.trim()}\n\n---\nType: $feedbackTag\nDevice: ${Build.MODEL} (Android ${Build.VERSION.RELEASE})"
                        launchSupportEmail(
                            context = context,
                            subject = "Graviton Drop Feedback [$feedbackTag]",
                            body = fullBody
                        )
                        feedbackText = ""
                    },
                    shape = chipShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("SUBMIT FEEDBACK", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }

            // Studio Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Made by",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.width(7.dp))
                Image(
                    painter = painterResource(id = R.drawable.graviton_labs_logo),
                    contentDescription = "Graviton Labs",
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = "Graviton Labs",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                    color = colors.onSurface
                )
            }
        }
    }
}

private fun requestQuickSettingsTile(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val sbm = context.getSystemService(StatusBarManager::class.java)
    if (sbm == null) {
        Toast.makeText(context, "Swipe down Quick Settings -> Edit to add tile", Toast.LENGTH_LONG).show()
        return
    }
    runCatching {
        sbm.requestAddTileService(
            ComponentName(context, ReceiveTileService::class.java),
            "Graviton Drop",
            android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_launcher_foreground),
            ContextCompat.getMainExecutor(context)
        ) { resultCode ->
            when (resultCode) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                    Toast.makeText(context, "Graviton Drop tile added!", Toast.LENGTH_SHORT).show()
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    Toast.makeText(context, "Tile is already in your Quick Settings", Toast.LENGTH_SHORT).show()
            }
        }
    }.onFailure {
        Toast.makeText(context, "Swipe down Quick Settings -> Edit to add tile", Toast.LENGTH_LONG).show()
    }
}

private fun plural(count: Int, singular: String): String {
    return if (count == 1) "1 $singular" else "$count ${singular}s"
}

private fun launchSupportEmail(context: Context, subject: String, body: String) {
    val uri = Uri.parse(
        "mailto:$SUPPORT_EMAIL?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
    )
    val intent = Intent(Intent.ACTION_SENDTO, uri)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Support Email", SUPPORT_EMAIL))
        Toast.makeText(context, "No email app found. Copied $SUPPORT_EMAIL", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun StatusPill(
    text: String,
    accent: Color,
    neutral: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val bg = if (neutral) colors.background else accent.copy(alpha = 0.12f)
    val border = if (neutral) colors.outline else accent.copy(alpha = 0.45f)
    val fg = if (neutral) colors.onSurfaceVariant else accent

    Text(
        text = text,
        fontFamily = FontFamily.Monospace,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Bold,
        color = fg,
        maxLines = 1,
        modifier = modifier
            .background(bg, RoundedCornerShape(4.dp))
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun SettingsCard(
    icon: ImageVector,
    title: String,
    badgeText: String? = null,
    badgeAccent: Color = MaterialTheme.colorScheme.primary,
    badgeNeutral: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val cardShape = RoundedCornerShape(6.dp)
    Surface(
        color = colors.surface,
        shape = cardShape,
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .background(colors.primary.copy(alpha = 0.12f), RoundedCornerShape(5.dp))
                            .border(1.dp, colors.primary.copy(alpha = 0.28f), RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = colors.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (badgeText != null) {
                    StatusPill(
                        text = badgeText,
                        accent = badgeAccent,
                        neutral = badgeNeutral,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}