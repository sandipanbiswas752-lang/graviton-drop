package com.beamlocal.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.ChatMessage
import com.beamlocal.app.core.ChatRetention
import com.beamlocal.app.core.SharedFileItem
import com.beamlocal.app.features.transfer.AudioRecorderHelper
import com.beamlocal.app.ui.components.CraftIcons
import com.beamlocal.app.ui.components.FileThumbnailBox
import com.beamlocal.app.ui.components.QuickFilePreviewDialog
import com.beamlocal.app.ui.components.openFileExternal
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.LiveStatusDot
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import com.beamlocal.app.ui.theme.tickHaptic
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private sealed interface ChatFeedRow {
    val key: String
    data class DateHeader(override val key: String, val label: String) : ChatFeedRow
    data class MsgRow(override val key: String, val msg: ChatMessage) : ChatFeedRow
}

private data class BubblePalette(
    val bg: Color,
    val border: Color,
    val labelColor: Color,
    val alignRight: Boolean
)

private data class WallpaperStyle(
    val bg: Color,
    val dotColor: Color,
    val showPattern: Boolean
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PcLinkScreen(onOpenDrawer: () -> Unit = {}) {
    val context = LocalContext.current
    val view = LocalView.current
    val darkGraphite by AppRegistry.trustStore.useDarkGraphite.collectAsState()
    val autoHideUrl by AppRegistry.trustStore.autoHideUrlOnConnect.collectAsState()
    val wallpaperPref by AppRegistry.trustStore.chatWallpaper.collectAsState()

    val serverState by AppRegistry.serverState.collectAsState()
    val sharedFiles by AppRegistry.sharedFiles.collectAsState()
    val chats by AppRegistry.chatRelay.chats.collectAsState()
    val activeChatId by AppRegistry.chatRelay.activeChatId.collectAsState()
    val messages by AppRegistry.chatRelay.messages.collectAsState()
    val retention by AppRegistry.chatRelay.retention.collectAsState()

    val draftState = rememberTextFieldState()
    val listState = rememberLazyListState()
    val audioHelper = remember { AudioRecorderHelper(context) }

    var isRecording by remember { mutableStateOf(false) }
    var recordTicks by remember { mutableIntStateOf(0) }
    var levelBars by remember { mutableStateOf(List(14) { 0.15f }) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var previewAttached by remember { mutableStateOf<SharedFileItem?>(null) }

    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var playingMsgId by remember { mutableStateOf<String?>(null) }

    var copiedKey by remember { mutableStateOf<String?>(null) }
    var showAttachTray by remember { mutableStateOf(false) }
    var linkPanelExpanded by remember {
        mutableStateOf(serverState.isRunning && !(autoHideUrl && serverState.connectedClient.isNotBlank()))
    }

    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showChatMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showRetDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // Automatically hide the URL/PIN card once a laptop browser connects, and reveal it when waiting
    LaunchedEffect(serverState.isRunning, serverState.connectedClient, autoHideUrl) {
        linkPanelExpanded = when {
            !serverState.isRunning -> false
            serverState.connectedClient.isNotBlank() && autoHideUrl -> false
            else -> true
        }
    }

    LaunchedEffect(copiedKey) {
        if (copiedKey != null) {
            delay(1250L)
            copiedKey = null
        }
    }

    fun copyWithInlineFeedback(key: String, text: String) {
        view.confirmHaptic()
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Graviton Drop", text))
        copiedKey = key
    }

    val activeChat = chats.firstOrNull { it.id == activeChatId }
    val activeChatTitle = activeChat?.title ?: "Main Chat"
    val activeDeviceType = activeChat?.deviceType ?: "GENERAL"

    val chatRows = remember(messages, searchQuery) {
        val filtered = if (searchQuery.isBlank()) messages
        else messages.filter {
            it.text.contains(searchQuery, ignoreCase = true) ||
                (it.fileName?.contains(searchQuery, ignoreCase = true) == true)
        }
        val rows = mutableListOf<ChatFeedRow>()
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        var lastDay = ""
        for (m in filtered) {
            val ts = if (m.epochMs > 0L) m.epochMs else System.currentTimeMillis()
            val dk = keyFmt.format(Date(ts))
            if (dk != lastDay) {
                lastDay = dk
                rows.add(ChatFeedRow.DateHeader("hdr_$dk", formatDateDivider(ts)))
            }
            rows.add(ChatFeedRow.MsgRow(m.id, m))
        }
        rows
    }

    fun stopPlayback() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        playingMsgId = null
    }

    fun toggleAudioPlay(msgId: String, fileId: String) {
        if (playingMsgId == msgId) {
            stopPlayback()
            return
        }
        stopPlayback()
        val item = AppRegistry.findAnyFile(fileId)
        if (item == null) {
            Toast.makeText(context, "Audio file unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val mp = MediaPlayer().apply {
                setDataSource(context, item.uri)
                setOnCompletionListener {
                    playingMsgId = null
                    runCatching { release() }
                    mediaPlayer = null
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            playingMsgId = msgId
        } catch (_: Exception) {
            stopPlayback()
            Toast.makeText(context, "Cannot play audio", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordTicks = 0
            levelBars = List(14) { 0.15f }
            while (isRecording) {
                delay(100L)
                recordTicks++
                val amp = audioHelper.getAmplitude()
                val level = (amp / 18000f).coerceIn(0.15f, 1.0f)
                levelBars = levelBars.drop(1) + level
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioHelper.release()
            stopPlayback()
        }
    }

    LaunchedEffect(chatRows.size, activeChatId) {
        if (chatRows.isNotEmpty() && searchQuery.isBlank()) {
            listState.animateScrollToItem(chatRows.lastIndex)
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { AppRegistry.startPcLink(context) }

    fun startLinkServer() {
        view.confirmHaptic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            AppRegistry.startPcLink(context)
        }
        linkPanelExpanded = true
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        showAttachTray = false
        if (uris.isNotEmpty()) AppRegistry.addSharedUris(context, uris)
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        showAttachTray = false
        if (uris.isNotEmpty()) {
            AppRegistry.addSharedUris(context, uris)
            Toast.makeText(context, "Queued ${uris.size} image(s) for laptop", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val f = pendingCameraFile
        pendingCameraFile = null
        if (success && f != null && f.exists()) {
            AppRegistry.addLocalFile(f, "image/jpeg", label = "Camera photo")
            Toast.makeText(context, "Photo sent to chat & laptop", Toast.LENGTH_SHORT).show()
        } else {
            f?.delete()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showAttachTray = false
            isRecording = audioHelper.startRecording()
        } else {
            Toast.makeText(context, "Microphone permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    val imagePasteReceiver = remember {
        ReceiveContentListener { transferableContent ->
            if (!transferableContent.hasMediaType(MediaType.Image)) {
                return@ReceiveContentListener transferableContent
            }
            transferableContent.consume { item ->
                val uri = item.uri
                if (uri != null && AppRegistry.addClipboardImageUri(context, uri)) {
                    view.confirmHaptic()
                    Toast.makeText(context, "Image sent to chat & laptop!", Toast.LENGTH_SHORT).show()
                    true
                } else {
                    false
                }
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val wallpaper = remember(wallpaperPref, darkGraphite) { resolveWallpaperStyle(wallpaperPref, darkGraphite) }
    val contactAccent = when (activeDeviceType) {
        "LAPTOP" -> Color(0xFF2563EB)
        "PHONE" -> Color(0xFF16A34A)
        else -> colors.primary
    }

    previewAttached?.let { att ->
        QuickFilePreviewDialog(
            fileName = att.name,
            uri = att.uri,
            mimeType = att.mimeType,
            sizeBytes = att.sizeBytes,
            onDismiss = { previewAttached = null }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = CraftShapes.Dialog,
            title = {
                Text("Delete Chat?", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            },
            text = {
                Text("Permanently remove \"$activeChatTitle\" and all messages inside it?", fontSize = 13.sp)
            },
            confirmButton = {
                Button(
                    onClick = {
                        view.confirmHaptic()
                        showDeleteConfirm = false
                        AppRegistry.chatRelay.deleteChat(activeChatId)
                        Toast.makeText(context, "Chat deleted", Toast.LENGTH_SHORT).show()
                    },
                    shape = CraftShapes.Button,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("DELETE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("CANCEL", fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    if (showRetDialog) {
        AlertDialog(
            onDismissRequest = { showRetDialog = false },
            shape = CraftShapes.Dialog,
            title = {
                Text("Chat Auto-Delete", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChatRetention.entries.forEach { mode ->
                        val selected = mode == retention
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tactileClickable {
                                    view.tickHaptic()
                                    AppRegistry.chatRelay.setRetention(mode)
                                    showRetDialog = false
                                    Toast.makeText(context, "Auto-delete: ${mode.fullLabel}", Toast.LENGTH_SHORT).show()
                                }
                                .background(
                                    if (selected) colors.primary.copy(alpha = 0.12f) else colors.background,
                                    CraftShapes.Button
                                )
                                .border(1.dp, if (selected) colors.primary else colors.outline, CraftShapes.Button)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = mode.fullLabel,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) colors.primary else colors.onSurface,
                                fontSize = 13.5.sp
                            )
                            if (selected) {
                                Icon(CraftIcons.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRetDialog = false }) {
                    Text("CLOSE", fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            shape = CraftShapes.Dialog,
            title = {
                Text("Export Chat", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Save \"$activeChatTitle\" to Downloads/GravitonDrop:", fontSize = 12.5.sp, color = colors.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("txt" to ".TXT", "html" to ".HTML", "pdf" to ".PDF").forEach { (fmt, lbl) ->
                            Button(
                                onClick = {
                                    showExportDialog = false
                                    view.confirmHaptic()
                                    runExport(context, fmt)
                                },
                                shape = CraftShapes.Button,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                contentPadding = PaddingValues(vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(lbl, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("CLOSE", fontFamily = FontFamily.Monospace)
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
        ) {
            // Single Compact WhatsApp-Style Top Contact Header (frees ~150dp+ vertical chat space!)
            Surface(
                color = colors.surface,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Drawer Menu Button
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .tactileClickable(pressedScale = 0.90f, onClick = onOpenDrawer)
                                .background(colors.background, CraftShapes.Button)
                                .border(1.dp, colors.outline, CraftShapes.Button),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(CraftIcons.Menu, contentDescription = "Menu", tint = colors.onSurface, modifier = Modifier.size(18.dp))
                        }

                        // Tappable Contact Avatar + Device Name (opens Chat Switcher)
                        Box(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tactileClickable(pressedScale = 0.98f) { showChatMenu = true },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(contactAccent.copy(alpha = 0.14f), CircleShape)
                                        .border(1.2.dp, contactAccent.copy(alpha = 0.45f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = when (activeDeviceType) {
                                            "LAPTOP" -> CraftIcons.Laptop
                                            "PHONE" -> CraftIcons.Phone
                                            else -> CraftIcons.PhoneShare
                                        },
                                        contentDescription = activeDeviceType,
                                        tint = contactAccent,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = activeChatTitle,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Text(
                                            text = " ▾",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = contactAccent
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        LiveStatusDot(isLive = serverState.isRunning, size = 5.5.dp)
                                        Text(
                                            text = when {
                                                !serverState.isRunning -> "Offline · Tap START"
                                                serverState.connectedClient.isNotBlank() -> "Connected · ${chats.size} chat${if (chats.size == 1) "" else "s"}"
                                                else -> "Waiting · PIN ${serverState.pin}"
                                            },
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (serverState.isRunning && serverState.connectedClient.isNotBlank()) {
                                                Color(0xFF16A34A)
                                            } else {
                                                colors.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            DropdownMenu(expanded = showChatMenu, onDismissRequest = { showChatMenu = false }) {
                                chats.forEach { chat ->
                                    val selected = chat.id == activeChatId
                                    val tag = when (chat.deviceType) {
                                        "LAPTOP" -> "PC"
                                        "PHONE" -> "PHONE"
                                        else -> "CHAT"
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = tag,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.sp,
                                                    color = when (chat.deviceType) {
                                                        "LAPTOP" -> Color(0xFF2563EB)
                                                        "PHONE" -> Color(0xFF16A34A)
                                                        else -> colors.primary
                                                    }
                                                )
                                                Text(
                                                    text = if (selected) "● ${chat.title}" else chat.title,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (selected) colors.primary else colors.onSurface,
                                                    fontSize = 13.sp
                                                )
                                            }
                                        },
                                        onClick = {
                                            view.tickHaptic()
                                            AppRegistry.chatRelay.switchChat(chat.id)
                                            showChatMenu = false
                                        }
                                    )
                                }
                                HorizontalDivider(color = colors.outline.copy(alpha = 0.5f))
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "+ New Chat / Connect Device",
                                            fontWeight = FontWeight.Bold,
                                            color = colors.primary,
                                            fontSize = 13.sp
                                        )
                                    },
                                    onClick = {
                                        showChatMenu = false
                                        AppRegistry.chatRelay.createNewChat()
                                        if (serverState.isRunning) linkPanelExpanded = true
                                        Toast.makeText(context, "New chat started", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }

                        // Right Compact Action Controls: START/PIN + Red Delete + Overflow Menu
                        if (!serverState.isRunning) {
                            Text(
                                text = "START",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = colors.onPrimary,
                                modifier = Modifier
                                    .tactileClickable(pressedScale = 0.92f) { startLinkServer() }
                                    .background(colors.primary, CraftShapes.Pill)
                                    .padding(horizontal = 11.dp, vertical = 7.dp)
                            )
                        } else {
                            val pinHighlight = linkPanelExpanded
                            Text(
                                text = if (linkPanelExpanded) "HIDE" else "PIN",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = if (pinHighlight) colors.onPrimary else colors.primary,
                                modifier = Modifier
                                    .tactileClickable(pressedScale = 0.92f) {
                                        linkPanelExpanded = !linkPanelExpanded
                                    }
                                    .background(
                                        if (pinHighlight) colors.primary else colors.primary.copy(alpha = 0.12f),
                                        CraftShapes.Pill
                                    )
                                    .border(1.dp, colors.primary.copy(alpha = 0.5f), CraftShapes.Pill)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }

                        // Distinct Red Delete Button
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .tactileClickable(pressedScale = 0.90f) { showDeleteConfirm = true }
                                .background(Color(0xFFDC2626).copy(alpha = 0.11f), CircleShape)
                                .border(1.dp, Color(0xFFDC2626).copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(CraftIcons.Trash, contentDescription = "Delete Chat", tint = Color(0xFFDC2626), modifier = Modifier.size(15.dp))
                        }

                        // Compact 3-Dot Overflow Menu
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .tactileClickable(pressedScale = 0.90f) { showOverflowMenu = true }
                                    .background(colors.background, CircleShape)
                                    .border(1.dp, colors.outline, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                ThreeDotsVerticalIcon(tint = colors.onSurface)
                            }

                            DropdownMenu(expanded = showOverflowMenu, onDismissRequest = { showOverflowMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("+ New Chat", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) },
                                    onClick = {
                                        showOverflowMenu = false
                                        AppRegistry.chatRelay.createNewChat()
                                        if (serverState.isRunning) linkPanelExpanded = true
                                        Toast.makeText(context, "New chat started", Toast.LENGTH_SHORT).show()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (showSearch) "Hide Search" else "Search Messages", fontSize = 13.sp) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showSearch = !showSearch
                                        if (!showSearch) searchQuery = ""
                                    }
                                )
                                if (serverState.isRunning) {
                                    DropdownMenuItem(
                                        text = { Text(if (linkPanelExpanded) "Hide URL & PIN" else "Show URL & PIN", fontSize = 13.sp) },
                                        onClick = {
                                            showOverflowMenu = false
                                            linkPanelExpanded = !linkPanelExpanded
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Auto-Delete (${retention.fullLabel})", fontSize = 13.sp) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showRetDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Chat (.TXT / .HTML / .PDF)", fontSize = 13.sp) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showExportDialog = true
                                    }
                                )
                                if (serverState.isRunning) {
                                    HorizontalDivider(color = colors.outline.copy(alpha = 0.5f))
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "Stop PC Link Server",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFDC2626)
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            view.confirmHaptic()
                                            AppRegistry.stopPcLink(context)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Collapsible URL & PIN Card (auto-hides after browser connects, 1-tap PIN pill to reveal)
                    AnimatedVisibility(
                        visible = serverState.isRunning && linkPanelExpanded,
                        enter = fadeIn(tween(180)) + expandVertically(),
                        exit = fadeOut(tween(140)) + shrinkVertically()
                    ) {
                        val urlCopied = copiedKey == "url"
                        val allCopied = copiedKey == "all"
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, bottom = 9.dp)
                                .background(colors.background, CraftShapes.InnerCard)
                                .border(1.dp, colors.primary.copy(alpha = 0.55f), CraftShapes.InnerCard)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = serverState.url,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconChipButton(
                                    icon = if (urlCopied) CraftIcons.Check else CraftIcons.Copy,
                                    label = if (urlCopied) "COPIED" else "URL",
                                    success = urlCopied
                                ) {
                                    copyWithInlineFeedback("url", serverState.url)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "PIN: ${serverState.pin}",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    color = colors.primary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconChipButton(
                                        icon = if (allCopied) CraftIcons.Check else CraftIcons.Copy,
                                        label = if (allCopied) "COPIED" else "ALL",
                                        success = allCopied
                                    ) {
                                        copyWithInlineFeedback("all", "${serverState.url}\nPIN: ${serverState.pin}")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            view.confirmHaptic()
                                            AppRegistry.stopPcLink(context)
                                        },
                                        shape = CraftShapes.Pill,
                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 2.dp),
                                        border = BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.6f))
                                    ) {
                                        Text(
                                            "STOP",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            color = Color(0xFFDC2626)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Collapsible Search Bar
                    AnimatedVisibility(
                        visible = showSearch,
                        enter = fadeIn(tween(160)) + expandVertically(),
                        exit = fadeOut(tween(130)) + shrinkVertically()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                                .background(colors.background, CraftShapes.Pill)
                                .border(1.dp, colors.primary, CraftShapes.Pill)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(CraftIcons.Search, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search messages, code, or files...",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = colors.onSurface, fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                                    cursorBrush = SolidColor(colors.primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Text(
                                text = "×",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = colors.primary,
                                modifier = Modifier.clickable {
                                    if (searchQuery.isNotEmpty()) searchQuery = "" else showSearch = false
                                }
                            )
                        }
                    }

                    // Queued Phone Files Strip (only visible when files are queued)
                    AnimatedVisibility(
                        visible = sharedFiles.isNotEmpty(),
                        enter = fadeIn(tween(160)) + expandVertically(),
                        exit = fadeOut(tween(130)) + shrinkVertically()
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 8.dp)
                        ) {
                            items(sharedFiles, key = { it.id }) { file ->
                                Surface(
                                    color = colors.background,
                                    shape = CraftShapes.Pill,
                                    border = BorderStroke(1.dp, colors.outline),
                                    modifier = Modifier.animateItem()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${file.name} (${AppRegistry.formatBytes(file.sizeBytes)})",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.width(145.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "×",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFDC2626),
                                            modifier = Modifier.clickable {
                                                view.tickHaptic()
                                                AppRegistry.removeSharedFile(file.id)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = colors.outline.copy(alpha = 0.6f))
                }
            }

            // Full-Bleed WhatsApp-Style Chat Canvas (maximized height even with keyboard open!)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(wallpaper.bg)
            ) {
                if (wallpaper.showPattern) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val step = 22.dp.toPx()
                        val r = 1.15.dp.toPx()
                        var y = step / 2f
                        var rowIdx = 0
                        while (y < size.height) {
                            var x = if (rowIdx % 2 == 0) step / 2f else step
                            while (x < size.width) {
                                drawCircle(color = wallpaper.dotColor, radius = r, center = Offset(x, y))
                                x += step
                            }
                            y += step
                            rowIdx++
                        }
                    }
                }

                if (chatRows.isEmpty()) {
                    Surface(
                        color = colors.surface.copy(alpha = 0.92f),
                        shape = CraftShapes.Card,
                        border = BorderStroke(1.dp, colors.outline),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp)
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "No matches for \"$searchQuery\"."
                            } else if (!serverState.isRunning) {
                                "Tap START at the top-right to link your laptop browser, or type notes & paste code right here."
                            } else {
                                "Chat with $activeChatTitle is ready.\nSend messages, code, photos, or drop files."
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(chatRows, key = { it.key }) { row ->
                            when (row) {
                                is ChatFeedRow.DateHeader -> {
                                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = row.label,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier
                                                .background(colors.surface.copy(alpha = 0.94f), CraftShapes.Pill)
                                                .border(1.dp, colors.outline, CraftShapes.Pill)
                                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                is ChatFeedRow.MsgRow -> {
                                    val msg = row.msg
                                    val palette = resolveBubblePalette(msg, darkGraphite, colors.primary)
                                    val attached = msg.fileId?.let { AppRegistry.findAnyFile(it) }
                                    val isCode = msg.fileId == null && looksLikeCode(msg.text)
                                    val isCopied = copiedKey == "msg_${msg.id}"
                                    val bubbleShape = if (palette.alignRight) {
                                        RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
                                    } else {
                                        RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
                                    }
                                    val senderDisplay = if (palette.alignRight) "YOU" else msg.sender

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .animateItem(),
                                        contentAlignment = if (palette.alignRight) Alignment.CenterEnd else Alignment.CenterStart
                                    ) {
                                        Surface(
                                            color = palette.bg,
                                            shape = bubbleShape,
                                            border = BorderStroke(1.dp, palette.border),
                                            shadowElevation = 1.dp,
                                            modifier = Modifier.fillMaxWidth(0.86f)
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "$senderDisplay · ${msg.timestamp}${if (isCode) " · CODE" else ""}",
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = palette.labelColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                        modifier = Modifier.padding(start = 6.dp)
                                                    ) {
                                                        if (msg.fileId == null) {
                                                            IconChipButton(
                                                                icon = if (isCopied) CraftIcons.Check else CraftIcons.Copy,
                                                                label = if (isCopied) "COPIED" else "COPY",
                                                                success = isCopied
                                                            ) {
                                                                copyWithInlineFeedback("msg_${msg.id}", msg.text)
                                                            }
                                                        }
                                                        Box(
                                                            modifier = Modifier
                                                                .tactileClickable(pressedScale = 0.88f) {
                                                                    AppRegistry.chatRelay.deleteMessage(msg.id)
                                                                }
                                                                .background(Color(0xFFDC2626).copy(alpha = 0.11f), CraftShapes.Pill)
                                                                .border(1.dp, Color(0xFFDC2626).copy(alpha = 0.45f), CraftShapes.Pill)
                                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                                        ) {
                                                            Text(
                                                                text = "×",
                                                                fontFamily = FontFamily.Monospace,
                                                                fontWeight = FontWeight.Bold,
                                                                fontSize = 11.sp,
                                                                color = Color(0xFFDC2626)
                                                            )
                                                        }
                                                    }
                                                }

                                                Spacer(Modifier.height(5.dp))

                                                if (isCode) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .background(colors.surface.copy(alpha = 0.85f), CraftShapes.Chip)
                                                            .border(1.dp, colors.outline, CraftShapes.Chip)
                                                            .horizontalScroll(rememberScrollState())
                                                            .padding(9.dp)
                                                    ) {
                                                        Text(
                                                            text = msg.text,
                                                            fontFamily = FontFamily.Monospace,
                                                            fontSize = 11.5.sp,
                                                            lineHeight = 16.sp,
                                                            color = colors.onSurface
                                                        )
                                                    }
                                                } else {
                                                    Text(
                                                        text = msg.text,
                                                        fontSize = 14.sp,
                                                        color = colors.onSurface,
                                                        lineHeight = 19.5.sp
                                                    )
                                                }

                                                if (attached != null) {
                                                    Spacer(Modifier.height(7.dp))
                                                    val isAudio = attached.mimeType.startsWith("audio/")
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .tactileClickable(pressedScale = 0.98f) {
                                                                if (isAudio) {
                                                                    toggleAudioPlay(msg.id, attached.id)
                                                                } else if (attached.mimeType.startsWith("video/")) {
                                                                    openFileExternal(context, attached.uri, attached.mimeType)
                                                                } else {
                                                                    previewAttached = attached
                                                                }
                                                            }
                                                            .background(colors.surface.copy(alpha = 0.94f), CraftShapes.Chip)
                                                            .border(1.dp, palette.border, CraftShapes.Chip)
                                                            .padding(8.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        if (isAudio) {
                                                            val playing = playingMsgId == msg.id
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(34.dp)
                                                                    .background(palette.labelColor, CircleShape),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    imageVector = if (playing) CraftIcons.StopSquare else CraftIcons.Play,
                                                                    contentDescription = if (playing) "Stop" else "Play",
                                                                    tint = Color.White,
                                                                    modifier = Modifier.size(15.dp)
                                                                )
                                                            }
                                                        } else {
                                                            FileThumbnailBox(
                                                                cacheKey = "chat_${attached.id}",
                                                                fileName = attached.name,
                                                                mimeType = attached.mimeType,
                                                                uri = attached.uri,
                                                                size = 40.dp
                                                            )
                                                        }
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = attached.name,
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                text = AppRegistry.formatBytes(attached.sizeBytes),
                                                                fontFamily = FontFamily.Monospace,
                                                                fontSize = 10.sp,
                                                                color = colors.onSurfaceVariant
                                                            )
                                                        }
                                                        Text(
                                                            text = if (isAudio) {
                                                                if (playingMsgId == msg.id) "STOP" else "PLAY"
                                                            } else "OPEN",
                                                            fontFamily = FontFamily.Monospace,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 10.sp,
                                                            color = palette.labelColor
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sleek Single-Row WhatsApp-Style Composer Bar (with expandable + Attach Tray)
            Surface(
                color = colors.surface,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isRecording) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.background, CraftShapes.Pill)
                                .border(1.dp, colors.primary, CraftShapes.Pill)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(modifier = Modifier.size(9.dp).background(Color(0xFFDC2626), CircleShape))
                            Text(
                                text = String.format(Locale.US, "REC %02d:%02d", (recordTicks / 10) / 60, (recordTicks / 10) % 60),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                color = colors.primary
                            )
                            Row(
                                modifier = Modifier.weight(1f).height(24.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                levelBars.forEach { lvl ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height((5 + lvl * 18).dp)
                                            .background(colors.primary, CraftShapes.Pill)
                                    )
                                }
                            }
                            Text(
                                text = "CANCEL",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = Color(0xFFDC2626),
                                modifier = Modifier.clickable {
                                    audioHelper.cancelRecording()
                                    isRecording = false
                                }
                            )
                            Button(
                                onClick = {
                                    view.confirmHaptic()
                                    val saved = audioHelper.stopRecording()
                                    isRecording = false
                                    if (saved != null) {
                                        AppRegistry.addLocalFile(saved, "audio/mp4", label = "Voice note")
                                        Toast.makeText(context, "Voice note sent!", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = CraftShapes.Pill,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("SEND", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                            }
                        }
                    } else {
                        // Expandable Quick-Attach Tray (only appears when user taps +)
                        AnimatedVisibility(
                            visible = showAttachTray,
                            enter = fadeIn(tween(150)) + expandVertically(),
                            exit = fadeOut(tween(120)) + shrinkVertically()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                ComposerPillButton(CraftIcons.Paperclip, "Files", Modifier.weight(1f)) {
                                    filePicker.launch(arrayOf("*/*"))
                                }
                                ComposerPillButton(CraftIcons.Image, "Image", Modifier.weight(1f)) {
                                    imagePicker.launch("image/*")
                                }
                                ComposerPillButton(CraftIcons.Camera, "Camera", Modifier.weight(1f)) {
                                    showAttachTray = false
                                    runCatching {
                                        val dir = File(context.cacheDir, "cam_snaps").apply { mkdirs() }
                                        val stamp = SimpleDateFormat("HHmmss", Locale.getDefault()).format(Date())
                                        val f = File(dir, "cam_$stamp.jpg")
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                        pendingCameraFile = f
                                        cameraLauncher.launch(uri)
                                    }.onFailure {
                                        Toast.makeText(context, "Camera unavailable", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }

                        // Compact Single-Line Input Row
                        val hasDraftText = draftState.text.isNotBlank()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            // + Attach Tray Toggle Button
                            val plusBg by animateColorAsState(
                                targetValue = if (showAttachTray) colors.primary else colors.background,
                                animationSpec = tween(160),
                                label = "plusBg"
                            )
                            val plusFg by animateColorAsState(
                                targetValue = if (showAttachTray) colors.onPrimary else colors.onSurface,
                                animationSpec = tween(160),
                                label = "plusFg"
                            )
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .tactileClickable(pressedScale = 0.90f) { showAttachTray = !showAttachTray }
                                    .background(plusBg, CircleShape)
                                    .border(1.dp, if (showAttachTray) colors.primary else colors.outline, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(CraftIcons.Plus, contentDescription = "Attach", tint = plusFg, modifier = Modifier.size(19.dp))
                            }

                            // Pill Text Input (supports clipboard image paste)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(colors.background, RoundedCornerShape(22.dp))
                                    .border(1.dp, colors.outline, RoundedCornerShape(22.dp))
                                    .padding(horizontal = 14.dp, vertical = 11.dp)
                            ) {
                                BasicTextField(
                                    state = draftState,
                                    textStyle = TextStyle(
                                        color = colors.onSurface,
                                        fontSize = 14.sp,
                                        lineHeight = 19.sp
                                    ),
                                    cursorBrush = SolidColor(colors.primary),
                                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 4),
                                    decorator = { innerTextField ->
                                        if (draftState.text.isEmpty()) {
                                            Text(
                                                text = "Message, code, or paste image...",
                                                fontSize = 13.5.sp,
                                                color = colors.onSurfaceVariant
                                            )
                                        }
                                        innerTextField()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .contentReceiver(imagePasteReceiver)
                                )
                            }

                            // Smart Action Circle: Send when typing, Mic when empty (WhatsApp style)
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .tactileClickable(pressedScale = 0.90f) {
                                        if (hasDraftText) {
                                            val txt = draftState.text.toString()
                                            if (txt.isNotBlank()) {
                                                view.confirmHaptic()
                                                AppRegistry.chatRelay.addMessage("PHONE", txt, senderType = "SELF")
                                                draftState.clearText()
                                            }
                                        } else {
                                            showAttachTray = false
                                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                                isRecording = audioHelper.startRecording()
                                            } else {
                                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        }
                                    }
                                    .background(colors.primary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(
                                    targetState = hasDraftText,
                                    transitionSpec = {
                                        (fadeIn(tween(140)) + scaleIn(initialScale = 0.75f)) togetherWith
                                            (fadeOut(tween(110)) + scaleOut(targetScale = 0.75f))
                                    },
                                    label = "sendOrMic"
                                ) { sending ->
                                    Icon(
                                        imageVector = if (sending) CraftIcons.Send else CraftIcons.Mic,
                                        contentDescription = if (sending) "Send" else "Record Voice Note",
                                        tint = colors.onPrimary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreeDotsVerticalIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val cx = size.width / 2f
        val r = 1.6.dp.toPx()
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.24f))
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.50f))
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.76f))
    }
}

private fun resolveWallpaperStyle(style: String, dark: Boolean): WallpaperStyle {
    return when (style.uppercase(Locale.US)) {
        "MINT" -> if (dark) {
            WallpaperStyle(Color(0xFF0C1410), Color(0xFFFFFFFF).copy(alpha = 0.05f), true)
        } else {
            WallpaperStyle(Color(0xFFDCE8DF), Color(0xFF15803D).copy(alpha = 0.09f), true)
        }
        "SKY" -> if (dark) {
            WallpaperStyle(Color(0xFF0C1118), Color(0xFFFFFFFF).copy(alpha = 0.05f), true)
        } else {
            WallpaperStyle(Color(0xFFDFE7F0), Color(0xFF1D4ED8).copy(alpha = 0.08f), true)
        }
        "MINIMAL" -> if (dark) {
            WallpaperStyle(Color(0xFF111210), Color.Transparent, false)
        } else {
            WallpaperStyle(Color(0xFFEFECE4), Color.Transparent, false)
        }
        else -> if (dark) {
            WallpaperStyle(Color(0xFF0D0F0D), Color(0xFFFFFFFF).copy(alpha = 0.05f), true)
        } else {
            WallpaperStyle(Color(0xFFE6DFD2), Color(0xFF181816).copy(alpha = 0.07f), true)
        }
    }
}

private fun resolveBubblePalette(msg: ChatMessage, dark: Boolean, primary: Color): BubblePalette {
    val type = msg.senderType.uppercase(Locale.US).ifEmpty {
        when (msg.sender.trim().uppercase(Locale.US)) {
            "PHONE", "YOU", "ME" -> "SELF"
            "LAPTOP", "PC", "BROWSER" -> "LAPTOP"
            else -> "PHONE"
        }
    }
    return when (type) {
        "SELF" -> if (dark) {
            BubblePalette(
                bg = Color(0xFF2D1E14),
                border = Color(0xFF8C4E27),
                labelColor = primary,
                alignRight = true
            )
        } else {
            BubblePalette(
                bg = Color(0xFFFFEFE6),
                border = Color(0xFFFFBC99),
                labelColor = Color(0xFFD94300),
                alignRight = true
            )
        }
        "LAPTOP" -> if (dark) {
            BubblePalette(
                bg = Color(0xFF152233),
                border = Color(0xFF2D4A6E),
                labelColor = Color(0xFF60A5FA),
                alignRight = false
            )
        } else {
            BubblePalette(
                bg = Color(0xFFEAF3FF),
                border = Color(0xFFB3D1F7),
                labelColor = Color(0xFF1D4ED8),
                alignRight = false
            )
        }
        else -> if (dark) {
            BubblePalette(
                bg = Color(0xFF13291E),
                border = Color(0xFF2A5E42),
                labelColor = Color(0xFF4ADE80),
                alignRight = false
            )
        } else {
            BubblePalette(
                bg = Color(0xFFE8F8EE),
                border = Color(0xFFA7E3BE),
                labelColor = Color(0xFF15803D),
                alignRight = false
            )
        }
    }
}

@Composable
private fun ComposerPillButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .tactileClickable(pressedScale = 0.93f, onClick = onClick)
            .background(colors.background, CraftShapes.Pill)
            .border(1.dp, colors.outline, CraftShapes.Pill)
            .padding(vertical = 8.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = colors.primary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun IconChipButton(
    icon: ImageVector?,
    label: String,
    highlight: Boolean = false,
    success: Boolean = false,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val activeBg by animateColorAsState(
        targetValue = when {
            success -> Color(0xFF16A34A)
            highlight -> colors.primary
            else -> colors.surface
        },
        animationSpec = tween(170),
        label = "chipBg"
    )
    val activeFg by animateColorAsState(
        targetValue = if (success || highlight) Color.White else colors.onSurface,
        animationSpec = tween(170),
        label = "chipFg"
    )
    val activeBorder by animateColorAsState(
        targetValue = when {
            success -> Color(0xFF16A34A)
            highlight -> colors.primary
            else -> colors.outline
        },
        animationSpec = tween(170),
        label = "chipBorder"
    )

    Row(
        modifier = Modifier
            .tactileClickable(pressedScale = 0.92f, onClick = onClick)
            .background(activeBg, CraftShapes.Pill)
            .border(1.dp, activeBorder, CraftShapes.Pill)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = label, tint = activeFg, modifier = Modifier.size(12.dp))
        }
        if (label.isNotEmpty()) {
            Text(
                text = label,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp,
                color = activeFg,
                maxLines = 1
            )
        }
    }
}

private fun looksLikeCode(text: String): Boolean {
    return text.contains("\n") || Regex("[<>{};]|#include|function |class |public |const |import ").containsMatchIn(text)
}

private fun formatDateDivider(epochMs: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
    val now = Calendar.getInstance()
    val yest = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val full = SimpleDateFormat("EEEE, dd MMM yyyy", Locale.getDefault()).format(Date(epochMs))
    return when {
        cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) -> "Today · $full"
        cal.get(Calendar.YEAR) == yest.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == yest.get(Calendar.DAY_OF_YEAR) -> "Yesterday · $full"
        else -> full
    }
}

private fun runExport(context: Context, format: String) {
    runCatching {
        val saved = AppRegistry.exportChat(context, format)
        Toast.makeText(context, "Saved to $saved", Toast.LENGTH_LONG).show()
    }.onFailure {
        Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show()
    }
}