package com.beamlocal.app.features.indexer

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.IndexedFile
import com.beamlocal.app.core.SortMode
import java.io.File
import java.util.Locale

object ApkReader {

    fun listInstalledApps(context: Context, sortMode: SortMode): List<IndexedFile> {
        val pm = context.packageManager
        val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }

        val results = mutableListOf<IndexedFile>()
        for (app in apps) {
            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSystem = (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (isSystem && !isUpdatedSystem) continue

            val apkPath = app.sourceDir ?: continue
            val apkFile = File(apkPath)
            if (!apkFile.exists() || !apkFile.canRead()) continue

            val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName)
            val version = runCatching {
                val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(app.packageName, 0)
                }
                pi.versionName ?: "1.0"
            }.getOrDefault("1.0")

            val cleanName = label.replace(Regex("[^A-Za-z0-9._ -]"), "").trim().ifEmpty { app.packageName }
            results.add(
                IndexedFile(
                    id = "apk_${app.packageName}",
                    name = "${cleanName}_v$version.apk",
                    sizeBytes = apkFile.length(),
                    mimeType = "application/vnd.android.package-archive",
                    uri = Uri.fromFile(apkFile),
                    modifiedMs = apkFile.lastModified(),
                    bucket = app.packageName,
                    category = FileCategory.APPS,
                    packageName = app.packageName,
                    versionName = version
                )
            )
        }

        return when (sortMode) {
            SortMode.DATE -> results.sortedByDescending { it.modifiedMs }
            SortMode.SIZE -> results.sortedByDescending { it.sizeBytes }
            SortMode.NAME -> results.sortedBy { it.name.lowercase(Locale.US) }
        }
    }
}