package com.beamlocal.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamlocal.app.R
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.AppSection
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.ReceivedFileItem
import com.beamlocal.app.ui.components.CraftIcons
import com.beamlocal.app.ui.components.FileThumbnailBox
import com.beamlocal.app.ui.components.QuickFilePreviewDialog
import com.beamlocal.app.ui.components.openFileExternal
import com.beamlocal.app.ui.components.resolveFileBadge
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.LiveStatusDot
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable

@Composable
fun DashboardScreen(
    onOpenDrawer: () -> Unit,
    onNavigate: (AppSection) -> Unit,
    onOpenCategory: (FileCategory) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val serverState by AppRegistry.serverState.collectAsState()
    val alias by AppRegistry.trustStore.deviceAlias.collectAsState()
    val darkGraphite by AppRegistry.trustStore.useDarkGraphite.collectAsState()
    val peers by AppRegistry.udpBeacon.peers.collectAsState()
    val messages by AppRegistry.chatRelay.messages.collectAsState()
    val receivedFiles by AppRegistry.receivedFiles.collectAsState()

    var previewItem by remember { mutableStateOf<ReceivedFileItem?>(null) }
    var lastLiveBanner by remember { mutableStateOf("") }
    if (serverState.isRunning && serverState.url.isNotEmpty()) {
        lastLiveBanner = "LIVE · ${serverState.url.removePrefix("http://")} · PIN ${serverState.pin}"
    }

    LaunchedEffect(Unit) {
        AppRegistry.startRadarOnly(context)
    }

    val colors = MaterialTheme.colorScheme

    previewItem?.let { item ->
        val uri = item.uri
        if (uri != null) {
            QuickFilePreviewDialog(
                fileName = item.name,
                uri = uri,
                mimeType = item.mimeType,
                sizeBytes = item.sizeBytes,
                bucket = "Downloads/GravitonDrop",
                onDismiss = { previewItem = null }
            )
        }
    }

    Scaffold(containerColor = colors.background) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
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
                        Icon(CraftIcons.Menu, contentDescription = "Menu", tint = colors.onSurface, modifier = Modifier.size(19.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveStatusDot(isLive = serverState.isRunning, size = 8.dp)
                        Spacer(Modifier.size(5.dp))
                        Column {
                            Text(
                                text = "GRAVITON DROP",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = alias,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .tactileClickable(pressedScale = 0.88f, haptic = false) {
                            view.confirmHaptic()
                            val next = !darkGraphite
                            AppRegistry.trustStore.setDarkGraphite(next)
                            Toast.makeText(
                                context,
                                if (next) "Matte Graphite + Amber" else "Warm Paper Daylight",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .background(colors.surface, CraftShapes.Button)
                        .border(1.dp, colors.outline, CraftShapes.Button)
                        .padding(8.dp)
                ) {
                    AnimatedContent(
                        targetState = darkGraphite,
                        transitionSpec = {
                            (fadeIn(tween(220)) + scaleIn(initialScale = 0.72f)) togetherWith
                                (fadeOut(tween(160)) + scaleOut(targetScale = 0.72f))
                        },
                        label = "themeIcon"
                    ) { isDark ->
                        Icon(
                            imageVector = if (isDark) CraftIcons.Sun else CraftIcons.Moon,
                            contentDescription = "Switch Theme",
                            tint = colors.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = serverState.isRunning,
                enter = fadeIn(tween(200)) + expandVertically(),
                exit = fadeOut(tween(160)) + shrinkVertically()
            ) {
                Surface(
                    color = colors.surface,
                    shape = CraftShapes.Card,
                    border = BorderStroke(1.5.dp, colors.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactileClickable(pressedScale = 0.98f) { onNavigate(AppSection.PC_LINK) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = lastLiveBanner,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "STOP",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = colors.onSurface,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .background(colors.background, CraftShapes.Pill)
                                .border(1.dp, colors.outline, CraftShapes.Pill)
                                .clickable {
                                    view.confirmHaptic()
                                    AppRegistry.stopPcLink(context)
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            DashboardHeroCard(
                icon = CraftIcons.Laptop,
                iconWidth = 30.dp,
                iconHeight = 30.dp,
                title = "PC Link & Chat",
                description = "Send files, screenshots, code & chat directly with your laptop browser.",
                badgeText = if (messages.isEmpty()) "LAPTOP" else "${messages.size} MSGS",
                onClick = { onNavigate(AppSection.PC_LINK) }
            )

            DashboardHeroCard(
                icon = CraftIcons.PhoneShare,
                iconWidth = 34.dp,
                iconHeight = 28.dp,
                title = "Phone File Share",
                description = "1-tap offline sharing between mobiles over Wi-Fi or Hotspot with zero PINs.",
                badgeText = if (peers.isNotEmpty()) "${peers.size} NEARBY" else "OFFLINE P2P",
                onClick = { onNavigate(AppSection.RADAR) }
            )

            // Smart Files & APKs Card
            Surface(
                color = colors.surface,
                shape = CraftShapes.Card,
                border = BorderStroke(1.dp, colors.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .tactileClickable(pressedScale = 0.98f) { onNavigate(AppSection.PICKER) }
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
                                Icon(CraftIcons.Folder, contentDescription = null, tint = colors.primary, modifier = Modifier.size(17.dp))
                            }
                            Text(
                                text = "Smart Files & APKs",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.5.sp
                            )
                        }
                        Text(
                            text = "OPEN ->",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary
                        )
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = "Browse & preview PDFs, Audio, WhatsApp photos, videos & installed apps without folder hunting.",
                        fontSize = 12.5.sp,
                        color = colors.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(11.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FileCategory.entries.forEach { cat ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tactileClickable(pressedScale = 0.92f) { onOpenCategory(cat) }
                                    .background(colors.background, CraftShapes.Pill)
                                    .border(1.dp, colors.outline, CraftShapes.Pill)
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cat.label.uppercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    color = colors.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Recent Drops Inbox Card
            Surface(
                color = colors.surface,
                shape = CraftShapes.Card,
                border = BorderStroke(1.dp, colors.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Chip)
                                    .border(1.dp, colors.primary.copy(alpha = 0.28f), CraftShapes.Chip),
                                contentAlignment = Alignment.Center
                            ) {
                                DropTrayIcon(tint = colors.primary, size = 17.dp)
                            }
                            Column {
                                Text(
                                    text = "Recent Drops",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = "Downloads/GravitonDrop",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }

                        val hasFiles = receivedFiles.isNotEmpty()
                        Text(
                            text = if (hasFiles) "${receivedFiles.size} ${if (receivedFiles.size == 1) "FILE" else "FILES"}" else "INBOX",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (hasFiles) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier
                                .background(
                                    if (hasFiles) colors.primary.copy(alpha = 0.12f) else colors.background,
                                    CraftShapes.Pill
                                )
                                .border(
                                    1.dp,
                                    if (hasFiles) colors.primary.copy(alpha = 0.4f) else colors.outline,
                                    CraftShapes.Pill
                                )
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    if (receivedFiles.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.background, CraftShapes.InnerCard)
                                .border(1.dp, colors.outline.copy(alpha = 0.7f), CraftShapes.InnerCard)
                                .padding(horizontal = 16.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(colors.primary.copy(alpha = 0.10f), CircleShape)
                                    .border(1.dp, colors.primary.copy(alpha = 0.25f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                DropTrayIcon(tint = colors.primary, size = 18.dp)
                            }
                            Spacer(Modifier.height(9.dp))
                            Text(
                                text = "No received files yet",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = colors.onSurface
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "Drops from PC Link or nearby phones land right here for 1-tap preview & opening.",
                                fontSize = 11.5.sp,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 16.sp
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            receivedFiles.take(5).forEach { item ->
                                val badge = remember(item.name, item.mimeType) {
                                    resolveFileBadge(item.name, item.mimeType)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tactileClickable(pressedScale = 0.985f) {
                                            val uri = item.uri ?: return@tactileClickable
                                            if (item.mimeType.startsWith("video/")) {
                                                openFileExternal(context, uri, item.mimeType)
                                            } else {
                                                previewItem = item
                                            }
                                        }
                                        .background(colors.background, CraftShapes.InnerCard)
                                        .border(1.dp, colors.outline, CraftShapes.InnerCard)
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    FileThumbnailBox(
                                        cacheKey = "recv_${item.id}",
                                        fileName = item.name,
                                        mimeType = item.mimeType,
                                        uri = item.uri,
                                        size = 42.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.name,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = badge.label,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier
                                                    .background(badge.bg, CraftShapes.Pill)
                                                    .padding(horizontal = 6.dp, vertical = 1.5.dp)
                                            )
                                            Text(
                                                text = "${AppRegistry.formatBytes(item.sizeBytes)} · ${item.timestamp}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        text = "OPEN",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.primary,
                                        modifier = Modifier
                                            .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Pill)
                                            .border(1.dp, colors.primary.copy(alpha = 0.35f), CraftShapes.Pill)
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Studio Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 10.dp),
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

@Composable
private fun DropTrayIcon(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.11f).coerceAtLeast(1.8f)

        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.14f),
            end = Offset(w * 0.5f, h * 0.64f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.30f, h * 0.45f),
            end = Offset(w * 0.5f, h * 0.65f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.70f, h * 0.45f),
            end = Offset(w * 0.5f, h * 0.65f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.16f, h * 0.66f),
            end = Offset(w * 0.16f, h * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.16f, h * 0.86f),
            end = Offset(w * 0.84f, h * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.84f, h * 0.66f),
            end = Offset(w * 0.84f, h * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun DashboardHeroCard(
    icon: ImageVector,
    iconWidth: Dp,
    iconHeight: Dp,
    title: String,
    description: String,
    badgeText: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Surface(
        color = colors.surface,
        shape = CraftShapes.Card,
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.975f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .background(colors.primary.copy(alpha = 0.09f), CraftShapes.InnerCard)
                    .border(1.dp, colors.primary.copy(alpha = 0.28f), CraftShapes.InnerCard),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = colors.primary,
                    modifier = Modifier.size(width = iconWidth, height = iconHeight)
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.onSurface
                    )
                    Text(
                        text = badgeText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                        modifier = Modifier
                            .background(colors.background, CraftShapes.Pill)
                            .border(1.dp, colors.outline, CraftShapes.Pill)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    fontSize = 12.5.sp,
                    color = colors.onSurfaceVariant,
                    lineHeight = 17.sp
                )
            }
        }
    }
}