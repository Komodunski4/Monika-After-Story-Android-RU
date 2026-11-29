package org.renpy.android

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional, privacy-respecting AccessibilityService used exclusively to mirror
 * desktop Window Reactions in Monika After Story (e.g., recognizing active
 * apps or browser page titles while MAS is in PiP or split-screen).
 *
 * Keystrokes and password fields are never captured or persisted.
 */
class MASAccessibilityService : AccessibilityService() {

    companion object {
        const val ACTION_WINDOW_CONTEXT_UPDATED = "org.renpy.android.ACTION_WINDOW_CONTEXT_UPDATED"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_WINDOW_TITLE = "extra_window_title"
        const val EXTRA_TIMESTAMP = "extra_timestamp"

        private const val CONTEXT_CACHE_FILENAME = ".mas_window_context"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        @Volatile
        var lastPackageName: String = ""
            private set

        @Volatile
        var lastWindowTitle: String = ""
            private set

        @Volatile
        var lastUpdatedMillis: Long = 0L
            private set

        fun getLatestSnapshot(context: Context): Triple<String, String, Long> {
            return try {
                val file = java.io.File(context.applicationContext.filesDir, CONTEXT_CACHE_FILENAME)
                if (file.exists()) {
                    val parts = file.readText(Charsets.UTF_8).split("\n", limit = 3)
                    if (parts.size == 3) {
                        val ts = parts[0].toLongOrNull() ?: 0L
                        val pkg = parts[1]
                        val title = parts[2]
                        if (ts >= lastUpdatedMillis && pkg.isNotEmpty()) {
                            return Triple(pkg, title, ts)
                        }
                    }
                }
                Triple(lastPackageName, lastWindowTitle, lastUpdatedMillis)
            } catch (_: Exception) {
                Triple(lastPackageName, lastWindowTitle, lastUpdatedMillis)
            }
        }
    }

    private var lastDispatchedKey: String = ""
    private var lastDispatchTime: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceRunning = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty() || pkg == packageName || isSystemUiPackage(pkg)) return

        val appLabel = resolveAppLabel(pkg)
        var pageTitle = extractCleanEventText(event)

        if (pageTitle.isEmpty() && isBrowserPackage(pkg)) {
            pageTitle = extractBrowserHint(rootInActiveWindow)
        }

        val combinedTitle = buildWindowTitle(pkg, appLabel, pageTitle)
        val now = System.currentTimeMillis()
        val dedupKey = "$pkg|$combinedTitle"
        if (dedupKey == lastDispatchedKey && (now - lastDispatchTime) < 1200L) {
            return
        }

        lastDispatchedKey = dedupKey
        lastDispatchTime = now
        lastPackageName = pkg
        lastWindowTitle = combinedTitle
        lastUpdatedMillis = now

        // Persist atomically to a small scratch file so :renpy always reads fresh state across processes.
        try {
            val cacheFile = java.io.File(applicationContext.filesDir, CONTEXT_CACHE_FILENAME)
            val tmpFile = java.io.File(applicationContext.filesDir, "$CONTEXT_CACHE_FILENAME.tmp")
            tmpFile.writeText("$now\n$pkg\n${combinedTitle.replace('\n', ' ')}", Charsets.UTF_8)
            tmpFile.renameTo(cacheFile)
        } catch (_: Exception) {}

        sendBroadcast(Intent(ACTION_WINDOW_CONTEXT_UPDATED).apply {
            `package` = packageName
            putExtra(EXTRA_PACKAGE_NAME, pkg)
            putExtra(EXTRA_WINDOW_TITLE, combinedTitle)
            putExtra(EXTRA_TIMESTAMP, now)
        })
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        isServiceRunning = false
        super.onDestroy()
    }

    private fun extractCleanEventText(event: AccessibilityEvent): String {
        val src = try {
            event.source
        } catch (_: Exception) {
            null
        }
        try {
            if (src != null && src.isPassword) return ""
            val joined = event.text
                ?.mapNotNull { it?.toString()?.trim() }
                ?.firstOrNull { it.length in 2..120 && !it.startsWith("http://") && !it.contains("@") }
            if (!joined.isNullOrBlank()) return joined
            val desc = event.contentDescription?.toString()?.trim().orEmpty()
            if (desc.length in 2..120) return desc
        } finally {
            @Suppress("DEPRECATION")
            try { src?.recycle() } catch (_: Exception) {}
        }
        return ""
    }

    private fun extractBrowserHint(root: AccessibilityNodeInfo?): String {
        if (root == null) return ""
        return try {
            val candidates = listOf(
                "com.android.chrome:id/url_bar",
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "com.microsoft.emmx:id/url_bar",
                "com.brave.browser:id/url_bar",
                "com.opera.browser:id/url_field"
            )
            for (viewId in candidates) {
                val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
                val first = nodes?.firstOrNull()
                val text = first?.text?.toString()?.trim().orEmpty()
                nodes?.forEach {
                    @Suppress("DEPRECATION")
                    try { it.recycle() } catch (_: Exception) {}
                }
                if (text.isNotEmpty() && !text.contains("Search or type", ignoreCase = true)) {
                    return AndroidAppWatcher.formatUrlHostForWindowTitle(text)
                }
            }
            ""
        } catch (_: Exception) {
            ""
        } finally {
            @Suppress("DEPRECATION")
            try { root.recycle() } catch (_: Exception) {}
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    private fun buildWindowTitle(pkg: String, appLabel: String, detail: String): String {
        val mapped = AndroidAppWatcher.mapPackageToDesktopWindowTitle(pkg, appLabel)
        if (detail.isEmpty() || detail.equals(appLabel, ignoreCase = true) || detail.equals(mapped, ignoreCase = true)) {
            return mapped
        }
        return "$detail - $mapped"
    }

    private fun isBrowserPackage(pkg: String): Boolean {
        return pkg.contains("chrome", ignoreCase = true) ||
            pkg.contains("firefox", ignoreCase = true) ||
            pkg.contains("emmx", ignoreCase = true) ||
            pkg.contains("opera", ignoreCase = true) ||
            pkg.contains("brave", ignoreCase = true) ||
            pkg.contains("browser", ignoreCase = true) ||
            pkg.contains("sbrowser", ignoreCase = true)
    }

    private fun isSystemUiPackage(pkg: String): Boolean {
        return pkg == "com.android.systemui" || pkg == "android"
    }
}
