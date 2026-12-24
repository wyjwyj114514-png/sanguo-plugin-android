package com.sanguo.plugin

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class ProcessTextActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var loadingDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val selectedText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()
        val isReadOnly = intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)

        if (selectedText.isNullOrEmpty()) {
            Toast.makeText(this, "未获取到选中文字", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val prefs = getSharedPreferences(MainActivity.PREF_NAME, Context.MODE_PRIVATE)
        val apiUrl = prefs.getString(MainActivity.KEY_API_URL, null).orEmpty().trim().ifBlank { DEFAULT_API_URL }
        val apiKey = prefs.getString(MainActivity.KEY_API_KEY, "").orEmpty().trim()
        val model = effectiveModel(apiUrl, prefs.getString(MainActivity.KEY_MODEL, null))

        if (apiKey.isBlank()) {
            Toast.makeText(this, "请先打开“三国台词插件”填写 API Key", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        startConvert(apiUrl, apiKey, model, selectedText, isReadOnly)
    }

    private fun startConvert(
        apiUrl: String,
        apiKey: String,
        model: String,
        selectedText: String,
        isReadOnly: Boolean
    ) {
        loadingDialog = AlertDialog.Builder(this)
            .setMessage("正在改写为三国台词…")
            .setNegativeButton("取消") { _, _ -> finish() }
            .setCancelable(false)
            .show()

        val owner = "selection:" + (callingPackage ?: packageName)
        executor.execute {
            try {
                val change = SanguoRewriter.prepare(apiUrl, apiKey, model, selectedText, owner)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    loadingDialog?.dismiss()
                    deliver(change.after.text, isReadOnly)
                    Expansion.accept(change)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    loadingDialog?.dismiss()
                    Toast.makeText(this, "改写失败：${e.message}", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
    }

    private fun deliver(text: String, isReadOnly: Boolean) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("三国台词", text))
        if (!isReadOnly) setResult(Activity.RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, text))
        Toast.makeText(this, "台词已复制", Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        loadingDialog?.dismiss()
        executor.shutdownNow()
        super.onDestroy()
    }
}
