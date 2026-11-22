package com.beamlocal.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.core.SortMode
import com.beamlocal.app.features.indexer.ApkReader
import com.beamlocal.app.features.indexer.DocumentScanner
import com.beamlocal.app.features.indexer.MediaIndexer
import com.beamlocal.app.ui.components.CategoryBar
import com.beamlocal.app.ui.components.CraftIcons
import com.beamlocal.app.ui.components.FileThumbnailBox
import com.beamlocal.app.ui.components.QuickImagePreviewDialog
import com.beamlocal.app.ui.components.openFileExternal
import com.beamlocal.app.ui.components.shareFilesExternally
import com.beamlocal.app.ui.theme.GravitonTitle
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import com.beamlocal.app.ui.theme.tickHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PickerScreen(
    initialCategory: FileCategory = FileCategory.DOCS,
    categoryNonce: Int = 0,
    directTargetPeer: PeerDevice? = null,
    onOpenDrawer: () -> Unit,
    onSendToRadar: () -> Unit,
    onSendToPcLink: () -> Unit,
    onCancelDirectTarget: () -> Unit = {},
    onDirectSendStarted: () -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var preparingShare by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf(initialCategory) }
    var subFilter by remember { mutableStateOf("All") }
    var sortMode by remember { mutableStateOf(SortMode.DATE) }
    var gridMode by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var files by remember { mutableStateOf<List<IndexedFile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val selectedMap = remember { mutableStateMapOf<String, IndexedFile>() }
    var previewFile by remember { mutableStateOf<IndexedFile?>(null) }

    var lastSelectedCount by remember { mutableIntStateOf(0) }
    var lastSelectedBytes by remember { mutableLongStateOf(0L) }
    if (selectedMap.isNotEmpty()) {
        lastSelectedCount = selectedMap.size
        lastSelectedBytes = selectedMap.values.sumOf { it.sizeBytes }
    }
    var lastDirectAlias by remember { mutableStateOf("") }
    if (directTargetPeer != null) {
        lastDirectAlias = directTargetPeer.alias
    }

    LaunchedEffect(initialCategory, categoryNonce) {
        category = initialCategory
        subFilter = "All"
    }

    var hasAllFiles by remember { mutableStateOf(PermissionHelper.hasAllFilesAccess(context)) }
    var hasMediaPerm by remember { mutableStateOf(PermissionHelper.hasMediaPermissions(context)) }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasMediaPerm = PermissionHelper.hasMediaPermissions(context)
        reloadNonce++
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        reloadNonce++
    }

    val subFilters = when (category) {
        FileCategory.DOCS -> DocumentScanner.docFilters
        FileCategory.PHOTOS -> MediaIndexer.photoFilters
        FileCategory.AUDIO -> MediaIndexer.audioFilters
        else -> listOf("All")
    }

    val supportsGrid = category == FileCategory.PHOTOS || category == FileCategory.VIDEOS

    LaunchedEffect(category, subFilter, sortMode, reloadNonce) {
        loading = true
        files = withContext(Dispatchers.IO) {
            when (category) {
                FileCategory.DOCS -> DocumentScanner.scanDocuments(context, subFilter, sortMode)
                FileCategory.PHOTOS -> MediaIndexer.queryImages(context, subFilter, sortMode)
                FileCategory.VIDEOS -> MediaIndexer.queryVideos(context, sortMode)
                FileCategory.AUDIO -> MediaIndexer.queryAudio(context, subFilter, sortMode)
                FileCategory.APPS -> ApkReader.listInstalledApps(context, sortMode)
            }
        }
        loading = false
    }

    val filteredFiles = remember(files, searchQuery) {
        if (searchQuery.isBlank()) files
        else files.filter {
            it.name.contains(searchQuery, true) || it.bucket.contains(searchQuery, true)
        }
    }

    val allFilteredSelected = filteredFiles.isNotEmpty() && filteredFiles.all { selectedMap.containsKey(it.id) }
    val dateFmt = remember { SimpleDateFormat("dd MMM yy", Locale.getDefault()) }
    val colors = MaterialTheme.colorScheme
    val sharp = RoundedCornerShape(4.dp)

    previewFile?.let { item ->
        QuickImagePreviewDialog(
            fileName = item.name,
            uri = item.uri,
            mimeType = item.mimeType,
            onDismiss = { previewFile = null }
        )
    }

    fun handlePreviewTap(item: IndexedFile) {
        view.tickHaptic()
        if (item.mimeType.startsWith("image/")) {
            previewFile = item
        } else {
            openFileExternal(context, item.uri, item.mimeType)
        }
    }

    Scaffold(containerColor = colors.background) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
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
                    GravitonTitle("Smart Files")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (supportsGrid) {
                        Box(
                            modifier = Modifier
                                .tactileClickable(pressedScale = 0.92f) { gridMode = !gridMode }
                                .background(colors.surface, sharp)
                                .border(1.dp, colors.outline, sharp)
                                .padding(6.dp)
                        ) {
                            Icon(
                                imageVector = if (gridMode) CraftIcons.ListView else CraftIcons.Grid,
                                contentDescription = "Toggle Layout",
                                tint = colors.primary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    if (filteredFiles.isNotEmpty()) {
                        Text(
                            text = if (allFilteredSelected) "NONE" else "ALL",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (allFilteredSelected) colors.primary else colors.onSurface,
                            modifier = Modifier
                                .tactileClickable(pressedScale = 0.94f) {
                                    if (allFilteredSelected) {
                                        filteredFiles.forEach { selectedMap.remove(it.id) }
                                    } else {
                                        filteredFiles.forEach { selectedMap[it.id] = it }
                                    }
                                }
                                .background(colors.surface, sharp)
                                .border(1.dp, if (allFilteredSelected) colors.primary else colors.outline, sharp)
                                .padding(horizontal = 7.dp, vertical = 5.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .tactileClickable(pressedScale = 0.92f) { reloadNonce++ }
                            .background(colors.surface, sharp)
                            .border(1.dp, colors.outline, sharp)
                            .padding(6.dp)
                    ) {
                        Icon(CraftIcons.Refresh, contentDescription = "Refresh", tint = colors.onSurface, modifier = Modifier.size(15.dp))
                    }
                }
            }

            AnimatedVisibility(
                visible = directTargetPeer != null,
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(140)) + shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = colors.surfaceVariant,
                        shape = sharp,
                        border = BorderStroke(1.dp, Color(0xFFDC2626)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SENDING TO: $lastDirectAlias",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = Color(0xFFDC2626),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "CANCEL",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = colors.onSurface,
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .clickable {
                                        view.tickHaptic()
                                        selectedMap.clear()
                                        onCancelDirectTarget()
                                    }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            CategoryBar(
                selectedCategory = category,
                onSelectCategory = {
                    category = it
                    subFilter = "All"
                },
                subFilters = subFilters,
                selectedSubFilter = subFilter,
                onSelectSubFilter = { subFilter = it },
                sortMode = sortMode,
                onCycleSort = { sortMode = sortMode.next() }
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, sharp)
                    .border(1.dp, colors.outline, sharp)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(CraftIcons.Search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(15.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Filter ${category.label.lowercase()} · tap VIEW to preview",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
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

            if (category == FileCategory.DOCS && !hasAllFiles) {
                Spacer(Modifier.height(8.dp))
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
                        Text(
                            text = "Enable All Files Access to list all PDFs from Downloads & WhatsApp directly.",
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { allFilesLauncher.launch(PermissionHelper.allFilesAccessIntent(context)) },
                            shape = sharp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("ENABLE", fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                    }
                }
            } else if ((category == FileCategory.PHOTOS || category == FileCategory.VIDEOS || category == FileCategory.AUDIO) && !hasMediaPerm) {
                Spacer(Modifier.height(8.dp))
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
                        Text(
                            text = "Grant Media permission to browse Camera, WhatsApp photos & audio.",
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { mediaPermLauncher.launch(PermissionHelper.requiredMediaPermissions()) },
                            shape = sharp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("ALLOW", fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (loading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("INDEXING ${category.label.uppercase()}...", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
            } else if (filteredFiles.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("No ${category.label.lowercase()} found.", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
            } else {
                AnimatedContent(
                    targetState = supportsGrid && gridMode,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "pickerLayout"
                ) { showGrid ->
                    if (showGrid) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            gridItems(filteredFiles, key = { it.id }) { item ->
                                val checked = selectedMap.containsKey(item.id)
                                val tileScale by animateFloatAsState(
                                    targetValue = if (checked) 0.96f else 1f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    ),
                                    label = "tileScale"
                                )
                                val tileBorder by animateColorAsState(
                                    targetValue = if (checked) colors.primary else colors.outline,
                                    animationSpec = tween(160),
                                    label = "tileBorder"
                                )
                                val checkBg by animateColorAsState(
                                    targetValue = if (checked) colors.primary else Color.Black.copy(alpha = 0.55f),
                                    animationSpec = tween(160),
                                    label = "checkBg"
                                )

                                Box(
                                    modifier = Modifier
                                        .animateItem()
                                        .aspectRatio(1f)
                                        .graphicsLayer {
                                            scaleX = tileScale
                                            scaleY = tileScale
                                        }
                                        .border(if (checked) 2.dp else 1.dp, tileBorder, sharp)
                                        .clickable {
                                            view.tickHaptic()
                                            if (checked) selectedMap.remove(item.id) else selectedMap[item.id] = item
                                        }
                                ) {
                                    FileThumbnailBox(
                                        cacheKey = item.id,
                                        fileName = item.name,
                                        mimeType = item.mimeType,
                                        uri = item.uri,
                                        packageName = item.packageName,
                                        size = 140.dp,
                                        modifier = Modifier.fillMaxSize()
                                    )

                                    // Top-left selection checkbox with spring pop checkmark
Box(
    modifier = Modifier
        .align(Alignment.TopStart)
        .padding(4.dp)
        .size(21.dp)
        .background(checkBg, RoundedCornerShape(3.dp))
        .border(1.dp, Color.White, RoundedCornerShape(3.dp)),
    contentAlignment = Alignment.Center
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = checked,
        enter = scaleIn(
            initialScale = 0.4f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + fadeIn(tween(110)),
        exit = scaleOut(targetScale = 0.4f, animationSpec = tween(100)) + fadeOut(tween(100))
    ) {
        Icon(
            CraftIcons.Check,
            contentDescription = "Selected",
            tint = Color.White,
            modifier = Modifier.size(13.dp)
        )
    }
}

                                    // Top-right VIEW button
                                    Text(
                                        text = "VIEW",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(2.dp))
                                            .clickable { handlePreviewTap(item) }
                                            .padding(horizontal = 5.dp, vertical = 3.dp)
                                    )

                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .background(Color.Black.copy(alpha = 0.58f))
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = AppRegistry.formatBytes(item.sizeBytes),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp,
                                            color = Color.White,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(filteredFiles, key = { it.id }) { item ->
                                val checked = selectedMap.containsKey(item.id)
                                val rowBg by animateColorAsState(
                                    targetValue = if (checked) colors.surfaceVariant else colors.surface,
                                    animationSpec = tween(160),
                                    label = "rowBg"
                                )
                                val rowBorder by animateColorAsState(
                                    targetValue = if (checked) colors.primary else colors.outline,
                                    animationSpec = tween(160),
                                    label = "rowBorder"
                                )
                                Surface(
                                    color = rowBg,
                                    shape = sharp,
                                    border = BorderStroke(1.dp, rowBorder),
                                    modifier = Modifier
                                        .animateItem()
                                        .fillMaxWidth()
                                        .clickable {
                                            view.tickHaptic()
                                            if (checked) selectedMap.remove(item.id) else selectedMap[item.id] = item
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                view.tickHaptic()
                                                if (isChecked) selectedMap[item.id] = item else selectedMap.remove(item.id)
                                            }
                                        )
                                        FileThumbnailBox(
                                            cacheKey = item.id,
                                            fileName = item.name,
                                            mimeType = item.mimeType,
                                            uri = item.uri,
                                            packageName = item.packageName,
                                            size = 42.dp,
                                            onClick = { handlePreviewTap(item) }
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.name,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val dateStr = if (item.modifiedMs > 0L) dateFmt.format(Date(item.modifiedMs)) else ""
                                            Text(
                                                text = "${item.bucket} · ${AppRegistry.formatBytes(item.sizeBytes)}${if (dateStr.isNotEmpty()) " · $dateStr" else ""}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Smooth slide-up Bottom Action Bar
            AnimatedVisibility(
                visible = selectedMap.isNotEmpty(),
                enter = fadeIn(tween(180)) + expandVertically() + slideInVertically(tween(200)) { it / 3 },
                exit = fadeOut(tween(140)) + shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = colors.surface,
                        shape = sharp,
                        border = BorderStroke(1.dp, if (directTargetPeer != null) Color(0xFFDC2626) else colors.primary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "SELECTED: $lastSelectedCount · ${AppRegistry.formatBytes(lastSelectedBytes)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (directTargetPeer != null) Color(0xFFDC2626) else colors.primary
                                )
                                Text(
                                    text = "CLEAR",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable {
                                        view.tickHaptic()
                                        selectedMap.clear()
                                    }
                                )
                            }
                            Spacer(Modifier.height(6.dp))

                            if (directTargetPeer != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            view.tickHaptic()
                                            selectedMap.clear()
                                            onCancelDirectTarget()
                                        },
                                        shape = sharp,
                                        border = BorderStroke(1.dp, colors.onSurface),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = "CANCEL",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val picked = selectedMap.values.toList()
                                            if (picked.isEmpty()) return@Button
                                            view.confirmHaptic()
                                            selectedMap.clear()
                                            AppRegistry.startPeerTransfer(context, directTargetPeer, picked)
                                            onDirectSendStarted()
                                        },
                                        shape = sharp,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFFDC2626),
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(CraftIcons.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "SEND ($lastSelectedCount)",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val picked = selectedMap.values.toList()
                                            if (picked.isEmpty()) return@Button
                                            view.confirmHaptic()
                                            AppRegistry.setPendingSendFiles(picked)
                                            selectedMap.clear()
                                            onSendToRadar()
                                        },
                                        shape = sharp,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("TO PHONE", fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val picked = selectedMap.values.toList()
                                            if (picked.isEmpty()) return@OutlinedButton
                                            view.confirmHaptic()
                                            AppRegistry.addIndexedFilesToPcLink(picked)
                                            selectedMap.clear()
                                            Toast.makeText(context, "Queued ${picked.size} file(s) for Laptop", Toast.LENGTH_SHORT).show()
                                            onSendToPcLink()
                                        },
                                        shape = sharp,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                        border = BorderStroke(1.dp, colors.onSurface),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("TO LAPTOP", fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    OutlinedButton(
                                        enabled = !preparingShare,
                                        onClick = {
                                            val picked = selectedMap.values.toList()
                                            if (picked.isEmpty()) return@OutlinedButton
                                            view.confirmHaptic()
                                            scope.launch {
                                                preparingShare = true
                                                shareFilesExternally(context, picked)
                                                preparingShare = false
                                                selectedMap.clear()
                                            }
                                        },
                                        shape = sharp,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                        border = BorderStroke(1.dp, colors.primary),
                                        modifier = Modifier.weight(0.95f)
                                    ) {
                                        Icon(CraftIcons.Share, contentDescription = "Share outside", tint = colors.primary, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (preparingShare) "WAIT" else "SHARE",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.primary,
                                            maxLines = 1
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