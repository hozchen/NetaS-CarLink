package com.andrerinas.openheadunit.icoca

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dynamic fluid diffused aurora/mesh background for the Neta S ambient CarLink frame.
 *
 * Renders a smooth base vertical gradient layered with three slowly drifting radial light blobs
 * derived from the current projection frame or playing album art. Color transitions interpolate
 * smoothly over 900ms, and motion pauses automatically when the activity is backgrounded.
 */
class AmbientMeshDrawable : Drawable() {

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var baseTop = Color.rgb(24, 29, 42)
    private var baseBot = Color.rgb(16, 20, 28)
    private var blob1Color = Color.rgb(74, 118, 224)
    private var blob2Color = Color.rgb(154, 96, 218)
    private var blob3Color = Color.rgb(52, 168, 154)

    private var phase = 0f
    private var colorAnimator: ValueAnimator? = null
    private val driftAnimator: ValueAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
        duration = 22_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            phase = anim.animatedValue as Float
            invalidateSelf()
        }
    }

    fun startDrift() {
        if (!driftAnimator.isStarted) {
            driftAnimator.start()
        } else if (driftAnimator.isPaused) {
            driftAnimator.resume()
        }
    }

    fun pauseDrift() {
        if (driftAnimator.isRunning) {
            driftAnimator.pause()
        }
    }

    fun release() {
        colorAnimator?.cancel()
        driftAnimator.cancel()
    }

    fun animateToColors(
        targetTop: Int,
        targetBot: Int,
        targetAccent1: Int,
        targetAccent2: Int,
        targetAccent3: Int,
    ) {
        val fromTop = baseTop
        val fromBot = baseBot
        val fromB1 = blob1Color
        val fromB2 = blob2Color
        val fromB3 = blob3Color

        val toB1 = boostSaturation(targetAccent1, 1.28f)
        val toB2 = boostSaturation(targetAccent2, 1.25f)
        val toB3 = boostSaturation(targetAccent3, 1.20f)

        colorAnimator?.cancel()
        colorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                baseTop = lerpColor(fromTop, targetTop, t)
                baseBot = lerpColor(fromBot, targetBot, t)
                blob1Color = lerpColor(fromB1, toB1, t)
                blob2Color = lerpColor(fromB2, toB2, t)
                blob3Color = lerpColor(fromB3, toB3, t)
                invalidateSelf()
            }
            start()
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Base gradient
        basePaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(baseTop, lerpColor(baseTop, baseBot, 0.55f), baseBot),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(b, basePaint)

        // 2. Three soft drifting aurora blobs (concentrated in the upper ambient zone + subtle bottom)
        val cx1 = w * (0.24f + 0.14f * sin(phase))
        val cy1 = h * (0.16f + 0.08f * cos(phase * 0.8f))
        drawBlob(canvas, cx1, cy1, w * 0.58f, blob1Color, 150)

        val cx2 = w * (0.76f + 0.13f * cos(phase * 1.1f + 1.4f))
        val cy2 = h * (0.14f + 0.09f * sin(phase * 0.9f + 0.8f))
        drawBlob(canvas, cx2, cy2, w * 0.54f, blob2Color, 140)

        val cx3 = w * (0.50f + 0.18f * sin(phase * 0.7f + 2.6f))
        val cy3 = h * (0.30f + 0.06f * cos(phase * 1.2f))
        drawBlob(canvas, cx3, cy3, w * 0.50f, blob3Color, 110)
    }

    private fun drawBlob(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int, peakAlpha: Int) {
        if (radius <= 1f) return
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        blobPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(
                Color.argb(peakAlpha, r, g, b),
                Color.argb((peakAlpha * 0.42f).toInt(), r, g, b),
                Color.argb(0, r, g, b),
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius, blobPaint)
    }

    override fun setAlpha(alpha: Int) {
        basePaint.alpha = alpha
        blobPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        basePaint.colorFilter = colorFilter
        blobPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    private fun lerpColor(c1: Int, c2: Int, t: Float): Int {
        val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun boostSaturation(color: Int, factor: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = (hsv[1] * factor).coerceIn(0.18f, 0.88f)
        hsv[2] = hsv[2].coerceIn(0.28f, 0.92f)
        return Color.HSVToColor(hsv)
    }
}
