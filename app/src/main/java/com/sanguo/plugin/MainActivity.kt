package com.sanguo.plugin

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var keyboardSettings: Button
    private lateinit var imeSettings: Button
    private lateinit var batterySettings: Button
    private lateinit var oneClickSetupBtn: Button
    private lateinit var modeBadgeText: TextView
    private lateinit var statusChecklistText: TextView
    private lateinit var probeStatusText: TextView
    private lateinit var urlInput: EditText
    private lateinit var keyInput: EditText
    private lateinit var modelInput: EditText
    private lateinit var probeBtn: Button

    private var cachedMode: PrivilegedSetupRunner.Mode = PrivilegedSetupRunner.Mode.GUIDED_ONLY
    private var setupRunning = false
    private var probing = false
    private var wizardActive = false
    private var pendingRunAfterPermission = false

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode != REQ_SHIZUKU_SETUP) return@OnRequestPermissionResultListener
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            refreshSetupStatus()
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                if (pendingRunAfterPermission) {
                    pendingRunAfterPermission = false
                    runPrivilegedSetup(PrivilegedSetupRunner.Mode.SHIZUKU_READY)
                }
            } else {
                pendingRunAfterPermission = false
                Toast.makeText(this, "未授予 Shizuku 权限，可改用分步向导或 ADB 脚本", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSetupStatus()
        if (wizardActive && !setupRunning) {
            continueGuidedWizardIfNeeded()
        }
    }

    override fun onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    companion object {
        const val PREF_NAME = "sanguo_prefs"
        const val KEY_API_URL = "api_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        private const val REQ_SHIZUKU_SETUP = 3301
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val dp = resources.displayMetrics.density

        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        } catch (_: Throwable) {
        }

        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (18 * dp).toInt()
            setPadding(pad, pad, pad, pad)
        }

        fun addLabel(text: String) {
            layout.addView(TextView(this).apply {
                this.text = text
                textSize = 14.5f
                setPadding(0, (10 * dp).toInt(), 0, (4 * dp).toInt())
            })
        }

        fun createSectionCard(title: String): LinearLayout {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val p = (12 * dp).toInt()
                setPadding(p, p, p, p)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FAF6EE"))
                    setStroke((1 * dp).toInt().coerceAtLeast(1), Color.parseColor("#DFC79C"))
                    cornerRadius = 8 * dp
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (12 * dp).toInt()
                }
            }
            card.addView(TextView(this).apply {
                text = title
                textSize = 15.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#78261C"))
                setPadding(0, 0, 0, (6 * dp).toInt())
            })
            layout.addView(card)
            return card
        }

        fun stylePrimaryButton(btn: Button) {
            btn.setTextColor(Color.parseColor("#FFF9E9"))
            btn.setTypeface(btn.typeface, Typeface.BOLD)
            btn.background = GradientDrawable().apply {
                setColor(Color.parseColor("#91271B"))
                setStroke((1 * dp).toInt().coerceAtLeast(1), Color.parseColor("#DFB65C"))
                cornerRadius = 6 * dp
            }
        }

        addLabel("输入、粘贴或从其他应用分享文字到这里")
        val draft = EditText(this).apply {
            id = R.id.draft
            hint = "你怎么还没来#委婉些#\n只写 #写一封劝学信# 可成文，文末追加要求可改稿"
            minLines = 2
            maxLines = 6
            if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
                setText(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            }
        }
        layout.addView(draft)
        val convert = Button(this).apply { text = "三国台词化" }
        layout.addView(convert)
        val output = TextView(this).apply {
            id = R.id.converted
            textSize = 18f
            freezesText = true
            setTextIsSelectable(true)
            hint = "改写后的通用老三国台词会显示在这里。"
        }
        layout.addView(output)
        var lastSource = ""
        var requestedSource: String? = null
        val conversion = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) {
                output.text = it.data?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
                lastSource = requestedSource.orEmpty()
            }
        }

        // One-click setup & permission status card
        val setupCard = createSectionCard("一键设置与权限状态")
        modeBadgeText = TextView(this).apply {
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#5F4132"))
            text = "正在检测可用授权通道…"
            setPadding(0, 0, 0, (4 * dp).toInt())
        }
        setupCard.addView(modeBadgeText)

        statusChecklistText = TextView(this).apply {
            textSize = 13.5f
            setTextColor(Color.parseColor("#37241C"))
            setLineSpacing(4 * dp, 1f)
            setPadding(0, (2 * dp).toInt(), 0, (8 * dp).toInt())
        }
        setupCard.addView(statusChecklistText)

        oneClickSetupBtn = Button(this).apply {
            text = "一键配置权限"
            stylePrimaryButton(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (6 * dp).toInt()
            }
            setOnClickListener { onOneClickSetupPressed() }
        }
        setupCard.addView(oneClickSetupBtn)

        val adbScriptBtn = Button(this).apply {
            text = "复制 / 查看 ADB 一键脚本"
            setOnClickListener { showAdbScriptDialog() }
        }
        setupCard.addView(adbScriptBtn)

        setupCard.addView(TextView(this).apply {
            text = "单独管理各项权限（开启后可保留搜狗/百度等默认输入法；澎湃 OS 建议锁定后台卡片）："
            textSize = 12.5f
            setTextColor(Color.parseColor("#6E5848"))
            setPadding(0, (8 * dp).toInt(), 0, (4 * dp).toInt())
        })
        keyboardSettings = Button(this).apply {
            setOnClickListener { openAccessibilitySettings() }
        }
        setupCard.addView(keyboardSettings)
        imeSettings = Button(this).apply {
            setOnClickListener { openImeSettings() }
        }
        setupCard.addView(imeSettings)
        batterySettings = Button(this).apply {
            setOnClickListener { openBatteryOptimizationSettings() }
        }
        setupCard.addView(batterySettings)

        // API configuration card
        val apiCard = createSectionCard("接口配置（兼容 OpenAI 格式）")

        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val presetBtn = Button(this).apply {
            text = "选择服务商预设"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showPresetDialog() }
        }
        probeBtn = Button(this).apply {
            text = "测试连通性"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { runConnectivityProbe() }
        }
        presetRow.addView(presetBtn)
        presetRow.addView(probeBtn)
        apiCard.addView(presetRow)

        val transferRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val importBtn = Button(this).apply {
            text = "导入配置"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showImportConfigDialog() }
        }
        val exportBtn = Button(this).apply {
            text = "导出配置"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showExportConfigDialog() }
        }
        transferRow.addView(importBtn)
        transferRow.addView(exportBtn)
        apiCard.addView(transferRow)

        probeStatusText = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor("#6E5848"))
            text = "选预设可保留已有 Key；支持与 Windows 版互导 SANGUO1: 配置串"
            setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
        }
        apiCard.addView(probeStatusText)

        fun addApiLabel(text: String) {
            apiCard.addView(TextView(this).apply {
                this.text = text
                textSize = 14f
                setPadding(0, (6 * dp).toInt(), 0, (2 * dp).toInt())
            })
        }

        addApiLabel("API 接口地址（兼容 OpenAI 格式）")
        urlInput = EditText(this).apply {
            setText(prefs.getString(KEY_API_URL, null).orEmpty().trim().ifBlank { DEFAULT_API_URL })
            isSingleLine = true
        }
        apiCard.addView(urlInput)

        addApiLabel("API Key")
        keyInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString(KEY_API_KEY, ""))
            hint = "sk-..."
            isSingleLine = true
        }
        apiCard.addView(keyInput)

        addApiLabel("模型名称")
        modelInput = EditText(this).apply {
            setText(effectiveModel(urlInput.text.toString(), prefs.getString(KEY_MODEL, null)))
            isSingleLine = true
        }
        apiCard.addView(modelInput)

        val saveBtn = Button(this).apply {
            text = "保存配置"
            stylePrimaryButton(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * dp).toInt()
            }
            setOnClickListener {
                saveConfig()
                refreshSetupStatus()
                Toast.makeText(this@MainActivity, "配置已保存", Toast.LENGTH_SHORT).show()
            }
        }
        apiCard.addView(saveBtn)

        fun runConversion(text: String) {
            if (text.isBlank()) {
                draft.requestFocus()
                draft.error = "请先输入或粘贴文字"
                return
            }
            if (keyInput.text.isBlank()) {
                keyInput.requestFocus()
                keyInput.error = "请先填写 API Key"
                return
            }
            saveConfig()
            requestedSource = draft.text.toString()
            conversion.launch(Intent(this, ProcessTextActivity::class.java).apply {
                action = Intent.ACTION_PROCESS_TEXT
                type = "text/plain"
                putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
            })
        }
        convert.setOnClickListener {
            val source = draft.text.toString()
            runConversion(if (source.isNotBlank() && source == lastSource && output.text.isNotBlank()) output.text.toString() else source)
        }
        draft.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { lastSource = ""; requestedSource = null }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        draft.customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(Menu.NONE, R.id.convert_selection, Menu.NONE, "三国台词化")
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                if (menu.findItem(R.id.convert_selection) != null && (0 until menu.size()).any {
                    menu.getItem(it).intent?.component?.className == ProcessTextActivity::class.java.name
                }) {
                    menu.removeItem(R.id.convert_selection)
                    return true
                }
                return false
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId != R.id.convert_selection) return false
                val from = minOf(draft.selectionStart, draft.selectionEnd)
                val to = maxOf(draft.selectionStart, draft.selectionEnd)
                if (from < 0 || to <= from) return false
                val selection = draft.text.substring(from, to)
                mode.finish()
                runConversion(selection)
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) = Unit
        }

        scroll.addView(layout)
        setContentView(scroll)
    }

    private fun saveConfig() {
        val url = urlInput.text.toString().trim().ifBlank { DEFAULT_API_URL }
        val model = effectiveModel(url, modelInput.text.toString())
        urlInput.setText(url)
        modelInput.setText(model)
        prefs.edit()
            .putString(KEY_API_URL, url)
            .putString(KEY_API_KEY, keyInput.text.toString().trim())
            .putString(KEY_MODEL, model)
            .apply()
    }

    private fun isAccessibilityEnabled(): Boolean {
        val manager = getSystemService(AccessibilityManager::class.java) ?: return false
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.name == SanguoBarService::class.java.name }
    }

    private fun isImeEnabled(): Boolean {
        return getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            ?.any { it.packageName == packageName } == true
    }

    private fun isBatteryOptimizedIgnored(): Boolean {
        val pm = getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun isApiConfigured(): Boolean {
        val url = prefs.getString(KEY_API_URL, null).orEmpty().trim().ifBlank { DEFAULT_API_URL }
        val key = prefs.getString(KEY_API_KEY, null).orEmpty().trim()
        return (url.startsWith("http://") || url.startsWith("https://")) && key.isNotEmpty()
    }

    private fun refreshSetupStatus() {
        val apiOk = isApiConfigured()
        val accOk = isAccessibilityEnabled()
        val imeOk = isImeEnabled()
        val batOk = isBatteryOptimizedIgnored()

        keyboardSettings.text = if (accOk) "键盘按钮已开启 · 管理" else "开启「三国」键盘按钮"
        imeSettings.text = if (imeOk) "换词键盘已启用 · 管理" else "启用「三国台词」换词键盘"
        batterySettings.text = if (batOk) "省电白名单已放行 · 管理" else "加入省电白名单（防杀后台）"

        val mark = { ok: Boolean -> if (ok) "✓" else "○" }
        statusChecklistText.text = buildString {
            append("${mark(apiOk)} 接口配置：${if (apiOk) "已保存 Key" else "待填写 API Key"}\n")
            append("${mark(accOk)} 无障碍键盘按钮：${if (accOk) "已开启" else "未开启"}\n")
            append("${mark(imeOk)} 换词键盘（保留搜狗等默认）：${if (imeOk) "已启用" else "未启用"}\n")
            append("${mark(batOk)} 后台保活/忽略电池优化：${if (batOk) "已忽略" else "未忽略"}")
        }

        // Fast synchronous Shizuku status immediately; probe Root on background thread.
        val quickMode = PrivilegedSetupRunner.detectMode(includeRootCheck = false)
        applyModeUi(quickMode)
        if (quickMode == PrivilegedSetupRunner.Mode.GUIDED_ONLY) {
            thread(isDaemon = true) {
                val fullMode = PrivilegedSetupRunner.detectMode(includeRootCheck = true)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        applyModeUi(fullMode)
                    }
                }
            }
        }
    }

    private fun applyModeUi(mode: PrivilegedSetupRunner.Mode) {
        cachedMode = mode
        modeBadgeText.text = "当前授权通道：${mode.badge}"
        if (!setupRunning) {
            oneClickSetupBtn.text = when (mode) {
                PrivilegedSetupRunner.Mode.SHIZUKU_READY -> "一键配置权限（Shizuku）"
                PrivilegedSetupRunner.Mode.SHIZUKU_NEED_PERMISSION -> "授权 Shizuku 并一键配置"
                PrivilegedSetupRunner.Mode.ROOT_READY -> "一键配置权限（Root）"
                PrivilegedSetupRunner.Mode.GUIDED_ONLY -> "开始分步向导（自动跳下一步）"
            }
        }
    }

    private fun onOneClickSetupPressed() {
        if (setupRunning) return
        when (cachedMode) {
            PrivilegedSetupRunner.Mode.SHIZUKU_READY -> runPrivilegedSetup(cachedMode)
            PrivilegedSetupRunner.Mode.SHIZUKU_NEED_PERMISSION -> {
                pendingRunAfterPermission = true
                val requested = PrivilegedSetupRunner.requestShizukuPermission(REQ_SHIZUKU_SETUP)
                if (!requested) {
                    pendingRunAfterPermission = false
                    Toast.makeText(this, "无法拉起 Shizuku 授权，请打开 Shizuku 应用手动授权", Toast.LENGTH_LONG).show()
                }
            }
            PrivilegedSetupRunner.Mode.ROOT_READY -> runPrivilegedSetup(cachedMode)
            PrivilegedSetupRunner.Mode.GUIDED_ONLY -> startGuidedWizard()
        }
    }

    private fun runPrivilegedSetup(mode: PrivilegedSetupRunner.Mode) {
        setupRunning = true
        oneClickSetupBtn.isEnabled = false
        oneClickSetupBtn.text = "正在执行一键配置…"
        val pkg = packageName

        thread(isDaemon = true) {
            val result = if (mode == PrivilegedSetupRunner.Mode.SHIZUKU_READY) {
                PrivilegedSetupRunner.executeViaShizuku(applicationContext, pkg)
            } else {
                PrivilegedSetupRunner.executeViaRoot(pkg)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setupRunning = false
                oneClickSetupBtn.isEnabled = true
                refreshSetupStatus()
                val title = if (result.success) "一键配置完成" else "一键配置提示"
                val detail = buildString {
                    append(result.summary)
                    if (result.log.isNotBlank()) {
                        append("\n\n输出：\n")
                        append(result.log.take(600))
                    }
                }
                AlertDialog.Builder(this)
                    .setTitle(title)
                    .setMessage(detail)
                    .setPositiveButton("确定", null)
                    .apply {
                        if (!result.success) {
                            setNeutralButton("改用分步向导") { _, _ -> startGuidedWizard() }
                        }
                    }
                    .show()
            }
        }
    }

    private fun startGuidedWizard() {
        val next = nextMissingStep()
        if (next == null) {
            wizardActive = false
            Toast.makeText(this, "无障碍、换词键盘和省电白名单均已就绪", Toast.LENGTH_SHORT).show()
            return
        }
        wizardActive = true
        launchGuidedStep(next)
    }

    private fun continueGuidedWizardIfNeeded() {
        val next = nextMissingStep()
        if (next == null) {
            wizardActive = false
            AlertDialog.Builder(this)
                .setTitle("权限已全部就绪")
                .setMessage("无障碍键盘按钮、换词键盘与省电白名单都已开启。填好 API Key 并通过连通性检测后即可在微信/QQ 使用。")
                .setPositiveButton("好的", null)
                .show()
            return
        }
        val (stepName, stepTip) = describeStep(next)
        AlertDialog.Builder(this)
            .setTitle("继续下一步：$stepName")
            .setMessage(stepTip)
            .setPositiveButton("前往开启") { _, _ -> launchGuidedStep(next) }
            .setNegativeButton("稍后再说") { _, _ -> wizardActive = false }
            .show()
    }

    private fun nextMissingStep(): String? {
        return when {
            !isAccessibilityEnabled() -> "accessibility"
            !isImeEnabled() -> "ime"
            !isBatteryOptimizedIgnored() -> "battery"
            else -> null
        }
    }

    private fun describeStep(step: String): Pair<String, String> {
        return when (step) {
            "accessibility" -> "开启无障碍键盘按钮" to "在系统无障碍页面找到「已下载的应用 → 三国台词」，打开顶部的「使用」开关后返回。"
            "ime" -> "启用换词键盘" to "在输入法列表启用「三国台词 · 快捷换词键盘」即可，无需更换搜狗/百度等默认输入法。"
            else -> "加入省电白名单" to "放行后台保活 / 忽略电池优化，避免切换聊天软件时被系统清理。"
        }
    }

    private fun launchGuidedStep(step: String) {
        when (step) {
            "accessibility" -> openAccessibilitySettings()
            "ime" -> openImeSettings()
            "battery" -> openBatteryOptimizationSettings()
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun openImeSettings() {
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun openBatteryOptimizationSettings() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun openAppDetailsSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            })
        } catch (_: Exception) {
            Toast.makeText(this, "未能打开系统设置页，请手动前往设置", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAdbScriptDialog() {
        val pkg = packageName
        val oneLiner = SetupScriptBuilder.buildAdbOneLiner(pkg)
        val readable = SetupScriptBuilder.buildDeviceShellScript(pkg).trim()
        val message = "连接电脑并开启 USB / 无线调试后，在终端直接运行下方命令即可一次开启无障碍、换词键盘（不改默认输入法）与省电白名单：\n\n" +
            oneLiner +
            "\n\n脚本内容（包名 $pkg）：\n" +
            readable
        val textView = TextView(this).apply {
            text = message
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p / 2, p, p / 2)
        }
        val scroll = ScrollView(this).apply { addView(textView) }
        AlertDialog.Builder(this)
            .setTitle("ADB 一键设置脚本")
            .setView(scroll)
            .setPositiveButton("复制一键命令") { _, _ ->
                copyToClipboard("sanguo_adb_setup", oneLiner)
                Toast.makeText(this, "已复制 ADB 一键命令", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("复制明文脚本") { _, _ ->
                copyToClipboard("sanguo_shell_setup", readable)
                Toast.makeText(this, "已复制 Shell 脚本", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun showPresetDialog() {
        val names = ConfigTransfer.API_PRESETS.map { "${it.name}\n${it.model}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("选择模型服务商预设（保留现有 Key）")
            .setItems(names) { _, which ->
                val preset = ConfigTransfer.API_PRESETS[which]
                urlInput.setText(preset.apiUrl)
                modelInput.setText(preset.model)
                probeStatusText.setTextColor(Color.parseColor("#5F4132"))
                probeStatusText.text = "已填入「${preset.name}」预设，请确认 API Key 后保存或测试"
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun runConnectivityProbe() {
        if (probing) return
        val url = urlInput.text.toString().trim().ifBlank { DEFAULT_API_URL }
        val key = keyInput.text.toString().trim()
        val model = effectiveModel(url, modelInput.text.toString())
        urlInput.setText(url)
        modelInput.setText(model)

        probing = true
        probeBtn.isEnabled = false
        probeBtn.text = "检测中…"
        probeStatusText.setTextColor(Color.parseColor("#5F4132"))
        probeStatusText.text = "正在检测接口连通性…"

        thread(isDaemon = true) {
            val result = LlmClient.probeConnection(url, key, model)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                probing = false
                probeBtn.isEnabled = true
                probeBtn.text = "测试连通性"
                probeStatusText.setTextColor(
                    Color.parseColor(if (result.ok) "#1F6E3D" else "#A62626")
                )
                probeStatusText.text = result.message
            }
        }
    }

    private fun showExportConfigDialog() {
        val url = urlInput.text.toString().trim().ifBlank { DEFAULT_API_URL }
        val model = effectiveModel(url, modelInput.text.toString())
        val key = keyInput.text.toString().trim()
        val options = arrayOf("不含 API Key（仅同步地址和模型）", "包含 API Key（完整同步，请勿公开分享）")
        AlertDialog.Builder(this)
            .setTitle("导出双端配置串")
            .setItems(options) { _, which ->
                val includeKey = which == 1
                val exported = ConfigTransfer.exportConfig(url, model, key, includeKey)
                copyToClipboard("sanguo_config", exported)
                val tip = if (includeKey && key.isNotEmpty()) {
                    "已复制含 Key 的配置串，可直接导入电脑版"
                } else {
                    "已复制不含 Key 的配置串，可直接导入电脑版"
                }
                Toast.makeText(this, tip, Toast.LENGTH_LONG).show()
                probeStatusText.setTextColor(Color.parseColor("#1F6E3D"))
                probeStatusText.text = tip
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showImportConfigDialog() {
        val clipText = readClipboardText().trim()
        val prefill = if (clipText.startsWith(ConfigTransfer.PREFIX, ignoreCase = true) || clipText.startsWith("{")) {
            clipText
        } else {
            ""
        }
        val input = EditText(this).apply {
            hint = "粘贴 SANGUO1:... 配置串或 JSON 配置"
            setText(prefill)
            minLines = 3
            maxLines = 6
        }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("导入双端配置")
            .setView(container)
            .setPositiveButton("导入并保存") { _, _ ->
                try {
                    val imported = ConfigTransfer.importConfig(input.text.toString())
                    urlInput.setText(imported.apiUrl)
                    modelInput.setText(imported.model)
                    if (imported.hasApiKey && imported.apiKey != null) {
                        keyInput.setText(imported.apiKey)
                    }
                    saveConfig()
                    refreshSetupStatus()
                    val keyNote = if (imported.hasApiKey) "已同步 API Key" else "未含 Key，已保留本机 Key"
                    val msg = "导入成功：${imported.model}（$keyNote）"
                    probeStatusText.setTextColor(Color.parseColor("#1F6E3D"))
                    probeStatusText.text = msg
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    val err = e.message ?: "配置格式不正确"
                    probeStatusText.setTextColor(Color.parseColor("#A62626"))
                    probeStatusText.text = "导入失败：$err"
                    Toast.makeText(this, "导入失败：$err", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun readClipboardText(): String {
        val cm = getSystemService(ClipboardManager::class.java) ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount <= 0) return ""
        return clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
    }
}
