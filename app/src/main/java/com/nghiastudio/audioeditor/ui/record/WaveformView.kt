package com.nghiastudio.audioeditor.ui.record

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

class WaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val peaks = ArrayDeque<Float>()
    private val maxBars = 72
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3B82F6")
        style = Paint.Style.FILL
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#161B24")
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    fun addPeak(normalizedPeak: Float) {
        val clamped = normalizedPeak.coerceIn(0.02f, 1.0f)
        if (peaks.size >= maxBars) {
            peaks.removeFirst()
        }
        peaks.addLast(clamped)
        postInvalidateOnAnimation()
    }

    fun clearWave() {
        peaks.clear()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRoundRect(0f, 0f, w, h, 24f, 24f, bgPaint)

        if (peaks.isEmpty()) return

        val step = w / maxBars.toFloat()
        val barWidth = max(4f, step * 0.55f)
        val centerY = h / 2f

        peaks.forEachIndexed { index, amp ->
            val barHeight = max(8f, amp * (h - 28f))
            val left = index * step + (step - barWidth) / 2f
            val top = centerY - barHeight / 2f
            val right = left + barWidth
            val bottom = centerY + barHeight / 2f
            rect.set(left, top, right, bottom)
            canvas.drawRoundRect(rect, 6f, 6f, barPaint)
        }
    }
}
