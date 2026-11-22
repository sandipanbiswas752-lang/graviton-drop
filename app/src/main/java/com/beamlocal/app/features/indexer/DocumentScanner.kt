package com.beamlocal.app.features.indexer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.core.SortMode
import java.io.File
import java.util.Locale

object DocumentScanner {

    val docFilters = listOf("All", "PDF", "Office", "ZIP")

    private val pdfExts = setOf("pdf")
    private val officeExts = setOf("doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt", "csv", "md")
    private val zipExts = setOf("zip", "rar", "7z", "tar", "gz")
    private val allDocExts = pdfExts + officeExts + zipExts

    fun scanDocuments(context: Context, subFilter: String, sortMode: SortMode): List<IndexedFile> {
        val raw = if (PermissionHelper.hasAllFilesAccess(context)) {
            scanFilesystemDirect()
        } else {
            queryMediaStoreFallback(context)
        }

        val filtered = when (subFilter) {
            "PDF" -> raw.filter { extOf(it.name) in pdfExts }
            "Office" -> raw.filter { extOf(it.name) in officeExts }
            "ZIP" -> raw.filter { extOf(it.name) in zipExts }
            else -> raw
        }

        return when (sortMode) {
            SortMode.DATE -> filtered.sortedByDescending { it.modifiedMs }
            SortMode.SIZE -> filtered.sortedByDescending { it.sizeBytes }
            SortMode.NAME -> filtered.sortedBy { it.name.lowercase(Locale.US) }
        }
    }

    private fun scanFilesystemDirect(): List<IndexedFile> {
        val root = Environment.getExternalStorageDirectory()
        val scanRoots = listOf(
            File(root, "Download") to "Downloads",
            File(root, "Documents") to "Documents",
            File(root, "WhatsApp/Media/WhatsApp Documents") to "WhatsApp",
            File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents") to "WhatsApp",
            File(root, "Telegram/Telegram Documents") to "Telegram"
        )

        val seen = HashSet<String>()
        val results = mutableListOf<IndexedFile>()

        fun walk(dir: File, bucketLabel: String, depth: Int) {
            if (depth > 3 || !dir.exists() || !dir.isDirectory) return
            val children = dir.listFiles() ?: return
            for (f in children) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    walk(f, bucketLabel, depth + 1)
                } else {
                    val ext = extOf(f.name)
                    if (ext in allDocExts && f.length() > 0L && seen.add(f.absolutePath)) {
                        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                            ?: "application/octet-stream"
                        results.add(
                            IndexedFile(
                                id = "doc_${f.absolutePath.hashCode()}",
                                name = f.name,
                                sizeBytes = f.length(),
                                mimeType = mime,
                                uri = Uri.fromFile(f),
                                modifiedMs = f.lastModified(),
                                bucket = bucketLabel,
                                category = FileCategory.DOCS
                            )
                        )
                    }
                }
            }
        }

        for ((dir, label) in scanRoots) {
            runCatching { walk(dir, label, 0) }
        }
        return results
    }

    private fun queryMediaStoreFallback(context: Context): List<IndexedFile> {
        val results = mutableListOf<IndexedFile>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        runCatching {
            context.contentResolver.query(
                uri, projection, null, null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val mimeCol = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val dateCol = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)

                var count = 0
                while (c.moveToNext() && count < 300) {
                    val name = if (nameCol >= 0) c.getString(nameCol) ?: "" else ""
                    val ext = extOf(name)
                    if (ext !in allDocExts) continue
                    val size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L
                    if (size <= 0L) continue
                    val id = c.getLong(idCol)
                    val mime = (if (mimeCol >= 0) c.getString(mimeCol) else null)
                        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                        ?: "application/octet-stream"
                    val modifiedMs = (if (dateCol >= 0) c.getLong(dateCol) else 0L) * 1000L

                    results.add(
                        IndexedFile(
                            id = "msdoc_$id",
                            name = name,
                            sizeBytes = size,
                            mimeType = mime,
                            uri = ContentUris.withAppendedId(uri, id),
                            modifiedMs = modifiedMs,
                            bucket = "Indexed",
                            category = FileCategory.DOCS
                        )
                    )
                    count++
                }
            }
        }
        return results
    }

    private fun extOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot >= 0 && dot < name.lastIndex) {
            name.substring(dot + 1).lowercase(Locale.US)
        } else ""
    }
}