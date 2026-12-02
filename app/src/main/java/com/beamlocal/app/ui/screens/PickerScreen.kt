package com.beamlocal.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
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
import com.beamlocal.app.ui.components.QuickFilePreviewDialog
import com.beamlocal.app.ui.components.openFileExternal
import com.beamlocal.app.ui.components.shareFilesExternally
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.GravitonTitle
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import com.beamlocal.app.ui.theme.tickHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PickerScreen(
    initialCategory: FileCategory = FileCategory.DOCS,
    categoryNonce: Int = 0,
    directTargetPeer: PeerDevice? = null,
    onOpenDrawer: () -> Unit = {},
    onSendToRadar: () -> Unit,
    onSendToPcLink: () -> Unit,
    onCancelDirectTarget: () -> Unit = {},
    onDirectSendStarted: () -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = context as? LifecycleOwner
    val scope = rememberCoroutineScope()

    var selectedCategory by remember { mutableStateOf(initialCategory) }
    var selectedSubFilter by remember { mutableStateOf("All") }
    var sortMode by remember { mutableStateOf(SortMode.DATE) }
    var gridView by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var files by remember { mutableStateOf<List<IndexedFile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var hasMediaPerm by remember { mutableStateOf(PermissionHelper.hasMediaPermissions(context)) }
    var hasAllFiles by remember { mutableStateOf(PermissionHelper.hasAllFilesAccess(context)) }
    var previewFile by remember { mutableStateOf<IndexedFile?>(null) }

    val selectedMap = remember { mutableStateMapOf<String, IndexedFile>() }

    LaunchedEffect(initialCategory, categoryNonce) {
        selectedCategory = initialCategory
        selectedSubFilter = "All"
    }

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

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowMedia = PermissionHelper.hasMediaPermissions(context)
                val nowAll = PermissionHelper.hasAllFilesAccess(context)
                if (nowMedia != hasMediaPerm || nowAll != hasAllFiles) {
                    hasMediaPerm = nowMedia
                    hasAllFiles = nowAll
                    reloadNonce++
                }
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    val subFilters = remember(selectedCategory) {
        when (selectedCategory) {
            FileCategory.DOCS -> DocumentScanner.docFilters
            FileCategory.PHOTOS -> MediaIndexer.photoFilters
            FileCategory.AUDIO -> MediaIndexer.audioFilters
            FileCategory.VIDEOS -> listOf("All")
            FileCategory.APPS -> listOf("All")
        }
    }

    LaunchedEffect(selectedCategory, selectedSubFilter, sortMode, reloadNonce) {
        loading = true
        files = withContext(Dispatchers.IO) {
            when (selectedCategory) {
                FileCategory.DOCS -> DocumentScanner.scanDocuments(context, selectedSubFilter, sortMode)
                FileCategory.PHOTOS -> MediaIndexer.queryImages(context, selectedSubFilter, sortMode)
                FileCategory.VIDEOS -> MediaIndexer.queryVideos(context, sortMode)
                FileCategory.AUDIO -> MediaIndexer.queryAudio(context, selectedSubFilter, sortMode)
                FileCategory.APPS -> ApkReader.listInstalledApps(context, sortMode)
            }
        }
        loading = false
    }

    val displayed = remember(files, searchQuery) {
        if (searchQuery.isBlank()) files
        else files.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.bucket.contains(searchQuery, ignoreCase = true)
        }
    }

    fun toggleSelect(item: IndexedFile) {
        view.tickHaptic()
        if (selectedMap.containsKey(item.id)) {
            selectedMap.remove(item.id)
        } else {
            selectedMap[item.id] = item
        }
    }

    fun openPreview(item: IndexedFile) {
        view.tickHaptic()
        if (item.category == FileCategory.VIDEOS || item.mimeType.startsWith("video/")) {
            openFileExternal(context, item.uri, item.mimeType)
        } else {
            previewFile = item
        }
    }

    val colors = MaterialTheme.colorScheme
    val isVisualCategory = selectedCategory == FileCategory.PHOTOS || selectedCategory == FileCategory.VIDEOS

    previewFile?.let { item ->
        QuickFilePreviewDialog(
            fileName = item.name,
            uri = item.uri,
            mimeType = item.mimeType,
            sizeBytes = item.sizeBytes,
            bucket = item.bucket,
            onDismiss = { previewFile = null }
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
                    GravitonTitle("Smart Files")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selectedMap.isNotEmpty()) {
                        Text(
                            text = "CLEAR (${selectedMap.size})",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .tactileClickable { selectedMap.clear() }
                                .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Pill)
                                .border(1.dp, colors.primary.copy(alpha = 0.4f), CraftShapes.Pill)
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                    if (isVisualCategory) {
                        Box(
                            modifier = Modifier
                                .tactileClickable(pressedScale = 0.90f) { gridView = !gridView }
                                .background(colors.surface, CraftShapes.Button)
                                .border(1.dp, colors.outline, CraftShapes.Button)
                                .padding(8.dp)
                        ) {
                            Icon(
                                imageVector = if (gridView) CraftIcons.ListView else CraftIcons.Grid,
                                contentDescription = "Toggle Layout",
                                tint = colors.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Direct Peer Send Target Banner
            if (directTargetPeer != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = colors.primary.copy(alpha = 0.11f),
                    shape = CraftShapes.InnerCard,
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(CraftIcons.Phone, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                            Text(
                                text = "SENDING TO: ${directTargetPeer.alias.uppercase()}",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                color = colors.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "CANCEL",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = colors.onSurface,
                            modifier = Modifier.clickable(onClick = onCancelDirectTarget)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            CategoryBar(
                selectedCategory = selectedCategory,
                onSelectCategory = { cat ->
                    selectedCategory = cat
                    selectedSubFilter = "All"
                },
                subFilters = subFilters,
                selectedSubFilter = selectedSubFilter,
                onSelectSubFilter = { selectedSubFilter = it },
                sortMode = sortMode,
                onCycleSort = { sortMode = sortMode.next() }
            )

            Spacer(Modifier.height(8.dp))

            // Rounded Search Input
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, CraftShapes.Input)
                    .border(1.dp, colors.outline, CraftShapes.Input)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(CraftIcons.Search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(15.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search ${selectedCategory.label.lowercase()}...",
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
                if (searchQuery.isNotEmpty()) {
                    Text(
                        text = "×",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = colors.primary,
                        modifier = Modifier.clickable { searchQuery = "" }
                    )
                }
            }

            // Permission Banner if needed for the active category
            val needsMediaBanner = !hasMediaPerm &&
                (selectedCategory == FileCategory.PHOTOS || selectedCategory == FileCategory.VIDEOS || selectedCategory == FileCategory.AUDIO)
            val needsDocsBanner = !hasAllFiles && selectedCategory == FileCategory.DOCS

            if (needsMediaBanner || needsDocsBanner) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = colors.surface,
                    shape = CraftShapes.InnerCard,
                    border = BorderStroke(1.dp, colors.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (needsDocsBanner) "Allow All Files Access to list PDFs, Docs & WhatsApp files." else "Allow media permission to browse files.",
                            fontSize = 11.5.sp,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (needsDocsBanner) {
                                    runCatching { allFilesLauncher.launch(PermissionHelper.allFilesAccessIntent(context)) }
                                } else {
                                    mediaPermLauncher.launch(PermissionHelper.requiredMediaPermissions())
                                }
                            },
                            shape = CraftShapes.Pill,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("ALLOW", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // File Content Grid / List
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> {
                        Text(
                            text = "INDEXING ${selectedCategory.label.uppercase()}...",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    displayed.isEmpty() -> {
                        Text(
                            text = if (searchQuery.isNotBlank()) "No matches for \"$searchQuery\"" else "No ${selectedCategory.label.lowercase()} found.",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    isVisualCategory && gridView -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(displayed, key = { it.id }) { item ->
                                val isSelected = selectedMap.containsKey(item.id)
                                val borderColor by animateColorAsState(
                                    targetValue = if (isSelected) colors.primary else colors.outline,
                                    animationSpec = tween(160),
                                    label = "gridBorder"
                                )
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(CraftShapes.InnerCard)
                                        .border(if (isSelected) 2.5.dp else 1.dp, borderColor, CraftShapes.InnerCard)
                                        .tactileClickable(pressedScale = 0.95f) { toggleSelect(item) }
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

                                    // Top-left selection badge
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                            .size(22.dp)
                                            .background(
                                                if (isSelected) colors.primary else Color.Black.copy(alpha = 0.45f),
                                                CircleShape
                                            )
                                            .border(1.5.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                imageVector = CraftIcons.Check,
                                                contentDescription = "Selected",
                                                tint = Color.White,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }

                                    // Top-right quick VIEW button
                                    Text(
                                        text = "VIEW",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 8.5.sp,
                                        color = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .background(Color.Black.copy(alpha = 0.65f), CraftShapes.Pill)
                                            .clickable { openPreview(item) }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(displayed, key = { it.id }) { item ->
                                val isSelected = selectedMap.containsKey(item.id)
                                val borderColor by animateColorAsState(
                                    targetValue = if (isSelected) colors.primary else colors.outline,
                                    animationSpec = tween(160),
                                    label = "rowBorder"
                                )
                                val bgColor by animateColorAsState(
                                    targetValue = if (isSelected) colors.primary.copy(alpha = 0.08f) else colors.surface,
                                    animationSpec = tween(160),
                                    label = "rowBg"
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animateItem()
                                        .tactileClickable(pressedScale = 0.985f) { toggleSelect(item) }
                                        .background(bgColor, CraftShapes.InnerCard)
                                        .border(if (isSelected) 1.5.dp else 1.dp, borderColor, CraftShapes.InnerCard)
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .background(if (isSelected) colors.primary else colors.background, CircleShape)
                                            .border(1.5.dp, if (isSelected) colors.primary else colors.outline, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(CraftIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }

                                    FileThumbnailBox(
                                        cacheKey = item.id,
                                        fileName = item.name,
                                        mimeType = item.mimeType,
                                        uri = item.uri,
                                        packageName = item.packageName,
                                        size = 42.dp,
                                        onClick = { openPreview(item) }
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
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "${AppRegistry.formatBytes(item.sizeBytes)} · ${item.bucket}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // Inline Preview pill for Audio, PDF, Docs, Images & Videos
                                    val actionLabel = when (item.category) {
                                        FileCategory.AUDIO -> "PLAY"
                                        FileCategory.APPS -> "INFO"
                                        else -> "VIEW"
                                    }
                                    Text(
                                        text = actionLabel,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.5.sp,
                                        color = colors.primary,
                                        modifier = Modifier
                                            .tactileClickable(pressedScale = 0.90f) { openPreview(item) }
                                            .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Pill)
                                            .border(1.dp, colors.primary.copy(alpha = 0.35f), CraftShapes.Pill)
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Floating Bottom Action Bar when 1+ files are selected
            AnimatedVisibility(
                visible = selectedMap.isNotEmpty() || directTargetPeer != null,
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(140)) + shrinkVertically()
            ) {
                Surface(
                    color = colors.surface,
                    shape = CraftShapes.Card,
                    border = BorderStroke(1.2.dp, colors.primary),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    val chosen = selectedMap.values.toList()
                    if (directTargetPeer != null) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    selectedMap.clear()
                                    onCancelDirectTarget()
                                },
                                shape = CraftShapes.Button,
                                modifier = Modifier.weight(0.9f)
                            ) {
                                Text("CANCEL", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                            Button(
                                enabled = chosen.isNotEmpty(),
                                onClick = {
                                    view.confirmHaptic()
                                    AppRegistry.startPeerTransfer(context, directTargetPeer, chosen)
                                    selectedMap.clear()
                                    onDirectSendStarted()
                                },
                                shape = CraftShapes.Button,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                modifier = Modifier.weight(1.4f)
                            ) {
                                Icon(CraftIcons.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (chosen.isEmpty()) "SELECT FILES" else "SEND (${chosen.size})",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val totalBytes = chosen.sumOf { it.sizeBytes }
                            Text(
                                text = "${chosen.size} SELECTED · ${AppRegistry.formatBytes(totalBytes)}",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                color = colors.primary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = {
                                        view.confirmHaptic()
                                        AppRegistry.setPendingSendFiles(chosen)
                                        selectedMap.clear()
                                        onSendToRadar()
                                    },
                                    shape = CraftShapes.Button,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("TO PHONE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                                Button(
                                    onClick = {
                                        view.confirmHaptic()
                                        AppRegistry.addIndexedFilesToPcLink(chosen)
                                        selectedMap.clear()
                                        Toast.makeText(context, "Added ${chosen.size} file(s) to PC Link", Toast.LENGTH_SHORT).show()
                                        onSendToPcLink()
                                    },
                                    shape = CraftShapes.Button,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.secondary),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("TO LAPTOP", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        view.confirmHaptic()
                                        scope.launch { shareFilesExternally(context, chosen) }
                                    },
                                    shape = CraftShapes.Button,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(0.85f)
                                ) {
                                    Icon(CraftIcons.Share, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("SHARE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}