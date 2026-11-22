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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.beamlocal.app.ui.components.QuickImagePreviewDialog
import com.beamlocal.app.ui.components.openFileExternal
import com.beamlocal.app.ui.theme.GravitonTitle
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PcLinkScreen(onOpenDrawer: () -> Unit = {}) {
    val context = LocalContext.current
    val view = LocalView.current
    val serverState by AppRegistry.serverState.collectAsState()
    val sharedFiles by AppRegistry.sharedFiles.collectAsState()
    val receivedFiles by AppRegistry.receivedFiles.collectAsState()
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

    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showChatMenu by remember { mutableStateOf(false) }
    var showRetMenu by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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

    val activeChatTitle = chats.firstOrNull { it.id == activeChatId }?.title ?: "Main Chat"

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

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) AppRegistry.addSharedUris(context, uris)
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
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
    val sharp = RoundedCornerShape(4.dp)

    previewAttached?.let { att ->
        QuickImagePreviewDialog(
            fileName = att.name,
            uri = att.uri,
            mimeType = att.mimeType,
            onDismiss = { previewAttached = null }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = {
                Text("Delete Chat?", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            },
            text = {
                Text("Permanently remove \"$activeChatTitle\" and all messages inside it?", fontSize = 13.sp)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        view.confirmHaptic()
                        showDeleteConfirm = false
                        AppRegistry.chatRelay.deleteChat(activeChatId)
                        Toast.makeText(context, "Chat deleted", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("DELETE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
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
        ) {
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
                        GravitonTitle("PC Link")
                    }
                }
                Text(
                    text = if (serverState.isRunning) "LIVE · IN:${receivedFiles.size}" else "OFFLINE",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (serverState.isRunning) colors.primary else colors.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(8.dp))

            // Server Control Card with smooth height morph & inline COPIED feedback
            Surface(
                color = colors.surface,
                shape = sharp,
                border = BorderStroke(1.dp, colors.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    if (serverState.isRunning) {
                        val urlCopied = copiedKey == "url"
                        val allCopied = copiedKey == "all"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = serverState.url,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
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
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "PIN: ${serverState.pin}",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = colors.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                    shape = sharp,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    border = BorderStroke(1.dp, colors.onSurface)
                                ) {
                                    Text("STOP", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                }
                            }
                        }
                    } else {
                        Text(
                            text = serverState.statusNote,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = {
                                view.confirmHaptic()
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                                    != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    AppRegistry.startPcLink(context)
                                }
                            },
                            shape = sharp,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("START PC LINK (WI-FI OR HOTSPOT)", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = sharedFiles.isNotEmpty(),
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(140)) + shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(sharedFiles, key = { it.id }) { file ->
                            Surface(
                                color = colors.surface,
                                shape = sharp,
                                border = BorderStroke(1.dp, colors.outline),
                                modifier = Modifier.animateItem()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${file.name} (${AppRegistry.formatBytes(file.sizeBytes)})",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(155.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "×",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.primary,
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
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = colors.outline)
            Spacer(Modifier.height(6.dp))

            // Chat Toolbar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    IconChipButton(null, "$activeChatTitle ▾", maxChars = 13) {
                        showChatMenu = true
                    }
                    DropdownMenu(expanded = showChatMenu, onDismissRequest = { showChatMenu = false }) {
                        chats.forEach { chat ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (chat.id == activeChatId) "● ${chat.title}" else chat.title,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp
                                    )
                                },
                                onClick = {
                                    view.tickHaptic()
                                    AppRegistry.chatRelay.switchChat(chat.id)
                                    showChatMenu = false
                                }
                            )
                        }
                    }
                }

                IconChipButton(CraftIcons.Plus, "New") {
                    AppRegistry.chatRelay.createNewChat()
                    Toast.makeText(context, "New chat started", Toast.LENGTH_SHORT).show()
                }

                IconChipButton(CraftIcons.Trash, "") {
                    showDeleteConfirm = true
                }

                IconChipButton(CraftIcons.Search, "", highlight = showSearch) {
                    showSearch = !showSearch
                    if (!showSearch) searchQuery = ""
                }

                Box {
                    IconChipButton(CraftIcons.Timer, retention.label) {
                        showRetMenu = true
                    }
                    DropdownMenu(expanded = showRetMenu, onDismissRequest = { showRetMenu = false }) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "AUTO-DELETE OLD CHATS",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = colors.onSurfaceVariant
                                )
                            },
                            onClick = {},
                            enabled = false
                        )
                        ChatRetention.entries.forEach { mode ->
                            val isSelected = mode == retention
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isSelected) "● ${mode.fullLabel}" else mode.fullLabel,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) colors.primary else colors.onSurface,
                                        fontSize = 13.sp
                                    )
                                },
                                onClick = {
                                    view.tickHaptic()
                                    AppRegistry.chatRelay.setRetention(mode)
                                    showRetMenu = false
                                    Toast.makeText(context, "Auto-delete: ${mode.fullLabel}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                Box {
                    IconChipButton(CraftIcons.Export, "") {
                        showExportMenu = true
                    }
                    DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Export as .TXT", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                            onClick = { showExportMenu = false; view.confirmHaptic(); runExport(context, "txt") }
                        )
                        DropdownMenuItem(
                            text = { Text("Export as .HTML", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                            onClick = { showExportMenu = false; view.confirmHaptic(); runExport(context, "html") }
                        )
                        DropdownMenuItem(
                            text = { Text("Export as .PDF", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                            onClick = { showExportMenu = false; view.confirmHaptic(); runExport(context, "pdf") }
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showSearch,
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(140)) + shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surface, sharp)
                            .border(1.dp, colors.primary, sharp)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(CraftIcons.Search, contentDescription = "Search", tint = colors.primary, modifier = Modifier.size(15.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search inside $activeChatTitle...",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = colors.onSurface,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp
                                ),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Text(
                                text = "×",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                                modifier = Modifier.clickable {
                                    view.tickHaptic()
                                    searchQuery = ""
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Live Chat Feed with fluid item animations
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(chatRows, key = { it.key }) { row ->
                    when (row) {
                        is ChatFeedRow.DateHeader -> {
                            Box(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    color = colors.surfaceVariant,
                                    shape = sharp,
                                    border = BorderStroke(1.dp, colors.outline)
                                ) {
                                    Text(
                                        text = row.label,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        is ChatFeedRow.MsgRow -> {
                            val msg = row.msg
                            val isPhone = msg.sender == "PHONE"
                            val attached = remember(msg.fileId, sharedFiles.size, receivedFiles.size) {
                                msg.fileId?.let { AppRegistry.findAnyFile(it) }
                            }
                            val isAudio = msg.fileId != null && (msg.mimeType?.startsWith("audio/") == true)
                            val isImage = msg.fileId != null && (msg.mimeType?.startsWith("image/") == true)
                            val isCode = msg.fileId == null && (
                                msg.text.contains("\n") ||
                                    msg.text.contains("{") ||
                                    msg.text.contains("<") ||
                                    msg.text.contains(";")
                                )
                            val msgCopied = copiedKey == "msg_${msg.id}"

                            Surface(
                                color = if (isPhone) colors.surfaceVariant else colors.surface,
                                shape = sharp,
                                border = BorderStroke(1.dp, if (isPhone) colors.onSurface else colors.outline),
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${msg.sender} · ${msg.timestamp}${if (isCode) " · CODE" else ""}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = colors.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            if (isAudio) {
                                                val isPlaying = playingMsgId == msg.id
                                                IconChipButton(
                                                    icon = if (isPlaying) CraftIcons.StopSquare else CraftIcons.Play,
                                                    label = if (isPlaying) "STOP" else "PLAY",
                                                    highlight = isPlaying
                                                ) {
                                                    toggleAudioPlay(msg.id, msg.fileId!!)
                                                }
                                            } else if (attached != null && !isImage) {
                                                IconChipButton(null, "OPEN", highlight = true) {
                                                    openFileExternal(context, attached.uri, attached.mimeType)
                                                }
                                            } else if (!isImage) {
                                                IconChipButton(
                                                    icon = if (msgCopied) CraftIcons.Check else CraftIcons.Copy,
                                                    label = if (msgCopied) "COPIED" else "COPY",
                                                    success = msgCopied
                                                ) {
                                                    copyWithInlineFeedback("msg_${msg.id}", msg.text)
                                                }
                                            }
                                            IconChipButton(null, "×") {
                                                AppRegistry.chatRelay.deleteMessage(msg.id)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    if (isCode) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(colors.background, sharp)
                                                .border(1.dp, colors.outline, sharp)
                                                .horizontalScroll(rememberScrollState())
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = msg.text,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.sp
                                            )
                                        }
                                    } else if (attached != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    view.tickHaptic()
                                                    if (isImage) previewAttached = attached
                                                    else if (isAudio) toggleAudioPlay(msg.id, msg.fileId!!)
                                                    else openFileExternal(context, attached.uri, attached.mimeType)
                                                }
                                        ) {
                                            FileThumbnailBox(
                                                cacheKey = "chat_${attached.id}",
                                                fileName = attached.name,
                                                mimeType = attached.mimeType,
                                                uri = attached.uri,
                                                size = if (isImage) 64.dp else 40.dp
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(text = msg.text, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    text = if (isImage) "Tap thumbnail to preview" else if (isAudio) "Tap Play to listen" else "Tap to open file",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 9.5.sp,
                                                    color = colors.primary
                                                )
                                            }
                                        }
                                    } else {
                                        Text(text = msg.text, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Bottom Composer with smooth height transition
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                    .background(colors.surface, sharp)
                    .border(1.dp, if (isRecording) colors.primary else colors.outline, sharp)
                    .padding(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconChipButton(CraftIcons.Paperclip, "Files") {
                        filePicker.launch(arrayOf("*/*"))
                    }
                    IconChipButton(CraftIcons.Image, "Image") {
                        imagePicker.launch("image/*")
                    }
                    IconChipButton(CraftIcons.Camera, "Camera") {
                        val stamp = SimpleDateFormat("HHmmss", Locale.getDefault()).format(Date())
                        val photoFile = File(context.cacheDir, "cam_$stamp.jpg")
                        pendingCameraFile = photoFile
                        val photoUri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            photoFile
                        )
                        cameraLauncher.launch(photoUri)
                    }
                    IconChipButton(
                        icon = CraftIcons.Mic,
                        label = if (isRecording) "Rec" else "Mic",
                        highlight = isRecording
                    ) {
                        if (!isRecording) {
                            stopPlayback()
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED
                            ) {
                                isRecording = audioHelper.startRecording()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRecording) {
                        val totalSec = recordTicks / 10
                        val timerLabel = String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)

                        IconChipButton(CraftIcons.Trash, "") {
                            audioHelper.cancelRecording()
                            isRecording = false
                            Toast.makeText(context, "Recording cancelled", Toast.LENGTH_SHORT).show()
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .background(colors.background, sharp)
                                .border(1.dp, colors.primary, sharp)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(colors.primary, CircleShape)
                            )
                            Text(
                                text = timerLabel,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = colors.primary
                            )
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                levelBars.forEach { level ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height((6 + (level * 22)).dp)
                                            .background(colors.primary, RoundedCornerShape(1.dp))
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(colors.background, sharp)
                                .border(1.dp, colors.outline, sharp)
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            if (draftState.text.isEmpty()) {
                                Text(
                                    text = "Message, code, or paste image...",
                                    fontSize = 13.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            BasicTextField(
                                state = draftState,
                                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                                textStyle = TextStyle(
                                    color = colors.onSurface,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp
                                ),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .contentReceiver(imagePasteReceiver)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (isRecording) {
                                view.confirmHaptic()
                                isRecording = false
                                val rec = audioHelper.stopRecording()
                                if (rec != null) {
                                    AppRegistry.addLocalFile(rec, "audio/mp4", label = "Voice note")
                                    Toast.makeText(context, "Voice note sent!", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Recording too short", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                val txt = draftState.text.toString()
                                if (txt.isNotBlank()) {
                                    view.confirmHaptic()
                                    AppRegistry.chatRelay.addMessage("PHONE", txt)
                                    draftState.clearText()
                                }
                            }
                        },
                        shape = sharp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary)
                    ) {
                        Icon(
                            imageVector = CraftIcons.Send,
                            contentDescription = "Send",
                            tint = colors.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IconChipButton(
    icon: ImageVector?,
    label: String,
    highlight: Boolean = false,
    success: Boolean = false,
    maxChars: Int = 32,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val sharp = RoundedCornerShape(3.dp)
    val shown = if (label.length > maxChars) label.take(maxChars - 1) + "…" else label
    val successGreen = Color(0xFF16A34A)

    val bg by animateColorAsState(
        targetValue = when {
            success -> successGreen.copy(alpha = 0.14f)
            highlight -> colors.primary
            else -> colors.background
        },
        animationSpec = tween(180),
        label = "chipBg"
    )
    val border by animateColorAsState(
        targetValue = when {
            success -> successGreen
            highlight -> colors.primary
            else -> colors.outline
        },
        animationSpec = tween(180),
        label = "chipBorder"
    )
    val fg by animateColorAsState(
        targetValue = when {
            success -> successGreen
            highlight -> colors.onPrimary
            else -> colors.onSurface
        },
        animationSpec = tween(180),
        label = "chipFg"
    )

    Row(
        modifier = Modifier
            .tactileClickable(pressedScale = 0.94f, onClick = onClick)
            .background(bg, sharp)
            .border(1.dp, border, sharp)
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label.ifEmpty { "Action" },
                tint = fg,
                modifier = Modifier.size(13.dp)
            )
        }
        if (shown.isNotEmpty()) {
            Text(
                text = shown,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = fg
            )
        }
    }
}

private fun formatDateDivider(epochMs: Long): String {
    val target = Calendar.getInstance().apply { timeInMillis = epochMs }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val formatted = SimpleDateFormat("EEEE, dd MMM yyyy", Locale.getDefault()).format(Date(epochMs))

    fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    return when {
        sameDay(target, today) -> "Today · $formatted"
        sameDay(target, yesterday) -> "Yesterday · $formatted"
        else -> formatted
    }
}

private fun runExport(context: Context, format: String) {
    if (AppRegistry.chatRelay.messages.value.isEmpty()) {
        Toast.makeText(context, "Nothing to export yet", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val saved = AppRegistry.exportChat(context, format)
        Toast.makeText(context, "Saved: $saved", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}