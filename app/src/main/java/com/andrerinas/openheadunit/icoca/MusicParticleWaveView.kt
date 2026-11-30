package com.andrerinas.openheadunit.icoca

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.audiofx.Visualizer
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Dynamic audio-reactive particle wave rendered inside the music card.
 *
 * Reads real-time FFT spectrum from Android's [Visualizer] on the global output mix (session 0)
 * when available and permitted; falls back gracefully to a smooth organic procedural rhythm
 * when paused or when audio capture permission isn't granted on the head unit.
 */
class MusicParticleWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val particleCount = 32
    private val spectrum = FloatArray(particleCount)
    private val smoothed = FloatArray(particleCount)

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private var accentColor: Int = Color.rgb(183, 148, 255)
    private var playing: Boolean = false
    private var hasLiveAudio: Boolean = false
    private var visualizer: Visualizer? = null
    private var startTimeMs: Long = System.currentTimeMillis()
    private var running: Boolean = false

    private val frameTick = object : Runnable {
        override fun run() {
            if (!running) return
            updateEnergy()
            invalidate()
            postDelayed(this, 33L) // ~30 fps, light on head-unit GPU
        }
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        invalidate()
    }

    fun setPlaying(isPlaying: Boolean) {
        playing = isPlaying
        if (isPlaying) {
            tryAttachVisualizer()
        }
        invalidate()
    }

    fun startAnimation() {
        if (running) return
        running = true
        if (playing) tryAttachVisualizer()
        removeCallbacks(frameTick)
        post(frameTick)
    }

    fun stopAnimation() {
        running = false
        removeCallbacks(frameTick)
        releaseVisualizer()
    }

    private fun tryAttachVisualizer() {
        if (visualizer != null) return
        try {
            val v = Visualizer(0)
            v.captureSize = Visualizer.getCaptureSizeRange()[0].coerceAtLeast(128)
            v.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int,
                    ) { /* FFT used below */ }

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int,
                    ) {
                        if (fft == null || fft.size < 4) return
                        var energySum = 0f
                        val bins = (fft.size / 2).coerceAtLeast(1)
                        for (i in 0 until particleCount) {
                            val binIndex = 1 + (i * (bins - 2) / particleCount).coerceIn(0, bins - 2)
                            val re = fft[binIndex * 2].toFloat()
                            val im = fft[binIndex * 2 + 1].toFloat()
                            val mag = (hypot(re, im) / 48f).coerceIn(0f, 1f)
                            spectrum[i] = mag
                            energySum += mag
                        }
                        hasLiveAudio = energySum > 0.35f
                    }
                },
                Visualizer.getMaxCaptureRate() / 2,
                false,
                true,
            )
            v.enabled = true
            visualizer = v
        } catch (_: Throwable) {
            // Head unit lacks RECORD_AUDIO or HAL denies session 0 -> fallback to organic wave
            hasLiveAudio = false
        }
    }

    private fun releaseVisualizer() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Throwable) {
        }
        visualizer = null
        hasLiveAudio = false
    }

    private fun updateEnergy() {
        val t = (System.currentTimeMillis() - startTimeMs) / 1000f
        for (i in 0 until particleCount) {
            val target = when {
                !playing -> 0.04f
                hasLiveAudio -> spectrum[i]
                else -> {
                    // Organic fallback rhythm when playing without live FFT permission
                    val norm = i.toFloat() / particleCount
                    val wave1 = 0.5f + 0.5f * sin(norm * PI.toFloat() * 3.5f - t * 3.2f)
                    val wave2 = 0.5f + 0.5f * sin(norm * PI.toFloat() * 7.0f + t * 2.1f)
                    val env = sin(norm * PI.toFloat())
                    (0.14f + 0.62f * wave1 * wave2) * (0.4f + 0.6f * env)
                }
            }
            smoothed[i] += (target - smoothed[i]) * 0.24f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val ar = Color.red(accentColor)
        val ag = Color.green(accentColor)
        val ab = Color.blue(accentColor)
        val baseY = h * 0.80f
        val maxAmp = h * 0.38f
        val padStart = w * 0.22f // 避开左侧专辑封面区域，避免遮挡封面
        val padEnd = w * 0.04f
        val spanW = (w - padStart - padEnd).coerceAtLeast(1f)

        var prevX = 0f
        var prevY = 0f

        for (i in 0 until particleCount) {
            val frac = i.toFloat() / (particleCount - 1)
            val x = padStart + frac * spanW
            val energy = smoothed[i]
            val y = baseY - energy * maxAmp

            // Soft connecting ribbon
            if (i > 0) {
                linePaint.color = Color.argb((40 + energy * 90).toInt().coerceIn(0, 255), ar, ag, ab)
                canvas.drawLine(prevX, prevY, x, y, linePaint)
            }
            prevX = x
            prevY = y

            // Outer diffused halo
            val haloR = 5f + energy * 10f
            glowPaint.color = Color.argb((26 + energy * 75).toInt().coerceIn(0, 255), ar, ag, ab)
            canvas.drawCircle(x, y, haloR, glowPaint)

            // Bright core particle
            val coreR = 2.0f + energy * 3.2f
            corePaint.color = Color.argb((120 + energy * 135).toInt().coerceIn(0, 255), ar, ag, ab)
            canvas.drawCircle(x, y, coreR, corePaint)

            // Secondary subtle floating echo particle on peaks
            if (energy > 0.35f) {
                val echoY = y - (8f + energy * 18f)
                corePaint.color = Color.argb((energy * 110).toInt().coerceIn(0, 255), 255, 255, 255)
                canvas.drawCircle(x, echoY, 1.5f + energy * 1.4f, corePaint)
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopAnimation()
    }
}
