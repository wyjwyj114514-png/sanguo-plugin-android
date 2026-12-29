package com.sanguo.plugin

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs

class SanguoBarService : AccessibilityService() {
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val prefs by lazy { getSharedPreferences(MainActivity.PREF_NAME, MODE_PRIVATE) }
    private var overlay: View? = null
    private var editor: AccessibilityNodeInfo? = null
    private var ime = Rect()
    private var lastIme = Rect()
    private var shownIme = Rect()
    private var shownPkg = ""
    private var panelOwnerPkg = ""
    private var generation = 0
    private var task: Future<*>? = null
    private var queued = false
    private var panelShowing = false
    private var buttonShowing = false
    private var draggingButton = false
    private val sync = Runnable { queued = false; updateAnchor() }
    private val retrySync = Runnable { updateAnchor() }
    private val ink = Color.rgb(55, 36, 28)
    private val red = Color.rgb(145, 39, 27)
    private val ivory = Color.rgb(255, 249, 233)
    private fun dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()

    override fun onServiceConnected() {
        Log.d(TAG, "onServiceConnected")
        ui.post(sync)
    }

    // Only window, focus, and click changes are subscribed. Never inspect event text.
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!queued) {
            queued = true
            ui.postDelayed(sync, 90)
        }
        ui.removeCallbacks(retrySync)
        ui.postDelayed(retrySync, 360)
    }

    private fun keyboardBounds(): Rect? {
        val currentIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        if (currentIme == packageName) return null
        val box = Rect()
        windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            ?.getBoundsInScreen(box) ?: return null
        val maxHeight = resources.displayMetrics.heightPixels * 85 / 100
        if (box.width() < dp(150) || box.height() !in dp(85)..maxHeight) return null
        return box
    }

    private fun isPasswordNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword) return true
        val variant = node.inputType and InputType.TYPE_MASK_VARIATION
        return variant == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variant == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variant == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun isUsableEditor(node: AccessibilityNodeInfo, requireFocused: Boolean): Boolean {
        if (!node.isEditable || !node.isEnabled || !node.isVisibleToUser || isPasswordNode(node)) return false
        if (requireFocused && !node.isFocused) return false
        val pkg = node.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg in EXCLUDED_PACKAGES) return false
        if (pkg == packageName && node.viewIdResourceName != "$packageName:id/draft") return false
        val kind = node.inputType and InputType.TYPE_MASK_CLASS
        if (kind != InputType.TYPE_CLASS_TEXT && kind != InputType.TYPE_NULL) return false
        return true
    }

    private fun searchEditorInWindow(win: AccessibilityWindowInfo, imeBounds: Rect): AccessibilityNodeInfo? {
        val root = win.root ?: return null
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
            if (isUsableEditor(focused, requireFocused = true)) return focused
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var fallback: AccessibilityNodeInfo? = null
        var fallbackBottom = Int.MIN_VALUE
        val nodeRect = Rect()
        while (queue.isNotEmpty() && visited < 200) {
            val cur = queue.removeFirst()
            visited++
            if (isUsableEditor(cur, requireFocused = true)) return cur
            if (isUsableEditor(cur, requireFocused = false)) {
                cur.getBoundsInScreen(nodeRect)
                if (nodeRect.height() > 0 && nodeRect.bottom <= imeBounds.top + dp(32) && nodeRect.bottom > fallbackBottom) {
                    fallback = cur
                    fallbackBottom = nodeRect.bottom
                }
            }
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it) }
            }
        }
        return fallback
    }

    private fun focusedEditor(imeBounds: Rect): AccessibilityNodeInfo? {
        findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { node ->
            if (isUsableEditor(node, requireFocused = true)) return node
        }
        val appWindows = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { if (it.isFocused || it.isActive) 1 else 0 }
        for (win in appWindows) {
            searchEditorInWindow(win, imeBounds)?.let { return it }
        }
        return null
    }

    private fun activeAppPackage(): String {
        val winPkg = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { if (it.isFocused || it.isActive) 1 else 0 }
            .firstNotNullOfOrNull { it.root?.packageName?.toString() }
        if (!winPkg.isNullOrEmpty()) return winPkg
        return rootInActiveWindow?.packageName?.toString().orEmpty()
    }

    private fun isBlockedContext(activePkg: String): Boolean {
        if (activePkg in BLOCKED_PACKAGES) return true
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && isPasswordNode(focused)) return true
        if (activePkg == packageName) {
            val id = focused?.viewIdResourceName
            return id != "$packageName:id/draft"
        }
        return false
    }

    private fun anchorRect(): Rect {
        if (!ime.isEmpty) return ime
        if (!lastIme.isEmpty) return lastIme
        val dm = resources.displayMetrics
        return Rect(0, dm.heightPixels * 60 / 100, dm.widthPixels, dm.heightPixels)
    }

    private fun updateAnchor() {
        val activePkg = activeAppPackage()
        if (panelShowing) {
            keyboardBounds()?.let { bounds ->
                ime = bounds
                lastIme = Rect(bounds)
            }
            if (activePkg.isNotEmpty() &&
                activePkg != packageName &&
                activePkg != panelOwnerPkg &&
                activePkg !in IME_PACKAGES
            ) {
                Log.d(TAG, "clear: switched app $panelOwnerPkg -> $activePkg")
                clear()
            }
            return
        }

        val bounds = keyboardBounds() ?: run {
            if (overlay != null || buttonShowing) Log.d(TAG, "clear: no IME window")
            clear()
            return
        }
        if (isBlockedContext(activePkg)) {
            if (overlay != null || buttonShowing) Log.d(TAG, "clear: blocked pkg=$activePkg")
            clear()
            return
        }
        val field = focusedEditor(bounds)
        if (buttonShowing && overlay != null && (activePkg == shownPkg || activePkg.isEmpty() || activePkg in IME_PACKAGES)) {
            if (draggingButton) return
            editor = field
            val moved = abs(bounds.top - shownIme.top) >= dp(6) ||
                abs(bounds.left - shownIme.left) >= dp(6) ||
                abs(bounds.width() - shownIme.width()) >= dp(6)
            if (moved) {
                ime = bounds
                lastIme = Rect(bounds)
                shownIme = Rect(bounds)
                val v = overlay as? SealButtonView
                val params = v?.layoutParams as? WindowManager.LayoutParams
                if (v != null && params != null && v.isAttachedToWindow) {
                    val width = dp(SealButtonView.WIDTH_DP)
                    val range = (bounds.width() - width).coerceAtLeast(1)
                    params.x = bounds.left + (range * prefs.getFloat("bar_x", 0.72f)).toInt()
                    params.y = buttonTop(bounds, v)
                    runCatching { wm.updateViewLayout(v, params) }
                }
            }
            return
        }
        Log.d(TAG, "showButton pkg=$activePkg readable=${field != null} ime=${bounds.width()}x${bounds.height()}")
        ime = bounds
        lastIme = Rect(bounds)
        shownIme = Rect(bounds)
        shownPkg = activePkg
        editor = field
        showButton()
    }

    private fun removeOverlay() {
        overlay?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
        overlay = null
    }

    private fun clear() {
        generation++
        task?.cancel(true)
        task = null
        panelShowing = false
        buttonShowing = false
        draggingButton = false
        panelOwnerPkg = ""
        removeOverlay()
        editor = null
        ime.setEmpty()
        shownIme.setEmpty()
        shownPkg = ""
    }

    private fun attach(view: View, width: Int, height: Int, left: Int, top: Int, focusable: Boolean = false) {
        removeOverlay()
        val flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        val softMode = if (focusable) {
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        } else {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        val params = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = left
            y = top
            softInputMode = softMode
        }
        try {
            wm.addView(view, params)
            overlay = view
        } catch (_: WindowManager.BadTokenException) {
            clear()
        }
    }

    private fun shape(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(10).toFloat()
        setStroke(dp(1), Color.rgb(207, 163, 95))
    }

    private fun label(value: String, color: Int = ink) = TextView(this).apply {
        text = value
        textSize = 15f
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }

    // On K70, the IME divider is one pixel below the accessibility bounds.
    // Align the painted gold edge, not the transparent window margin.
    private fun buttonTop(anchor: Rect, button: SealButtonView) =
        (anchor.top + 1 - (button.padTop + 0.5f).toInt()).coerceAtLeast(0)

    private fun showButton() {
        panelShowing = false
        buttonShowing = true
        panelOwnerPkg = ""
        val anchor = anchorRect()
        val width = dp(SealButtonView.WIDTH_DP)
        val range = (anchor.width() - width).coerceAtLeast(1)
        val left = anchor.left + (range * prefs.getFloat("bar_x", 0.72f)).toInt()
        val button = SealButtonView(this).apply {
            setOnClickListener { triggerRewrite() }
        }
        var down = 0f
        var start = 0
        var moving = false
        var longFired = false
        val longPressHint = Runnable {
            if (!moving && button.isAttachedToWindow) {
                longFired = true
                button.isPressed = false
                button.label = SealButtonView.IDLE_LABEL
                button.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                showUndoRedoMenu()
            }
        }
        button.setOnTouchListener { view, event ->
            val params = view.layoutParams as WindowManager.LayoutParams
            val curAnchor = anchorRect()
            val curRange = (curAnchor.width() - width).coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    down = event.rawX; start = params.x; moving = false; longFired = false
                    view.isPressed = true
                    ui.postDelayed(longPressHint, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moving && abs(event.rawX - down) > dp(6)) {
                        moving = true
                        draggingButton = true
                        view.isPressed = false
                        ui.removeCallbacks(longPressHint)
                        button.label = SealButtonView.IDLE_LABEL
                    }
                    if (moving) {
                        params.x = (start + (event.rawX - down).toInt()).coerceIn(curAnchor.left, curAnchor.left + curRange)
                        runCatching { wm.updateViewLayout(view, params) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    ui.removeCallbacks(longPressHint)
                    draggingButton = false
                    view.isPressed = false
                    button.label = SealButtonView.IDLE_LABEL
                    if (longFired) {
                        return@setOnTouchListener true
                    }
                    if (!moving) {
                        view.performClick()
                    } else {
                        prefs.edit().putFloat("bar_x", (params.x - curAnchor.left).toFloat() / curRange).apply()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    ui.removeCallbacks(longPressHint)
                    draggingButton = false
                    view.isPressed = false
                    button.label = SealButtonView.IDLE_LABEL
                }
            }
            true
        }
        attach(button, width, dp(SealButtonView.HEIGHT_DP), left, buttonTop(anchor, button), focusable = false)
    }

    private fun showUndoRedoMenu() {
        val owner = activeAppPackage().ifEmpty { shownPkg }
        panelShowing = true
        buttonShowing = false
        panelOwnerPkg = owner
        val anchor = anchorRect()
        val muted = Color.rgb(155, 138, 124)
        val canUndo = Expansion.canUndo(owner)
        val canRedo = Expansion.canRedo(owner)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = shape(ivory)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        box.addView(label("三國", ink).apply {
            setPadding(dp(6), dp(8), dp(6), dp(8))
        })
        box.addView(label("回退上一版", if (canUndo) red else muted).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { triggerRewrite(undo = true) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(label("反悔恢复", if (canRedo) red else muted).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { triggerRewrite(redo = true) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(label("取消", ink).apply {
            setPadding(dp(8), dp(8), dp(6), dp(8))
            setOnClickListener { closePanel() }
        })
        val width = (anchor.width() - dp(8)).coerceAtLeast(resources.displayMetrics.widthPixels - dp(8))
        attach(box, width, -2, anchor.left + dp(4), anchor.top + dp(3), focusable = false)
    }

    // Refresh the active field at user gesture time. No text is read on keystrokes.
    private fun currentField(): AccessibilityNodeInfo? {
        val bounds = keyboardBounds() ?: return null
        val node = focusedEditor(bounds) ?: return null
        return node.takeIf { it.refresh() && !isPasswordNode(it) && !it.isShowingHintText }
    }

    private fun findSanguoImeId(): String? =
        getSystemService(InputMethodManager::class.java)
            ?.inputMethodList
            ?.firstOrNull { it.packageName == packageName }
            ?.id

    private fun switchToIme(imeId: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return runCatching {
            if (imeId.startsWith("$packageName/")) {
                runCatching { softKeyboardController.setInputMethodEnabled(imeId, true) }
            }
            val ok = softKeyboardController.switchToInputMethod(imeId)
            Log.d(TAG, "switchToIme target=$imeId ok=$ok")
            ok
        }.getOrElse { err ->
            Log.d(TAG, "switchToIme target=$imeId err=${err.javaClass.simpleName}")
            false
        }
    }

    private fun handoffToSanguoIme(
        change: Expansion.Change? = null,
        undo: Boolean = false,
        redo: Boolean = false,
        insert: Boolean = false
    ): Boolean {
        val prevIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        if (!prevIme.isNullOrEmpty() && !prevIme.startsWith("$packageName/")) {
            SanguoBridge.previousImeId = prevIme
            SanguoBridge.returnToPrevious = { switchToIme(prevIme) }
        }
        val sanguoImeId = findSanguoImeId() ?: return false
        SanguoBridge.pending = change
        SanguoBridge.pendingUndo = undo
        SanguoBridge.pendingRedo = redo
        SanguoBridge.insertOnly = insert
        clear()
        val ok = switchToIme(sanguoImeId)
        if (!ok) {
            SanguoBridge.pending = null
            SanguoBridge.pendingUndo = false
            SanguoBridge.pendingRedo = false
        }
        return ok
    }

    private fun triggerRewrite(undo: Boolean = false, redo: Boolean = false) {
        val owner = activeAppPackage().ifEmpty { shownPkg }
        val field = currentField()
        val original = field?.text?.toString().orEmpty()
        if (field == null || original.isBlank()) {
            Log.d(TAG, "handoff to SanguoIme pkg=$owner readable=${field != null}")
            if (handoffToSanguoIme(undo = undo, redo = redo)) return
            if (undo) { toast("未读到可回退的稿件"); closePanel(); return }
            if (redo) { toast("未读到可反悔的稿件"); closePanel(); return }
            Log.d(TAG, "fallback quickDraftPanel pkg=$owner")
            showQuickDraftPanel(owner)
            return
        }
        rewriteAndReplace(original, owner, directInsertOnly = false, undo = undo, redo = redo)
    }

    private fun rewriteAndReplace(
        original: String,
        ownerPkg: String,
        directInsertOnly: Boolean,
        undo: Boolean = false,
        redo: Boolean = false
    ) {
        val key = prefs.getString(MainActivity.KEY_API_KEY, null).orEmpty().trim()
        if (!undo && !redo && key.isEmpty()) {
            toast("请先在三国台词插件里填写 API Key 并保存")
            return
        }
        val url = prefs.getString(MainActivity.KEY_API_URL, null).orEmpty().trim().ifBlank { DEFAULT_API_URL }
        val model = effectiveModel(url, prefs.getString(MainActivity.KEY_MODEL, null))
        val id = ++generation
        panelOwnerPkg = ownerPkg
        val busyTitle = when {
            undo -> "回退中…"
            redo -> "反悔恢复中…"
            else -> "正在拟稿，可取消…"
        }
        showStatusBar(busyTitle, ownerPkg, showRetry = false)
        task = worker.submit {
            val result = runCatching { SanguoRewriter.prepare(url, key, model, original, ownerPkg, undo, redo) }
            ui.post {
                if (id != generation) return@post
                task = null
                result.fold({ change ->
                    val rewritten = change.after.text
                    if (activeAppPackage() != ownerPkg && !directInsertOnly) {
                        toast("已切换应用，未替换")
                        closePanel()
                        return@post
                    }
                    if (directInsertOnly) {
                        if (!handoffToSanguoIme(change, insert = true)) {
                            copyLine(rewritten)
                            Expansion.accept(change)
                            toast("台词已复制，请粘贴发送")
                            closePanel()
                        }
                    } else {
                        replace(original, change)
                    }
                }, { err ->
                    val reason = when {
                        undo -> "没有可回退的上一版"
                        redo -> "没有可反悔的版本"
                        err is java.net.SocketTimeoutException -> "请求超时"
                        err is java.io.IOException -> "网络连接失败"
                        else -> Regex("HTTP [0-9]{3}").find(err.message.orEmpty())?.value ?: "改写失败，请重试"
                    }
                    showStatusBar(reason, ownerPkg, showRetry = !undo && !redo, retryAction = {
                        rewriteAndReplace(original, ownerPkg, directInsertOnly, undo, redo)
                    })
                })
            }
        }
    }

    private fun showStatusBar(
        title: String,
        ownerPkg: String,
        showRetry: Boolean,
        retryAction: (() -> Unit)? = null
    ) {
        panelShowing = true
        buttonShowing = false
        panelOwnerPkg = ownerPkg
        val anchor = anchorRect()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = shape(ivory)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        box.addView(label(title, red), LinearLayout.LayoutParams(0, -2, 1f))
        if (showRetry) {
            box.addView(label("重试", red).apply { setOnClickListener { retryAction?.invoke() } })
        }
        box.addView(label("取消").apply { setOnClickListener { closePanel() } })
        val width = (anchor.width() - dp(8)).coerceAtLeast(resources.displayMetrics.widthPixels - dp(8))
        attach(box, width, -2, anchor.left + dp(4), anchor.top + dp(3), focusable = false)
    }

    private fun showQuickDraftPanel(ownerPkg: String) {
        panelShowing = true
        buttonShowing = false
        panelOwnerPkg = ownerPkg
        val anchor = anchorRect()
        val box = object : LinearLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closePanel()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = shape(ivory)
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("三国快改", red), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("关闭").apply { setOnClickListener { closePanel() } })
        box.addView(header)

        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val input = EditText(this).apply {
            hint = "输入白话，可加 #要求# 或只写 #鼓舞队友#"
            maxLines = 3
            textSize = 15f
            setTextColor(ink)
            setHintTextColor(Color.rgb(140, 120, 105))
            background = shape(Color.WHITE)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val clearBtn = label("清空", Color.rgb(120, 95, 80)).apply {
            textSize = 13f
            setPadding(dp(6), dp(8), dp(6), dp(8))
            setOnClickListener { input.setText("") }
        }
        val go = label("改写填入", ivory).apply {
            background = shape(red)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                val txt = input.text?.toString()?.trim().orEmpty()
                if (txt.isEmpty()) {
                    toast("请先输入或粘贴一句白话")
                    return@setOnClickListener
                }
                rewriteAndReplace(txt, ownerPkg, directInsertOnly = true)
            }
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        row.addView(clearBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(4) })
        row.addView(go, LinearLayout.LayoutParams(-2, -2))
        box.addView(row)

        box.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
            if (hasFocus && input.text.isNullOrBlank()) {
                val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
                val clipText = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
                if (clipText.length in 1..300) {
                    input.setText(clipText)
                    input.setSelection(clipText.length)
                }
            }
        }
        val top = (anchor.top - dp(132)).coerceAtLeast(dp(64))
        val width = (anchor.width() - dp(8)).coerceAtLeast(resources.displayMetrics.widthPixels - dp(8))
        attach(box, width, -2, anchor.left + dp(4), top, focusable = true)
        input.requestFocus()
        ui.postDelayed({
            if (panelShowing && input.isAttachedToWindow) {
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 120)
    }

    private fun closePanel() {
        clear()
        updateAnchor()
    }

    private fun copyLine(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("三国台词", text))
    }

    private fun replace(original: String, change: Expansion.Change) {
        val chosen = change.after.text
        val node = currentField()
        if (node == null || node.packageName?.toString() != change.after.owner || node.text?.toString() != original) {
            toast("输入框或原文已变化，未替换")
            closePanel()
            return
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, chosen)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            Expansion.accept(change)
            val msg = when {
                change.undo -> "已回退上一版"
                change.redo -> "已反悔恢复（第${change.after.round}轮）"
                else -> "第${change.after.round}轮 · ${chosen.length}字"
            }
            toast(msg)
            closePanel()
        } else {
            if (!handoffToSanguoIme(change)) {
                copyLine(chosen)
                Expansion.accept(change)
                toast("此输入框不支持直填，已复制到剪贴板")
                closePanel()
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    override fun onInterrupt() {
        ui.removeCallbacks(sync)
        ui.removeCallbacks(retrySync)
        queued = false
        clear()
    }
    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        clear()
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SanguoBar"
        private val IME_PACKAGES = setOf(
            "com.sohu.inputmethod.sogou.xiaomi",
            "com.sohu.inputmethod.sogou"
        )
        private val EXCLUDED_PACKAGES = IME_PACKAGES + setOf(
            "com.android.systemui",
            "com.miui.home",
            "com.android.settings",
            "com.miui.securitycenter"
        )
        private val BLOCKED_PACKAGES = IME_PACKAGES + setOf(
            "com.android.systemui",
            "com.miui.securitycenter"
        )
    }
}
