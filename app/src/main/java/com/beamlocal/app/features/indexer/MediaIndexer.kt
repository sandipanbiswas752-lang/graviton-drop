package com.beamlocal.app.features.indexer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.core.SortMode
import java.util.Locale

object MediaIndexer {

    val photoFilters = listOf("All", "Camera", "WhatsApp", "Screenshots", "Downloads")
    val audioFilters = listOf("All", "Music", "Calls", "Recordings", "WhatsApp", "Downloads")

    fun queryImages(context: Context, subFilter: String, sortMode: SortMode): List<IndexedFile> {
        val matcher: (String, String) -> Boolean = when (subFilter) {
            "Camera" -> { b, p -> b.contains("camera", true) || p.contains("dcim/camera", true) }
            "WhatsApp" -> { b, p -> b.contains("whatsapp", true) || p.contains("whatsapp", true) }
            "Screenshots" -> { b, p -> b.contains("screenshot", true) || p.contains("screenshot", true) }
            "Downloads" -> { b, p -> b.contains("download", true) || p.contains("download", true) }
            else -> { _, _ -> true }
        }
        return queryMediaStore(
            context = context,
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            category = FileCategory.PHOTOS,
            defaultMime = "image/jpeg",
            sortMode = sortMode,
            folderFilter = matcher
        )
    }

    fun queryVideos(context: Context, sortMode: SortMode): List<IndexedFile> {
        return queryMediaStore(
            context = context,
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            category = FileCategory.VIDEOS,
            defaultMime = "video/mp4",
            sortMode = sortMode,
            folderFilter = { _, _ -> true }
        )
    }

    fun queryAudio(context: Context, subFilter: String, sortMode: SortMode): List<IndexedFile> {
        val matcher: (String, String) -> Boolean = when (subFilter) {
            "Music" -> { b, p ->
                b.contains("music", true) ||
                    b.contains("song", true) ||
                    p.contains("music/", true)
            }
            "Calls" -> { b, p ->
                b.contains("call", true) ||
                    p.contains("call", true)
            }
            "Recordings" -> { b, p ->
                (b.contains("record", true) ||
                    b.contains("voice", true) ||
                    b.contains("sound", true) ||
                    p.contains("recordings/", true)) &&
                    !b.contains("whatsapp", true) &&
                    !p.contains("whatsapp", true)
            }
            "WhatsApp" -> { b, p ->
                b.contains("whatsapp", true) || p.contains("whatsapp", true)
            }
            "Downloads" -> { b, p ->
                b.contains("download", true) || p.contains("download", true)
            }
            else -> { _, _ -> true }
        }
        return queryMediaStore(
            context = context,
            collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            category = FileCategory.AUDIO,
            defaultMime = "audio/mpeg",
            sortMode = sortMode,
            folderFilter = matcher
        )
    }

    private fun queryMediaStore(
        context: Context,
        collection: Uri,
        category: FileCategory,
        defaultMime: String,
        sortMode: SortMode,
        folderFilter: (bucket: String, relPath: String) -> Boolean
    ): List<IndexedFile> {
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH
            )
        } else {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
            )
        }

        val matched = mutableListOf<IndexedFile>()
        runCatching {
            context.contentResolver.query(collection, projection, null, null, null)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val dateCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val bucketCol = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else -1

                while (c.moveToNext()) {
                    val bucket = (if (bucketCol >= 0) c.getString(bucketCol) else null) ?: "Storage"
                    val relPath = (if (pathCol >= 0) c.getString(pathCol) else null) ?: ""
                    if (!folderFilter(bucket, relPath)) continue

                    val size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L
                    if (size <= 0L) continue

                    val id = c.getLong(idCol)
                    val name = if (nameCol >= 0) c.getString(nameCol) ?: "media_$id" else "media_$id"
                    val mime = (if (mimeCol >= 0) c.getString(mimeCol) else null) ?: defaultMime
                    val modifiedMs = (if (dateCol >= 0) c.getLong(dateCol) else 0L) * 1000L
                    val contentUri = ContentUris.withAppendedId(collection, id)

                    matched.add(
                        IndexedFile(
                            id = "${category.name}_$id",
                            name = name,
                            sizeBytes = size,
                            mimeType = mime,
                            uri = contentUri,
                            modifiedMs = modifiedMs,
                            bucket = bucket,
                            category = category
                        )
                    )
                }
            }
        }

        val sorted = when (sortMode) {
            SortMode.DATE -> matched.sortedByDescending { it.modifiedMs }
            SortMode.SIZE -> matched.sortedByDescending { it.sizeBytes }
            SortMode.NAME -> matched.sortedBy { it.name.lowercase(Locale.US) }
        }
        return sorted.take(500)
    }
}