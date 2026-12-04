package com.beamlocal.app.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object WhatsAppShareHelper {

    private val WHATSAPP_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    private fun findWhatsAppPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in WHATSAPP_PACKAGES) {
            val installed = runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    fun forwardTextToWhatsApp(context: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val waPkg = findWhatsAppPackage(context)
        if (waPkg != null) {
            val targeted = Intent(baseIntent).setPackage(waPkg)
            val launched = runCatching { context.startActivity(targeted) }.isSuccess
            if (launched) return
        }

        runCatching {
            context.startActivity(Intent.createChooser(baseIntent, "Forward to WhatsApp"))
        }.onFailure {
            Toast.makeText(context, "WhatsApp not found on this device", Toast.LENGTH_SHORT).show()
        }
    }

    suspend fun forwardFileToWhatsApp(
        context: Context,
        uri: Uri,
        mimeType: String,
        fileName: String
    ) {
        val shareUri = withContext(Dispatchers.IO) {
            resolveShareableUri(context, uri, fileName)
        }
        if (shareUri == null) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Could not prepare file for WhatsApp", Toast.LENGTH_SHORT).show()
            }
            return
        }

        withContext(Dispatchers.Main) {
            val resolvedMime = mimeType.ifBlank { "*/*" }
            val baseIntent = Intent(Intent.ACTION_SEND).apply {
                type = resolvedMime
                putExtra(Intent.EXTRA_STREAM, shareUri)
                clipData = ClipData.newRawUri(fileName.ifBlank { "file" }, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            val waPkg = findWhatsAppPackage(context)
            if (waPkg != null) {
                val targeted = Intent(baseIntent).setPackage(waPkg)
                val launched = runCatching { context.startActivity(targeted) }.isSuccess
                if (launched) return@withContext
            }

            runCatching {
                context.startActivity(Intent.createChooser(baseIntent, "Forward to WhatsApp"))
            }.onFailure {
                Toast.makeText(context, "No app available to forward this file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun resolveShareableUri(context: Context, uri: Uri, fileName: String): Uri? {
        if (uri.scheme == "content") return uri
        val rawPath = uri.path ?: return null
        val srcFile = File(rawPath)
        if (!srcFile.exists() || !srcFile.canRead()) return null

        val direct = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", srcFile)
        }.getOrNull()
        if (direct != null) return direct

        return runCatching {
            val dir = File(context.cacheDir, "wa_export").apply {
                if (exists()) listFiles()?.forEach { runCatching { it.delete() } }
                mkdirs()
            }
            val safeName = fileName
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .ifBlank { srcFile.name }
                .take(120)
            val copy = File(dir, safeName)
            FileInputStream(srcFile).use { ins ->
                FileOutputStream(copy).use { out -> ins.copyTo(out) }
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
        }.getOrNull()
    }
}