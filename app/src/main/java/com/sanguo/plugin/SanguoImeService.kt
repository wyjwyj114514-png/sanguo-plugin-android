package com.sanguo.plugin

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.Future

class SanguoImeService : InputMethodService() {
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences(MainActivity.PREF_NAME, MODE_PRIVATE) }
    private var headerTitle: TextView? = null
    private var actionBtn: TextView? = null
    private var task: Future<*>? = null
    private var generation = 0

    private val ink = Color.rgb(55, 36, 28)
    private val red = Color.rgb(145, 39, 27)
    private val ivory = Color.rgb(255, 249, 233)
    private val border = Color.rgb(207, 163, 95)

    private fun dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()

    private fun shape(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(10).toFloat()
        setStroke(dp(1), border)
    }

    private fun label(value: String, color: Int = ink) = TextView(this).apply {
        text = value
        textSize = 15f
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    override fun onCreateInputView(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(ivory)
            setPadding(dp(8), dp(12), dp(8), dp(18))
            minimumHeight = dp(112)
            gravity = Gravity.CENTER_VERTICAL
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = label("三国台词 · 通用改写", red).apply {
            maxLines = 2
        }
        val retry = label("重试", red).apply {
            setOnClickListener { handleActionClick() }
        }
        val switchBack = label("切回搜狗").apply {
            setOnClickListener { returnToPreviousIme() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(retry, LinearLayout.LayoutParams(-2, -2))
        header.addView(switchBack, LinearLayout.LayoutParams(-2, -2))
        box.addView(header, LinearLayout.LayoutParams(-1, -2))

        headerTitle = title
        actionBtn = retry
        return box
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        Log.d(TAG, "onStartInputView pkg=${info?.packageName.orEmpty()}")
        val pending = SanguoBridge.pendingCommitText
        if (!pending.isNullOrEmpty()) {
            SanguoBridge.pendingCommitText = null
            setStatus("正在填入台词…", "")
            ui.postDelayed({
                Log.d(TAG, "commitPending")
                replaceInputText(pending, copyFallbackOnly = true)
            }, 60)
            return
        }
        if (isPasswordField(info)) {
            setStatus("密码框不支持改写，请切回搜狗", "")
            return
        }
        loadAndRewrite()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        cancelTask()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        cancelTask()
        ui.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun setStatus(msg: String, btnText: String) {
        headerTitle?.text = msg
        actionBtn?.text = btnText
        actionBtn?.visibility = if (btnText.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun handleActionClick() {
        if (actionBtn?.text == "剪贴板改写") {
            val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
            val clipText = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            if (clipText.isEmpty()) {
                toast("剪贴板为空，请先打字或复制一句话")
                return
            }
            rewriteAndCommit(clipText)
        } else {
            loadAndRewrite()
        }
    }

    private fun isPasswordField(info: EditorInfo?): Boolean {
        val t = info?.inputType ?: return false
        val variant = t and InputType.TYPE_MASK_VARIATION
        return variant == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variant == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variant == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun cancelTask() {
        generation++
        task?.cancel(true)
        task = null
    }

    private fun readInputText(): String {
        val ic = currentInputConnection ?: return ""
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString()
        if (!extracted.isNullOrEmpty()) return extracted
        val before = ic.getTextBeforeCursor(2000, 0)?.toString().orEmpty()
        val selected = ic.getSelectedText(0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(2000, 0)?.toString().orEmpty()
        return before + selected + after
    }

    private fun loadAndRewrite() {
        cancelTask()
        val original = readInputText().trim()
        if (original.isEmpty()) {
            setStatus("输入框为空 · 切回打字或用剪贴板", "剪贴板改写")
            return
        }
        rewriteAndCommit(original)
    }

    private fun rewriteAndCommit(original: String) {
        cancelTask()
        val key = prefs.getString(MainActivity.KEY_API_KEY, null).orEmpty().trim()
        if (key.isEmpty()) {
            setStatus("请先在三国台词插件里填写 API Key", "重试")
            return
        }
        val url = prefs.getString(MainActivity.KEY_API_URL, null).orEmpty().trim().ifBlank { DEFAULT_API_URL }
        val model = effectiveModel(url, prefs.getString(MainActivity.KEY_MODEL, null))
        val id = ++generation
        setStatus("正在改写为三国台词…", "取消")
        actionBtn?.setOnClickListener {
            if (actionBtn?.text == "取消") {
                cancelTask()
                returnToPreviousIme()
            } else {
                handleActionClick()
            }
        }

        task = worker.submit {
            val result = runCatching { SanguoRewriter.rewrite(url, key, model, original) }
            ui.post {
                if (id != generation) return@post
                task = null
                result.fold({ rewritten ->
                    replaceInputText(rewritten, copyFallbackOnly = true)
                }, { err ->
                    val reason = when (err) {
                        is java.net.SocketTimeoutException -> "请求超时"
                        is java.io.IOException -> "网络连接失败"
                        else -> Regex("HTTP [0-9]{3}").find(err.message.orEmpty())?.value ?: "改写失败，请重试"
                    }
                    setStatus(reason, "重试")
                })
            }
        }
    }

    private fun copyText(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("三国台词", text))
    }

    private fun replaceInputText(chosen: String, copyFallbackOnly: Boolean = false) {
        val ic = currentInputConnection
        if (ic == null) {
            copyText(chosen)
            toast("未连接到输入框，已复制到剪贴板")
            returnToPreviousIme()
            return
        }
        if (!copyFallbackOnly) copyText(chosen)
        ic.beginBatchEdit()
        try {
            val fullText = ic.getExtractedText(ExtractedTextRequest(), 0)?.text
            if (fullText != null) {
                ic.setSelection(0, fullText.length)
                ic.commitText(chosen, 1)
            } else {
                val beforeLen = ic.getTextBeforeCursor(2000, 0)?.length ?: 0
                val afterLen = ic.getTextAfterCursor(2000, 0)?.length ?: 0
                ic.deleteSurroundingText(beforeLen, afterLen)
                ic.commitText(chosen, 1)
            }
        } finally {
            ic.endBatchEdit()
        }
        Log.d(TAG, "replaced")
        toast("已改写为三国台词")
        ui.postDelayed({ returnToPreviousIme() }, 90)
    }

    private fun returnToPreviousIme() {
        val prev = SanguoBridge.previousImeId
        if (!prev.isNullOrEmpty() && !prev.startsWith("$packageName/")) {
            val viaBar = runCatching { SanguoBridge.returnToPrevious?.invoke() == true }.getOrDefault(false)
            Log.d(TAG, "returnToIme target=$prev viaBar=$viaBar")
            if (viaBar) return
            val viaSelf = runCatching { switchInputMethod(prev); true }.getOrDefault(false)
            Log.d(TAG, "returnToIme target=$prev viaSelf=$viaSelf")
            if (viaSelf) return
        }
        val imm = getSystemService(InputMethodManager::class.java)
        val switchedPrev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { switchToPreviousInputMethod() }.getOrDefault(false)
        } else {
            false
        }
        if (switchedPrev) return
        val switchedNext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { switchToNextInputMethod(false) }.getOrDefault(false)
        } else {
            false
        }
        if (!switchedNext) {
            imm?.showInputMethodPicker()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val TAG = "SanguoIme"
    }
}
