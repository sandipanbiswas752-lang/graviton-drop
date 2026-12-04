package com.beamlocal.app.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

object MediaThumbCache {
    private val cache = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun get(key: String): Bitmap? = cache.get(key)

    suspend fun loadThumbnail(
        context: Context,
        key: String,
        uri: Uri,
        mimeType: String,
        packageName: String? = null
    ): Bitmap? {
        cache.get(key)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    !packageName.isNullOrBlank() -> {
                        val drawable = context.packageManager.getApplicationIcon(packageName)
                        drawable.toBitmap(96, 96)
                    }
                    mimeType.startsWith("image/") -> decodeImageThumb(context, uri, 200)
                    mimeType.startsWith("video/") -> decodeVideoThumb(context, uri)
                    else -> null
                }
            }.getOrNull()
        }
        if (bmp != null) cache.put(key, bmp)
        return bmp
    }

    suspend fun loadFullPreview(context: Context, uri: Uri): Bitmap? {
        return withContext(Dispatchers.IO) {
            runCatching { decodeImageFull(context, uri, 1280) }.getOrNull()
        }
    }

    private fun decodeImageFull(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = if (uri.scheme == "file") {
                    ImageDecoder.createSource(File(uri.path ?: return@runCatching null))
                } else {
                    ImageDecoder.createSource(context.contentResolver, uri)
                }
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    if (w > maxDim || h > maxDim) {
                        val scale = maxDim.toFloat() / maxOf(w, h).toFloat()
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            }.getOrNull()
            if (decoded != null) return decoded
        }

        val bf = decodeWithBitmapFactory(context, uri, maxDim)
        if (bf != null) return bf

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            return runCatching {
                context.contentResolver.loadThumbnail(uri, Size(maxDim, maxDim), null)
            }.getOrNull()
        }
        return null
    }

    private fun decodeImageThumb(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            runCatching {
                return context.contentResolver.loadThumbnail(uri, Size(maxDim, maxDim), null)
            }
        }
        return decodeWithBitmapFactory(context, uri, maxDim)
    }

    private fun decodeWithBitmapFactory(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return openStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun decodeVideoThumb(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            runCatching {
                return context.contentResolver.loadThumbnail(uri, Size(180, 180), null)
            }
        }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val frame = mmr.getFrameAtTime(0)
            if (frame != null && (frame.width > 200 || frame.height > 200)) {
                val scale = 180f / maxOf(frame.width, frame.height)
                val scaled = Bitmap.createScaledBitmap(
                    frame,
                    (frame.width * scale).toInt().coerceAtLeast(1),
                    (frame.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled != frame) frame.recycle()
                scaled
            } else frame
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun openStream(context: Context, uri: Uri): InputStream? {
        return if (uri.scheme == "file") {
            val p = uri.path ?: return null
            FileInputStream(File(p))
        } else {
            context.contentResolver.openInputStream(uri)
        }
    }
}

data class FileBadgeStyle(val label: String, val bg: Color)

fun resolveFileBadge(fileName: String, mimeType: String): FileBadgeStyle {
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
    val mime = mimeType.lowercase(Locale.US)
    return when {
        ext == "pdf" || mime == "application/pdf" -> FileBadgeStyle("PDF", Color(0xFFDC2626))
        ext in setOf("doc", "docx") -> FileBadgeStyle("DOC", Color(0xFF2563EB))
        ext in setOf("ppt", "pptx") -> FileBadgeStyle("PPT", Color(0xFFEA580C))
        ext in setOf("xls", "xlsx", "csv") -> FileBadgeStyle("XLS", Color(0xFF15803D))
        ext in setOf("zip", "rar", "7z", "tar", "gz") -> FileBadgeStyle("ZIP", Color(0xFF52525B))
        ext in setOf("txt", "md", "json", "xml", "kt", "java", "cpp", "html", "css", "js", "log") ->
            FileBadgeStyle(ext.uppercase(Locale.US).take(4), Color(0xFF57534E))
        ext == "apk" || mime == "application/vnd.android.package-archive" -> FileBadgeStyle("APK", Color(0xFF0D9488))
        mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "ogg", "aac", "flac", "opus") ->
            FileBadgeStyle("AUD", Color(0xFFD97706))
        mime.startsWith("video/") -> FileBadgeStyle("VID", Color(0xFFFF4F00))
        mime.startsWith("image/") -> FileBadgeStyle("IMG", Color(0xFF0284C7))
        else -> FileBadgeStyle(ext.uppercase(Locale.US).ifEmpty { "FILE" }.take(4), Color(0xFF6E6B63))
    }
}

@Composable
fun FileThumbnailBox(
    cacheKey: String,
    fileName: String,
    mimeType: String,
    uri: Uri?,
    packageName: String? = null,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val badge = remember(fileName, mimeType) { resolveFileBadge(fileName, mimeType) }
    val wantsBitmap = uri != null && (
        !packageName.isNullOrBlank() ||
            mimeType.startsWith("image/") ||
            mimeType.startsWith("video/")
        )

    var bitmap by remember(cacheKey) { mutableStateOf(MediaThumbCache.get(cacheKey)) }

    LaunchedEffect(cacheKey, uri) {
        if (wantsBitmap && bitmap == null && uri != null) {
            bitmap = MediaThumbCache.loadThumbnail(context, cacheKey, uri, mimeType, packageName)
        }
    }

    val clickableMod = if (onClick != null) modifier.clickable(onClick = onClick) else modifier

    Box(
        modifier = clickableMod
            .size(size)
            .clip(CraftShapes.Thumb)
            .background(if (bitmap != null) Color(0xFF181816) else badge.bg)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f), CraftShapes.Thumb),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = fileName,
                contentScale = if (!packageName.isNullOrBlank()) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (!packageName.isNullOrBlank()) 4.dp else 0.dp)
            )
            if (mimeType.startsWith("video/")) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .background(Color.Black.copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = CraftIcons.Play,
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        } else {
            Text(
                text = badge.label,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = if (size >= 48.dp) 11.sp else 10.sp,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

private enum class PreviewKind { IMAGE, AUDIO, PDF, TEXT, GENERIC }

private val TEXT_EXTS = setOf("txt", "md", "csv", "json", "xml", "kt", "java", "cpp", "c", "h", "py", "html", "css", "js", "log", "kts", "gradle")
private val AUDIO_EXTS = setOf("mp3", "m4a", "wav", "ogg", "aac", "flac", "opus", "amr")

private fun detectPreviewKind(fileName: String, mimeType: String): PreviewKind {
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
    val mime = mimeType.lowercase(Locale.US)
    return when {
        mime.startsWith("image/") -> PreviewKind.IMAGE
        mime.startsWith("audio/") || ext in AUDIO_EXTS -> PreviewKind.AUDIO
        mime == "application/pdf" || ext == "pdf" -> PreviewKind.PDF
        mime.startsWith("text/") || ext in TEXT_EXTS -> PreviewKind.TEXT
        else -> PreviewKind.GENERIC
    }
}

@Composable
fun QuickImagePreviewDialog(
    fileName: String,
    uri: Uri,
    mimeType: String,
    onDismiss: () -> Unit
) {
    QuickFilePreviewDialog(
        fileName = fileName,
        uri = uri,
        mimeType = mimeType,
        onDismiss = onDismiss
    )
}

@Composable
fun QuickFilePreviewDialog(
    fileName: String,
    uri: Uri,
    mimeType: String,
    sizeBytes: Long = 0L,
    bucket: String = "",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val kind = remember(fileName, mimeType) { detectPreviewKind(fileName, mimeType) }
    val badge = remember(fileName, mimeType) { resolveFileBadge(fileName, mimeType) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.surface,
            shape = CraftShapes.Dialog,
            border = BorderStroke(1.dp, colors.outline),
            shadowElevation = 10.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = badge.label,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                        color = Color.White,
                        modifier = Modifier
                            .background(badge.bg, CraftShapes.Pill)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Text(
                        text = fileName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(12.dp))

                when (kind) {
                    PreviewKind.IMAGE -> InlineImagePreviewBody(fileName = fileName, uri = uri)
                    PreviewKind.AUDIO -> InlineAudioPreviewBody(uri = uri, sizeBytes = sizeBytes, bucket = bucket)
                    PreviewKind.PDF -> InlinePdfPreviewBody(uri = uri)
                    PreviewKind.TEXT -> InlineTextPreviewBody(uri = uri)
                    PreviewKind.GENERIC -> GenericFileInfoBody(
                        fileName = fileName,
                        uri = uri,
                        mimeType = mimeType,
                        sizeBytes = sizeBytes,
                        bucket = bucket
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { openFileExternal(context, uri, mimeType) },
                        shape = CraftShapes.Button,
                        border = BorderStroke(1.dp, colors.outline),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "OPEN",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                WhatsAppShareHelper.forwardFileToWhatsApp(context, uri, mimeType, fileName)
                            }
                        },
                        shape = CraftShapes.Button,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Text(
                            text = "WHATSAPP",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = Color.White
                        )
                    }
                    Button(
                        onClick = onDismiss,
                        shape = CraftShapes.Button,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("CLOSE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineImagePreviewBody(fileName: String, uri: Uri) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(uri) { mutableStateOf(true) }

    LaunchedEffect(uri) {
        loading = true
        bitmap = MediaThumbCache.loadFullPreview(context, uri)
        loading = false
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp, max = 400.dp)
            .clip(CraftShapes.InnerCard)
            .background(colors.background)
            .border(1.dp, colors.outline, CraftShapes.InnerCard),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        when {
            bmp != null -> Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
            )
            loading -> Text(
                text = "LOADING PREVIEW...",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = colors.onSurfaceVariant
            )
            else -> Text(
                text = "Inline preview unavailable.\nTap OPEN below.",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Composable
private fun InlineAudioPreviewBody(
    uri: Uri,
    sizeBytes: Long,
    bucket: String
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme

    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var isReady by remember(uri) { mutableStateOf(false) }
    var isPlaying by remember(uri) { mutableStateOf(false) }
    var durationMs by remember(uri) { mutableIntStateOf(0) }
    var positionMs by remember(uri) { mutableIntStateOf(0) }
    var errorMsg by remember(uri) { mutableStateOf<String?>(null) }

    DisposableEffect(uri) {
        val mp = MediaPlayer()
        val ok = runCatching {
            if (uri.scheme == "file" && uri.path != null) {
                mp.setDataSource(uri.path)
            } else {
                mp.setDataSource(context, uri)
            }
            mp.setOnCompletionListener {
                isPlaying = false
                positionMs = durationMs
            }
            mp.prepare()
            durationMs = mp.duration.coerceAtLeast(0)
            isReady = true
            player = mp
        }.isSuccess

        if (!ok) {
            runCatching { mp.release() }
            errorMsg = "Cannot play this audio format inline. Tap OPEN."
        }

        onDispose {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
            player = null
        }
    }

    LaunchedEffect(isPlaying, player) {
        while (isPlaying && player != null) {
            positionMs = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
            delay(200L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background, CraftShapes.InnerCard)
            .border(1.dp, colors.outline, CraftShapes.InnerCard)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (errorMsg != null) {
            Text(
                text = errorMsg!!,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .tactileClickable(pressedScale = 0.91f, enabled = isReady) {
                        val mp = player ?: return@tactileClickable
                        runCatching {
                            if (mp.isPlaying) {
                                mp.pause()
                                isPlaying = false
                            } else {
                                if (positionMs >= durationMs - 250 && durationMs > 0) {
                                    mp.seekTo(0)
                                    positionMs = 0
                                }
                                mp.start()
                                isPlaying = true
                            }
                        }
                    }
                    .background(colors.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isPlaying) {
                    Canvas(modifier = Modifier.size(20.dp)) {
                        val barW = size.width * 0.28f
                        val barH = size.height * 0.84f
                        val top = (size.height - barH) / 2f
                        drawRoundRect(
                            color = colors.onPrimary,
                            topLeft = Offset(size.width * 0.14f, top),
                            size = androidx.compose.ui.geometry.Size(barW, barH),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                        drawRoundRect(
                            color = colors.onPrimary,
                            topLeft = Offset(size.width * 0.58f, top),
                            size = androidx.compose.ui.geometry.Size(barW, barH),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                    }
                } else {
                    Icon(
                        imageVector = CraftIcons.Play,
                        contentDescription = "Play",
                        tint = colors.onPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            val sliderValue = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            Slider(
                value = sliderValue,
                onValueChange = { frac ->
                    if (durationMs > 0) {
                        val target = (frac * durationMs).toInt()
                        positionMs = target
                        runCatching { player?.seekTo(target) }
                    }
                },
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary,
                    activeTrackColor = colors.primary,
                    inactiveTrackColor = colors.outline
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatDurationMs(positionMs),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = formatDurationMs(durationMs),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = colors.onSurfaceVariant
                )
            }

            if (sizeBytes > 0L || bucket.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = listOfNotNull(
                        if (sizeBytes > 0L) AppRegistry.formatBytes(sizeBytes) else null,
                        bucket.takeIf { it.isNotBlank() }
                    ).joinToString(" · "),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun InlinePdfPreviewBody(uri: Uri) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val pdfLock = remember(uri) { Any() }

    var pfd by remember(uri) { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember(uri) { mutableStateOf<PdfRenderer?>(null) }
    var pageCount by remember(uri) { mutableIntStateOf(0) }
    var pageIndex by remember(uri) { mutableIntStateOf(0) }
    var pageBitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(uri) { mutableStateOf(true) }
    var errorMsg by remember(uri) { mutableStateOf<String?>(null) }

    DisposableEffect(uri) {
        val opened = runCatching {
            val fd = if (uri.scheme == "file" && uri.path != null) {
                ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")
            } ?: throw IllegalStateException("Cannot open PDF")
            val r = PdfRenderer(fd)
            synchronized(pdfLock) {
                pfd = fd
                renderer = r
                pageCount = r.pageCount
            }
        }
        if (opened.isFailure) {
            errorMsg = "Password-protected or unreadable PDF. Tap OPEN."
            loading = false
        }

        onDispose {
            synchronized(pdfLock) {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                renderer = null
                pfd = null
            }
            pageBitmap = null
        }
    }

    LaunchedEffect(renderer, pageIndex) {
        if (renderer == null || pageCount <= 0) return@LaunchedEffect
        loading = true
        val rendered = withContext(Dispatchers.IO) {
            synchronized(pdfLock) {
                val r = renderer ?: return@synchronized null
                if (pageIndex !in 0 until r.pageCount) return@synchronized null
                runCatching {
                    r.openPage(pageIndex).use { page ->
                        val targetW = 720
                        val scale = targetW.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val targetH = (page.height * scale).toInt().coerceIn(180, 1120)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }.getOrNull()
            }
        }
        pageBitmap = rendered
        loading = false
        if (rendered == null && errorMsg == null) {
            errorMsg = "Could not render PDF page. Tap OPEN."
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 210.dp, max = 385.dp)
                .clip(CraftShapes.InnerCard)
                .background(colors.background)
                .border(1.dp, colors.outline, CraftShapes.InnerCard),
            contentAlignment = Alignment.Center
        ) {
            val bmp = pageBitmap
            when {
                errorMsg != null -> Text(
                    text = errorMsg!!,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(16.dp)
                )
                bmp != null -> Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF Page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 385.dp)
                )
                loading -> Text(
                    text = "RENDERING PAGE ${pageIndex + 1}...",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariant
                )
            }
        }

        if (pageCount > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = pageIndex > 0,
                    onClick = { if (pageIndex > 0) pageIndex-- },
                    shape = CraftShapes.Pill,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text("PREV", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                }
                Text(
                    text = "PAGE ${pageIndex + 1} / $pageCount",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = colors.onSurface
                )
                OutlinedButton(
                    enabled = pageIndex < pageCount - 1,
                    onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                    shape = CraftShapes.Pill,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text("NEXT", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                }
            }
        }
    }
}

@Composable
private fun InlineTextPreviewBody(uri: Uri) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var snippet by remember(uri) { mutableStateOf<String?>(null) }

    LaunchedEffect(uri) {
        snippet = withContext(Dispatchers.IO) {
            runCatching {
                val stream: InputStream? = if (uri.scheme == "file" && uri.path != null) {
                    FileInputStream(File(uri.path!!))
                } else {
                    context.contentResolver.openInputStream(uri)
                }
                stream?.use { ins ->
                    val buf = ByteArray(32 * 1024)
                    val read = ins.read(buf)
                    if (read <= 0) "(Empty file)" else {
                        val txt = String(buf, 0, read, Charsets.UTF_8)
                        if (read == buf.size) "$txt\n\n… (preview truncated at 32 KB)" else txt
                    }
                } ?: "Unable to read text file."
            }.getOrElse { "Unable to read text file." }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp, max = 340.dp)
            .clip(CraftShapes.InnerCard)
            .background(colors.background)
            .border(1.dp, colors.outline, CraftShapes.InnerCard)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
    ) {
        Text(
            text = snippet ?: "LOADING TEXT...",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            lineHeight = 16.5.sp,
            color = colors.onSurface
        )
    }
}

@Composable
private fun GenericFileInfoBody(
    fileName: String,
    uri: Uri,
    mimeType: String,
    sizeBytes: Long,
    bucket: String
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background, CraftShapes.InnerCard)
            .border(1.dp, colors.outline, CraftShapes.InnerCard)
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FileThumbnailBox(
            cacheKey = "preview_${uri.hashCode()}",
            fileName = fileName,
            mimeType = mimeType,
            uri = uri,
            size = 64.dp
        )
        Text(
            text = fileName,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val meta = listOfNotNull(
            if (sizeBytes > 0L) AppRegistry.formatBytes(sizeBytes) else null,
            bucket.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        if (meta.isNotEmpty()) {
            Text(
                text = meta,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                color = colors.onSurfaceVariant
            )
        }
        Text(
            text = "Tap OPEN to view or WHATSAPP to forward directly.",
            fontSize = 11.5.sp,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

private fun formatDurationMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

private val PREFERRED_GALLERY_PACKAGES = listOf(
    "com.sec.android.gallery3d",
    "com.miui.gallery",
    "com.google.android.apps.photos",
    "com.oneplus.gallery",
    "com.coloros.gallery3d",
    "com.vivo.gallery",
    "com.android.gallery3d"
)

fun openFileExternal(context: Context, uri: Uri, mimeType: String) {
    try {
        val shareableUri = if (uri.scheme == "file") {
            val file = File(uri.path ?: return)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } else {
            uri
        }
        val resolvedMime = mimeType.ifBlank { "*/*" }
        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareableUri, resolvedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (resolvedMime.startsWith("image/") || resolvedMime.startsWith("video/")) {
            val pm = context.packageManager
            for (pkg in PREFERRED_GALLERY_PACKAGES) {
                val targeted = Intent(baseIntent).setPackage(pkg)
                if (targeted.resolveActivity(pm) != null) {
                    val launched = runCatching { context.startActivity(targeted) }.isSuccess
                    if (launched) return
                }
            }
        }

        context.startActivity(baseIntent)
    } catch (_: IllegalArgumentException) {
        Toast.makeText(context, "Select this app to beam its APK directly", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        Toast.makeText(context, "No viewer app found for this file", Toast.LENGTH_SHORT).show()
    }
}

suspend fun shareFilesExternally(context: Context, files: List<IndexedFile>) {
    if (files.isEmpty()) return

    val uris = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "shared_export").apply {
            if (exists()) listFiles()?.forEach { runCatching { it.delete() } }
            mkdirs()
        }
        val result = ArrayList<Uri>()
        val usedNames = mutableSetOf<String>()

        for (item in files) {
            val safeUri: Uri? = runCatching {
                if (item.uri.scheme == "content") {
                    item.uri
                } else {
                    val srcFile = File(item.uri.path ?: return@runCatching null)
                    if (!srcFile.exists()) return@runCatching null

                    val needsCopy = item.category == FileCategory.APPS ||
                        runCatching {
                            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", srcFile)
                        }.isFailure

                    val targetFile = if (needsCopy) {
                        var cleanName = item.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        if (!usedNames.add(cleanName)) {
                            val base = cleanName.substringBeforeLast('.', cleanName)
                            val ext = cleanName.substringAfterLast('.', "")
                            cleanName = if (ext.isNotEmpty()) "${base}_${usedNames.size}.$ext" else "${base}_${usedNames.size}"
                            usedNames.add(cleanName)
                        }
                        val dest = File(exportDir, cleanName)
                        FileInputStream(srcFile).use { input ->
                            FileOutputStream(dest).use { output -> input.copyTo(output) }
                        }
                        dest
                    } else {
                        srcFile
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", targetFile)
                }
            }.getOrNull()

            if (safeUri != null) result.add(safeUri)
        }
        result
    }

    if (uris.isEmpty()) {
        Toast.makeText(context, "Could not prepare selected file(s) for sharing", Toast.LENGTH_SHORT).show()
        return
    }

    val mimeTypes = files.map { it.mimeType.ifBlank { "*/*" } }.distinct()
    val resolvedMime = when {
        mimeTypes.size == 1 -> mimeTypes.first()
        mimeTypes.all { it.startsWith("image/") } -> "image/*"
        mimeTypes.all { it.startsWith("video/") } -> "video/*"
        mimeTypes.all { it.startsWith("audio/") } -> "audio/*"
        else -> "*/*"
    }

    val shareIntent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = resolvedMime
            putExtra(Intent.EXTRA_STREAM, uris.first())
            clipData = ClipData.newRawUri(files.first().name, uris.first())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = resolvedMime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            val clip = ClipData.newRawUri(files.first().name, uris.first())
            for (i in 1 until uris.size) {
                clip.addItem(ClipData.Item(uris[i]))
            }
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    try {
        context.startActivity(Intent.createChooser(shareIntent, "Share via"))
    } catch (_: Exception) {
        Toast.makeText(context, "No compatible app found to share", Toast.LENGTH_SHORT).show()
    }
}