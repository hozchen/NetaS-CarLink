package com.andrerinas.openheadunit.icoca

import com.netas.cockpit.bridge.CockpitMediaAction
import com.netas.cockpit.bridge.CockpitMusicSnapshot
import com.netas.cockpit.bridge.CockpitNowPlaying
import com.netas.cockpit.bridge.NetaCockpitHostBridge
import com.netas.cockpit.bridge.NetaCockpitHostConfig
import com.netas.cockpit.ui.NetaSAmbientChrome
import com.netas.cockpit.ui.NetaSAmbientLayoutMath
import com.netas.cockpit.vehicle.NetaMadeTelemetryClient
import com.netas.cockpit.vehicle.VehicleTelemetryProvider
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.IcocaBridge
import com.andrerinas.openheadunit.connection.IcocaLinkState
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.SystemUI
import com.ucar.vehiclesdk.UCarCommon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

/**
 * Host for the ICCOA CarLink phone stream (2:1, positioned just above Neta S's bottom card
 * rounded corners with flat edges + static-locked ambient wallpaper color blend + top frosted
 * phone-only music player & time/lunar capsule).
 */
class IcocaProjectionActivity : AppCompatActivity() {

    private lateinit var bridge: IcocaBridge
    private var textureView: TextureView? = null
    private var activeSurface: Surface? = null
    private var savedSurfaceTexture: SurfaceTexture? = null
    private var lastTransformKey: String = ""
    private var videoDisplayLeft: Float = 0f
    private var videoDisplayTop: Float = 0f
    private var videoDisplayW: Float = 0f
    private var videoDisplayH: Float = 0f
    private var topZone: View? = null
    private var bottomSpacer: View? = null
    private var seamTop: View? = null
    private var seamBot: View? = null
    private var hintView: View? = null
    private var projectionContainer: FrameLayout? = null
    private var rootView: View? = null
    private val ambientDrawable = AmbientMeshDrawable()
    private var lastBaseTopColor: Int = Color.rgb(24, 29, 42)
    private var lastBaseBotColor: Int = Color.rgb(16, 20, 28)

    // Top-zone multi-mode views (MODE_DUAL / MODE_CLOCK / MODE_HIDDEN)
    private var topCardsContainer: View? = null
    private var pureClockContainer: View? = null
    private var pureClockCard: View? = null
    private var pureClockTime: TextView? = null
    private var pureClockSep: View? = null
    private var pureClockDate: TextView? = null
    private var pureClockSub: TextView? = null
    private var btnToggleCards: TextView? = null
    private var topCardMode: Int = MODE_DUAL
    private var musicCard: View? = null
    private var musicParticleWave: MusicParticleWaveView? = null
    private var envCard: View? = null
    private var envParticleWave: MusicParticleWaveView? = null
    private var envWeatherIcon: TextView? = null
    private var envWeatherTemp: TextView? = null
    private var envWeatherDesc: TextView? = null
    private var envSep: View? = null
    private var envCompass: CompassAltitudeView? = null
    private var envHeading: TextView? = null
    private var envGeo: TextView? = null
    private var infoCapsule: View? = null
    private var clockParticleWave: MusicParticleWaveView? = null
    private var musicSource: TextView? = null
    private var musicTitle: TextView? = null
    private var musicArtist: TextView? = null
    private var mediaControls: android.widget.LinearLayout? = null
    private var btnPrev: ImageButton? = null
    private var btnPlayPause: ImageButton? = null
    private var btnNext: ImageButton? = null
    private var clockTime: TextView? = null
    private var clockSub: TextView? = null
    private var dateSolar: TextView? = null
    private var dateLunar: TextView? = null
    private var infoSep: View? = null

    private var ambientLocked: Boolean = false
    private var sampleScheduled: Boolean = false
    private var isLightAmbient: Boolean = false
    private var lastAmbientSampleMs: Long = 0L
    private var ambientInitialized: Boolean = false

    // Music playback state (phone ICCOA source only)
    private var localPlaying: Boolean = false
    private var lastTrackKey: String? = null
    private val nightModeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == com.andrerinas.openheadunit.aap.AapService.ACTION_NIGHT_MODE_CHANGED) {
                val isNight = intent.getBooleanExtra("isNight", !isLightAmbient)
                AppLog.i("ICCOA projection: received NIGHT_MODE_CHANGED isNight=$isNight -> re-sampling ambient")
                betaChrome?.setCarNightMode(isNight)
                ambientLocked = false
                // 车机刚切完主题，手机端地图可能延迟 0.5~1.5s 才变色，连采两次确保立刻跟上
                uiHandler.postDelayed({ sampleAmbientOnce(force = true) }, 450L)
                uiHandler.postDelayed({ sampleAmbientOnce(force = true) }, 1500L)
            }
        }
    }
    private var isNightReceiverRegistered: Boolean = false
    private var betaChrome: NetaSAmbientChrome? = null
    private val betaMusicListeners = java.util.concurrent.CopyOnWriteArrayList<(CockpitMusicSnapshot) -> Unit>()
    @Volatile
    private var latestBetaMusic = CockpitMusicSnapshot()

    private fun publishBetaMusic(snapshot: CockpitMusicSnapshot) {
        latestBetaMusic = snapshot
        for (l in betaMusicListeners) {
            try { l(snapshot) } catch (_: Throwable) {}
        }
    }
    private var betaVideoStage: FrameLayout? = null
    private var pendingRenegotiateRunnable: Runnable? = null
    private var pendingRenegotiateTarget: Pair<Int, Int>? = null
    private var lastRequestedRenegotiateTarget: Pair<Int, Int>? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateClockAndDate()
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastAmbientSampleMs >= 2000L) {
                sampleAmbientOnce(force = false)
            }
            uiHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_icoca_projection)
        applySystemUiMode()

        bridge = App.provide(this).icocaBridge
        rootView = findViewById(R.id.icoca_root)
        topZone = findViewById(R.id.top_ambient_zone)
        bottomSpacer = findViewById(R.id.bottom_ambient_spacer)
        seamTop = findViewById(R.id.seam_top)
        seamBot = findViewById(R.id.seam_bot)
        hintView = findViewById(R.id.icoca_hint)
        projectionContainer = findViewById(R.id.projection_container)

        topCardsContainer = findViewById(R.id.top_cards_container)
        pureClockContainer = findViewById(R.id.pure_clock_container)
        pureClockCard = findViewById(R.id.pure_clock_card)
        pureClockTime = findViewById(R.id.pure_clock_time)
        pureClockSep = findViewById(R.id.pure_clock_sep)
        pureClockDate = findViewById(R.id.pure_clock_date)
        pureClockSub = findViewById(R.id.pure_clock_sub)
        btnToggleCards = findViewById(R.id.btn_toggle_cards)
        musicCard = findViewById(R.id.music_card)
        musicParticleWave = findViewById(R.id.music_particle_wave)
        envCard = findViewById(R.id.env_card)
        envParticleWave = findViewById(R.id.env_particle_wave)
        envWeatherIcon = findViewById(R.id.env_weather_icon)
        envWeatherTemp = findViewById(R.id.env_weather_temp)
        envWeatherDesc = findViewById(R.id.env_weather_desc)
        envSep = findViewById(R.id.env_sep)
        envCompass = findViewById(R.id.env_compass)
        envHeading = findViewById(R.id.env_heading)
        envGeo = findViewById(R.id.env_geo)
        infoCapsule = findViewById(R.id.info_capsule)
        clockParticleWave = findViewById(R.id.clock_particle_wave)
        musicSource = findViewById(R.id.music_source)
        musicTitle = findViewById(R.id.music_title)
        musicArtist = findViewById(R.id.music_artist)
        mediaControls = findViewById(R.id.media_controls)
        btnPrev = findViewById(R.id.btn_prev)
        btnPlayPause = findViewById(R.id.btn_play_pause)
        btnNext = findViewById(R.id.btn_next)
        clockTime = findViewById(R.id.clock_time)
        clockSub = findViewById(R.id.clock_sub)
        dateSolar = findViewById(R.id.date_solar)
        dateLunar = findViewById(R.id.date_lunar)
        infoSep = findViewById(R.id.info_sep)

        musicParticleWave?.apply {
            setAudioReactive(true)
            setParticleDensity(1f)
            setMotionOffset(0.16f)
        }
        envParticleWave?.apply {
            setAudioReactive(false)
            setParticleDensity(0.58f)
            setMotionOffset(0.47f)
            setPlaying(true)
        }
        clockParticleWave?.apply {
            setAudioReactive(false)
            setParticleDensity(0.52f)
            setMotionOffset(0.79f)
            setPlaying(true)
        }

        applyCardTheme(isLight = false)
        updateClockAndDate()

        val prefs = getSharedPreferences("netas_ui", Context.MODE_PRIVATE)
        topCardMode = if (prefs.contains("top_card_mode")) {
            prefs.getInt("top_card_mode", MODE_DUAL).coerceIn(MODE_DUAL, MODE_HIDDEN)
        } else {
            if (prefs.getBoolean("show_top_cards", true)) MODE_DUAL else MODE_HIDDEN
        }
        applyTopCardMode()

        // Transient hints & gesture controls: keep screen free of permanent text buttons
        val disconnectBtn = findViewById<View>(R.id.icoca_disconnect)
        val hideModeHintRunnable = Runnable {
            btnToggleCards?.animate()?.alpha(0f)?.setDuration(250)?.withEndAction {
                btnToggleCards?.visibility = View.GONE
            }?.start()
        }
        val hideDisconnectRunnable = Runnable {
            disconnectBtn?.animate()?.alpha(0f)?.setDuration(250)?.withEndAction {
                disconnectBtn.visibility = View.GONE
            }?.start()
        }
        fun flashModeHint() {
            val tv = btnToggleCards ?: return
            tv.removeCallbacks(hideModeHintRunnable)
            tv.animate().cancel()
            tv.alpha = 0f
            tv.visibility = View.VISIBLE
            tv.animate().alpha(0.85f).setDuration(150).start()
            tv.postDelayed(hideModeHintRunnable, 1200)
        }
        fun showDisconnectBriefly() {
            val btn = disconnectBtn ?: return
            btn.removeCallbacks(hideDisconnectRunnable)
            btn.animate().cancel()
            btn.alpha = 0f
            btn.visibility = View.VISIBLE
            btn.animate().alpha(0.92f).setDuration(180).start()
            btn.postDelayed(hideDisconnectRunnable, 3500)
        }
        fun hideDisconnectNow() {
            val btn = disconnectBtn ?: return
            btn.removeCallbacks(hideDisconnectRunnable)
            if (btn.visibility == View.VISIBLE) {
                hideDisconnectRunnable.run()
            }
        }

        val topGestureDetector = android.view.GestureDetector(
            this,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    ambientLocked = false
                    sampleAmbientOnce()
                    return true
                }

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float,
                ): Boolean {
                    val start = e1 ?: return false
                    val dx = e2.x - start.x
                    val dy = e2.y - start.y
                    val minSwipe = 80f
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy) && kotlin.math.abs(dx) > minSwipe) {
                        // Horizontal swipe: cycle top card mode
                        topCardMode = if (dx < 0) (topCardMode + 1) % 3 else (topCardMode + 2) % 3
                        prefs.edit().putInt("top_card_mode", topCardMode).apply()
                        applyTopCardMode()
                        flashModeHint()
                        return true
                    } else if (kotlin.math.abs(dy) > minSwipe) {
                        // Swipe down: reveal disconnect button; swipe up: hide it
                        if (dy > 0) showDisconnectBriefly() else hideDisconnectNow()
                        return true
                    }
                    return false
                }
            },
        )
        topZone?.setOnTouchListener { _, event ->
            topGestureDetector.onTouchEvent(event)
            true
        }

        // Media controls -> direct ICCOA key events to phone
        btnPrev?.setOnClickListener {
            bridge.sendMediaKey(UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PREVIOUS)
        }
        btnPlayPause?.setOnClickListener {
            // Samsung CarLink often reports isPlaying=false even while playing;
            // toggle locally and send explicit PAUSE / PLAY key events.
            val key = if (localPlaying) {
                UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PAUSE
            } else {
                UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PLAY
            }
            bridge.sendMediaKey(key)
            localPlaying = !localPlaying
            musicParticleWave?.setPlaying(localPlaying)
            btnPlayPause?.setImageResource(
                if (localPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
            )
        }
        btnNext?.setOnClickListener {
            bridge.sendMediaKey(UCarCommon.KeyCodeType.KEY_CODE_MEDIA_NEXT)
        }

        // Tap bottom ambient area to manually re-sample after changing phone wallpaper
        bottomSpacer?.setOnClickListener {
            ambientLocked = false
            sampleAmbientOnce()
        }

        rootView?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) {
                val stage = betaVideoStage
                if (stage != null && v.width > 0 && v.height > 0) {
                    betaChrome?.applySplitLayout(v.width, v.height, stage)
                    scheduleSmartRenegotiate(v.width, v.height)
                }
            } else {
                updateSplitLayout(v.width, v.height)
            }
        }

        if (com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) {
            setupBetaCarPlayChrome()
        }

        val view = findViewById<TextureView>(R.id.icoca_surface)
        textureView = view
        betaChrome?.attachCarPlayTextureView(view)
        view.isClickable = true
        view.isFocusable = false
        view.setOnTouchListener { _, event ->
            forwardTouch(event)
            true
        }

        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                AppLog.i("ICCOA projection: surfaceTextureAvailable ${width}x$height")
                val kept = savedSurfaceTexture
                if (kept != null && kept != st) {
                    try {
                        view.setSurfaceTexture(kept)
                        AppLog.i("ICCOA projection: restored kept SurfaceTexture seamlessly (zero pauseCast)")
                        val surface = activeSurface ?: Surface(kept).also { activeSurface = it }
                        bridge.setSurface(surface)
                        return
                    } catch (t: Throwable) {
                        AppLog.w("ICCOA projection: restore kept SurfaceTexture failed, fallback to new: $t")
                        try { kept.release() } catch (_: Throwable) {}
                        savedSurfaceTexture = null
                    }
                }
                savedSurfaceTexture = st
                activeSurface?.release()
                val surface = Surface(st)
                activeSurface = surface
                bridge.setSurface(surface)
                applyAspectFitTransform()
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                AppLog.i("ICCOA projection: surfaceTextureSizeChanged ${width}x$height")
                val surface = activeSurface ?: Surface(st).also { activeSurface = it }
                bridge.setSurface(surface)
                applyAspectFitTransform()
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                // Keep SurfaceTexture alive when occluded (e.g. reverse camera / 360 view / background)
                // so we never call pauseCast() or break the active CarLink session; only release in onDestroy().
                if (!isFinishing && !isDestroyed) {
                    AppLog.i("ICCOA projection: surfaceTextureDestroyed while alive -> keeping SurfaceTexture to prevent disconnect")
                    savedSurfaceTexture = st
                    return false
                }
                AppLog.i("ICCOA projection: surfaceTextureDestroyed (finishing) -> releasing")
                bridge.onSurfaceDestroyed()
                activeSurface?.release()
                activeSurface = null
                savedSurfaceTexture = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                if (hintView?.visibility == View.VISIBLE) {
                    hintView?.visibility = View.GONE
                }
                applyAspectFitTransform()
                if (com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) {
                    rootView?.let { root ->
                        if (root.width > 0 && root.height > 0) {
                            scheduleSmartRenegotiate(root.width, root.height)
                        }
                    }
                }
                if (!ambientLocked && !sampleScheduled) {
                    sampleScheduled = true
                    view.postDelayed({
                        sampleScheduled = false
                        if (!ambientLocked) sampleAmbientOnce()
                    }, 1500L)
                }
            }
        }

        findViewById<View>(R.id.icoca_disconnect).setOnClickListener {
            AppLog.i("ICCOA projection: disconnect tapped")
            bridge.disconnectSession()
            finish()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    bridge.state.collect { state ->
                        if (state.phase != IcocaLinkState.Phase.Connected) {
                            ambientLocked = false
                        }
                        hintView?.visibility =
                            if (state.phase == IcocaLinkState.Phase.Connected) View.GONE else View.VISIBLE
                    }
                }
                launch {
                    bridge.music.collect { info ->
                        renderMusicInfo(info)
                    }
                }
            }
        }
    }

    private fun applyTopCardMode() {
        topCardsContainer?.visibility = if (topCardMode == MODE_DUAL) View.VISIBLE else View.GONE
        pureClockContainer?.visibility = if (topCardMode == MODE_CLOCK) View.VISIBLE else View.GONE
        btnToggleCards?.text = when (topCardMode) {
            MODE_DUAL -> "⇄ 双卡模式"
            MODE_CLOCK -> "⇄ 纯净时钟"
            else -> "⇄ 纯净壁纸"
        }
    }

    private fun renderMusicInfo(info: UCarCommon.MusicInfo?) {
        if (info == null || info.isDestroyed) {
            localPlaying = false
            lastTrackKey = null
            musicSource?.text = "● 手机播放源"
            musicTitle?.text = "暂无播放"
            musicArtist?.text = "等待手机音乐"
            btnPlayPause?.setImageResource(R.drawable.ic_media_play)
            musicParticleWave?.setPlaying(false)
            if (com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) {
                publishBetaMusic(CockpitMusicSnapshot())
            }
            return
        }

        val title = info.title?.takeIf { it.isNotBlank() } ?: "未知曲目"
        val artist = info.artistName?.takeIf { it.isNotBlank() }
            ?: info.albumName?.takeIf { it.isNotBlank() }
            ?: "手机播放源"
        val lyric = info.lyrics?.trim()?.replace("\n", " ")?.takeIf { it.isNotBlank() }

        val totalMs = info.totalTimesMs.coerceAtLeast(0L)
        musicSource?.text = if (totalMs > 0L) "● 手机播放源 · ${formatDuration(totalMs)}" else "● 手机播放源"
        musicTitle?.text = title
        musicArtist?.text = if (lyric != null) "♪ $lyric" else artist

        // When a new track arrives, assume it is playing unless user pauses it
        val trackKey = listOf(
            title,
            info.artistName?.trim().orEmpty(),
            info.albumName?.trim().orEmpty(),
        ).joinToString(separator = "\u0000")
        val trackChanged = trackKey != lastTrackKey
        if (trackChanged) {
            lastTrackKey = trackKey
            localPlaying = true
        } else if (info.isPlaying) {
            localPlaying = true
        }

        btnPlayPause?.setImageResource(
            if (localPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
        )
        musicParticleWave?.setPlaying(localPlaying)
        if (com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) {
            publishBetaMusic(
                CockpitMusicSnapshot(
                    info = CockpitNowPlaying(
                        title = title,
                        artist = artist,
                        album = info.albumName?.trim().orEmpty(),
                        lyrics = lyric.orEmpty(),
                        playing = localPlaying,
                        durationMs = totalMs,
                        elapsedMs = 0L,
                        updatedAtElapsedRealtime = android.os.SystemClock.elapsedRealtime(),
                    ),
                    artwork = null,
                ),
            )
        }
        if (trackChanged) {
            AppLog.i("ICCOA music: title=\"$title\" artist=\"$artist\"")
        }
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    private fun updateClockAndDate() {
        val cal = Calendar.getInstance()
        val hh = cal.get(Calendar.HOUR_OF_DAY)
        val mm = cal.get(Calendar.MINUTE)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val timeStr = String.format(Locale.US, "%02d:%02d", hh, mm)
        val weekday = ChineseLunar.formatWeekday(cal)
        val solar = "${month}月${day}日"
        val lunar = ChineseLunar.formatLunar(cal.timeInMillis)

        clockTime?.text = timeStr
        clockSub?.text = weekday
        dateSolar?.text = solar
        dateLunar?.text = lunar

        pureClockTime?.text = timeStr
        pureClockDate?.text = "$solar · $weekday"
        pureClockSub?.text = lunar
    }

    private fun deriveAccentColor(baseColor: Int, isLight: Boolean): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(baseColor, hsv)
        hsv[1] = (hsv[1] * 1.45f).coerceIn(0.45f, 0.85f)
        hsv[2] = if (isLight) hsv[2].coerceIn(0.35f, 0.58f) else hsv[2].coerceIn(0.75f, 0.96f)
        return Color.HSVToColor(hsv)
    }

    private fun applyCardTheme(isLight: Boolean) {
        isLightAmbient = isLight
        val cardRadius = dpToPx(22f)
        val accent = deriveAccentColor(lastBaseTopColor, isLight)
        val ar = Color.red(accent)
        val ag = Color.green(accent)
        val ab = Color.blue(accent)

        // Deep layered glass gradient with subtle accent tint & elevated shadow
        val cardTopBg = if (isLight) {
            Color.argb(156, 255, 255, 255)
        } else {
            Color.argb(128, (ar * 0.22f + 14).toInt(), (ag * 0.22f + 16).toInt(), (ab * 0.22f + 24).toInt())
        }
        val cardBotBg = if (isLight) {
            Color.argb(112, (ar * 0.16f + 218).toInt(), (ag * 0.16f + 220).toInt(), (ab * 0.16f + 230).toInt())
        } else {
            Color.argb(168, 8, 10, 18)
        }
        val cardStrokeColor = if (isLight) {
            Color.argb(185, 255, 255, 255)
        } else {
            Color.argb(92, (ar * 0.55f + 115).toInt(), (ag * 0.55f + 115).toInt(), (ab * 0.55f + 115).toInt())
        }
        val strokePx = dpToPx(1.25f).toInt().coerceAtLeast(1)
        val elevPx = dpToPx(14f)

        fun makeGlass(): GradientDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(cardTopBg, cardBotBg),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cardRadius
            setStroke(strokePx, cardStrokeColor)
        }
        listOf(musicCard, envCard, infoCapsule, pureClockCard).forEach { card ->
            card?.background = makeGlass()
            card?.elevation = elevPx
        }

        val primaryText = if (isLight) Color.argb(242, 18, 24, 48) else Color.argb(245, 255, 255, 255)
        val secondaryText = if (isLight) Color.argb(176, 28, 36, 66) else Color.argb(184, 226, 232, 248)
        val accentSepColor = Color.argb(if (isLight) 120 else 145, ar, ag, ab)

        musicTitle?.setTextColor(primaryText)
        musicArtist?.setTextColor(secondaryText)
        musicSource?.setTextColor(accent)
        envWeatherTemp?.setTextColor(primaryText)
        envWeatherDesc?.setTextColor(accent)
        envSep?.setBackgroundColor(accentSepColor)
        envCompass?.setThemeColors(primaryText, accent)
        envHeading?.setTextColor(primaryText)
        envGeo?.setTextColor(secondaryText)
        clockTime?.setTextColor(primaryText)
        clockSub?.setTextColor(accent)
        dateSolar?.setTextColor(primaryText)
        dateLunar?.setTextColor(secondaryText)
        pureClockTime?.setTextColor(primaryText)
        pureClockDate?.setTextColor(primaryText)
        pureClockSub?.setTextColor(accent)
        btnToggleCards?.setTextColor(secondaryText)
        infoSep?.setBackgroundColor(accentSepColor)
        pureClockSep?.setBackgroundColor(accentSepColor)
        musicParticleWave?.setAccentColor(accent)
        envParticleWave?.setAccentColor(accent)
        clockParticleWave?.setAccentColor(accent)

        val controlPillBg = if (isLight) Color.argb(122, 255, 255, 255) else Color.argb(38, 255, 255, 255)
        val controlPillStroke = if (isLight) Color.argb(130, 255, 255, 255) else Color.argb(32, 255, 255, 255)
        val playBtnBg = if (isLight) Color.argb(224, 24, 30, 56) else Color.argb(230, 255, 255, 255)
        val playIconTint = if (isLight) Color.WHITE else Color.rgb(24, 30, 56)

        fun makeCircle(color: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }

        mediaControls?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(60f)
            setColor(controlPillBg)
            setStroke(dpToPx(1f).toInt().coerceAtLeast(1), controlPillStroke)
        }
        mediaControls?.elevation = dpToPx(2f)

        btnPrev?.background = null
        btnNext?.background = null
        btnPlayPause?.background = makeCircle(playBtnBg)

        btnPrev?.imageTintList = ColorStateList.valueOf(primaryText)
        btnNext?.imageTintList = ColorStateList.valueOf(primaryText)
        btnPlayPause?.imageTintList = ColorStateList.valueOf(playIconTint)
    }

    private fun colorDistance(c1: Int, c2: Int): Int {
        return kotlin.math.abs(Color.red(c1) - Color.red(c2)) +
            kotlin.math.abs(Color.green(c1) - Color.green(c2)) +
            kotlin.math.abs(Color.blue(c1) - Color.blue(c2))
    }

    private fun sampleAmbientOnce(force: Boolean = false) {
        val tv = textureView ?: return
        if (!tv.isAvailable) return
        lastAmbientSampleMs = android.os.SystemClock.elapsedRealtime()
        val bmp: Bitmap = try {
            tv.getBitmap(64, 32)
        } catch (_: Throwable) {
            null
        } ?: return

        try {
            val topColor = averageRegion(bmp, 2, 0, 62, 2)
            val botColor = averageRegion(bmp, 2, 30, 62, 32)
            // Avoid locking onto an all-black frame before CarLink finishes rendering
            if (isNearlyBlack(topColor) && isNearlyBlack(botColor)) return

            val luma = 0.299 * Color.red(topColor) + 0.587 * Color.green(topColor) + 0.114 * Color.blue(topColor)
            val newIsLight = luma >= 140.0
            val changed = !ambientInitialized || force ||
                newIsLight != isLightAmbient ||
                colorDistance(topColor, lastBaseTopColor) >= 24 ||
                colorDistance(botColor, lastBaseBotColor) >= 24
            if (!changed) return

            val leftAccent = averageRegion(bmp, 2, 0, 22, 10)
            val rightAccent = averageRegion(bmp, 42, 0, 62, 10)
            val midAccent = averageRegion(bmp, 20, 22, 44, 32)
            lastBaseTopColor = topColor
            lastBaseBotColor = botColor
            ambientInitialized = true

            if (rootView?.background !== ambientDrawable) {
                rootView?.background = ambientDrawable
            }
            ambientDrawable.animateToColors(topColor, botColor, leftAccent, rightAccent, midAccent)
            ambientDrawable.startDrift()
            seamTop?.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(topColor, Color.argb(0, Color.red(topColor), Color.green(topColor), Color.blue(topColor))),
            )
            seamBot?.background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(botColor, Color.argb(0, Color.red(botColor), Color.green(botColor), Color.blue(botColor))),
            )
            applyCardTheme(isLight = newIsLight)
            ambientLocked = true
        } finally {
            bmp.recycle()
        }
    }

    private fun averageRegion(bmp: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int): Int {
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0L
        for (y in y0 until y1.coerceAtMost(bmp.height)) {
            for (x in x0 until x1.coerceAtMost(bmp.width)) {
                val p = bmp.getPixel(x, y)
                r += Color.red(p)
                g += Color.green(p)
                b += Color.blue(p)
                n++
            }
        }
        if (n == 0L) return Color.rgb(26, 30, 36)
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }

    private fun isNearlyBlack(c: Int): Boolean =
        Color.red(c) < 8 && Color.green(c) < 8 && Color.blue(c) < 8

    private fun updateSplitLayout(rootW: Int, rootH: Int) {
        if (rootW <= 0 || rootH <= 0) return
        val proj = projectionContainer ?: return
        val topBarH = ((rootW * 300f) / 1568f).toInt().coerceIn(180, 340)
        val showAmbient = rootH > (rootW / 2) + 64
        val targetProjH = if (showAmbient) (((rootH - topBarH) / 16) * 16).coerceAtLeast(16) else rootH
        val vis = if (showAmbient) View.VISIBLE else View.GONE
        topZone?.visibility = vis
        bottomSpacer?.visibility = View.GONE
        seamTop?.visibility = vis
        seamBot?.visibility = View.GONE
        val desiredH = if (showAmbient) targetProjH else ViewGroup.LayoutParams.MATCH_PARENT
        val lp = proj.layoutParams
        if (lp.height != desiredH) {
            lp.height = desiredH
            proj.layoutParams = lp
        }
        // Scale typography and controls proportionally to rootW (1568px = 1.0x for 300px top bar)
        if (showAmbient) {
            val s = (rootW / 1568f).coerceIn(0.45f, 1.5f)
            fun px(v: Float): Int = (v * s).toInt().coerceAtLeast(1)

            musicSource?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 22f * s)
            musicTitle?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 52f * s)
            musicArtist?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30f * s)

            envWeatherIcon?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 48f * s)
            envWeatherTemp?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 56f * s)
            envWeatherDesc?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30f * s)
            envHeading?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30f * s)
            envGeo?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 26f * s)
            envCompass?.let { c ->
                val clp = c.layoutParams
                val targetSize = px(72f)
                if (clp.width != targetSize || clp.height != targetSize) {
                    clp.width = targetSize
                    clp.height = targetSize
                    c.layoutParams = clp
                }
            }
            clockTime?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 64f * s)
            clockSub?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 28f * s)
            dateSolar?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 40f * s)
            dateLunar?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 28f * s)
            pureClockTime?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 104f * s)
            pureClockDate?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 44f * s)
            pureClockSub?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 26f * s)
            btnToggleCards?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 20f * s)

            pureClockSep?.let { sep ->
                val slp = sep.layoutParams
                val targetH = px(104f)
                if (slp.height != targetH) {
                    slp.height = targetH
                    sep.layoutParams = slp
                }
            }

            fun resizeBtn(btn: ImageButton?, sizePx: Int, padPx: Int) {
                btn ?: return
                val blp = btn.layoutParams
                if (blp.width != sizePx || blp.height != sizePx) {
                    blp.width = sizePx
                    blp.height = sizePx
                    btn.layoutParams = blp
                }
                btn.setPadding(padPx, padPx, padPx, padPx)
            }
            resizeBtn(btnPrev, px(78f), px(20f))
            resizeBtn(btnPlayPause, px(88f), px(22f))
            resizeBtn(btnNext, px(78f), px(20f))

        }
    }

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density

    private fun applyAspectFitTransform() {
        val view = textureView ?: return
        val viewW = view.width
        val viewH = view.height
        val targetW = bridge.videoWidth
        val targetH = bridge.videoHeight
        if (viewW <= 0 || viewH <= 0 || targetW <= 0 || targetH <= 0) return

        val key = "${viewW}x${viewH}_${targetW}x${targetH}"
        if (key == lastTransformKey) return
        lastTransformKey = key

        val viewRatio = viewW.toFloat() / viewH.toFloat()
        val videoRatio = targetW.toFloat() / targetH.toFloat()
        val scaleX: Float
        val scaleY: Float
        if (videoRatio > viewRatio) {
            // Cover the stage while ICCOA negotiates its measured canvas ratio;
            // this avoids large black bands above and below on the tall panel.
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            // Taller stream: cover the stage and crop the top/bottom edges.
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
        val dispW = viewW * scaleX
        val dispH = viewH * scaleY
        val dx = (viewW - dispW) * 0.5f
        val dy = (viewH - dispH) * 0.5f

        videoDisplayLeft = dx
        videoDisplayTop = dy
        videoDisplayW = dispW
        videoDisplayH = dispH

        val matrix = android.graphics.Matrix().apply {
            setScale(scaleX, scaleY, viewW * 0.5f, viewH * 0.5f)
        }
        view.setTransform(matrix)
    }

    private fun forwardTouch(event: MotionEvent): Boolean {
        val view = textureView ?: return false
        val viewW = view.width
        val viewH = view.height
        if (viewW <= 0 || viewH <= 0) return false
        val targetW = bridge.videoWidth
        val targetH = bridge.videoHeight
        if (targetW <= 0 || targetH <= 0) return false

        applyAspectFitTransform()
        val dispW = if (videoDisplayW > 1f) videoDisplayW else viewW.toFloat()
        val dispH = if (videoDisplayH > 1f) videoDisplayH else viewH.toFloat()
        val dispL = videoDisplayLeft
        val dispT = videoDisplayTop

        val count = event.pointerCount
        if (count <= 0) return false
        val ids = IntArray(count)
        val xs = IntArray(count)
        val ys = IntArray(count)
        val sx = targetW.toFloat() / dispW
        val sy = targetH.toFloat() / dispH
        for (i in 0 until count) {
            ids[i] = event.getPointerId(i)
            xs[i] = ((event.getX(i) - dispL) * sx).toInt().coerceIn(0, targetW - 1)
            ys[i] = ((event.getY(i) - dispT) * sy).toInt().coerceIn(0, targetH - 1)
        }
        val sent = bridge.sendTouch(event.action, ids, xs, ys)
        if (!sent && event.actionMasked == MotionEvent.ACTION_DOWN) {
            AppLog.w("ICCOA projection: touch channel not ready (encryption/negotiation still settling)")
        }
        return sent
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ambientLocked = false
    }

    override fun onStart() {
        super.onStart()
        isForeground = true
        if (!isNightReceiverRegistered) {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                nightModeReceiver,
                android.content.IntentFilter(com.andrerinas.openheadunit.aap.AapService.ACTION_NIGHT_MODE_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            isNightReceiverRegistered = true
        }
        uiHandler.removeCallbacks(ticker)
        uiHandler.post(ticker)
    }

    override fun onStop() {
        isForeground = false
        if (isNightReceiverRegistered) {
            try { unregisterReceiver(nightModeReceiver) } catch (_: Throwable) {}
            isNightReceiverRegistered = false
        }
        uiHandler.removeCallbacks(ticker)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemUiMode()
    }

    private var carGpsListener: android.location.LocationListener? = null

    private fun startCarGpsForwarding() {
        if (carGpsListener != null) return
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return
            val bridge = App.provide(this).icocaBridge
            val listener = android.location.LocationListener { loc ->
                bridge.sendGpsLocation(loc)
                updateEnvGeo(loc)
            }
            carGpsListener = listener
            if (lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 1000L, 1f, listener)
            }
            lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)?.let {
                bridge.sendGpsLocation(it)
                updateEnvGeo(it)
            }
            AppLog.i("ICCOA: car GPS forwarding started (1Hz -> phone)")
        } catch (t: Throwable) {
            AppLog.w("ICCOA: car GPS forwarding unavailable: ${t.message}")
        }
    }

    private fun stopCarGpsForwarding() {
        val l = carGpsListener ?: return
        carGpsListener = null
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
            lm?.removeUpdates(l)
        } catch (_: Throwable) {
        }
    }

    private var lastEnvWeatherFetchMs: Long = 0L

    private fun updateEnvGeo(loc: android.location.Location) {
        val dirs = arrayOf("正北", "东北", "正东", "东南", "正南", "西南", "正西", "西北")
        if (loc.hasBearing()) {
            val deg = ((Math.round(loc.bearing) % 360) + 360) % 360
            val dir = dirs[((Math.round(loc.bearing / 45f) % 8) + 8) % 8]
            envCompass?.setBearing(loc.bearing)
            envHeading?.text = String.format(Locale.US, "%s · %03d°", dir, deg)
        } else {
            envHeading?.text = "定位中"
        }
        val alt = if (loc.hasAltitude()) "${Math.round(loc.altitude)} m" else "-- m"
        envGeo?.text = "● ▲ $alt"
    }

    private fun refreshEnvWeatherIfNeeded() {
        val prefs = getSharedPreferences("icoca_ui", MODE_PRIVATE)
        val cachedTemp = prefs.getString("weather_temp", null)
        val cachedDesc = prefs.getString("weather_desc", null)
        val cachedIcon = prefs.getString("weather_icon", null)
        if (cachedTemp != null && cachedDesc != null && cachedIcon != null) {
            envWeatherTemp?.text = cachedTemp
            envWeatherDesc?.text = cachedDesc
            envWeatherIcon?.text = cachedIcon
        }
        val now = System.currentTimeMillis()
        if (now - lastEnvWeatherFetchMs < 15 * 60 * 1000L) return
        lastEnvWeatherFetchMs = now

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                var lat = 29.5630
                var lon = 106.5516
                try {
                    val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                    val loc = lm?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                        ?: lm?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                    if (loc != null) {
                        lat = loc.latitude
                        lon = loc.longitude
                    }
                } catch (_: Throwable) {
                }
                val url = java.net.URL(
                    String.format(
                        Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code&timezone=auto",
                        lat,
                        lon,
                    ),
                )
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val cur = org.json.JSONObject(body).optJSONObject("current") ?: return@launch
                val tempText = "${Math.round(cur.optDouble("temperature_2m", 20.0)).toInt()}°"
                val (icon, desc) = when (cur.optInt("weather_code", 0)) {
                    0 -> "☀" to "晴"
                    1, 2 -> "⛅" to "多云"
                    3 -> "☁" to "阴"
                    45, 48 -> "🌫" to "雾"
                    51, 53, 55, 56, 57 -> "🌦" to "毛毛雨"
                    61, 63, 65, 66, 67, 80, 81, 82 -> "🌧" to "小雨"
                    71, 73, 75, 77, 85, 86 -> "❄" to "雪"
                    95, 96, 99 -> "⛈" to "雷阵雨"
                    else -> "⛅" to "多云"
                }
                prefs.edit()
                    .putString("weather_temp", tempText)
                    .putString("weather_desc", desc)
                    .putString("weather_icon", icon)
                    .apply()
                withContext(Dispatchers.Main) {
                    envWeatherIcon?.text = icon
                    envWeatherTemp?.text = tempText
                    envWeatherDesc?.text = desc
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                AppLog.i("ICCOA projection: steering PLAY_PAUSE -> toggle")
                btnPlayPause?.performClick()
            }
            return true
        }
        val ucarKey = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> UCarCommon.KeyCodeType.KEY_CODE_MEDIA_NEXT
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PREVIOUS
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PLAY
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PAUSE
            else -> null
        }
        if (ucarKey != null) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                AppLog.i("ICCOA projection: steering keyCode=${event.keyCode} -> $ucarKey")
                App.provide(this).icocaBridge.sendMediaKey(ucarKey)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        if (com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) {
            betaChrome?.onResume()
            hideTopStatusBarForBeta()
            startCarGpsForwarding()
            return
        }
        ambientDrawable.startDrift()
        musicParticleWave?.startAnimation()
        envParticleWave?.startAnimation()
        clockParticleWave?.startAnimation()
        startCarGpsForwarding()
        refreshEnvWeatherIfNeeded()
    }

    override fun onPause() {
        super.onPause()
        pendingRenegotiateRunnable?.let { uiHandler.removeCallbacks(it) }
        pendingRenegotiateRunnable = null
        if (com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) {
            betaChrome?.onPause()
            stopCarGpsForwarding()
            return
        }
        ambientDrawable.pauseDrift()
        musicParticleWave?.stopAnimation()
        envParticleWave?.stopAnimation()
        clockParticleWave?.stopAnimation()
        stopCarGpsForwarding()
    }

    override fun onDestroy() {
        pendingRenegotiateRunnable?.let { uiHandler.removeCallbacks(it) }
        pendingRenegotiateRunnable = null
        betaChrome?.release()
        betaChrome = null
        ambientDrawable.release()
        uiHandler.removeCallbacks(ticker)
        bridge.onSurfaceDestroyed()
        activeSurface?.release()
        activeSurface = null
        try { savedSurfaceTexture?.release() } catch (_: Throwable) {}
        savedSurfaceTexture = null
        super.onDestroy()
    }

    private fun setupBetaCarPlayChrome() {
        val proj = projectionContainer ?: return
        val oldParent = proj.parent as? ViewGroup ?: return
        oldParent.removeView(proj)

        topZone?.visibility = View.GONE
        bottomSpacer?.visibility = View.GONE
        seamTop?.visibility = View.GONE
        seamBot?.visibility = View.GONE

        val hostRoot = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.parseColor("#080A0F"))
        }
        val stage = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.BLACK)
        }
        stage.addView(
            proj,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        hostRoot.addView(stage)

        hideTopStatusBarForBeta()
        val betaTelemetry: VehicleTelemetryProvider = NetaMadeTelemetryClient(this)
        val cockpitBridge = object : NetaCockpitHostBridge {
            override val config = NetaCockpitHostConfig(
                minimalistNoCoverMusicCard = true,
                enableBottomDockColorSampling = true,
                enableTelemetryTopBar = true,
            )
            override val telemetryProvider: VehicleTelemetryProvider = betaTelemetry
            override fun observeMusic(listener: (CockpitMusicSnapshot) -> Unit): () -> Unit {
                betaMusicListeners.add(listener)
                try { listener(latestBetaMusic) } catch (_: Throwable) {}
                return { betaMusicListeners.remove(listener) }
            }
            override fun onMediaAction(action: CockpitMediaAction) {
                when (action) {
                    CockpitMediaAction.PREVIOUS ->
                        bridge.sendMediaKey(UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PREVIOUS)
                    CockpitMediaAction.NEXT ->
                        bridge.sendMediaKey(UCarCommon.KeyCodeType.KEY_CODE_MEDIA_NEXT)
                    CockpitMediaAction.PLAY_PAUSE -> {
                        val key = if (localPlaying) {
                            UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PAUSE
                        } else {
                            UCarCommon.KeyCodeType.KEY_CODE_MEDIA_PLAY
                        }
                        bridge.sendMediaKey(key)
                        localPlaying = !localPlaying
                    }
                }
            }
            override fun onRequestVoiceAssistant() {
                try {
                    val vrKey = UCarCommon.KeyCodeType.values().firstOrNull {
                        val n = it.toString()
                        n.contains("VR", ignoreCase = true) || n.contains("VOICE", ignoreCase = true)
                    }
                    if (vrKey != null) bridge.sendMediaKey(vrKey)
                } catch (_: Throwable) {
                    AppLog.w("ICCOA Beta: voice assist key not supported")
                }
            }
        }
        val chrome = NetaSAmbientChrome(
            context = this,
            bridge = cockpitBridge,
        )
        hostRoot.background = chrome.ambientDrawable
        hostRoot.addView(chrome.topZone)
        hostRoot.addView(chrome.bottomSpacer)
        hostRoot.addView(chrome.videoFrameStroke)
        chrome.attachMusicObserver()
        val sysNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        chrome.setCarNightMode(sysNight)
        chrome.setTheme(!sysNight)

        betaChrome = chrome
        betaVideoStage = stage
        rootView = hostRoot
        setContentView(hostRoot)
        hostRoot.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (v.width > 0 && v.height > 0) {
                chrome.applySplitLayout(v.width, v.height, stage)
                scheduleSmartRenegotiate(v.width, v.height)
            }
        }
    }

    private fun hideTopStatusBarForBeta() {
        if (!com.andrerinas.openheadunit.BuildConfig.NETAS_BETA_CHROME) return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { ic ->
                ic.hide(android.view.WindowInsets.Type.statusBars())
                ic.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_FULLSCREEN
        }
    }

    private fun scheduleSmartRenegotiate(rootW: Int, rootH: Int) {
        // Never tear down an active session while occluded/backgrounded (e.g. reverse camera)
        if (!isForeground || isFinishing || isDestroyed) {
            pendingRenegotiateRunnable?.let { uiHandler.removeCallbacks(it) }
            pendingRenegotiateRunnable = null
            return
        }
        val target = NetaSAmbientLayoutMath.negotiatedVideoSize(rootW, rootH, true) ?: return
        val curW = bridge.videoWidth
        val curH = bridge.videoHeight
        if (curW <= 0 || curH <= 0) return

        val curRatio = curW.toFloat() / curH.toFloat()
        val targetRatio = target.first.toFloat() / target.second.toFloat()
        val ratioDiff = kotlin.math.abs(curRatio - targetRatio) / curRatio.coerceAtLeast(0.1f)
        val widthDiff = kotlin.math.abs(target.first - curW).toFloat() / curW.coerceAtLeast(1)
        val heightDiff = kotlin.math.abs(target.second - curH).toFloat() / curH.coerceAtLeast(1)

        // Renegotiate on framing or stage-size changes; ratio-only checks miss resolutions
        // that change substantially while keeping the same portrait/split aspect ratio.
        if (ratioDiff <= 0.08f && widthDiff <= 0.12f && heightDiff <= 0.12f) {
            pendingRenegotiateRunnable?.let { uiHandler.removeCallbacks(it) }
            pendingRenegotiateRunnable = null
            pendingRenegotiateTarget = null
            lastRequestedRenegotiateTarget = null
            return
        }

        // Surface updates happen every frame. Do not keep restarting the debounce
        // timer or renegotiate the same target while the phone responds.
        if (target == pendingRenegotiateTarget || target == lastRequestedRenegotiateTarget) return

        pendingRenegotiateRunnable?.let { uiHandler.removeCallbacks(it) }
        pendingRenegotiateTarget = target
        val r = Runnable {
            pendingRenegotiateRunnable = null
            pendingRenegotiateTarget = null
            if (isForeground && !isFinishing && !isDestroyed) {
                AppLog.i("ICCOA Beta: 窗口尺寸/比例变化 (${curW}x${curH} -> ${target.first}x${target.second})，触发平滑重协商")
                lastRequestedRenegotiateTarget = target
                bridge.setScreenSize(target.first, target.second)
                bridge.start()
            }
        }
        pendingRenegotiateRunnable = r
        uiHandler.postDelayed(r, 2500L)
    }

    private fun applySystemUiMode() {
        // Keep Neta S's own top status bar and bottom navigation/HVAC bar visible
    }

    companion object {
        private const val MODE_DUAL = 0
        private const val MODE_CLOCK = 1
        private const val MODE_HIDDEN = 2

        @Volatile
        var isForeground: Boolean = false
            private set

        fun intent(context: Context): Intent = Intent(context, IcocaProjectionActivity::class.java)
    }
}
