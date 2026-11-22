package com.beamlocal.app.features.transfer

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.beamlocal.app.core.ChatMessage
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ChatExporter {

    fun buildTxt(chatTitle: String, messages: List<ChatMessage>): String {
        val sb = StringBuilder()
        sb.appendLine("GRAVITON DROP // $chatTitle")
        sb.appendLine("Exported: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
        sb.appendLine("========================================")
        messages.forEach { m ->
            sb.appendLine("[${m.timestamp}] ${m.sender}:")
            sb.appendLine(m.text)
            sb.appendLine("----------------------------------------")
        }
        return sb.toString()
    }

    fun buildHtml(chatTitle: String, messages: List<ChatMessage>): String {
        fun esc(s: String) = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        val rows = messages.joinToString("\n") { m ->
            val cls = if (m.sender == "PHONE") "msg phone" else "msg laptop"
            """<div class="$cls"><div class="meta">${esc(m.sender)} · ${esc(m.timestamp)}</div><pre class="body">${esc(m.text)}</pre></div>"""
        }
        return """
            <!doctype html>
            <html lang="en">
            <head>
            <meta charset="utf-8"/>
            <title>Graviton Drop — ${esc(chatTitle)}</title>
            <style>
              body{font-family:system-ui,sans-serif;background:#F4F2EC;color:#181816;max-width:860px;margin:24px auto;padding:0 16px;}
              h1{font-family:ui-monospace,monospace;font-size:15px;letter-spacing:0.08em;border-bottom:1px solid #D4D0C5;padding-bottom:10px;}
              .msg{background:#FAF8F4;border:1px solid #D4D0C5;padding:10px 12px;margin:10px 0;}
              .msg.phone{border-left:4px solid #FF4F00;}
              .msg.laptop{border-left:4px solid #181816;}
              .meta{font-family:ui-monospace,monospace;font-size:11px;color:#6E6B63;margin-bottom:6px;}
              .body{margin:0;font-family:ui-monospace,Consolas,monospace;white-space:pre-wrap;word-break:break-word;font-size:12.5px;line-height:1.45;}
            </style>
            </head>
            <body>
            <h1>GRAVITON DROP // ${esc(chatTitle)}</h1>
            $rows
            </body>
            </html>
        """.trimIndent()
    }

    fun exportToDownloads(
        context: Context,
        chatTitle: String,
        messages: List<ChatMessage>,
        format: String
    ): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val ext = format.lowercase(Locale.US)
        val safeTitle = chatTitle.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        val fileName = "graviton_${safeTitle}_$stamp.$ext"
        val mime = when (ext) {
            "pdf" -> "application/pdf"
            "html" -> "text/html"
            else -> "text/plain"
        }

        writeToDownloads(context, fileName, mime) { out ->
            when (ext) {
                "pdf" -> writePdf(chatTitle, messages, out)
                "html" -> out.write(buildHtml(chatTitle, messages).toByteArray(Charsets.UTF_8))
                else -> out.write(buildTxt(chatTitle, messages).toByteArray(Charsets.UTF_8))
            }
        }
        return "Downloads/GravitonDrop/$fileName"
    }

    private fun writePdf(chatTitle: String, messages: List<ChatMessage>, out: OutputStream) {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 36f
        val maxLineWidth = pageWidth - margin * 2

        val titlePaint = Paint().apply {
            color = Color.parseColor("#181816")
            textSize = 13f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            isAntiAlias = true
        }
        val metaPaint = Paint().apply {
            color = Color.parseColor("#FF4F00")
            textSize = 9f
            typeface = Typeface.MONOSPACE
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#181816")
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
            isAntiAlias = true
        }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 44f

        canvas.drawText("GRAVITON DROP // $chatTitle", margin, y, titlePaint)
        y += 22f

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 36f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = 44f
            }
        }

        messages.forEach { m ->
            ensureSpace(30f)
            canvas.drawText("${m.sender} · ${m.timestamp}", margin, y, metaPaint)
            y += 14f
            m.text.split("\n").forEach { rawLine ->
                var remaining = rawLine.replace("\t", "    ")
                if (remaining.isEmpty()) {
                    ensureSpace(12f)
                    y += 12f
                }
                while (remaining.isNotEmpty()) {
                    ensureSpace(13f)
                    val count = bodyPaint.breakText(remaining, true, maxLineWidth, null).coerceAtLeast(1)
                    canvas.drawText(remaining.substring(0, count), margin, y, bodyPaint)
                    remaining = remaining.substring(count)
                    y += 13f
                }
            }
            y += 10f
        }

        doc.finishPage(page)
        doc.writeTo(out)
        doc.close()
    }

    private fun writeToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        writer: (OutputStream) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/GravitonDrop")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create export file")
            resolver.openOutputStream(uri)?.use(writer)
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val dir = File(baseDir, "GravitonDrop").apply { mkdirs() }
            FileOutputStream(File(dir, fileName)).use(writer)
        }
    }
}