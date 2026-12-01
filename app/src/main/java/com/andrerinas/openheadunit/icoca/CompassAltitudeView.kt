package com.andrerinas.openheadunit.icoca

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Minimal automotive micro-compass dial with smooth bearing needle rotation.
 */
class CompassAltitudeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        strokeCap = Paint.Cap.ROUND
    }
    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val needlePath = Path()
    private val tailPath = Path()

    private var accentColor: Int = Color.rgb(183, 148, 255)
    private var primaryColor: Int = Color.WHITE
    private var bearingDeg: Float = 80f

    fun setThemeColors(primary: Int, accent: Int) {
        primaryColor = primary
        accentColor = accent
        invalidate()
    }

    fun setBearing(deg: Float) {
        bearingDeg = ((deg % 360f) + 360f) % 360f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h / 2f
        val r = (minOf(w, h) / 2f) - 4f
        if (r <= 4f) return

        val pr = Color.red(primaryColor)
        val pg = Color.green(primaryColor)
        val pb = Color.blue(primaryColor)

        // Outer subtle dial ring
        ringPaint.color = Color.argb(56, pr, pg, pb)
        canvas.drawCircle(cx, cy, r, ringPaint)

        // 12 precision ticks around the bezel
        for (i in 0 until 12) {
            val angle = (i * 30.0 - 90.0) * PI / 180.0
            val isCardinal = i % 3 == 0
            val inner = if (isCardinal) r * 0.74f else r * 0.84f
            tickPaint.color = if (i == 0) accentColor else Color.argb(if (isCardinal) 130 else 60, pr, pg, pb)
            tickPaint.strokeWidth = if (isCardinal) 2.2f else 1.3f
            canvas.drawLine(
                cx + (inner * cos(angle)).toFloat(),
                cy + (inner * sin(angle)).toFloat(),
                cx + (r * 0.96f * cos(angle)).toFloat(),
                cy + (r * 0.96f * sin(angle)).toFloat(),
                tickPaint,
            )
        }

        // Rotating automotive needle
        canvas.save()
        canvas.rotate(bearingDeg, cx, cy)

        val tipLen = r * 0.68f
        val halfW = r * 0.17f

        needlePath.reset()
        needlePath.moveTo(cx, cy - tipLen)
        needlePath.lineTo(cx + halfW, cy)
        needlePath.lineTo(cx - halfW, cy)
        needlePath.close()
        needlePaint.color = accentColor
        canvas.drawPath(needlePath, needlePaint)

        tailPath.reset()
        tailPath.moveTo(cx, cy + tipLen * 0.72f)
        tailPath.lineTo(cx + halfW * 0.85f, cy)
        tailPath.lineTo(cx - halfW * 0.85f, cy)
        tailPath.close()
        tailPaint.color = Color.argb(110, pr, pg, pb)
        canvas.drawPath(tailPath, tailPaint)

        // Center pivot cap
        northPaint.color = primaryColor
        canvas.drawCircle(cx, cy, r * 0.11f, northPaint)
        canvas.restore()
    }
}
