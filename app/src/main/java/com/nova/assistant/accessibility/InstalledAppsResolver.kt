package com.nova.assistant.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object InstalledAppsResolver {

    private val knownPackages = mapOf(
        "chrome" to listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev"),
        "google chrome" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser"),
        "youtube" to listOf("com.google.android.youtube"),
        "settings" to listOf("com.android.settings"),
        "gmail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "camera" to listOf("com.android.camera", "com.google.android.GoogleCamera", "com.sec.android.app.camera"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2", "com.sec.android.app.popupcalculator"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"),
        "calendar" to listOf("com.google.android.calendar", "com.android.calendar"),
        "play store" to listOf("com.android.vending"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms"),
        "phone" to listOf("com.google.android.dialer", "com.android.dialer"),
        "contacts" to listOf("com.google.android.contacts", "com.android.contacts"),
        "files" to listOf("com.google.android.apps.nbu.files", "com.android.documentsui")
    )

    data class ResolvedApp(
        val packageName: String,
        val label: String,
        val launchIntent: Intent
    )

    fun resolveApp(context: Context, appName: String?, packageHint: String?): ResolvedApp? {
        val pm = context.packageManager

        if (!packageHint.isNullOrBlank()) {
            pm.getLaunchIntentForPackage(packageHint)?.let { intent ->
                val label = getAppLabel(pm, packageHint) ?: appName ?: packageHint
                return ResolvedApp(
                    packageName = packageHint,
                    label = label,
                    launchIntent = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        val normalizedQuery = appName.orEmpty().trim().lowercase()
        if (normalizedQuery.isEmpty()) return null

        knownPackages[normalizedQuery]?.forEach { pkg ->
            pm.getLaunchIntentForPackage(pkg)?.let { intent ->
                val label = getAppLabel(pm, pkg) ?: appName ?: pkg
                return ResolvedApp(
                    packageName = pkg,
                    label = label,
                    launchIntent = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        var bestPartial: ResolvedApp? = null
        for (info in resolveInfos) {
            val pkg = info.activityInfo?.packageName ?: continue
            val label = info.loadLabel(pm)?.toString().orEmpty()
            val labelLower = label.lowercase()

            if (labelLower == normalizedQuery) {
                val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
                return ResolvedApp(pkg, label, launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            if (bestPartial == null && (labelLower.contains(normalizedQuery) || normalizedQuery.contains(labelLower))) {
                val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
                bestPartial = ResolvedApp(pkg, label, launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        return bestPartial
    }

    private fun getAppLabel(pm: PackageManager, packageName: String): String? {
        return runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(appInfo).toString()
        }.getOrNull()
    }
}
