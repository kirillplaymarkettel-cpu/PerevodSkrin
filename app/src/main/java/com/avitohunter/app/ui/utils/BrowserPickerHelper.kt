package com.avitohunter.app.ui.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

data class InstalledBrowserInfo(
    val packageName: String,
    val label: String
)

object BrowserPickerHelper {

    fun getInstalledBrowsers(context: Context): List<InstalledBrowserInfo> {
        val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
        val pm = context.packageManager
        val resolved = runCatching {
            pm.queryIntentActivities(probeIntent, PackageManager.MATCH_ALL)
        }.getOrDefault(emptyList())

        val seen = LinkedHashSet<String>()
        val result = mutableListOf<InstalledBrowserInfo>()
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seen.add(pkg)) continue
            val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
            result.add(InstalledBrowserInfo(packageName = pkg, label = label))
        }
        return result.sortedBy { it.label.lowercase() }
    }

    fun openUrlInExternalBrowser(
        context: Context,
        url: String,
        packageName: String
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            if (packageName.isNotBlank()) {
                setPackage(packageName)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
