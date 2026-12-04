package com.beamlocal.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.features.indexer.WhatsAppMediaBridge
import com.beamlocal.app.features.indexer.WhatsAppMediaEntry
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun WhatsAppStatusesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val waGreen = Color(0xFF16A34A)

    var hasAllFiles by remember { mutableStateOf(PermissionHelper.hasAllFilesAccess(context)) }
    var filter by remember { mutableStateOf("ALL") } // ALL, PHOTOS, VIDEOS
    var reloadNonce by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<WhatsAppMediaEntry>>(emptyList()) }
    var savedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var previewEntry by remember { mutableStateOf<WhatsAppMediaEntry?>(null) }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        reloadNonce++
    }

    LaunchedEffect(hasAllFiles, reloadNonce) {
        loading = true
        items = if (hasAllFiles) {
            withContext(Dispatchers.IO) {
                WhatsAppMediaBridge.listMedia(context, "statuses", 120)
            }
        } else {
            emptyList()
        }
        loading = false
    }

    val visibleItems = remember(items, filter) {
        when (filter) {
            "PHOTOS" -> items.filter { it.mimeType.startsWith("image/") }
            "VIDEOS" -> items.filter { it.mimeType.startsWith("video/") }
            else -> items
        }
    }

    previewEntry?.let { entry ->
        QuickFilePreviewDialog(
            fileName = entry.name,
            uri = entry.uri,
            mimeType = entry.mimeType,
            sizeBytes = entry.sizeBytes,
            onDismiss = { previewEntry = null }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.surface,
            shape = CraftShapes.Dialog,
            border = BorderStroke(1.2.dp, waGreen.copy(alpha = 0.5f)),
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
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
                                .size(34.dp)
                                .background(waGreen.copy(alpha = 0.14f), CircleShape)
                                .border(1.dp, waGreen.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(CraftIcons.WhatsApp, contentDescription = null, tint = waGreen, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text(
                                text = "WhatsApp Statuses",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = colors.onSurface
                            )
                            Text(
                                text = "Private cache · No seen receipt sent",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                color = waGreen
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .tactileClickable(pressedScale = 0.90f) {
                                    hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
                                    reloadNonce++
                                }
                                .background(colors.background, CircleShape)
                                .border(1.dp, colors.outline, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(CraftIcons.Refresh, contentDescription = "Refresh", tint = colors.onSurface, modifier = Modifier.size(15.dp))
                        }
                        Text(
                            text = "CLOSE",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = colors.onSurface,
                            modifier = Modifier
                                .tactileClickable(pressedScale = 0.92f, onClick = onDismiss)
                                .background(colors.background, CraftShapes.Pill)
                                .border(1.dp, colors.outline, CraftShapes.Pill)
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }
                }

                // Filter Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ALL" to "All", "PHOTOS" to "Photos", "VIDEOS" to "Videos").forEach { (key, label) ->
                            val active = filter == key
                            Text(
                                text = label,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                color = if (active) Color.White else colors.onSurface,
                                modifier = Modifier
                                    .tactileClickable(pressedScale = 0.92f) { filter = key }
                                    .background(if (active) waGreen else colors.background, CraftShapes.Pill)
                                    .border(1.dp, if (active) waGreen else colors.outline, CraftShapes.Pill)
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Text(
                        text = "${visibleItems.size} items",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = colors.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = colors.outline.copy(alpha = 0.6f))

                // Body
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.background)
                ) {
                    when {
                        !hasAllFiles -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "All Files Access Required",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = "Android hides WhatsApp's .Statuses cache folder unless All Files Access is enabled. Turn it ON to view & save cached statuses privately.",
                                    fontSize = 12.5.sp,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 18.sp
                                )
                                Button(
                                    onClick = {
                                        runCatching {
                                            allFilesLauncher.launch(PermissionHelper.allFilesAccessIntent(context))
                                        }.onFailure {
                                            Toast.makeText(context, "Open Settings -> All Files Access", Toast.LENGTH_LONG).show()
                                        }
                                    },
                                    shape = CraftShapes.Button,
                                    colors = ButtonDefaults.buttonColors(containerColor = waGreen)
                                ) {
                                    Text("ALLOW ALL FILES ACCESS", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                }
                            }
                        }

                        loading -> {
                            Text(
                                text = "Scanning WhatsApp .Statuses cache...",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }

                        visibleItems.isEmpty() -> {
                            Text(
                                text = "No cached statuses found yet.\n\nOpen WhatsApp → Updates tab once so WhatsApp preloads recent statuses, then tap Refresh here.",
                                fontSize = 12.5.sp,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 19.sp,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp)
                            )
                        }

                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(visibleItems, key = { it.id }) { item ->
                                    val isVideo = item.mimeType.startsWith("video/")
                                    val isSaved = item.id in savedIds
                                    Surface(
                                        color = colors.surface,
                                        shape = CraftShapes.InnerCard,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSaved) waGreen.copy(alpha = 0.65f) else colors.outline
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(136.dp)
                                                    .tactileClickable(pressedScale = 0.97f) {
                                                        if (isVideo) {
                                                            openFileExternal(context, item.uri, item.mimeType)
                                                        } else {
                                                            previewEntry = item
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                FileThumbnailBox(
                                                    cacheKey = "wastat_${item.id}",
                                                    fileName = item.name,
                                                    mimeType = item.mimeType,
                                                    uri = item.uri,
                                                    size = 132.dp
                                                )
                                                Text(
                                                    text = if (isVideo) "VIDEO" else "PHOTO",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 8.5.sp,
                                                    color = Color.White,
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(4.dp)
                                                        .background(Color.Black.copy(alpha = 0.68f), CraftShapes.Pill)
                                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                                )
                                            }

                                            Text(
                                                text = AppRegistry.formatBytes(item.sizeBytes),
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.5.sp,
                                                color = colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Text(
                                                    text = if (isSaved) "SAVED" else "SAVE",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.5.sp,
                                                    color = if (isSaved) Color.White else waGreen,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .tactileClickable(pressedScale = 0.92f) {
                                                            view.confirmHaptic()
                                                            scope.launch(Dispatchers.IO) {
                                                                val res = WhatsAppMediaBridge.saveStatusToDownloads(context, item)
                                                                withContext(Dispatchers.Main) {
                                                                    res.onSuccess { path ->
                                                                        savedIds = savedIds + item.id
                                                                        Toast.makeText(context, "Saved: $path", Toast.LENGTH_SHORT).show()
                                                                    }.onFailure { err ->
                                                                        Toast.makeText(context, err.message ?: "Save failed", Toast.LENGTH_SHORT).show()
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        .background(
                                                            if (isSaved) waGreen else waGreen.copy(alpha = 0.13f),
                                                            CraftShapes.Pill
                                                        )
                                                        .border(1.dp, waGreen.copy(alpha = 0.55f), CraftShapes.Pill)
                                                        .padding(vertical = 5.dp)
                                                )

                                                Text(
                                                    text = "PC",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.5.sp,
                                                    color = colors.primary,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .weight(0.75f)
                                                        .tactileClickable(pressedScale = 0.92f) {
                                                            view.confirmHaptic()
                                                            if (item.uri.scheme == "file" && !item.uri.path.isNullOrBlank()) {
                                                                AppRegistry.addLocalFile(File(item.uri.path!!), item.mimeType, label = "WA Status")
                                                            } else {
                                                                AppRegistry.addSharedUris(context, listOf(item.uri))
                                                            }
                                                            Toast.makeText(context, "Sent status to PC Link!", Toast.LENGTH_SHORT).show()
                                                        }
                                                        .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Pill)
                                                        .border(1.dp, colors.primary.copy(alpha = 0.45f), CraftShapes.Pill)
                                                        .padding(vertical = 5.dp)
                                                )

                                                Text(
                                                    text = "WA",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.5.sp,
                                                    color = colors.onSurface,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .weight(0.75f)
                                                        .tactileClickable(pressedScale = 0.92f) {
                                                            view.confirmHaptic()
                                                            scope.launch {
                                                                WhatsAppShareHelper.forwardFileToWhatsApp(
                                                                    context,
                                                                    item.uri,
                                                                    item.mimeType,
                                                                    item.name
                                                                )
                                                            }
                                                        }
                                                        .background(colors.background, CraftShapes.Pill)
                                                        .border(1.dp, colors.outline, CraftShapes.Pill)
                                                        .padding(vertical = 5.dp)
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
}