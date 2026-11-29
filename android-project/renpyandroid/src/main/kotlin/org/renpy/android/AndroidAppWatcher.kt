package org.renpy.android

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * Provides genuine Android foreground window / app title and installed process
 * visibility for Monika After Story's Window Reactions, `get_procs()`, and
 * `enumerate_steam()` without relying on Windows-only APIs or empty stubs.
 */
object AndroidAppWatcher {

    private val PACKAGE_TITLE_MAP = mapOf(
        "com.google.android.youtube" to "YouTube - YouTube",
        "app.revanced.android.youtube" to "YouTube - YouTube",
        "com.duolingo" to "Duolingo",
        "com.pinterest" to "Pinterest",
        "com.discord" to "Discord",
        "com.twitter.android" to "Home / Twitter",
        "tv.twitch.android.app" to "Twitch",
        "com.reddit.frontpage" to "Reddit",
        "com.spotify.music" to "Spotify",
        "com.valvesoftware.android.steam.community" to "Steam",
        "com.valvesoftware.android.steam.chat" to "Steam",
        "jp.pxv.android" to "pixiv - pixiv",
        "org.wikipedia" to "Wikipedia - Wikipedia",
        "com.mojang.minecraftpe" to "Minecraft",
        "com.termux" to "Visual Studio Code",
        "com.foxdebug.acode" to "Visual Studio Code",
        "com.foxdebug.acodefree" to "Visual Studio Code",
        "com.ddlc.plus" to "Doki Doki Literature Club Plus",
        "com.android.chrome" to "Google Chrome",
        "org.mozilla.firefox" to "Mozilla Firefox",
        "com.sec.android.app.sbrowser" to "Samsung Internet",
        "com.brave.browser" to "Brave"
    )

    @JvmStatic
    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    @JvmStatic
    fun isAccessibilityEnabled(context: Context): Boolean {
        if (MASAccessibilityService.isServiceRunning) return true
        return try {
            val enabled = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            ) == 1
            if (!enabled) return false
            val services = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            services.contains("${context.packageName}/${MASAccessibilityService::class.java.name}")
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Resolves the best available foreground window title for Window Reactions.
     * Priority:
     * 1. Recent MASAccessibilityService window/browser observation (last 10 seconds)
     * 2. Recent UsageStatsManager foreground event (last 15 seconds)
     * 3. Internal DesktopWindowManager activity title
     * 4. Focused MAS activity state (or empty string if backgrounded without permissions)
     */
    @JvmStatic
    fun getActiveWindowTitle(context: Context?): String {
        val ctx = context ?: PythonSDLActivity.mActivity ?: return DesktopWindowManager.getActiveWindowName()

        // 1. AccessibilityService snapshot (most informative: includes article/channel/tab names)
        val (accPkg, accTitle, accTs) = MASAccessibilityService.getLatestSnapshot(ctx)
        val now = System.currentTimeMillis()
        if (accTitle.isNotEmpty() && accPkg != ctx.packageName && (now - accTs) <= 15_000L) {
            return accTitle
        }

        // 2. UsageStatsManager foreground event (works in PiP & split-screen without Accessibility)
        if (hasUsageStatsPermission(ctx)) {
            val fgPkg = queryRecentForegroundPackage(ctx, windowMs = 20_000L)
            if (!fgPkg.isNullOrEmpty() && fgPkg != ctx.packageName && fgPkg != "com.android.systemui") {
                return mapPackageToDesktopWindowTitle(fgPkg, resolveAppLabel(ctx, fgPkg))
            }
        }

        // 3. Internal MAS activity or toolbox screen
        val internalTitle = DesktopWindowManager.getActiveWindowName()
        if (!internalTitle.isNullOrEmpty()) {
            return internalTitle
        }

        // 4. If our SDL window itself has focus, report Monika After Story
        val activity = PythonSDLActivity.mActivity
        if (activity != null && activity.hasWindowFocus()) {
            return "Monika After Story"
        }

        return ""
    }

    /**
     * Returns newline-delimited list of active/recent app names & packages so Python's
     * `get_procs()` and Steam/editor/game detection work reliably on Android.
     */
    @JvmStatic
    fun getRunningProcessSummary(context: Context?): String {
        val ctx = context ?: PythonSDLActivity.mActivity ?: return ""
        val entries = linkedSetOf<String>()
        entries.add("monika after story")
        entries.add("python2.7")

        val activityManager = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        activityManager?.runningAppProcesses?.forEach { proc ->
            if (!proc.processName.isNullOrEmpty()) {
                entries.add(proc.processName)
            }
        }

        if (hasUsageStatsPermission(ctx)) {
            val usageManager = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usageManager?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 600_000L, now)
            stats?.forEach { s ->
                if (now - s.lastTimeUsed <= 120_000L) {
                    val pkg = s.packageName
                    val title = mapPackageToDesktopWindowTitle(pkg, resolveAppLabel(ctx, pkg))
                    entries.add("$pkg|$title")
                }
            }
        }

        return entries.joinToString("\n")
    }

    /**
     * Returns installed launcher packages / labels via PackageManager `<queries>`,
     * enabling Android-native game/app awareness for `enumerate_steam()` and submods.
     */
    @JvmStatic
    fun getInstalledAppNames(context: Context?): String {
        val ctx = context ?: PythonSDLActivity.mActivity ?: return ""
        return try {
            val pm = ctx.packageManager
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
            resolveInfos.mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString().orEmpty()
                "$pkg|$label"
            }.distinct().joinToString("\n")
        } catch (_: Exception) {
            ""
        }
    }

    fun mapPackageToDesktopWindowTitle(pkg: String, appLabel: String): String {
        PACKAGE_TITLE_MAP[pkg]?.let { return it }
        return when {
            pkg.contains("youtube", ignoreCase = true) -> "$appLabel - YouTube"
            pkg.contains("twitter", ignoreCase = true) || pkg.contains("musk", ignoreCase = true) -> "$appLabel / Twitter"
            pkg.contains("discord", ignoreCase = true) -> "Discord"
            pkg.contains("pixiv", ignoreCase = true) -> "pixiv"
            pkg.contains("wikipedia", ignoreCase = true) -> "$appLabel - Wikipedia"
            pkg.contains("duolingo", ignoreCase = true) -> "Duolingo"
            pkg.contains("pinterest", ignoreCase = true) -> "Pinterest"
            pkg.contains("reddit", ignoreCase = true) -> "Reddit"
            pkg.contains("twitch", ignoreCase = true) -> "Twitch"
            pkg.contains("spotify", ignoreCase = true) -> "Spotify"
            pkg.contains("steam", ignoreCase = true) -> "Steam"
            else -> appLabel.ifBlank { pkg }
        }
    }

    fun formatUrlHostForWindowTitle(rawUrl: String): String {
        val cleaned = rawUrl.trim().lowercase()
        return when {
            "youtube.com" in cleaned || "youtu.be" in cleaned -> "YouTube - YouTube"
            "wikipedia.org" in cleaned -> "Wikipedia - Wikipedia"
            "twitter.com" in cleaned || "x.com" in cleaned -> "Twitter / Twitter"
            "pinterest." in cleaned -> "Pinterest"
            "duolingo.com" in cleaned -> "Duolingo"
            "pixiv.net" in cleaned -> "pixiv"
            "github.com/monika-after-story" in cleaned || "monikamodd" in cleaned -> "MonikaModDev"
            "twitch.tv" in cleaned -> "Twitch"
            "reddit.com" in cleaned -> "Reddit"
            else -> ""
        }
    }

    private fun queryRecentForegroundPackage(context: Context, windowMs: Long): String? {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - windowMs, now) ?: return null
            val event = UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForegroundEvent =
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        event.eventType == UsageEvents.Event.ACTIVITY_RESUMED)
                if (isForegroundEvent && event.timeStamp >= latestTs) {
                    latestTs = event.timeStamp
                    latestPkg = event.packageName
                }
            }
            latestPkg
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveAppLabel(context: Context, pkg: String): String {
        return try {
            val info = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg
        }
    }
}
