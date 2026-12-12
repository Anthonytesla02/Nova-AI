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
        "files" to listOf("com.google.android.apps.nbu.files", "com.android.documentsui"),
        "keep" to listOf("com.google.android.keep"),
        "google keep" to listOf("com.google.android.keep"),
        "keep notes" to listOf("com.google.android.keep"),
        "samsung notes" to listOf("com.samsung.android.app.notes"),
        "notes" to listOf(
            "com.google.android.keep",
            "com.samsung.android.app.notes",
            "com.miui.notes",
            "com.oneplus.note",
            "com.coloros.note",
            "notion.id",
            "md.obsidian",
            "com.microsoft.office.onenote",
            "com.evernote",
            "com.socialnmobile.dictapps.notepad.color.note",
            "com.automattic.simplenote",
            "net.cozic.joplin"
        ),
        "onenote" to listOf("com.microsoft.office.onenote"),
        "notion" to listOf("notion.id"),
        "obsidian" to listOf("md.obsidian"),
        "evernote" to listOf("com.evernote"),
        "colornote" to listOf("com.socialnmobile.dictapps.notepad.color.note"),
        "simplenote" to listOf("com.automattic.simplenote"),
        "joplin" to listOf("net.cozic.joplin")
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

    data class NotesAppCandidate(
        val packageName: String,
        val label: String
    )

    fun findInstalledNotesApps(context: Context): List<NotesAppCandidate> {
        val pm = context.packageManager
        val knownNotePackages = listOf(
            "com.google.android.keep",
            "com.samsung.android.app.notes",
            "notion.id",
            "md.obsidian",
            "com.microsoft.office.onenote",
            "com.evernote",
            "com.socialnmobile.dictapps.notepad.color.note",
            "com.automattic.simplenote",
            "net.cozic.joplin",
            "com.miui.notes",
            "com.oneplus.note",
            "com.coloros.note"
        )
        val candidates = mutableListOf<NotesAppCandidate>()
        for (pkg in knownNotePackages) {
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                val label = getAppLabel(pm, pkg) ?: pkg
                candidates += NotesAppCandidate(packageName = pkg, label = label)
            }
        }
        return candidates
    }

    fun shareToNotesApp(
        context: Context,
        title: String,
        body: String,
        preferredAppName: String? = null
    ): Pair<Boolean, String> {
        val pm = context.packageManager
        val targetPackage = preferredAppName?.trim()?.takeIf { it.isNotEmpty() }?.let { query ->
            val resolved = resolveApp(context, query, null)
            if (resolved != null && resolved.packageName != context.packageName) {
                resolved.packageName
            } else {
                findInstalledNotesApps(context)
                    .firstOrNull {
                        it.label.contains(query, ignoreCase = true) ||
                            query.contains(it.label, ignoreCase = true)
                    }?.packageName
            }
        } ?: findInstalledNotesApps(context).firstOrNull()?.packageName

        if (targetPackage != null) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TITLE, title)
                putExtra(Intent.EXTRA_TEXT, body)
                `package` = targetPackage
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val canHandleSend = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(sendIntent, PackageManager.ResolveInfoFlags.of(0L)).isNotEmpty()
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(sendIntent, 0).isNotEmpty()
            }
            if (canHandleSend) {
                val launched = runCatching {
                    context.startActivity(sendIntent)
                    true
                }.getOrDefault(false)
                if (launched) {
                    val label = getAppLabel(pm, targetPackage) ?: "notes app"
                    return true to label
                }
            }
        }

        val createNoteIntent = Intent("android.intent.action.CREATE_NOTE").apply {
            putExtra("android.intent.extra.TITLE", title)
            putExtra("android.intent.extra.TEXT", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val genericSend = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        val chooser = Intent.createChooser(genericSend, "Save to Notes App").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchedFallback = runCatching {
            context.startActivity(createNoteIntent)
            true
        }.recoverCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)

        return launchedFallback to (if (launchedFallback) "Notes app chooser" else "No notes app available")
    }
}
