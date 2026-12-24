package com.example.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.assistant.VoiceAssistantUiState
import com.example.audio.AudioPlaybackState
import com.example.data.BunnyPreferences
import com.example.data.BunnyServiceGraph
import com.example.model.AppTab
import com.example.model.SiteShortcut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class BunnyAssistantOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var graph: BunnyServiceGraph
    private lateinit var windowManager: WindowManager
    private lateinit var overlayRoot: LinearLayout
    private lateinit var lyricColumn: LinearLayout
    private lateinit var mainLyricText: TextView
    private lateinit var nextLyricText: TextView
    private lateinit var bubbleView: UnifiedBubbleCanvasView

    private var menuRoot: LinearLayout? = null
    private var menuLayoutParams: WindowManager.LayoutParams? = null
    private lateinit var bubbleLayoutParams: WindowManager.LayoutParams

    private var voiceIslandRoot: LinearLayout? = null
    private var voiceIslandBg: GradientDrawable? = null
    private var voiceIslandTitle: TextView? = null
    private var voiceIslandSubtitle: TextView? = null
    private var voiceIslandWaveView: DynamicIslandWaveView? = null
    private var voiceIslandLayoutParams: WindowManager.LayoutParams? = null
    private var voiceIslandBuilt = false
    private var isVoiceIslandVisible = false

    private val handler = Handler(Looper.getMainLooper())
    private var spinAngleDeg = 0f
    private var animTimeMs = 0L
    private var islandAnimTimeMs = 0L
    private val spinRunnable = object : Runnable {
        override fun run() {
            val playback = graph.audioPlayer.state.value
            if (overlayViewsBuilt && playback.currentTrack != null && overlayRoot.visibility == View.VISIBLE) {
                animTimeMs += 40L
                if (playback.isPlaying) {
                    spinAngleDeg = (spinAngleDeg + 2.8f) % 360f
                }
                bubbleView.rotationAngle = spinAngleDeg
                bubbleView.arrowPhase = (animTimeMs % 1450L) / 1450f
                bubbleView.rockPhase = (animTimeMs % 1960L) / 1960f
                bubbleView.invalidate()
            }
            val island = voiceIslandRoot
            if (voiceIslandBuilt && island != null && island.visibility == View.VISIBLE) {
                islandAnimTimeMs += 40L
                val pulseFrac = 0.5f - 0.5f * cos((islandAnimTimeMs % 1800L) / 1800.0 * 2.0 * PI).toFloat()
                val borderAlpha = ((0.55f + 0.45f * pulseFrac) * 255f).roundToInt().coerceIn(140, 255)
                val isRejected = latestVoiceState.isVerifyingSpeaker && !latestVoiceState.isAwaitingCommand && (
                    latestVoiceState.statusBadge.contains("ditolak", ignoreCase = true) ||
                        latestVoiceState.statusBadge.contains("bukan pemilik", ignoreCase = true) ||
                        latestVoiceState.statusBadge.contains("tidak terdengar", ignoreCase = true)
                    )
                val isVerifying = latestVoiceState.isVerifyingSpeaker && !latestVoiceState.isAwaitingCommand && !isRejected
                val strokeColor = when {
                    isRejected -> Color.argb(borderAlpha, 0xFF, 0x5A, 0x5F)
                    isVerifying -> Color.argb(borderAlpha, 0xFF, 0xB7, 0x4D)
                    else -> Color.argb(borderAlpha, 0x4C, 0x8D, 0xFF)
                }
                voiceIslandBg?.setStroke(dpF(1.2f), strokeColor)
                voiceIslandWaveView?.wavePhase = ((islandAnimTimeMs % 1100L) / 1100f) * (2f * PI.toFloat())
                voiceIslandWaveView?.invalidate()
            }
            handler.postDelayed(this, 40L)
        }
    }

    private var lastArtUrl: String? = null
    private var cachedArtBitmap: Bitmap? = null
    private var isLyricEnabled = true
    private var currentLyricScale = 0.85f
    private var currentBubbleScale = 1.00f
    private var isMenuVisible = false
    private var isBubbleOnLeft = false
    private var overlayViewsBuilt = false
    private var animLoopStarted = false
    private var latestVoiceState = VoiceAssistantUiState()

    private val screenWidthPx: Int
        get() = resources.displayMetrics.widthPixels.coerceAtLeast(1)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        graph = BunnyServiceGraph.get(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        startForegroundSafe()

        if (Settings.canDrawOverlays(this)) {
            buildVoiceIslandView()
            voiceIslandBuilt = true
            ensureAnimLoopStarted()
        }
        observeSharedState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundSafe()
        when (intent?.action) {
            ACTION_TOGGLE_PLAY -> graph.audioPlayer.togglePlayPause()
            ACTION_TRIGGER_VOICE -> graph.voiceAssistant.triggerOneShotCommand()
            ACTION_STOP_SERVICE -> {
                scope.launch {
                    graph.prefsRepo.setSystemOverlayEnabled(false)
                    graph.prefsRepo.setWakeWordEnabled(false)
                    graph.voiceAssistant.setWakeWordEnabled(false)
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val canIncludeMicFgs = hasMic && (
            graph.isAppForeground.value ||
                graph.voiceAssistant.state.value.wakeWordEnabled
            )
        val serviceTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var mask = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            if (canIncludeMicFgs) {
                mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            mask
        } else {
            0
        }
        val notification = buildNotification()
        val primaryOk = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceTypes)
            true
        }.getOrDefault(false)

        if (!primaryOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Syrion Asisten Overlay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Menjaga gelembung Syrion dan lirik tetap aktif di atas aplikasi lain"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val togglePlayIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BunnyAssistantOverlayService::class.java).setAction(ACTION_TOGGLE_PLAY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val triggerVoiceIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, BunnyAssistantOverlayService::class.java).setAction(ACTION_TRIGGER_VOICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BunnyAssistantOverlayService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val voiceState = graph.voiceAssistant.state.value
        val wakeText = when {
            voiceState.isMediaStandby && voiceState.voiceLockActive ->
                "Mode Video Aman (Terkunci) · Tahan Bubble untuk suara pemilik"
            voiceState.isMediaStandby -> "Mode Video Aman · Tahan Bubble untuk bicara ke Syrion"
            voiceState.wakeWordEnabled && voiceState.voiceLockActive ->
                "Kunci Suara aktif · Hanya suara pemilik yang diizinkan"
            voiceState.wakeWordEnabled -> "Ucapkan \"Hello Syrion\" atau tahan Bubble untuk bicara"
            else -> "Ketuk 1x menu, 2x Beranda, 3x Musik, tahan Bubble untuk bicara"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Syrion Assistant Aktif")
            .setContentText(wakeText)
            .setSmallIcon(R.drawable.ic_syrion_notif)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, "Bicara", triggerVoiceIntent)
            .addAction(0, "Putar/Jeda", togglePlayIntent)
            .addAction(0, "Matikan", stopIntent)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildOverlayViews() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        bubbleLayoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(8)
            y = dp(240)
        }

        overlayRoot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP or Gravity.END
            clipChildren = false
            clipToPadding = false
        }

        // Midnight Blue bordered Lyric Pill + secondary line
        lyricColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        mainLyricText = TextView(this).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            setOnClickListener {
                launchMainActivityTab(AppTab.NOW_PLAYING)
            }
        }

        nextLyricText = TextView(this).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#B4B8C4"))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            layoutParams = lp
            setOnClickListener {
                launchMainActivityTab(AppTab.NOW_PLAYING)
            }
        }

        applyLyricBoxScale(currentLyricScale)

        lyricColumn.addView(mainLyricText)
        lyricColumn.addView(nextLyricText)

        // Right: Unified Bubble (Syrion logo when idle, Spinning Vinyl + dotted arrow handle when song active)
        val initialHasTrack = graph.audioPlayer.state.value.currentTrack != null
        val initialBubbleW = dp(((if (initialHasTrack) 68f else 56f) * currentBubbleScale).roundToInt()).coerceAtLeast(dp(48))
        val initialBubbleH = dp(((if (initialHasTrack) 74f else 58f) * currentBubbleScale).roundToInt()).coerceAtLeast(dp(48))
        bubbleView = UnifiedBubbleCanvasView(this).apply {
            bubbleScale = currentBubbleScale
            layoutParams = LinearLayout.LayoutParams(initialBubbleW, initialBubbleH)
        }

        var downRawX = 0f
        var downRawY = 0f
        var initBubbleScreenLeft = 0
        var initParamY = 0
        var currentDragLeft = 0
        var isDragging = false
        var longPressTriggered = false
        var snapAnimator: ValueAnimator? = null
        var pendingTapRunnable: Runnable? = null
        var pendingLongPressRunnable: Runnable? = null
        var tapCount = 0
        val multiTapWindowMs = 260L
        val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong().coerceIn(420L, 650L)
        val loc = IntArray(2)

        bubbleView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    bubbleView.getLocationOnScreen(loc)
                    initBubbleScreenLeft = loc[0]
                    currentDragLeft = initBubbleScreenLeft
                    initParamY = bubbleLayoutParams.y
                    isDragging = false
                    longPressTriggered = false
                    pendingLongPressRunnable?.let { handler.removeCallbacks(it) }
                    val lpTask = Runnable {
                        if (!isDragging) {
                            longPressTriggered = true
                            pendingTapRunnable?.let { handler.removeCallbacks(it) }
                            tapCount = 0
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onSystemBubbleLongPress()
                        }
                    }
                    pendingLongPressRunnable = lpTask
                    handler.postDelayed(lpTask, longPressTimeoutMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && (abs(dx) > dp(6) || abs(dy) > dp(6))) {
                        isDragging = true
                        pendingLongPressRunnable?.let { handler.removeCallbacks(it) }
                        pendingTapRunnable?.let { handler.removeCallbacks(it) }
                        tapCount = 0
                        if (isMenuVisible) dismissQuickMenu(immediate = true)
                        // Collapse lyric pill and switch to absolute left coordinates once at drag start
                        lyricColumn.visibility = View.GONE
                        bubbleLayoutParams.gravity = Gravity.TOP or Gravity.START
                        bubbleLayoutParams.x = initBubbleScreenLeft
                        runCatching { windowManager.updateViewLayout(overlayRoot, bubbleLayoutParams) }
                    }
                    if (isDragging) {
                        val minFallback = dp((68f * currentBubbleScale).roundToInt()).coerceAtLeast(dp(48))
                        val bWidth = bubbleView.width.coerceAtLeast(minFallback)
                        val maxLeft = (screenWidthPx - bWidth).coerceAtLeast(0)
                        val targetLeft = (initBubbleScreenLeft + dx).roundToInt().coerceIn(0, maxLeft)
                        currentDragLeft = targetLeft
                        bubbleLayoutParams.x = targetLeft
                        bubbleLayoutParams.y = (initParamY + dy).roundToInt().coerceAtLeast(dp(36))
                        runCatching { windowManager.updateViewLayout(overlayRoot, bubbleLayoutParams) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pendingLongPressRunnable?.let { handler.removeCallbacks(it) }
                    if (!isDragging) {
                        if (event.actionMasked == MotionEvent.ACTION_UP && !longPressTriggered) {
                            pendingTapRunnable?.let { handler.removeCallbacks(it) }
                            tapCount++
                            if (tapCount >= 3) {
                                tapCount = 0
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                onSystemBubbleTripleTap()
                            } else {
                                val scheduledCount = tapCount
                                val tapTask = Runnable {
                                    tapCount = 0
                                    when (scheduledCount) {
                                        1 -> onSystemBubbleSingleTap()
                                        2 -> {
                                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            onSystemBubbleDoubleTap()
                                        }
                                    }
                                }
                                pendingTapRunnable = tapTask
                                handler.postDelayed(tapTask, multiTapWindowMs)
                            }
                        } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                            pendingTapRunnable?.let { handler.removeCallbacks(it) }
                            tapCount = 0
                        }
                    } else {
                        val minFallback = dp((68f * currentBubbleScale).roundToInt()).coerceAtLeast(dp(48))
                        val bWidth = bubbleView.width.coerceAtLeast(minFallback)
                        val maxLeft = (screenWidthPx - bWidth).coerceAtLeast(0)
                        val edgePad = dp(8)
                        val wantLeft = (currentDragLeft + bWidth / 2) < (screenWidthPx / 2)
                        val targetEdgeLeft = if (wantLeft) {
                            edgePad.coerceAtMost(maxLeft)
                        } else {
                            (maxLeft - edgePad).coerceAtLeast(0)
                        }
                        snapAnimator?.cancel()
                        snapAnimator = ValueAnimator.ofInt(currentDragLeft, targetEdgeLeft).apply {
                            duration = 190L
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { anim ->
                                bubbleLayoutParams.x = anim.animatedValue as Int
                                runCatching { windowManager.updateViewLayout(overlayRoot, bubbleLayoutParams) }
                            }
                            addListener(object : android.animation.AnimatorListenerAdapter() {
                                override fun onAnimationEnd(animation: android.animation.Animator) {
                                    applyBubbleSide(wantLeft)
                                    bubbleLayoutParams.x = edgePad
                                    runCatching { windowManager.updateViewLayout(overlayRoot, bubbleLayoutParams) }
                                    updateBubbleAndLyrics(graph.audioPlayer.state.value)
                                }
                            })
                            start()
                        }
                    }
                    isDragging = false
                    true
                }
                else -> false
            }
        }

        overlayRoot.addView(lyricColumn)
        overlayRoot.addView(bubbleView)
        applyBubbleSide(false)
        windowManager.addView(overlayRoot, bubbleLayoutParams)
    }

    private fun applyBubbleSide(left: Boolean) {
        isBubbleOnLeft = left
        bubbleLayoutParams.gravity = Gravity.TOP or (if (left) Gravity.START else Gravity.END)
        overlayRoot.gravity = Gravity.TOP or (if (left) Gravity.START else Gravity.END)
        lyricColumn.gravity = if (left) Gravity.START else Gravity.END
        lyricColumn.setPadding(0, dp(4), 0, 0)
        val innerGapDp = if (graph.audioPlayer.state.value.currentTrack != null) dp(2) else dp(-6)
        (lyricColumn.layoutParams as? LinearLayout.LayoutParams)?.let { colLp ->
            colLp.marginStart = if (left) innerGapDp else dp(8)
            colLp.marginEnd = if (left) dp(8) else innerGapDp
            lyricColumn.layoutParams = colLp
        }
        val nextLp = nextLyricText.layoutParams as? LinearLayout.LayoutParams
        val s = currentLyricScale.coerceIn(0.70f, 1.35f)
        if (nextLp != null) {
            nextLp.marginStart = if (left) dp((6f * s).roundToInt()) else 0
            nextLp.marginEnd = if (left) 0 else dp((6f * s).roundToInt())
            nextLyricText.layoutParams = nextLp
        }
        applyLyricBoxScale(s)
        bubbleView.isBubbleOnLeft = left
        bubbleView.invalidate()

        overlayRoot.removeAllViews()
        if (left) {
            overlayRoot.addView(bubbleView)
            overlayRoot.addView(lyricColumn)
        } else {
            overlayRoot.addView(lyricColumn)
            overlayRoot.addView(bubbleView)
        }
    }

    private fun applyLyricBoxScale(scale: Float) {
        val s = scale.coerceIn(0.70f, 1.35f)
        currentLyricScale = s

        val safeMaxPx = (screenWidthPx - dp(108)).coerceAtLeast(dp(140))
        mainLyricText.textSize = 11.5f * s
        val mainHPad = dp((13f * s).roundToInt())
        val mainVertPad = dp((6.5f * s).roundToInt())
        mainLyricText.setPadding(mainHPad, mainVertPad, mainHPad, mainVertPad)
        mainLyricText.maxWidth = minOf(dp((188f * s).roundToInt()), safeMaxPx)
        mainLyricText.background = GradientDrawable().apply {
            setColor(Color.parseColor("#F2020307"))
            cornerRadius = dp((14f * s).roundToInt()).toFloat()
            setStroke(dp(1), Color.parseColor("#244394"))
        }

        nextLyricText.textSize = 9.5f * s
        val nextHPad = dp((10f * s).roundToInt())
        val nextVPad = dp((4f * s).roundToInt())
        nextLyricText.setPadding(nextHPad, nextVPad, nextHPad, nextVPad)
        nextLyricText.maxWidth = minOf(dp((158f * s).roundToInt()), (safeMaxPx - dp(12)).coerceAtLeast(dp(120)))
        nextLyricText.background = GradientDrawable().apply {
            setColor(Color.parseColor("#EB04060B"))
            cornerRadius = dp((12f * s).roundToInt()).toFloat()
            setStroke(dp(1), Color.parseColor("#141B2E"))
        }
        (nextLyricText.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.topMargin = dp((4.5f * s).roundToInt())
            lp.marginStart = if (isBubbleOnLeft) dp((6f * s).roundToInt()) else 0
            lp.marginEnd = if (isBubbleOnLeft) 0 else dp((6f * s).roundToInt())
            nextLyricText.layoutParams = lp
        }
    }

    private fun applyBubbleScale(scale: Float) {
        val s = scale.coerceIn(BunnyPreferences.MIN_BUBBLE_SCALE, BunnyPreferences.MAX_BUBBLE_SCALE)
        currentBubbleScale = s
        if (!overlayViewsBuilt) return
        val hasActive = graph.audioPlayer.state.value.currentTrack != null
        val wPx = dp(((if (hasActive) 68f else 56f) * s).roundToInt()).coerceAtLeast(dp(48))
        val hPx = dp(((if (hasActive) 74f else 58f) * s).roundToInt()).coerceAtLeast(dp(48))
        bubbleView.bubbleScale = s
        bubbleView.layoutParams = LinearLayout.LayoutParams(wPx, hPx)
        bubbleView.requestLayout()
        bubbleView.invalidate()
        runCatching { windowManager.updateViewLayout(overlayRoot, bubbleLayoutParams) }
    }

    private fun ensureAnimLoopStarted() {
        if (!animLoopStarted) {
            animLoopStarted = true
            handler.post(spinRunnable)
        }
    }

    private fun statusBarHeightPx(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else dp(28)
    }

    private fun buildVoiceIslandView() {
        if (voiceIslandBuilt) return
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = statusBarHeightPx() + dp(6)
        }

        val bgDrawable = GradientDrawable().apply {
            setColor(Color.parseColor("#FA03050A"))
            cornerRadius = dp(28).toFloat()
            setStroke(dpF(1.2f), Color.parseColor("#CC4C8DFF"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bgDrawable
            elevation = dp(14).toFloat()
            minimumWidth = dp(216).coerceAtMost((screenWidthPx - dp(32)).coerceAtLeast(dp(180)))
            setPadding(dp(13), dp(8), dp(13), dp(8))
            visibility = View.GONE
            setOnClickListener {
                launchMainActivityTab(AppTab.CHAT_AI)
            }
        }

        val iconView = DynamicIslandIconView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        }

        val textMaxW = (minOf(dp(336), screenWidthPx - dp(32)) - dp(86)).coerceAtLeast(dp(120))
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(10)
                marginEnd = dp(10)
            }
        }

        val titleView = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = textMaxW
        }

        val subtitleView = TextView(this).apply {
            textSize = 10.5f
            setTextColor(Color.parseColor("#848C9E"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = textMaxW
            visibility = View.GONE
        }

        textCol.addView(titleView)
        textCol.addView(subtitleView)

        val waveView = DynamicIslandWaveView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                marginEnd = dp(2)
            }
        }

        root.addView(iconView)
        root.addView(textCol)
        root.addView(waveView)

        voiceIslandRoot = root
        voiceIslandBg = bgDrawable
        voiceIslandTitle = titleView
        voiceIslandSubtitle = subtitleView
        voiceIslandWaveView = waveView
        voiceIslandLayoutParams = params
        runCatching { windowManager.addView(root, params) }
    }

    private fun updateVoiceIsland(voiceState: VoiceAssistantUiState, allowDisplay: Boolean) {
        if (!voiceIslandBuilt) return
        val root = voiceIslandRoot ?: return
        val shouldShow = allowDisplay && (voiceState.isAwaitingCommand || voiceState.isVerifyingSpeaker)

        if (shouldShow) {
            voiceIslandTitle?.text = voiceState.statusBadge.ifBlank {
                if (voiceState.isVerifyingSpeaker) "Memverifikasi suara pemilik..."
                else "Syrion aktif · Katakan perintah..."
            }
            val heard = voiceState.lastHeardText.trim()
            voiceIslandSubtitle?.apply {
                if (heard.isNotBlank()) {
                    text = heard
                    visibility = View.VISIBLE
                } else {
                    visibility = View.GONE
                }
            }
            if (!isVoiceIslandVisible) {
                isVoiceIslandVisible = true
                root.animate().cancel()
                root.visibility = View.VISIBLE
                root.alpha = 0f
                root.scaleX = 0.84f
                root.scaleY = 0.84f
                root.translationY = -dp(12).toFloat()
                root.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(210L)
                    .setInterpolator(OvershootInterpolator(0.8f))
                    .start()
            }
        } else if (isVoiceIslandVisible) {
            isVoiceIslandVisible = false
            root.animate().cancel()
            root.animate()
                .alpha(0f)
                .scaleX(0.86f)
                .scaleY(0.86f)
                .translationY(-dp(8).toFloat())
                .setDuration(150L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (!isVoiceIslandVisible) {
                        root.visibility = View.GONE
                    }
                }
                .start()
        }
    }

    private fun observeSharedState() {
        scope.launch {
            var lastWakePref: Boolean? = null
            var lastWakeMode: com.example.data.VoiceWakeMode? = null
            var lastVoiceLockEnabled: Boolean? = null
            var lastVoiceStrictness: com.example.assistant.VoiceLockStrictness? = null
            var lastOperational: Boolean? = null
            combine(
                graph.audioPlayer.state,
                graph.prefsRepo.preferencesFlow,
                graph.isAppForeground,
                graph.voiceAssistant.state,
                graph.speakerVerifier.modelState,
                graph.speakerVerifier.ownerProfile
            ) { tuple ->
                tuple
            }.collect { tuple ->
                val playback = tuple[0] as AudioPlaybackState
                val prefs = tuple[1] as BunnyPreferences
                val isForeground = tuple[2] as Boolean
                val voiceState = tuple[3] as VoiceAssistantUiState
                latestVoiceState = voiceState

                val operational = graph.speakerVerifier.isVerificationOperational()
                if (lastVoiceLockEnabled != prefs.voiceLockEnabled ||
                    lastVoiceStrictness != prefs.voiceLockStrictness ||
                    lastOperational != operational
                ) {
                    lastVoiceLockEnabled = prefs.voiceLockEnabled
                    lastVoiceStrictness = prefs.voiceLockStrictness
                    lastOperational = operational
                    graph.voiceAssistant.setVoiceLockConfig(
                        prefs.voiceLockEnabled,
                        com.example.assistant.VoiceLockStrictness.BALANCED
                    )
                }

                if (lastWakeMode != prefs.voiceWakeMode) {
                    lastWakeMode = prefs.voiceWakeMode
                    graph.voiceAssistant.setVoiceWakeMode(prefs.voiceWakeMode)
                }

                if (lastWakePref != prefs.wakeWordEnabled) {
                    lastWakePref = prefs.wakeWordEnabled
                    graph.voiceAssistant.setWakeWordEnabled(prefs.wakeWordEnabled)
                    startForegroundSafe()
                    val nm = getSystemService(NotificationManager::class.java)
                    nm?.notify(NOTIFICATION_ID, buildNotification())
                }

                val canOverlay = Settings.canDrawOverlays(this@BunnyAssistantOverlayService)
                val needOverlay = prefs.systemOverlayEnabled && prefs.overlayEnabled && canOverlay
                val needWake = prefs.wakeWordEnabled && graph.voiceAssistant.hasRecordPermission()

                if (!needOverlay && !needWake) {
                    stopSelf()
                    return@collect
                }

                if (canOverlay && !voiceIslandBuilt) {
                    buildVoiceIslandView()
                    voiceIslandBuilt = true
                    ensureAnimLoopStarted()
                }

                if (needOverlay && !overlayViewsBuilt) {
                    buildOverlayViews()
                    overlayViewsBuilt = true
                    ensureAnimLoopStarted()
                }

                updateVoiceIsland(voiceState, allowDisplay = canOverlay && !isForeground)

                if (!overlayViewsBuilt) return@collect

                isLyricEnabled = prefs.lyricBubbleEnabled
                if (abs(currentLyricScale - prefs.lyricScale) > 0.005f) {
                    applyLyricBoxScale(prefs.lyricScale)
                }
                if (abs(currentBubbleScale - prefs.bubbleScale) > 0.005f) {
                    applyBubbleScale(prefs.bubbleScale)
                }

                // Hide single floating bubble when app is in foreground OR when quick menu is expanded OR when system overlay is turned off
                val targetVis = if (!needOverlay || isForeground || isMenuVisible) View.GONE else View.VISIBLE
                if (overlayRoot.visibility != targetVis) {
                    overlayRoot.visibility = targetVis
                    if ((isForeground || !needOverlay) && isMenuVisible) dismissQuickMenu(immediate = true)
                }

                updateBubbleAndLyrics(playback)
            }
        }
    }

    private fun updateBubbleAndLyrics(playback: AudioPlaybackState) {
        if (!overlayViewsBuilt) return
        val track = playback.currentTrack
        bubbleView.hasTrack = track != null
        bubbleView.isPlaying = playback.isPlaying

        if (track != null && track.artworkUrl.isNotBlank() && track.artworkUrl != lastArtUrl) {
            lastArtUrl = track.artworkUrl
            scope.launch(Dispatchers.IO) {
                val bmp = runCatching {
                    URL(track.artworkUrl).openStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                withContext(Dispatchers.Main) {
                    cachedArtBitmap = bmp
                    bubbleView.albumArt = bmp
                    bubbleView.invalidate()
                }
            }
        } else if (track == null) {
            lastArtUrl = null
            cachedArtBitmap = null
            bubbleView.albumArt = null
        }

        val targetW = dp(((if (track != null) 68f else 56f) * currentBubbleScale).roundToInt()).coerceAtLeast(dp(48))
        val targetH = dp(((if (track != null) 74f else 58f) * currentBubbleScale).roundToInt()).coerceAtLeast(dp(48))
        val curLp = bubbleView.layoutParams
        if (curLp != null && (curLp.width != targetW || curLp.height != targetH)) {
            curLp.width = targetW
            curLp.height = targetH
            bubbleView.layoutParams = curLp
        }
        (lyricColumn.layoutParams as? LinearLayout.LayoutParams)?.let { colLp ->
            val innerGap = if (track != null) dp(2) else dp(-6)
            val newStart = if (isBubbleOnLeft) innerGap else dp(8)
            val newEnd = if (isBubbleOnLeft) dp(8) else innerGap
            if (colLp.marginStart != newStart || colLp.marginEnd != newEnd) {
                colLp.marginStart = newStart
                colLp.marginEnd = newEnd
                lyricColumn.layoutParams = colLp
            }
        }

        if (track != null && isLyricEnabled && !isMenuVisible) {
            lyricColumn.visibility = View.VISIBLE
            val line = playback.currentLyric.ifBlank { track.title }
            val next = playback.nextLyric.ifBlank { track.artist }

            val words = line.split(" ").filter { it.isNotBlank() }
            val split = if (words.size <= 1) words.size else (words.size * playback.currentLyricProgress).roundToInt().coerceIn(1, words.size)
            val ssb = SpannableStringBuilder()
            val sungPart = words.take(split).joinToString(" ")
            val restPart = words.drop(split).joinToString(" ")
            ssb.append(sungPart)
            ssb.setSpan(StyleSpan(Typeface.BOLD), 0, sungPart.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ssb.setSpan(ForegroundColorSpan(Color.WHITE), 0, sungPart.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (restPart.isNotBlank()) {
                val start = ssb.length
                ssb.append(" ").append(restPart)
                ssb.setSpan(ForegroundColorSpan(Color.parseColor("#8E8E98")), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            mainLyricText.text = ssb
            nextLyricText.text = next
            nextLyricText.visibility = if (next.isBlank()) View.GONE else View.VISIBLE
        } else {
            lyricColumn.visibility = View.GONE
        }

        bubbleView.invalidate()
    }

    private fun toggleLyricPreference() {
        scope.launch {
            graph.prefsRepo.setLyricBubbleEnabled(!isLyricEnabled)
        }
    }

    private fun onSystemBubbleSingleTap() {
        if (graph.audioPlayer.state.value.currentTrack != null) {
            graph.audioPlayer.togglePlayPause()
        } else {
            toggleQuickMenu()
        }
    }

    private fun onSystemBubbleDoubleTap() {
        if (graph.audioPlayer.state.value.currentTrack != null) {
            toggleLyricPreference()
        } else {
            launchMainActivityTab(AppTab.HOME)
        }
    }

    private fun onSystemBubbleTripleTap() {
        if (graph.audioPlayer.state.value.currentTrack != null) {
            toggleQuickMenu()
        } else {
            launchMainActivityTab(AppTab.ONLINE_MUSIK)
        }
    }

    private fun onSystemBubbleLongPress() {
        if (graph.voiceAssistant.hasRecordPermission()) {
            graph.voiceAssistant.triggerOneShotCommand()
        } else {
            launchMainActivityTab(AppTab.SETTINGS)
        }
    }

    private fun toggleQuickMenu() {
        if (isMenuVisible) {
            dismissQuickMenu()
            return
        }
        isMenuVisible = true
        lyricColumn.visibility = View.GONE
        // Hide the single floating bubble while the menu is open so there is never a duplicate bubble
        overlayRoot.visibility = View.GONE

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (isBubbleOnLeft) Gravity.START else Gravity.END)
            x = bubbleLayoutParams.x.coerceAtLeast(dp(8))
            y = (bubbleLayoutParams.y - dp(110)).coerceAtLeast(dp(42))
        }

        val bubbleSites = graph.cookieVault.sites.value.filter { it.showInBubble }
        val splitIndex = (bubbleSites.size + 1) / 2
        val topSites = bubbleSites.take(splitIndex)
        val bottomSites = bubbleSites.drop(splitIndex)

        val container = RailMenuContainerLayout(
            context = this,
            slopPx = dp(8).toFloat(),
            onSlideReleaseSite = { site ->
                dismissQuickMenu(immediate = true)
                graph.pendingExternalSite.value = site
                launchMainActivityTab(AppTab.BROWSER)
            },
            onOutsideTouch = {
                dismissQuickMenu()
            }
        ).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isBubbleOnLeft) Gravity.START else Gravity.END
            alpha = 0f
            scaleX = 0.72f
            scaleY = 0.72f
        }

        // Top bubble apps (configurable in Syrion)
        topSites.forEach { site ->
            container.addSiteRow(makeMonochromeRailRow(site, container))
        }

        // Center Hub: clean Vinyl Disc when track active, or Syrion Logo when idle (no extra music bar)
        val playback = graph.audioPlayer.state.value
        val isTrackActive = playback.currentTrack != null
        val hubSizePx = dp(((if (isTrackActive) 56f else 58f) * currentBubbleScale).roundToInt()).coerceAtLeast(dp(48))
        val centerHub = UnifiedBubbleCanvasView(this).apply {
            hasTrack = isTrackActive
            showDottedHandle = false
            isMenuCenterHub = true
            isPlaying = playback.isPlaying
            bubbleScale = currentBubbleScale
            rotationAngle = spinAngleDeg
            arrowPhase = (animTimeMs % 1450L) / 1450f
            rockPhase = (animTimeMs % 1960L) / 1960f
            albumArt = cachedArtBitmap
            isBubbleOnLeft = this@BunnyAssistantOverlayService.isBubbleOnLeft
            layoutParams = LinearLayout.LayoutParams(hubSizePx, hubSizePx).apply {
                bottomMargin = dp(4)
            }
            setOnClickListener {
                if (isTrackActive) {
                    dismissQuickMenu(immediate = true)
                    launchMainActivityTab(AppTab.NOW_PLAYING)
                } else {
                    dismissQuickMenu()
                }
            }
            setOnLongClickListener {
                dismissQuickMenu(immediate = true)
                onSystemBubbleLongPress()
                true
            }
        }
        container.addView(centerHub)

        // Bottom bubble apps
        bottomSites.forEach { site ->
            container.addSiteRow(makeMonochromeRailRow(site, container))
        }

        menuRoot = container
        menuLayoutParams = params
        runCatching {
            windowManager.addView(container, params)
            container.post {
                container.pivotX = if (isBubbleOnLeft) 0f else container.width.toFloat()
                container.pivotY = container.height / 2f
                container.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(OvershootInterpolator(0.85f))
                    .start()
            }
        }
    }

    private fun makeMonochromeRailRow(
        site: SiteShortcut,
        container: RailMenuContainerLayout
    ): RailMenuContainerLayout.RailItem {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or (if (isBubbleOnLeft) Gravity.START else Gravity.END)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(2)
            }
        }

        val labelPill = TextView(this).apply {
            text = site.name
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.BLACK)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(16).toFloat()
            }
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (isBubbleOnLeft) marginStart = dp(8) else marginEnd = dp(8)
            }
        }

        val glyphView = MonochromeSiteGlyphView(this, site).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener {
                container.clearHover()
                dismissQuickMenu(immediate = true)
                graph.pendingExternalSite.value = site
                launchMainActivityTab(AppTab.BROWSER)
            }
            setOnLongClickListener {
                container.clearHover()
                dismissQuickMenu(immediate = true)
                graph.pendingCookieSite.value = site
                launchMainActivityTab(AppTab.HOME)
                true
            }
        }

        if (isBubbleOnLeft) {
            row.addView(glyphView)
            row.addView(labelPill)
        } else {
            row.addView(labelPill)
            row.addView(glyphView)
        }
        return RailMenuContainerLayout.RailItem(site, row, glyphView, labelPill)
    }

    private fun dismissQuickMenu(immediate: Boolean = false) {
        val currentMenu = menuRoot
        if (!isMenuVisible && currentMenu == null) return
        isMenuVisible = false
        menuRoot = null
        menuLayoutParams = null

        val restoreSingleBubble = {
            if (!isMenuVisible && !graph.isAppForeground.value) {
                overlayRoot.alpha = 0f
                overlayRoot.scaleX = 0.88f
                overlayRoot.scaleY = 0.88f
                overlayRoot.visibility = View.VISIBLE
                overlayRoot.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(150L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            updateBubbleAndLyrics(graph.audioPlayer.state.value)
        }

        if (currentMenu != null && !immediate) {
            currentMenu.animate()
                .alpha(0f)
                .scaleX(0.76f)
                .scaleY(0.76f)
                .setDuration(130L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    runCatching { windowManager.removeView(currentMenu) }
                    restoreSingleBubble()
                }
                .start()
        } else {
            currentMenu?.let { runCatching { windowManager.removeView(it) } }
            restoreSingleBubble()
        }
    }

    private fun launchMainActivityTab(tab: AppTab) {
        graph.pendingExternalTab.value = tab
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        dismissQuickMenu(immediate = true)
        runCatching { voiceIslandRoot?.let { windowManager.removeView(it) } }
        voiceIslandRoot = null
        voiceIslandBuilt = false
        runCatching { if (::overlayRoot.isInitialized) windowManager.removeView(overlayRoot) }
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
    private fun dpF(value: Float): Int = (value * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)

    companion object {
        private const val CHANNEL_ID = "bunnytl_assistant_overlay"
        private const val NOTIFICATION_ID = 7071
        const val ACTION_TOGGLE_PLAY = "com.example.overlay.ACTION_TOGGLE_PLAY"
        const val ACTION_TRIGGER_VOICE = "com.example.overlay.ACTION_TRIGGER_VOICE"
        const val ACTION_STOP_SERVICE = "com.example.overlay.ACTION_STOP_SERVICE"

        fun start(context: Context) {
            val intent = Intent(context, BunnyAssistantOverlayService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure {
                runCatching { context.startService(intent) }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BunnyAssistantOverlayService::class.java))
            }
        }
    }
}

private class UnifiedBubbleCanvasView(context: Context) : View(context) {
    var hasTrack: Boolean = false
    var showDottedHandle: Boolean = true
    var isMenuCenterHub: Boolean = false
    var isPlaying: Boolean = false
    var bubbleScale: Float = 1.00f
    var rotationAngle: Float = 0f
    var arrowPhase: Float = 0f
    var rockPhase: Float = 0f
    var albumArt: Bitmap? = null
    var isBubbleOnLeft: Boolean = false

    private val density = context.resources.displayMetrics.density
    private val bunnyFallbackBitmap: Bitmap by lazy {
        BitmapFactory.decodeResource(resources, R.drawable.syrion_logo)
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2020307")
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#244394")
        strokeWidth = 2.2f * density
    }
    private val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#55000000")
        strokeWidth = 2.5f * density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val reusableArrowPath = Path()
    private val reusableDstRect = RectF()
    private var lastCircleSourceRef: Bitmap? = null
    private var lastCircleDiameter: Int = 0
    private var cachedCircleBitmap: Bitmap? = null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = bubbleScale.coerceIn(0.70f, 1.35f)
        val discBaseDp = if (isMenuCenterHub) 55.5f else 54f
        val discSize = discBaseDp * density * s
        val r = discSize * 0.48f
        val cx = when {
            isMenuCenterHub || !showDottedHandle -> width / 2f
            !hasTrack -> if (isBubbleOnLeft) discSize * 0.50f else width - discSize * 0.50f
            isBubbleOnLeft -> width - discSize * 0.50f
            else -> discSize * 0.50f
        }
        val cy = if (hasTrack && showDottedHandle) height - discSize * 0.50f else height / 2f

        if (hasTrack && showDottedHandle) {
            // Upward-rising graduated dots curving from outer edge inward + arrowhead + sparkles
            val orbitR = discSize * 0.66f
            val count = 9
            val liftWave = sin(arrowPhase * PI).toFloat().coerceAtLeast(0f)
            val riseShiftY = -4.2f * density * s * liftWave
            val waveFront = (1f - arrowPhase) * (count + 1.5f)
            val mirror = if (isBubbleOnLeft) -1f else 1f

            for (i in 0 until count) {
                val t = i.toFloat() / (count - 1)
                val deg = -78f + t * 92f
                val rad = deg * (PI / 180.0)
                val pulse = (1f - (abs(i.toFloat() - waveFront) / 2.4f)).coerceIn(0f, 1f)
                val px = cx + mirror * (orbitR * cos(rad)).toFloat()
                val py = cy + (orbitR * sin(rad)).toFloat() + riseShiftY * (1f - t * 0.55f) - (1.8f * density * s * pulse)
                val baseDotR = (3.3f * density * s * (1f - t * 0.58f)).coerceAtLeast(1.1f * density)
                val dotR = baseDotR * (0.92f + 0.34f * pulse)
                dotPaint.alpha = (((0.55f - t * 0.14f) + 0.45f * pulse).coerceIn(0.28f, 1f) * 255).toInt()
                canvas.drawCircle(px, py, dotR, dotPaint)
            }

            // Curved arrowhead lifting upward toward lyric pill
            val tipPulse = (1f - abs(waveFront + 0.4f) / 2.2f).coerceIn(0f, 1f)
            val tipScale = 1f + 0.16f * tipPulse
            dotPaint.alpha = ((0.78f + 0.22f * tipPulse).coerceAtMost(1f) * 255).toInt()
            val tipRad = -98f * (PI / 180.0)
            val tipX = cx + mirror * ((orbitR * cos(tipRad)).toFloat() - 2f * density * s)
            val tipY = cy + (orbitR * sin(tipRad)).toFloat() + 2f * density * s + riseShiftY * 1.25f
            reusableArrowPath.reset()
            reusableArrowPath.moveTo(tipX - mirror * 6f * density * s * tipScale, tipY + 2f * density * s * tipScale)
            reusableArrowPath.lineTo(tipX + mirror * 4f * density * s * tipScale, tipY - 5f * density * s * tipScale)
            reusableArrowPath.lineTo(tipX + mirror * 3f * density * s * tipScale, tipY + 7f * density * s * tipScale)
            reusableArrowPath.close()
            canvas.drawPath(reusableArrowPath, dotPaint)

            // Twinkling sparkle specks
            val spark1Alpha = 0.40f + 0.55f * abs(sin(arrowPhase * 2f * PI).toFloat())
            dotPaint.alpha = (spark1Alpha * 255).toInt()
            canvas.drawCircle(
                cx + mirror * orbitR * 0.35f,
                cy - orbitR * 1.15f + riseShiftY * 0.8f,
                1.15f * density * s * (0.85f + 0.35f * spark1Alpha),
                dotPaint
            )
            val spark2Alpha = 0.35f + 0.55f * abs(cos(arrowPhase * 2f * PI).toFloat())
            dotPaint.alpha = (spark2Alpha * 255).toInt()
            canvas.drawCircle(
                cx + mirror * orbitR * 0.78f,
                cy - orbitR * 0.92f + riseShiftY * 0.5f,
                1.0f * density * s * (0.85f + 0.35f * spark2Alpha),
                dotPaint
            )
        }

        // Draw Pure Syrion Logo when idle, or Rocking & Spinning Vinyl Disc when a song is loaded
        if (hasTrack) {
            val rockDeg = sin(rockPhase * 2f * PI).toFloat() * 10f
            val floatY = sin(rockPhase * 2f * PI + 0.7).toFloat() * 1.6f * density * s
            val discRot = if (isPlaying) rotationAngle + rockDeg * 0.55f else rockDeg * 0.72f
            val discScale = if (isPlaying) 1f + (1f - abs(rockDeg) / 10f) * 0.025f else 0.97f

            canvas.save()
            canvas.translate(0f, floatY)
            canvas.scale(discScale, discScale, cx, cy)
            canvas.rotate(discRot, cx, cy)
            canvas.drawCircle(cx, cy, r, bgPaint)

            val sourceBmp = albumArt ?: bunnyFallbackBitmap
            val circular = getCroppedCircle(sourceBmp, (r * 2f).toInt().coerceAtLeast(16))
            canvas.drawBitmap(circular, cx - r, cy - r, bitmapPaint)

            canvas.drawCircle(cx, cy, r * 0.88f, groovePaint)
            canvas.drawCircle(cx, cy, 4.5f * density * s, bgPaint)
            borderPaint.strokeWidth = 1.4f * density * s
            canvas.drawCircle(cx, cy, 4.5f * density * s, borderPaint)
            canvas.restore()

            canvas.save()
            canvas.translate(0f, floatY)
            canvas.scale(discScale, discScale, cx, cy)
            borderPaint.strokeWidth = 2.2f * density * s
            canvas.drawCircle(cx, cy, r, borderPaint)
            canvas.restore()
        } else {
            val logoBaseDp = if (isMenuCenterHub) 57.5f else 56f
            val logoSize = logoBaseDp * density * s
            val scale = minOf(
                logoSize / bunnyFallbackBitmap.width.coerceAtLeast(1),
                logoSize / bunnyFallbackBitmap.height.coerceAtLeast(1)
            )
            val drawW = bunnyFallbackBitmap.width * scale
            val drawH = bunnyFallbackBitmap.height * scale
            val logoCx = if (isMenuCenterHub || !showDottedHandle) {
                width / 2f
            } else if (isBubbleOnLeft) {
                drawW * 0.50f
            } else {
                width - drawW * 0.50f
            }
            val logoCy = height / 2f
            reusableDstRect.set(
                logoCx - drawW / 2f,
                logoCy - drawH / 2f,
                logoCx + drawW / 2f,
                logoCy + drawH / 2f
            )
            canvas.drawBitmap(bunnyFallbackBitmap, null, reusableDstRect, bitmapPaint)
        }
    }

    private fun getCroppedCircle(src: Bitmap, diameter: Int): Bitmap {
        val cached = cachedCircleBitmap
        if (cached != null && lastCircleSourceRef === src && lastCircleDiameter == diameter && !cached.isRecycled) {
            return cached
        }
        val output = Bitmap.createBitmap(diameter, diameter, Bitmap.Config.ARGB_8888)
        val c = Canvas(output)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = diameter / 2f
        c.drawCircle(radius, radius, radius, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val scale = maxOf(diameter.toFloat() / src.width, diameter.toFloat() / src.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((diameter - src.width * scale) / 2f, (diameter - src.height * scale) / 2f)
        }
        c.drawBitmap(src, matrix, p)
        lastCircleSourceRef = src
        lastCircleDiameter = diameter
        cachedCircleBitmap = output
        return output
    }
}

private class RailMenuContainerLayout(
    context: Context,
    private val slopPx: Float,
    private val onSlideReleaseSite: (SiteShortcut) -> Unit,
    private val onOutsideTouch: () -> Unit
) : LinearLayout(context) {

    data class RailItem(
        val site: SiteShortcut,
        val rowView: View,
        val circleView: MonochromeSiteGlyphView,
        val labelView: TextView
    )

    private val siteItems = mutableListOf<RailItem>()
    private var downRawY = 0f
    private var slidBetween = false

    fun addSiteRow(item: RailItem) {
        siteItems += item
        addView(item.rowView)
    }

    fun clearHover() {
        siteItems.forEach {
            if (it.circleView.isRailHighlighted) {
                it.circleView.isRailHighlighted = false
                it.circleView.invalidate()
            }
            if (it.labelView.visibility != View.GONE) {
                it.labelView.visibility = View.GONE
            }
        }
    }

    private fun updateHoverAt(rawY: Float): RailItem? {
        var matched: RailItem? = null
        val loc = IntArray(2)
        for (item in siteItems) {
            item.rowView.getLocationOnScreen(loc)
            val top = loc[1].toFloat()
            val bottom = top + item.rowView.height
            val isHit = rawY in top..bottom
            if (isHit) matched = item
            if (item.circleView.isRailHighlighted != isHit) {
                item.circleView.isRailHighlighted = isHit
                item.circleView.invalidate()
            }
            val targetVis = if (isHit) View.VISIBLE else View.GONE
            if (item.labelView.visibility != targetVis) {
                item.labelView.visibility = targetVis
            }
        }
        return matched
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> updateHoverAt(event.rawY)
            MotionEvent.ACTION_HOVER_EXIT -> clearHover()
        }
        return super.dispatchHoverEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            clearHover()
            onOutsideTouch()
            return true
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawY = ev.rawY
                slidBetween = false
                updateHoverAt(ev.rawY)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(ev.rawY - downRawY) > slopPx) {
                    slidBetween = true
                }
                updateHoverAt(ev.rawY)
            }
            MotionEvent.ACTION_UP -> {
                val hovered = updateHoverAt(ev.rawY)
                if (slidBetween) {
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    clearHover()
                    slidBetween = false
                    if (hovered != null) {
                        onSlideReleaseSite(hovered.site)
                    }
                    return true
                }
                clearHover()
            }
            MotionEvent.ACTION_CANCEL -> {
                slidBetween = false
                clearHover()
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

private class MonochromeSiteGlyphView(
    context: Context,
    private val site: SiteShortcut
) : View(context) {
    var isRailHighlighted: Boolean = false

    private val density = context.resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2030408")
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val glyphRect = RectF()
    private val glyphPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy, 18f * density) - 1.5f * density

        bgPaint.color = if (isRailHighlighted) Color.WHITE else Color.parseColor("#F0050507")
        val glyphColor = if (isRailHighlighted) Color.BLACK else Color.WHITE
        ringPaint.color = if (isRailHighlighted) Color.WHITE else Color.argb(230, 255, 255, 255)
        strokePaint.color = glyphColor
        fillPaint.color = glyphColor

        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)

        val g = r * 0.56f
        val id = site.id.lowercase()
        when {
            id.contains("youtube") -> {
                glyphRect.set(cx - g * 0.92f, cy - g * 0.65f, cx + g * 0.92f, cy + g * 0.65f)
                canvas.drawRoundRect(glyphRect, 3.2f * density, 3.2f * density, strokePaint)
                glyphPath.reset()
                glyphPath.moveTo(cx - g * 0.24f, cy - g * 0.30f)
                glyphPath.lineTo(cx + g * 0.38f, cy)
                glyphPath.lineTo(cx - g * 0.24f, cy + g * 0.30f)
                glyphPath.close()
                canvas.drawPath(glyphPath, fillPaint)
            }
            id.contains("facebook") -> {
                fillPaint.textSize = 15.5f * density
                val fm = fillPaint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText("f", cx, baseline, fillPaint)
            }
            id.contains("chatgpt") || id.contains("openai") -> {
                for (k in 0 until 6) {
                    val angle = (k * 60.0) * PI / 180.0
                    val px = cx + (g * 0.34f * cos(angle)).toFloat()
                    val py = cy + (g * 0.34f * sin(angle)).toFloat()
                    canvas.drawCircle(px, py, g * 0.38f, strokePaint)
                }
            }
            id.contains("instagram") -> {
                glyphRect.set(cx - g * 0.78f, cy - g * 0.78f, cx + g * 0.78f, cy + g * 0.78f)
                canvas.drawRoundRect(glyphRect, 4f * density, 4f * density, strokePaint)
                canvas.drawCircle(cx, cy, g * 0.36f, strokePaint)
                canvas.drawCircle(cx + g * 0.44f, cy - g * 0.44f, 1.2f * density, fillPaint)
            }
            id.contains("pinterest") -> {
                canvas.drawCircle(cx, cy, g * 0.80f, strokePaint)
                glyphPath.reset()
                glyphPath.moveTo(cx - g * 0.16f, cy + g * 0.54f)
                glyphPath.lineTo(cx - g * 0.06f, cy - g * 0.32f)
                glyphPath.lineTo(cx + g * 0.22f, cy - g * 0.32f)
                glyphPath.cubicTo(
                    cx + g * 0.50f, cy - g * 0.32f,
                    cx + g * 0.50f, cy + g * 0.14f,
                    cx + g * 0.16f, cy + g * 0.14f
                )
                glyphPath.lineTo(cx - g * 0.08f, cy + g * 0.14f)
                canvas.drawPath(glyphPath, strokePaint)
            }
            id.contains("tiktok") -> {
                fillPaint.textSize = 14f * density
                val fm = fillPaint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText("♪", cx, baseline, fillPaint)
            }
            id == "x" || id.contains("twitter") -> {
                fillPaint.textSize = 14f * density
                val fm = fillPaint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText("𝕏", cx, baseline, fillPaint)
            }
            id.contains("claude") -> {
                for (k in 0 until 4) {
                    val angle = (k * 45.0) * PI / 180.0
                    val dx = (g * 0.82f * cos(angle)).toFloat()
                    val dy = (g * 0.82f * sin(angle)).toFloat()
                    canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, strokePaint)
                }
            }
            else -> {
                val letter = if (id.contains("kick")) "K" else site.badgeChar.take(1)
                fillPaint.textSize = 13.5f * density
                val fm = fillPaint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText(letter, cx, baseline, fillPaint)
            }
        }
    }
}

private class DynamicIslandIconView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0C1A3D")
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4C8DFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.7f * density
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy)
        canvas.drawCircle(cx, cy, r, circlePaint)

        val heights = floatArrayOf(4.2f, 8.8f, 12.2f, 7.6f, 4.4f)
        val step = 2.8f * density
        val startX = cx - step * 2f
        for (i in heights.indices) {
            val x = startX + i * step
            val halfH = (heights[i] * density) / 2f
            canvas.drawLine(x, cy - halfH, x, cy + halfH, barPaint)
        }
    }
}

private class DynamicIslandWaveView(context: Context) : View(context) {
    var wavePhase: Float = 0f

    private val density = context.resources.displayMetrics.density
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4C8DFF")
        style = Paint.Style.FILL
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7CB2FF")
        style = Paint.Style.FILL
    }
    private val barRect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val barW = 3f * density
        val gap = 2.5f * density
        val totalW = barW * 3f + gap * 2f
        val startX = (width - totalW) / 2f
        val cy = height / 2f
        val maxH = 14f * density
        val radius = 1.5f * density

        for (i in 0 until 3) {
            val hFrac = 0.42f + 0.58f * abs(sin((wavePhase + i * 1.15f).toDouble()).toFloat())
            val h = (maxH * hFrac).coerceAtLeast(3f * density)
            val left = startX + i * (barW + gap)
            barRect.set(left, cy - h / 2f, left + barW, cy + h / 2f)
            canvas.drawRoundRect(barRect, radius, radius, if (i == 1) centerPaint else outerPaint)
        }
    }
}
