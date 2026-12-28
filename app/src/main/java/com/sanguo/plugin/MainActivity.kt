package com.sanguo.plugin

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var keyboardSettings: Button
    private lateinit var imeSettings: Button

    override fun onResume() {
        super.onResume()
        val enabled = getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.name == SanguoBarService::class.java.name }
        keyboardSettings.text = if (enabled) "键盘按钮已开启 · 管理" else "开启「三国」键盘按钮"
        val imeEnabled = getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            ?.any { it.packageName == packageName } == true
        imeSettings.text = if (imeEnabled) "换词键盘已启用 · 管理" else "启用「三国台词」换词键盘"
    }

    companion object {
        const val PREF_NAME = "sanguo_prefs"
        const val KEY_API_URL = "api_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val dp = resources.displayMetrics.density

        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, pad, pad, pad)
        }

        fun addLabel(text: String) {
            layout.addView(TextView(this).apply {
                this.text = text
                textSize = 15f
                setPadding(0, (12 * dp).toInt(), 0, (4 * dp).toInt())
            })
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

        addLabel("先在下方填写并保存接口配置。开启「三国台词 · 键盘按钮」并启用「三国台词」换词键盘后，在微信、QQ 及所有 App 打完字，点键盘上沿「三国」改写，等回填后再点约翻倍扩写；长按松开回退一版。澎湃 OS 建议在多任务界面锁定本应用卡片，并将省电策略设为「无限制」。")
        keyboardSettings = Button(this).apply {
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        layout.addView(keyboardSettings)
        imeSettings = Button(this).apply {
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }
        layout.addView(imeSettings)

        addLabel("API 接口地址（兼容 OpenAI 格式）")
        val urlInput = EditText(this).apply {
            setText(prefs.getString(KEY_API_URL, null).orEmpty().trim().ifBlank { DEFAULT_API_URL })
            isSingleLine = true
        }
        layout.addView(urlInput)

        addLabel("API Key")
        val keyInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString(KEY_API_KEY, ""))
            hint = "sk-..."
            isSingleLine = true
        }
        layout.addView(keyInput)

        addLabel("模型名称")
        val modelInput = EditText(this).apply {
            setText(effectiveModel(urlInput.text.toString(), prefs.getString(KEY_MODEL, null)))
            isSingleLine = true
        }
        layout.addView(modelInput)

        fun saveConfig() {
            val url = urlInput.text.toString().trim().ifBlank { DEFAULT_API_URL }
            val model = effectiveModel(url, modelInput.text.toString())
            modelInput.setText(model)
            prefs.edit()
                .putString(KEY_API_URL, url)
                .putString(KEY_API_KEY, keyInput.text.toString().trim())
                .putString(KEY_MODEL, model)
                .apply()
        }
        val saveBtn = Button(this).apply {
            text = "保存配置"
            setOnClickListener {
                saveConfig()
                Toast.makeText(this@MainActivity, "配置已保存", Toast.LENGTH_SHORT).show()
            }
        }
        layout.addView(saveBtn)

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
}
