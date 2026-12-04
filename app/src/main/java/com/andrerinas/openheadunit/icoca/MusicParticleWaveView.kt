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

    private val particleCount = 64
    private val spectrum = FloatArray(particleCount)
    private val smoothed = FloatArray(particleCount)
    private val dustX = FloatArray(particleCount) { seeded(it, 1) }
    private val dustY = FloatArray(particleCount) { seeded(it, 2) }
    private val dustSpeed = FloatArray(particleCount) { seeded(it, 3) }
    private val dustPhase = FloatArray(particleCount) { seeded(it, 4) }
    private val dustRadius = FloatArray(particleCount) { seeded(it, 5) }
    private val dustDrift = FloatArray(particleCount) { seeded(it, 6) }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private var accentColor: Int = Color.rgb(183, 148, 255)
    private var playing: Boolean = false
    private var audioReactive: Boolean = true
    private var particleDensity: Float = 1f
    private var motionOffset: Float = 0f
    private var hasLiveAudio: Boolean = false
    private var visualizer: Visualizer? = null
    private var motionSeconds: Float = 1.6f
    private var audioEnergy: Float = 0.24f
    private var running: Boolean = false

    private val frameTick = object : Runnable {
        override fun run() {
            if (!running) return
            if (playing) motionSeconds += 0.042f
            updateEnergy()
            invalidate()
            postDelayed(this, 42L) // ~24 fps, light on head-unit GPU across all 3 cards
        }
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        invalidate()
    }

    /** Ambient cards use the same motion language but do not open an audio visualizer. */
    fun setAudioReactive(enabled: Boolean) {
        audioReactive = enabled
        if (!enabled) releaseVisualizer()
        invalidate()
    }

    /** Smaller cards use fewer particles so the visual density remains consistent. */
    fun setParticleDensity(density: Float) {
        particleDensity = density.coerceIn(0.2f, 1f)
        invalidate()
    }

    /** Offsets the dust field so the three cards never animate as copies of each other. */
    fun setMotionOffset(offset: Float) {
        motionOffset = offset
        invalidate()
    }

    fun setPlaying(isPlaying: Boolean) {
        playing = isPlaying
        if (isPlaying && audioReactive) {
            tryAttachVisualizer()
        } else {
            releaseVisualizer()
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
        if (!audioReactive) return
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
        val fallbackWave =
            0.42f +
                0.18f * sin(motionSeconds * 0.82f) +
                0.08f * sin(motionSeconds * 1.9f)
        for (i in 0 until particleCount) {
            val target = when {
                !playing -> 0.025f
                hasLiveAudio -> spectrum[i].coerceIn(0.08f, 1f)
                else -> fallbackWave * (0.72f + 0.28f * seeded(i, 9))
            }
            smoothed[i] += (target - smoothed[i]) * 0.14f
        }
        val average = smoothed.average().toFloat()
        audioEnergy += (average - audioEnergy) * 0.12f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val ar = Color.red(accentColor)
        val ag = Color.green(accentColor)
        val ab = Color.blue(accentColor)
        val energy = if (playing) audioEnergy.coerceIn(0.08f, 1f) else 0.025f

        val activeParticles = (particleCount * particleDensity).toInt().coerceIn(1, particleCount)
        for (i in 0 until activeParticles) {
            val speed = 6f + dustSpeed[i] * 13f
            val seededX = (dustX[i] + motionOffset) % 1f
            val drift = (seededX * w + motionSeconds * speed * (0.75f + energy * 0.8f)) % (w + 40f)
            val x = drift - 20f
            val y = h * (0.1f + dustY[i] * 0.8f) +
                sin(
                    motionSeconds * (0.28f + dustPhase[i] * 0.34f) +
                        dustPhase[i] * PI.toFloat() * 2f +
                        motionOffset * PI.toFloat(),
                ) *
                (3f + dustDrift[i] * 9f) *
                (0.45f + energy * 0.8f)
            val shimmer = 0.5f + 0.5f * sin(
                motionSeconds * (0.5f + dustPhase[i] * 0.8f) + i * 0.63f,
            )
            val alpha = if (playing) (36f + shimmer * 92f + energy * 38f) else 20f
            val radius = 0.8f + dustRadius[i] * 1.8f

            if (i % 11 == 0 && playing) {
                val glowRadius = 9f + shimmer * 5f
                val glow = android.graphics.RadialGradient(
                    x,
                    y,
                    glowRadius,
                    Color.argb((22f + shimmer * 26f).toInt(), ar, ag, ab),
                    Color.argb(0, ar, ag, ab),
                    android.graphics.Shader.TileMode.CLAMP,
                )
                glowPaint.shader = glow
                canvas.drawCircle(x, y, glowRadius, glowPaint)
                glowPaint.shader = null
            }

            corePaint.color = if (i % 5 == 0) {
                Color.argb(
                    (alpha + 26f).toInt().coerceIn(0, 255),
                    255,
                    255,
                    255,
                )
            } else {
                Color.argb(alpha.toInt().coerceIn(0, 255), ar, ag, ab)
            }
            canvas.drawCircle(x, y, radius, corePaint)
        }

        // A nearly invisible bottom current keeps the dust field anchored to the card.
        linePaint.color = Color.argb(if (playing) 22 else 10, ar, ag, ab)
        linePaint.strokeWidth = 1f
        val baseY = h * 0.82f
        var previousX = 0f
        var previousY = baseY
        var x = 0f
        while (x <= w) {
            val y = baseY + sin(motionSeconds * 0.8f + (x / w) * PI.toFloat() * 3f) * 5f
            if (x > 0f) canvas.drawLine(previousX, previousY, x, y, linePaint)
            previousX = x
            previousY = y
            x += 8f
        }
    }

    private fun seeded(index: Int, salt: Int): Float {
        val value = sin(index * 91.733f + salt * 37.719f) * 43758.5453f
        return value - kotlin.math.floor(value)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopAnimation()
    }
}
