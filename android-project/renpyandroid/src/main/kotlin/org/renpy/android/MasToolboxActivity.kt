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
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream

/**
 * Full-featured Android Companion Dashboard for Monika After Story.
 * Exposes all desktop filesystem / OS features (Gifts, Notes like imsorry.txt,
 * Docking Station `characters/monika` export & return, Custom BGM, Submods,
 * Spritepacks, Backups, Affection Logs, App Watcher & Accessibility permissions,
 * Mini-PiP, and bilingual RU/EN UI).
 */
class MasToolboxActivity : BaseActivity() {

    companion object {
        const val EXTRA_INITIAL_ACTION = "extra_initial_action"
        const val ACTION_GIFTS = "gifts"
        const val ACTION_DOCKING = "docking"
        const val ACTION_MUSIC = "music"
        const val ACTION_PERMISSIONS = "permissions"
    }

    private lateinit var tvMonikaStatus: TextView
    private lateinit var tvBgmStatus: TextView
    private lateinit var tvPermStatus: TextView

    private val giftImportLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importFilesToDir(uris, MasBridge.getCharactersDir(this), R.string.mas_tool_imported_gifts)
    }

    private val monikaRestoreLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreMonikaFromUri(uri)
    }

    private val customMusicLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importFilesToDir(uris, MasBridge.getCustomBgmDir(this), R.string.mas_tool_imported_bgm)
    }

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        refreshDynamicStatuses()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MasBridge.ensureStandardDirectories(this)
        buildDashboardUi()
        refreshDynamicStatuses()

        when (intent.getStringExtra(EXTRA_INITIAL_ACTION)) {
            ACTION_GIFTS -> showGiftCreatorDialog()
            ACTION_DOCKING -> Unit
            ACTION_MUSIC -> launchAudioPicker()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDynamicStatuses()
    }

    private fun buildDashboardUi() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#161119"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }

        // Top Header + Close
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        val title = TextView(this).apply {
            text = getString(R.string.mas_toolbox_dashboard_title)
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnBack = Button(this).apply {
            text = getString(R.string.mas_tool_back_to_game)
            setOnClickListener { finish() }
        }
        header.addView(title)
        header.addView(btnBack)
        root.addView(header)

        // 1. Gifts & Notes
        root.addView(makeSectionCard(R.string.mas_section_gifts_title, R.string.mas_section_gifts_desc) { container ->
            val row = makeButtonRow()
            row.addView(makeActionButton(R.string.mas_tool_send_gift) { showGiftCreatorDialog() })
            row.addView(makeActionButton(R.string.mas_tool_write_note) { showNoteCreatorDialog() })
            row.addView(makeActionButton(R.string.mas_tool_import_gift_file) {
                giftImportLauncher.launch(arrayOf("*/*"))
            })
            container.addView(row)
        })

        // 2. Docking Station (characters/monika)
        root.addView(makeSectionCard(R.string.mas_section_docking_title, R.string.mas_section_docking_desc) { container ->
            tvMonikaStatus = TextView(this).apply {
                setTextColor(Color.parseColor("#F4B8DA"))
                textSize = 14f
                setPadding(0, 0, 0, dp(8))
            }
            container.addView(tvMonikaStatus)
            val row = makeButtonRow()
            row.addView(makeActionButton(R.string.mas_tool_docking_export) {
                if (!MasBridge.shareMonikaCharacterFile(this)) {
                    Toast.makeText(this, R.string.mas_tool_monika_missing_toast, Toast.LENGTH_SHORT).show()
                }
                refreshDynamicStatuses()
            })
            row.addView(makeActionButton(R.string.mas_tool_docking_restore_file) {
                monikaRestoreLauncher.launch(arrayOf("*/*"))
            })
            row.addView(makeActionButton(R.string.mas_tool_docking_restore_holding) {
                val ok = MasBridge.restoreMonikaFromHolding(this)
                Toast.makeText(
                    this,
                    if (ok) R.string.mas_tool_monika_restored else R.string.mas_tool_monika_no_backup,
                    Toast.LENGTH_SHORT
                ).show()
                refreshDynamicStatuses()
            })
            container.addView(row)
        })

        // 3. Custom BGM & Add-ons
        root.addView(makeSectionCard(R.string.mas_section_addons_title, R.string.mas_section_addons_desc) { container ->
            tvBgmStatus = TextView(this).apply {
                setTextColor(Color.parseColor("#D5C4DF"))
                textSize = 13f
                setPadding(0, 0, 0, dp(8))
            }
            container.addView(tvBgmStatus)

            val row1 = makeButtonRow()
            row1.addView(makeActionButton(R.string.mas_tool_add_custom_bgm) { launchAudioPicker() })
            row1.addView(makeActionButton(R.string.mas_tool_install_submods) {
                startActivity(Intent(this, SubmodInstallerActivity::class.java))
            })
            row1.addView(makeActionButton(R.string.mas_tool_install_spritepacks) {
                startActivity(Intent(this, SpritepackInstallerActivity::class.java))
            })
            container.addView(row1)

            val row2 = makeButtonRow()
            row2.addView(makeActionButton(R.string.mas_tool_backups) {
                startActivity(Intent(this, BackupsActivity::class.java))
            })
            row2.addView(makeActionButton(R.string.mas_tool_file_explorer) {
                startActivity(Intent(this, FileExplorerActivity::class.java))
            })
            row2.addView(makeActionButton(R.string.mas_tool_view_affection_log) { openAffectionLog() })
            container.addView(row2)
        })

        // 4. Permissions, App Watcher & Language
        root.addView(makeSectionCard(R.string.mas_section_system_title, R.string.mas_section_system_desc) { container ->
            tvPermStatus = TextView(this).apply {
                setTextColor(Color.parseColor("#D5C4DF"))
                textSize = 13f
                setPadding(0, 0, 0, dp(8))
            }
            container.addView(tvPermStatus)

            val row1 = makeButtonRow()
            row1.addView(makeActionButton(R.string.mas_tool_perm_usage_stats) {
                try {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (_: Exception) {}
            })
            row1.addView(makeActionButton(R.string.mas_tool_perm_accessibility) {
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: Exception) {}
            })
            row1.addView(makeActionButton(R.string.mas_tool_perm_notifications) {
                requestNotificationsPermission()
            })
            container.addView(row1)

            val row2 = makeButtonRow()
            row2.addView(makeActionButton(R.string.mas_tool_switch_language) { toggleToolboxLanguage() })
            row2.addView(makeActionButton(R.string.mas_tool_enter_pip) {
                if (MasBridge.enterPictureInPicture()) {
                    finish()
                } else {
                    Toast.makeText(this, R.string.mas_tool_pip_unavailable, Toast.LENGTH_SHORT).show()
                }
            })
            container.addView(row2)
        })

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun refreshDynamicStatuses() {
        val monikaHere = MasBridge.isMonikaPresent(this)
        val hasHold = MasBridge.hasDockedBackup(this)
        tvMonikaStatus.text = when {
            monikaHere -> getString(R.string.mas_tool_monika_status_present)
            hasHold -> getString(R.string.mas_tool_monika_status_docked_recoverable)
            else -> getString(R.string.mas_tool_monika_status_absent)
        }

        val tracks = MasBridge.getCustomBgmDir(this).listFiles()?.count { it.isFile } ?: 0
        tvBgmStatus.text = getString(R.string.mas_tool_bgm_count, tracks)

        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val usageOk = AndroidAppWatcher.hasUsageStatsPermission(this)
        val accOk = AndroidAppWatcher.isAccessibilityEnabled(this)

        tvPermStatus.text = getString(
            R.string.mas_tool_perm_summary,
            yesNo(notifOk),
            yesNo(usageOk),
            yesNo(accOk)
        )
    }

    private fun yesNo(flag: Boolean): String =
        getString(if (flag) R.string.yes else R.string.mas_tool_disabled)

    private fun showGiftCreatorDialog() {
        val input = EditText(this).apply {
            hint = "coffee.gift"
        }
        val quickPresets = arrayOf(
            "coffee.gift", "hotchocolate.gift", "quik.gift",
            "roses.gift", "cupcake.gift", "fudge.gift",
            "candy.gift", "candycorn.gift", "promisering.gift",
            "blackribbon.gift", "whiteribbon.gift", "imsorry.txt"
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.mas_tool_send_gift)
            .setItems(quickPresets) { _, idx ->
                val picked = quickPresets[idx]
                if (picked == "imsorry.txt") {
                    MasBridge.createGiftOrNote(this, picked, getString(R.string.mas_default_apology_note))
                } else {
                    MasBridge.createGiftOrNote(this, picked, "")
                }
                Toast.makeText(this, getString(R.string.mas_tool_created_file, picked), Toast.LENGTH_SHORT).show()
            }
            .setView(input)
            .setPositiveButton(R.string.mas_tool_create_custom) { _, _ ->
                var name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    if (!name.endsWith(".gift") && !name.endsWith(".txt")) {
                        name = "$name.gift"
                    }
                    MasBridge.createGiftOrNote(this, name, "")
                    Toast.makeText(this, getString(R.string.mas_tool_created_file, name), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showNoteCreatorDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, 0)
        }
        val nameInput = EditText(this).apply {
            setText("imsorry.txt")
        }
        val bodyInput = EditText(this).apply {
            setText(getString(R.string.mas_default_apology_note))
            minLines = 3
        }
        container.addView(nameInput)
        container.addView(bodyInput)

        AlertDialog.Builder(this)
            .setTitle(R.string.mas_tool_write_note)
            .setView(container)
            .setPositiveButton(R.string.mas_tool_create_custom) { _, _ ->
                var name = nameInput.text.toString().trim()
                if (name.isNotEmpty()) {
                    if (!name.endsWith(".txt")) name = "$name.txt"
                    MasBridge.createGiftOrNote(this, name, bodyInput.text.toString())
                    Toast.makeText(this, getString(R.string.mas_tool_created_file, name), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun launchAudioPicker() {
        customMusicLauncher.launch(arrayOf("audio/*", "*/*"))
    }

    private fun importFilesToDir(uris: List<Uri>, targetDir: File, successResId: Int) {
        targetDir.mkdirs()
        var count = 0
        for (uri in uris) {
            val fileName = resolveDisplayName(uri)
            if (fileName.isNotEmpty()) {
                try {
                    val dest = File(targetDir, File(fileName).name)
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output -> input.copyTo(output) }
                    }
                    count++
                } catch (_: Exception) {
                }
            }
        }
        Toast.makeText(this, getString(successResId, count), Toast.LENGTH_SHORT).show()
        refreshDynamicStatuses()
    }

    private fun restoreMonikaFromUri(uri: Uri) {
        try {
            val charsDir = MasBridge.getCharactersDir(this)
            charsDir.mkdirs()
            val dest = File(charsDir, "monika")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            }
            Toast.makeText(this, R.string.mas_tool_monika_restored, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Error", Toast.LENGTH_SHORT).show()
        }
        refreshDynamicStatuses()
    }

    private fun openAffectionLog() {
        val affFile = File(MasBridge.getLogsDir(this), "affection.log")
        if (!affFile.exists()) {
            Toast.makeText(this, R.string.mas_tool_log_not_found, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(this, FileViewerActivity::class.java).apply {
            putExtra("file_path", affFile.absolutePath)
        }
        startActivity(intent)
    }

    private fun requestNotificationsPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
            startActivity(intent)
        }
    }

    private fun toggleToolboxLanguage() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val current = prefs.getString("language", "English") ?: "English"
        val next = if (current == "Русский") "English" else "Русский"
        prefs.edit().putString("language", next).apply()
        BaseActivity.clearCache()
        recreate()
    }

    private fun resolveDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx) ?: ""
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "imported_file"
    }

    private fun makeSectionCard(titleRes: Int, descRes: Int, populate: (LinearLayout) -> Unit): View {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#251D2A"))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14)
            }

            addView(TextView(context).apply {
                text = getString(titleRes)
                setTextColor(Color.WHITE)
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
            })
            addView(TextView(context).apply {
                text = getString(descRes)
                setTextColor(Color.parseColor("#C7B8CF"))
                textSize = 13f
                setPadding(0, dp(4), 0, dp(10))
            })
            populate(this)
        }
    }

    private fun makeButtonRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun makeActionButton(textRes: Int, onClick: () -> Unit): Button {
        val margin = (4 * resources.displayMetrics.density).toInt()
        return Button(this).apply {
            text = getString(textRes)
            textSize = 12f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(margin, margin, margin, margin)
            }
            setOnClickListener { onClick() }
        }
    }
}
