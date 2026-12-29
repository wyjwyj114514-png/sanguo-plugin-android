package com.sanguo.plugin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View

/**
 * 古风悬浮钮：朱漆牌匾 + 双线金框（切角内框）+ 鎏金「三國」题字 + 两侧金菱 + 柔和投影。
 * 与 Windows 端 FloatingButtonForm 同一套配色与版式。
 */
class SealButtonView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density * (WIDTH_DP / 72f)
    private fun dp(v: Float) = v * density

    val padH = dp(4f)
    val padTop = dp(2f)
    val padBottom = dp(6f)

    var label: String = IDLE_LABEL
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val plate = RectF()
    private val tmp = RectF()
    private val chamfer = Path()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = LACQUER
        setShadowLayer(dp(3.6f), 0f, dp(2.2f), Color.argb(120, 40, 18, 10))
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.3f)
    }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(0.8f)
        color = Color.argb(165, 223, 182, 92)
    }
    private val diamondPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titleTypeface: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    private val textShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = titleTypeface
        textSize = dp(16f)
        letterSpacing = 0.14f
        textAlign = Paint.Align.CENTER
        color = Color.argb(160, 58, 12, 6)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = titleTypeface
        textSize = dp(16f)
        letterSpacing = 0.14f
        textAlign = Paint.Align.CENTER
    }

    init {
        // setShadowLayer 对形状的模糊投影在部分旧机型上需软件层才生效；视图很小，开销可忽略。
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = true
        isFocusable = false
        contentDescription = "三国，一键改写为三国台词；长按弹出回退与反悔菜单"
    }

    override fun setPressed(pressed: Boolean) {
        val changed = pressed != isPressed
        super.setPressed(pressed)
        if (changed) invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val down = isPressed
        val offset = if (down) dp(1f) else 0f
        plate.set(padH, padTop + offset, width - padH, height - padBottom + offset)
        if (plate.width() <= 0f || plate.height() <= 0f) return
        val r = dp(7f)

        // 1. 投影
        shadowPaint.setShadowLayer(
            if (down) dp(2f) else dp(3.6f), 0f, if (down) dp(1f) else dp(2.2f),
            Color.argb(if (down) 90 else 120, 40, 18, 10)
        )
        canvas.drawRoundRect(plate, r, r, shadowPaint)

        // 2. 朱漆渐变底
        val top = if (down) LACQUER_BOTTOM else LACQUER_TOP
        val bottom = if (down) LACQUER_DEEP else LACQUER_BOTTOM
        fillPaint.shader = LinearGradient(0f, plate.top, 0f, plate.bottom, top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(plate, r, r, fillPaint)

        // 3. 漆面高光
        tmp.set(plate.left + dp(1.5f), plate.top + dp(1.2f), plate.right - dp(1.5f), plate.top + plate.height() * 0.46f)
        glossPaint.shader = LinearGradient(
            0f, tmp.top, 0f, tmp.bottom,
            Color.argb(if (down) 14 else 36, 255, 240, 220), Color.argb(0, 255, 240, 220), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tmp, r - dp(1.5f), r - dp(1.5f), glossPaint)

        // 4. 外金框
        val half = outerPaint.strokeWidth / 2f
        outerPaint.color = GOLD
        tmp.set(plate.left + half, plate.top + half, plate.right - half, plate.bottom - half)
        canvas.drawRoundRect(tmp, r - half, r - half, outerPaint)

        // 5. 切角内框
        val inset = dp(3.4f)
        val c = dp(3f)
        val l = plate.left + inset
        val t = plate.top + inset
        val rr = plate.right - inset
        val b = plate.bottom - inset
        chamfer.reset()
        chamfer.moveTo(l + c, t)
        chamfer.lineTo(rr - c, t)
        chamfer.lineTo(rr, t + c)
        chamfer.lineTo(rr, b - c)
        chamfer.lineTo(rr - c, b)
        chamfer.lineTo(l + c, b)
        chamfer.lineTo(l, b - c)
        chamfer.lineTo(l, t + c)
        chamfer.close()
        canvas.drawPath(chamfer, innerPaint)

        // 6. 两侧金菱
        val cy = plate.centerY()
        diamondPaint.color = GOLD
        drawDiamond(canvas, plate.left + dp(10.5f), cy, dp(2.8f))
        drawDiamond(canvas, plate.right - dp(10.5f), cy, dp(2.8f))

        // 7. 鎏金题字
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        val cx = plate.centerX()
        canvas.drawText(label, cx, baseline + dp(0.9f), textShadowPaint)
        textPaint.shader = LinearGradient(
            0f, baseline + fm.ascent, 0f, baseline + fm.descent,
            GOLD_TEXT_TOP, GOLD_TEXT_BOTTOM, Shader.TileMode.CLAMP
        )
        canvas.drawText(label, cx, baseline, textPaint)
    }

    private val diamond = Path()
    private fun drawDiamond(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        diamond.reset()
        diamond.moveTo(cx, cy - r)
        diamond.lineTo(cx + r * 0.78f, cy)
        diamond.lineTo(cx, cy + r)
        diamond.lineTo(cx - r * 0.78f, cy)
        diamond.close()
        canvas.drawPath(diamond, diamondPaint)
    }

    companion object {
        const val IDLE_LABEL = "三國"
        const val UNDO_LABEL = "回退"
        const val WIDTH_DP = 60
        const val HEIGHT_DP = 35
        val LACQUER = Color.rgb(145, 39, 27)
        private val LACQUER_TOP = Color.rgb(182, 56, 38)
        private val LACQUER_BOTTOM = Color.rgb(118, 28, 18)
        private val LACQUER_DEEP = Color.rgb(86, 20, 12)
        private val GOLD = Color.rgb(223, 182, 92)
        private val GOLD_TEXT_TOP = Color.rgb(255, 246, 214)
        private val GOLD_TEXT_BOTTOM = Color.rgb(236, 196, 112)
    }
}
