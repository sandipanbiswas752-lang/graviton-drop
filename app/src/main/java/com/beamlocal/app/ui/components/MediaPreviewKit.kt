package com.beamlocal.app.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.IndexedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

object MediaThumbCache {
    // Strictly capped at 4 MB so older 2-3 GB RAM phones stay fast and crash-free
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
        // Android 9+ ImageDecoder handles HEIC, WebP, EXIF rotation & Samsung gallery streams cleanly
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = if (uri.scheme == "file") {
                    ImageDecoder.createSource(File(uri.path ?: return@runCatching null))
                } else {
                    ImageDecoder.createSource(context.contentResolver, uri)
                }
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    // Software allocator is required so Compose asImageBitmap() renders on every GPU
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

        // Fallback to BitmapFactory (plus Android Q+ thumbnail fallback if stream is restricted)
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
        ext in setOf("txt", "md", "json", "xml", "kt", "java", "cpp", "html", "css", "js") ->
            FileBadgeStyle(ext.uppercase(Locale.US).take(4), Color(0xFF57534E))
        ext == "apk" || mime == "application/vnd.android.package-archive" -> FileBadgeStyle("APK", Color(0xFF0D9488))
        mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "ogg", "aac") ->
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
    val sharp = RoundedCornerShape(4.dp)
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
            .clip(sharp)
            .background(if (bitmap != null) Color(0xFF181816) else badge.bg)
            .border(1.dp, MaterialTheme.colorScheme.outline, sharp),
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
                        .size(18.dp)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(2.dp)),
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

@Composable
fun QuickImagePreviewDialog(
    fileName: String,
    uri: Uri,
    mimeType: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(uri) { mutableStateOf(true) }
    val colors = MaterialTheme.colorScheme
    val sharp = RoundedCornerShape(4.dp)

    LaunchedEffect(uri) {
        loading = true
        bitmap = MediaThumbCache.loadFullPreview(context, uri)
        loading = false
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.surface,
            shape = sharp,
            border = BorderStroke(1.dp, colors.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = fileName,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 420.dp)
                        .background(colors.background, sharp)
                        .border(1.dp, colors.outline, sharp),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = bitmap
                    when {
                        bmp != null -> {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = fileName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 420.dp)
                            )
                        }
                        loading -> {
                            Text(
                                text = "LOADING PREVIEW...",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                        else -> {
                            Text(
                                text = "Inline preview unavailable.\nTap OPEN GALLERY below.",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { openFileExternal(context, uri, mimeType) },
                        shape = sharp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (mimeType.startsWith("image/")) "OPEN GALLERY" else "OPEN APP",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = sharp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("CLOSE", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

private val PREFERRED_GALLERY_PACKAGES = listOf(
    "com.sec.android.gallery3d",     // Samsung Gallery
    "com.miui.gallery",              // Xiaomi / Redmi MIUI Gallery
    "com.google.android.apps.photos",// Google Photos
    "com.oneplus.gallery",           // OnePlus Gallery
    "com.coloros.gallery3d",         // Oppo / Realme Gallery
    "com.vivo.gallery",              // Vivo Gallery
    "com.android.gallery3d"          // AOSP Gallery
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

        // For photos & videos, launch the phone's built-in Gallery directly to avoid repeated app choosers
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