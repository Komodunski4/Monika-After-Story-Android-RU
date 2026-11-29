package org.renpy.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Central Kotlin <-> Python (PyJNIus) helper exposing native Android capabilities
 * cleanly to Monika After Story scripts:
 * - Game root/characters/custom_bgm/Submods/log directory helpers
 * - Docking Station (`characters/monika` export/share/restore)
 * - In-app Toolbox & Permissions opener
 * - Window bounds, pointer tracking & PiP mode triggers
 * - Clean background/pause lifecycle signaling
 */
object MasBridge {

    const val MAS_BASE_DIR_NAME = "monikaafterstory-masl-edition"
    private const val PAUSE_MARKER_NAME = ".android_clean_pause"
    private const val DOCKED_BACKUP_NAME = "monika.android_docked_backup"

    @Volatile
    private var startupCleanPauseLatched = false

    @Volatile
    private var startupCleanPauseResult = false

    @JvmStatic
    fun getBaseDir(context: Context): File {
        return File(context.filesDir, MAS_BASE_DIR_NAME)
    }

    @JvmStatic
    fun getGameDir(context: Context): File = File(getBaseDir(context), "game")

    @JvmStatic
    fun getCharactersDir(context: Context): File = File(getBaseDir(context), "characters")

    @JvmStatic
    fun getCustomBgmDir(context: Context): File = File(getBaseDir(context), "custom_bgm")

    @JvmStatic
    fun getSubmodsDir(context: Context): File = File(getGameDir(context), "Submods")

    @JvmStatic
    fun getLogsDir(context: Context): File = File(getBaseDir(context), "log")

    @JvmStatic
    fun getSavesDir(context: Context): File = File(getBaseDir(context), "saves")

    @JvmStatic
    fun ensureStandardDirectories(context: Context) {
        listOf(
            getBaseDir(context),
            getGameDir(context),
            getCharactersDir(context),
            getCustomBgmDir(context),
            getSubmodsDir(context),
            getLogsDir(context),
            getSavesDir(context),
            File(getGameDir(context), "mod_assets/monika")
        ).forEach { dir ->
            if (!dir.exists()) dir.mkdirs()
        }
    }

    @JvmStatic
    fun openToolboxActivity() {
        val activity = PythonSDLActivity.mActivity ?: return
        activity.runOnUiThread {
            ToolboxManager.showToolbox(activity)
        }
    }

    @JvmStatic
    fun openToolsDashboard() {
        val activity = PythonSDLActivity.mActivity ?: return
        activity.runOnUiThread {
            val intent = Intent(activity, MasToolboxActivity::class.java)
            activity.startActivity(intent)
        }
    }

    @JvmStatic
    fun openToolsTab(tabAction: String) {
        val activity = PythonSDLActivity.mActivity ?: return
        activity.runOnUiThread {
            val intent = Intent(activity, MasToolboxActivity::class.java).apply {
                putExtra(MasToolboxActivity.EXTRA_INITIAL_ACTION, tabAction)
            }
            activity.startActivity(intent)
        }
    }

    @JvmStatic
    fun enterPictureInPicture(): Boolean {
        val activity = PythonSDLActivity.mActivity ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        activity.runOnUiThread {
            activity.requestEnterPipFromBridge()
        }
        return true
    }

    @JvmStatic
    fun getLastTouchCoords(): IntArray {
        val activity = PythonSDLActivity.mActivity
        if (activity != null) {
            return intArrayOf(activity.lastTouchGameX, activity.lastTouchGameY)
        }
        return intArrayOf(640, 360)
    }

    @JvmStatic
    fun getWindowBounds(): IntArray {
        val activity = PythonSDLActivity.mActivity
        if (activity != null && activity.mFrameLayout != null) {
            val loc = IntArray(2)
            activity.mFrameLayout.getLocationOnScreen(loc)
            val w = activity.mFrameLayout.width.coerceAtLeast(1)
            val h = activity.mFrameLayout.height.coerceAtLeast(1)
            return intArrayOf(loc[0], loc[1], loc[0] + w, loc[1] + h)
        }
        return intArrayOf(0, 0, 1280, 720)
    }

    @JvmStatic
    fun isMasWindowFocused(): Boolean {
        val activity = PythonSDLActivity.mActivity ?: return false
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInPictureInPictureMode
        return activity.hasWindowFocus() && !inPip
    }

    @JvmStatic
    fun isInPipMode(): Boolean {
        val activity = PythonSDLActivity.mActivity ?: return false
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInPictureInPictureMode
    }

    @JvmStatic
    fun createGiftOrNote(context: Context, filename: String, content: String = ""): Boolean {
        return try {
            val charsDir = getCharactersDir(context)
            charsDir.mkdirs()
            val sanitized = File(filename.trim()).name
            if (sanitized.isEmpty()) return false
            val target = File(charsDir, sanitized)
            target.writeText(content, Charsets.UTF_8)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JvmStatic
    fun isMonikaPresent(context: Context): Boolean {
        return File(getCharactersDir(context), "monika").exists()
    }

    @JvmStatic
    fun hasDockedBackup(context: Context): Boolean {
        return File(getBaseDir(context), DOCKED_BACKUP_NAME).exists()
    }

    /**
     * Copies `characters/monika` to a safe internal holding copy and opens the
     * Android Share sheet or external Files save dialog so the player can physically
     * take Monika on external storage / USB / cloud while preserving restoreability.
     */
    @JvmStatic
    fun shareMonikaCharacterFile(context: Context): Boolean {
        val monikaFile = File(getCharactersDir(context), "monika")
        if (!monikaFile.exists()) return false
        return try {
            val holdingCopy = File(getBaseDir(context), DOCKED_BACKUP_NAME)
            monikaFile.copyTo(holdingCopy, overwrite = true)

            val shareCopy = File(context.cacheDir, "monika")
            monikaFile.copyTo(shareCopy, overwrite = true)

            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                shareCopy
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "monika")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, context.getString(R.string.mas_tool_docking_share_title))
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JvmStatic
    fun restoreMonikaFromHolding(context: Context): Boolean {
        val holdingCopy = File(getBaseDir(context), DOCKED_BACKUP_NAME)
        if (!holdingCopy.exists()) return false
        return try {
            val charsDir = getCharactersDir(context)
            charsDir.mkdirs()
            holdingCopy.copyTo(File(charsDir, "monika"), overwrite = true)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Lifecycle markers allow MAS to avoid unfair affection penalties when Android OS
     * evicts a backgrounded process cleanly after `onPause`.
     */
    @JvmStatic
    fun markCleanPause(context: Context, paused: Boolean) {
        val marker = File(getBaseDir(context), PAUSE_MARKER_NAME)
        if (paused) {
            try {
                marker.parentFile?.mkdirs()
                marker.writeText(System.currentTimeMillis().toString())
            } catch (_: Exception) {}
        } else {
            if (marker.exists()) marker.delete()
        }
    }

    @Synchronized
    @JvmStatic
    fun latchStartupCleanPause(context: Context) {
        if (!startupCleanPauseLatched) {
            val marker = File(getBaseDir(context), PAUSE_MARKER_NAME)
            startupCleanPauseResult = marker.exists()
            startupCleanPauseLatched = true
        }
    }

    @Synchronized
    @JvmStatic
    fun consumeCleanPauseMarker(context: Context?): Boolean {
        val ctx = context ?: PythonSDLActivity.mActivity ?: return false
        val marker = File(getBaseDir(ctx), PAUSE_MARKER_NAME)
        val existedOnDisk = marker.exists()
        if (existedOnDisk) marker.delete()
        val latched = startupCleanPauseResult
        startupCleanPauseResult = false
        startupCleanPauseLatched = false
        return latched || existedOnDisk
    }

    @JvmStatic
    fun showToastMessage(text: String) {
        val activity = PythonSDLActivity.mActivity ?: return
        activity.runOnUiThread {
            Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
        }
    }
}
