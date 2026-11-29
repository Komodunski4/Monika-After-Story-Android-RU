package org.renpy.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Clean standalone launcher entry point for Monika After Story (Android 17 / API 21-37).
 *
 * Ensures Ren'Py runtime helpers, base DDLC `.rpa` archives, MAS scripts, SSL certificates,
 * and standard folders (`characters/`, `custom_bgm/`, `Submods/`, `log/`, `saves/`) are ready,
 * then launches [PythonSDLActivity] directly with zero multi-game launcher overhead.
 */
class MasBootActivity : BaseActivity() {

    companion object {
        const val MAS_BUNDLE_VERSION = "0.12.20-android17-v1"
        private const val BUNDLE_STAMP_FILE = ".mas_bundle_version"
        private const val EXPECTED_DDLC_SHA256 =
            "2A3DD7969A06729A32ACE0A6ECE5F2327E29BDF460B8B39E6A8B0875E545632E"
        private val REQUIRED_DDLC_RPAS = listOf("audio.rpa", "images.rpa", "scripts.rpa", "fonts.rpa")
    }

    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var actionButton: Button
    private lateinit var secondaryButton: Button

    private val scope = CoroutineScope(Dispatchers.Main + Job())

    private val pickDdlcLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            installWithSelectedDdlcUri(uri)
        }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        proceedToGame()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure default language preference follows system RU/EN cleanly on first run.
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        if (!prefs.contains("language")) {
            val sysLang = Locale.getDefault().language
            prefs.edit().putString("language", if (sysLang == "ru") "Русский" else "English").apply()
        }

        if (isReadyToLaunchImmediately()) {
            launchQuickPrepareAndStart()
            return
        }

        buildSetupUi()
        startSetupSequence()
    }

    private fun isReadyToLaunchImmediately(): Boolean {
        val baseDir = MasBridge.getBaseDir(this)
        val gameDir = MasBridge.getGameDir(this)
        val stampFile = File(baseDir, BUNDLE_STAMP_FILE)
        if (!stampFile.exists() || stampFile.readText().trim() != MAS_BUNDLE_VERSION) {
            return false
        }
        return REQUIRED_DDLC_RPAS.all { File(gameDir, it).exists() } &&
            File(gameDir, "script-ch30.rpy").exists()
    }

    private fun launchQuickPrepareAndStart() {
        buildSetupUi()
        statusView.text = getString(R.string.mas_boot_launching)
        progressBar.isIndeterminate = true

        scope.launch {
            withContext(Dispatchers.IO) {
                MasBridge.ensureStandardDirectories(this@MasBootActivity)
                ensureCaCertBundle()
            }
            proceedToGame()
        }
    }

    private fun buildSetupUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#18131A"))
            val pad = (32 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        titleView = TextView(this).apply {
            text = getString(R.string.mas_boot_title)
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        statusView = TextView(this).apply {
            text = getString(R.string.mas_boot_preparing)
            setTextColor(Color.parseColor("#E3C2D6"))
            textSize = 15f
            gravity = Gravity.CENTER
            val top = (14 * resources.displayMetrics.density).toInt()
            setPadding(0, top, 0, top)
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            isIndeterminate = true
        }
        val barParams = LinearLayout.LayoutParams(
            (360 * resources.displayMetrics.density).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = (12 * resources.displayMetrics.density).toInt()
        }

        actionButton = Button(this).apply {
            visibility = View.GONE
            text = getString(R.string.mas_boot_select_ddlc)
            setOnClickListener {
                pickDdlcLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
        }

        secondaryButton = Button(this).apply {
            visibility = View.GONE
            text = getString(R.string.mas_boot_retry)
            setOnClickListener { startSetupSequence() }
        }

        root.addView(titleView)
        root.addView(statusView)
        root.addView(progressBar, barParams)
        root.addView(actionButton)
        root.addView(secondaryButton)
        setContentView(root)
    }

    private fun startSetupSequence() {
        actionButton.visibility = View.GONE
        secondaryButton.visibility = View.GONE
        progressBar.isIndeterminate = true

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val baseDir = MasBridge.getBaseDir(this@MasBootActivity)
                    val gameDir = MasBridge.getGameDir(this@MasBootActivity)
                    MasBridge.ensureStandardDirectories(this@MasBootActivity)

                    // 1. Ensure DDLC base archives (audio.rpa, images.rpa, scripts.rpa, fonts.rpa)
                    val hasAllRpas = REQUIRED_DDLC_RPAS.all { File(gameDir, it).exists() }
                    if (!hasAllRpas) {
                        if (hasAsset("ddlc_rpas.zip")) {
                            updateStatusAsync(getString(R.string.mas_boot_extracting_ddlc))
                            extractZipAsset("ddlc_rpas.zip", gameDir)
                        } else {
                            return@runCatching SetupOutcome.NEED_DDLC_FILE
                        }
                    }

                    // 2. Extract MAS scripts/assets if stamp outdated or missing
                    val stampFile = File(baseDir, BUNDLE_STAMP_FILE)
                    val currentStamp = if (stampFile.exists()) stampFile.readText().trim() else ""
                    if (currentStamp != MAS_BUNDLE_VERSION || !File(gameDir, "script-ch30.rpy").exists()) {
                        updateStatusAsync(getString(R.string.mas_boot_extracting_mas))
                        if (hasAsset("mas_bundle.zip")) {
                            extractMasBundlePreserveUserData("mas_bundle.zip", baseDir)
                        } else if (!File(gameDir, "script-ch30.rpy").exists()) {
                            error("mas_bundle.zip missing in assets and no scripts found")
                        }
                    }

                    updateStatusAsync(getString(R.string.mas_boot_finalizing))
                    ensureCaCertBundle()
                    sanitizePythonPackagesUtf8Headers()
                    MasBridge.ensureStandardDirectories(this@MasBootActivity)
                    stampFile.writeText(MAS_BUNDLE_VERSION)
                    SetupOutcome.READY
                }
            }

            result.onSuccess { outcome ->
                when (outcome) {
                    SetupOutcome.READY -> requestNotificationPermissionOrLaunch()
                    SetupOutcome.NEED_DDLC_FILE -> {
                        progressBar.isIndeterminate = false
                        progressBar.progress = 0
                        statusView.text = getString(R.string.mas_boot_need_ddlc_prompt)
                        actionButton.visibility = View.VISIBLE
                    }
                }
            }.onFailure { err ->
                progressBar.isIndeterminate = false
                statusView.text = getString(R.string.mas_boot_error, err.message ?: "unknown")
                secondaryButton.visibility = View.VISIBLE
            }
        }
    }

    private fun installWithSelectedDdlcUri(uri: Uri) {
        actionButton.visibility = View.GONE
        secondaryButton.visibility = View.GONE
        progressBar.isIndeterminate = true
        statusView.text = getString(R.string.mas_boot_verifying_ddlc)

        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val tempZip = File(cacheDir, "ddlc_import.zip")
                    try {
                        contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(tempZip).use { output -> input.copyTo(output) }
                        } ?: error("Cannot read selected file")

                        val sha = computeSha256(tempZip)
                        if (!sha.equals(EXPECTED_DDLC_SHA256, ignoreCase = true)) {
                            error("Invalid ddlc-win.zip SHA-256")
                        }

                        updateStatusAsync(getString(R.string.mas_boot_extracting_ddlc))
                        val gameDir = MasBridge.getGameDir(this@MasBootActivity)
                        gameDir.mkdirs()
                        tempZip.inputStream().use { fis ->
                            extractRpasFromStream(fis, gameDir)
                        }
                    } finally {
                        tempZip.delete()
                    }
                }
            }
            res.onSuccess {
                startSetupSequence()
            }.onFailure { err ->
                progressBar.isIndeterminate = false
                statusView.text = getString(R.string.mas_boot_error, err.message ?: "invalid file")
                actionButton.visibility = View.VISIBLE
            }
        }
    }

    private fun requestNotificationPermissionOrLaunch() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val alreadyAsked = prefs.getBoolean("asked_post_notif", false)
        if (!alreadyAsked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                prefs.edit().putBoolean("asked_post_notif", true).apply()
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        proceedToGame()
    }

    private fun proceedToGame() {
        val intent = Intent(this, PythonSDLActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra("base_dir", MasBridge.MAS_BASE_DIR_NAME)
        }
        startActivity(intent)
        finish()
    }

    private suspend fun updateStatusAsync(message: String) {
        withContext(Dispatchers.Main) {
            statusView.text = message
        }
    }

    private fun hasAsset(name: String): Boolean {
        return try {
            assets.list("")?.contains(name) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun extractZipAsset(assetName: String, destDir: File) {
        destDir.mkdirs()
        assets.open(assetName).use { raw ->
            extractRpasFromStream(raw, destDir)
        }
    }

    private fun extractRpasFromStream(stream: InputStream, destGameDir: File) {
        val canonicalDest = destGameDir.canonicalFile
        ZipInputStream(stream.buffered(65536)).use { zis ->
            val buf = ByteArray(65536)
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                if (!entry.isDirectory && REQUIRED_DDLC_RPAS.any { name.endsWith("/$it") || name == it }) {
                    val baseName = File(name).name
                    val target = File(canonicalDest, baseName).canonicalFile
                    if (target.parentFile == canonicalDest) {
                        FileOutputStream(target).use { out ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun extractMasBundlePreserveUserData(assetName: String, baseDir: File) {
        val canonicalBase = baseDir.canonicalFile
        val charsExists = File(canonicalBase, "characters/monika").exists()
        assets.open(assetName).use { raw ->
            ZipInputStream(raw.buffered(65536)).use { zis ->
                val buf = ByteArray(65536)
                var entry = zis.nextEntry
                while (entry != null) {
                    val rel = entry.name.replace('\\', '/').trimStart('/')
                    if (rel.isNotEmpty() && !rel.contains("..")) {
                        // Never overwrite existing characters/monika or saves/ or log/ on update.
                        val skipProtected = (charsExists && rel.startsWith("characters/")) ||
                            rel.startsWith("saves/") ||
                            rel.startsWith("log/")
                        if (!skipProtected) {
                            val target = File(canonicalBase, rel).canonicalFile
                            if (target.path.startsWith(canonicalBase.path + File.separator)) {
                                if (entry.isDirectory) {
                                    target.mkdirs()
                                } else {
                                    target.parentFile?.mkdirs()
                                    FileOutputStream(target).use { out ->
                                        while (true) {
                                            val n = zis.read(buf)
                                            if (n <= 0) break
                                            out.write(buf, 0, n)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
    }

    private fun ensureCaCertBundle() {
        try {
            val certFile = File(MasBridge.getGameDir(this), "python-packages/certifi/cacert.pem")
            certFile.parentFile?.mkdirs()
            assets.open("cacert.pem").use { input ->
                FileOutputStream(certFile).use { output -> input.copyTo(output) }
            }
        } catch (_: Exception) {
        }
    }

    private fun sanitizePythonPackagesUtf8Headers() {
        val dir = File(MasBridge.getGameDir(this), "python-packages")
        if (!dir.isDirectory) return
        dir.walkTopDown()
            .filter { it.isFile && it.extension.equals("py", ignoreCase = true) }
            .forEach { file ->
                try {
                    val original = file.readText(Charsets.UTF_8)
                    val lines = original.lineSequence().toList()
                    val filtered = lines.filterNot { line ->
                        val norm = line.removePrefix("\uFEFF").trimStart().lowercase(Locale.US)
                        norm.startsWith("#") && norm.contains("coding") &&
                            (norm.contains("utf8") || norm.contains("utf-8") || norm.contains("utf_8")) &&
                            (norm.contains("coding:") || norm.contains("coding="))
                    }
                    if (filtered.size != lines.size) {
                        val sep = if (original.contains("\r\n")) "\r\n" else "\n"
                        val trailing = original.endsWith("\n")
                        file.writeText(
                            filtered.joinToString(sep) + if (trailing && filtered.isNotEmpty()) sep else "",
                            Charsets.UTF_8
                        )
                    }
                } catch (_: Exception) {
                }
            }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { fis ->
            val buf = ByteArray(65536)
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02X".format(it) }
    }

    private enum class SetupOutcome {
        READY,
        NEED_DDLC_FILE
    }
}
