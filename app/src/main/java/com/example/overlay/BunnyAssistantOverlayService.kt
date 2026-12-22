package com.example.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ShareDownloadActivity
import com.example.audio.AudioPlaybackState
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

    private val handler = Handler(Looper.getMainLooper())
    private var spinAngleDeg = 0f
    private val spinRunnable = object : Runnable {
        override fun run() {
            if (graph.audioPlayer.state.value.isPlaying && overlayRoot.visibility == View.VISIBLE) {
                spinAngleDeg = (spinAngleDeg + 3.5f) % 360f
                bubbleView.rotationAngle = spinAngleDeg
                bubbleView.invalidate()
            }
            handler.postDelayed(this, 45L)
        }
    }

    private var lastArtUrl: String? = null
    private var cachedArtBitmap: Bitmap? = null
    private var isLyricEnabled = true
    private var currentLyricScale = 0.85f
    private var isMenuVisible = false
    private var isBubbleOnLeft = false

    private val screenWidthPx: Int
        get() = resources.displayMetrics.widthPixels.coerceAtLeast(1)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        graph = BunnyServiceGraph.get(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        buildOverlayViews()
        observeSharedState()
        handler.post(spinRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PLAY -> graph.audioPlayer.togglePlayPause()
            ACTION_STOP_SERVICE -> {
                scope.launch {
                    graph.prefsRepo.setSystemOverlayEnabled(false)
                    stopSelf()
                }
            }
        }
        return START_STICKY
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
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BunnyAssistantOverlayService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Syrion Assistant Aktif")
            .setContentText("Ketuk 1x bubble untuk menu, 2x untuk lirik mengambang")
            .setSmallIcon(R.drawable.ic_syrion_notif)
            .setContentIntent(openIntent)
            .setOngoing(true)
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
            x = dp(10)
            y = dp(240)
        }

        overlayRoot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP or Gravity.END
        }

        // Midnight Blue bordered Lyric Pill + secondary line
        lyricColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            visibility = View.GONE
            setPadding(0, dp(10), dp(-6), 0)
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

        // Right: Unified Bubble (Bunny when idle, Spinning Vinyl + dotted arrow handle when song active)
        bubbleView = UnifiedBubbleCanvasView(this).apply {
            val sizePx = dp(76)
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
        }

        var downRawX = 0f
        var downRawY = 0f
        var initBubbleScreenLeft = 0
        var initParamY = 0
        var isDragging = false
        var pendingSingleTap: Runnable? = null
        var lastTapUpTime = 0L
        val tapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong().coerceAtMost(260L)
        val loc = IntArray(2)

        bubbleView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    bubbleView.getLocationOnScreen(loc)
                    initBubbleScreenLeft = loc[0]
                    initParamY = bubbleLayoutParams.y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        isDragging = true
                        pendingSingleTap?.let { handler.removeCallbacks(it) }
                    }
                    if (isDragging) {
                        val bWidth = bubbleView.width.coerceAtLeast(dp(76))
                        val maxLeft = (screenWidthPx - bWidth).coerceAtLeast(0)
                        val targetLeft = (initBubbleScreenLeft + dx).roundToInt().coerceIn(0, maxLeft)
                        val centerX = targetLeft + bWidth / 2
                        val wantLeft = centerX < (screenWidthPx / 2)
                        if (wantLeft != isBubbleOnLeft) {
                            applyBubbleSide(wantLeft)
                        }
                        bubbleLayoutParams.x = if (isBubbleOnLeft) {
                            targetLeft
                        } else {
                            (screenWidthPx - targetLeft - bWidth).coerceAtLeast(0)
                        }
                        bubbleLayoutParams.y = (initParamY + dy).roundToInt().coerceAtLeast(dp(36))
                        runCatching { windowManager.updateViewLayout(overlayRoot, bubbleLayoutParams) }
                        if (isMenuVisible) dismissQuickMenu()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapUpTime <= tapTimeout) {
                            // Double-tap -> Toggle Lyric Pill!
                            pendingSingleTap?.let { handler.removeCallbacks(it) }
                            lastTapUpTime = 0L
                            toggleLyricPreference()
                        } else {
                            lastTapUpTime = now
                            val singleTapTask = Runnable {
                                toggleQuickMenu()
                            }
                            pendingSingleTap = singleTapTask
                            handler.postDelayed(singleTapTask, tapTimeout)
                        }
                    }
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
        if (left) {
            lyricColumn.setPadding(dp(-6), dp(10), 0, 0)
        } else {
            lyricColumn.setPadding(0, dp(10), dp(-6), 0)
        }
        val nextLp = nextLyricText.layoutParams as? LinearLayout.LayoutParams
        val s = currentLyricScale.coerceIn(0.70f, 1.35f)
        if (nextLp != null) {
            nextLp.marginStart = if (left) dp((8f * s).roundToInt()) else 0
            nextLp.marginEnd = if (left) 0 else dp((8f * s).roundToInt())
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

        mainLyricText.textSize = 11.5f * s
        val mainStartPad = dp((if (isBubbleOnLeft) 17f * s else 11f * s).roundToInt())
        val mainEndPad = dp((if (isBubbleOnLeft) 11f * s else 17f * s).roundToInt())
        val mainVertPad = dp((6.5f * s).roundToInt())
        mainLyricText.setPadding(mainStartPad, mainVertPad, mainEndPad, mainVertPad)
        mainLyricText.maxWidth = dp((188f * s).roundToInt())
        mainLyricText.background = GradientDrawable().apply {
            setColor(Color.parseColor("#F2020307"))
            cornerRadius = dp((14f * s).roundToInt()).toFloat()
            setStroke(dp(1), Color.parseColor("#244394"))
        }

        nextLyricText.textSize = 9.5f * s
        val nextHPad = dp((10f * s).roundToInt())
        val nextVPad = dp((4f * s).roundToInt())
        nextLyricText.setPadding(nextHPad, nextVPad, nextHPad, nextVPad)
        nextLyricText.maxWidth = dp((158f * s).roundToInt())
        nextLyricText.background = GradientDrawable().apply {
            setColor(Color.parseColor("#EB04060B"))
            cornerRadius = dp((12f * s).roundToInt()).toFloat()
            setStroke(dp(1), Color.parseColor("#141B2E"))
        }
        (nextLyricText.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.topMargin = dp((4.5f * s).roundToInt())
            lp.marginStart = if (isBubbleOnLeft) dp((8f * s).roundToInt()) else 0
            lp.marginEnd = if (isBubbleOnLeft) 0 else dp((8f * s).roundToInt())
            nextLyricText.layoutParams = lp
        }
    }

    private fun observeSharedState() {
        scope.launch {
            combine(
                graph.audioPlayer.state,
                graph.prefsRepo.preferencesFlow,
                graph.isAppForeground
            ) { playback, prefs, isForeground ->
                Triple(playback, prefs, isForeground)
            }.collect { (playback, prefs, isForeground) ->
                isLyricEnabled = prefs.lyricBubbleEnabled
                if (abs(currentLyricScale - prefs.lyricScale) > 0.005f) {
                    applyLyricBoxScale(prefs.lyricScale)
                }

                if (!prefs.systemOverlayEnabled || !prefs.overlayEnabled) {
                    stopSelf()
                    return@collect
                }

                // Hide system overlay when BunnyTL itself is in foreground (Compose host handles it)
                val targetVis = if (isForeground) View.GONE else View.VISIBLE
                if (overlayRoot.visibility != targetVis) {
                    overlayRoot.visibility = targetVis
                    if (isForeground) dismissQuickMenu()
                }

                updateBubbleAndLyrics(playback)
            }
        }
    }

    private fun updateBubbleAndLyrics(playback: AudioPlaybackState) {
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

    private fun toggleQuickMenu() {
        if (isMenuVisible) {
            dismissQuickMenu()
            return
        }
        isMenuVisible = true
        lyricColumn.visibility = View.GONE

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
            x = bubbleLayoutParams.x.coerceAtLeast(dp(10))
            y = (bubbleLayoutParams.y - dp(120)).coerceAtLeast(dp(42))
        }

        val bubbleSites = graph.cookieVault.sites.value.filter { it.showInBubble }
        val splitIndex = (bubbleSites.size + 1) / 2
        val topSites = bubbleSites.take(splitIndex)
        val bottomSites = bubbleSites.drop(splitIndex)

        val container = RailMenuContainerLayout(
            context = this,
            slopPx = dp(8).toFloat(),
            onSlideReleaseSite = { site ->
                dismissQuickMenu()
                if (site.id != CLOSE_ITEM_ID) {
                    graph.pendingExternalSite.value = site
                    launchMainActivityTab(AppTab.BROWSER)
                }
            },
            onOutsideTouch = {
                dismissQuickMenu()
            }
        ).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isBubbleOnLeft) Gravity.START else Gravity.END
        }

        // Top bubble apps (default: YouTube, Facebook; configurable in BunnyTL)
        topSites.forEach { site ->
            container.addSiteRow(makeMonochromeRailRow(site, container))
        }

        // Close row: dark monochrome circle by default; only highlights white + "Tutup" label when hovered/slid
        val closeSite = SiteShortcut(
            id = CLOSE_ITEM_ID,
            name = "Tutup",
            url = "",
            domain = "",
            badgeChar = "✕",
            showInBubble = false
        )
        container.addSiteRow(makeMonochromeRailRow(closeSite, container, isCloseAction = true))

        // Center Hub: Unified Bunny / Vinyl + compact "Unduh" popup trigger (never opens MainActivity)
        val hubRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val unduhPill = makePillAction("Unduh") {
            dismissQuickMenu()
            val clipUrl = readUrlFromClipboard()
            if (clipUrl != null) {
                launchShareDownloadPopup(clipUrl)
            } else {
                Toast.makeText(
                    this,
                    "Salin tautan video terlebih dahulu atau bagikan ke Syrion",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val playback = graph.audioPlayer.state.value
        val centerHub = UnifiedBubbleCanvasView(this).apply {
            hasTrack = playback.currentTrack != null
            isPlaying = playback.isPlaying
            rotationAngle = spinAngleDeg
            albumArt = cachedArtBitmap
            isBubbleOnLeft = this@BunnyAssistantOverlayService.isBubbleOnLeft
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
            setOnClickListener {
                if (playback.currentTrack != null) {
                    graph.audioPlayer.togglePlayPause()
                    dismissQuickMenu()
                } else {
                    dismissQuickMenu()
                    launchMainActivityTab(AppTab.HOME)
                }
            }
            setOnLongClickListener {
                toggleLyricPreference()
                dismissQuickMenu()
                true
            }
        }

        if (isBubbleOnLeft) {
            hubRow.addView(centerHub)
            hubRow.addView(unduhPill)
        } else {
            hubRow.addView(unduhPill)
            hubRow.addView(centerHub)
        }
        container.addView(hubRow)

        // Bottom bubble apps (default: ChatGPT, Claude; configurable in BunnyTL)
        bottomSites.forEach { site ->
            container.addSiteRow(makeMonochromeRailRow(site, container))
        }

        menuRoot = container
        menuLayoutParams = params
        runCatching { windowManager.addView(container, params) }
    }

    private fun launchShareDownloadPopup(url: String) {
        val intent = Intent(this, ShareDownloadActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(ShareDownloadActivity.EXTRA_SHARE_URL, url)
        }
        startActivity(intent)
    }

    private fun makePillAction(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F003050A"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#99244394"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (isBubbleOnLeft) marginStart = dp(8) else marginEnd = dp(8)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeMonochromeRailRow(
        site: SiteShortcut,
        container: RailMenuContainerLayout,
        isCloseAction: Boolean = false
    ): RailMenuContainerLayout.RailItem {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or (if (isBubbleOnLeft) Gravity.START else Gravity.END)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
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
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(50))
            setOnClickListener {
                container.clearHover()
                dismissQuickMenu()
                if (!isCloseAction) {
                    graph.pendingExternalSite.value = site
                    launchMainActivityTab(AppTab.BROWSER)
                }
            }
            setOnLongClickListener {
                container.clearHover()
                dismissQuickMenu()
                if (!isCloseAction) {
                    graph.pendingCookieSite.value = site
                    launchMainActivityTab(AppTab.HOME)
                }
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

    private fun dismissQuickMenu() {
        isMenuVisible = false
        menuRoot?.let { runCatching { windowManager.removeView(it) } }
        menuRoot = null
        menuLayoutParams = null
        updateBubbleAndLyrics(graph.audioPlayer.state.value)
    }

    private fun readUrlFromClipboard(): String? {
        return runCatching {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            Regex("""https?://\S+""").find(text)?.value
        }.getOrNull()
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
        dismissQuickMenu()
        runCatching { if (::overlayRoot.isInitialized) windowManager.removeView(overlayRoot) }
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val CHANNEL_ID = "bunnytl_assistant_overlay"
        private const val NOTIFICATION_ID = 7071
        private const val CLOSE_ITEM_ID = "__close__"
        const val ACTION_TOGGLE_PLAY = "com.example.overlay.ACTION_TOGGLE_PLAY"
        const val ACTION_STOP_SERVICE = "com.example.overlay.ACTION_STOP_SERVICE"

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, BunnyAssistantOverlayService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BunnyAssistantOverlayService::class.java))
        }
    }
}

private class UnifiedBubbleCanvasView(context: Context) : View(context) {
    var hasTrack: Boolean = false
    var isPlaying: Boolean = false
    var rotationAngle: Float = 0f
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val discSize = 54f * density
        val cx = if (isBubbleOnLeft) width - discSize * 0.56f else discSize * 0.56f
        val cy = height - discSize * 0.54f
        val r = discSize * 0.48f

        if (hasTrack) {
            // Draw graduated dots along upper curved handle (right side when bubble on right, mirrored left when bubble on left)
            val orbitR = discSize * 0.68f
            val count = 9
            for (i in 0 until count) {
                val t = i.toFloat() / (count - 1)
                val deg = if (isBubbleOnLeft) (-102f - t * 92f) else (-78f + t * 92f)
                val rad = deg * (PI / 180.0)
                val px = cx + (orbitR * cos(rad)).toFloat()
                val py = cy + (orbitR * sin(rad)).toFloat()
                val dotR = (3.4f * density * (1f - t * 0.58f)).coerceAtLeast(1.1f * density)
                dotPaint.alpha = ((0.95f - t * 0.25f) * 255).toInt()
                canvas.drawCircle(px, py, dotR, dotPaint)
            }

            // Curved arrowhead pointing inward toward lyric pill
            dotPaint.alpha = 245
            val tipRad = (if (isBubbleOnLeft) -82f else -98f) * (PI / 180.0)
            val tipX = cx + (orbitR * cos(tipRad)).toFloat() + (if (isBubbleOnLeft) 2f else -2f) * density
            val tipY = cy + (orbitR * sin(tipRad)).toFloat() + 2f * density
            val arrow = Path().apply {
                if (isBubbleOnLeft) {
                    moveTo(tipX + 6f * density, tipY + 2f * density)
                    lineTo(tipX - 4f * density, tipY - 5f * density)
                    lineTo(tipX - 3f * density, tipY + 7f * density)
                } else {
                    moveTo(tipX - 6f * density, tipY + 2f * density)
                    lineTo(tipX + 4f * density, tipY - 5f * density)
                    lineTo(tipX + 3f * density, tipY + 7f * density)
                }
                close()
            }
            canvas.drawPath(arrow, dotPaint)
        }

        // Draw Pure Syrion Logo when idle, or Spinning Vinyl Disc when a song is loaded
        if (hasTrack) {
            canvas.save()
            if (isPlaying) {
                canvas.rotate(rotationAngle, cx, cy)
            }
            canvas.drawCircle(cx, cy, r, bgPaint)

            val sourceBmp = albumArt ?: bunnyFallbackBitmap
            val circular = getCroppedCircle(sourceBmp, (r * 2f).toInt().coerceAtLeast(16))
            canvas.drawBitmap(circular, cx - r, cy - r, bitmapPaint)

            canvas.drawCircle(cx, cy, r * 0.88f, groovePaint)
            canvas.drawCircle(cx, cy, 4.5f * density, bgPaint)
            borderPaint.strokeWidth = 1.4f * density
            canvas.drawCircle(cx, cy, 4.5f * density, borderPaint)
            canvas.restore()

            borderPaint.strokeWidth = 2.2f * density
            canvas.drawCircle(cx, cy, r, borderPaint)
        } else {
            val logoSize = 56f * density
            val scale = minOf(
                logoSize / bunnyFallbackBitmap.width.coerceAtLeast(1),
                logoSize / bunnyFallbackBitmap.height.coerceAtLeast(1)
            )
            val drawW = bunnyFallbackBitmap.width * scale
            val drawH = bunnyFallbackBitmap.height * scale
            val dst = RectF(
                cx - drawW / 2f,
                cy - drawH / 2f,
                cx + drawW / 2f,
                cy + drawH / 2f
            )
            canvas.drawBitmap(bunnyFallbackBitmap, null, dst, bitmapPaint)
        }
    }

    private fun getCroppedCircle(src: Bitmap, diameter: Int): Bitmap {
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
        color = Color.parseColor("#244394")
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - 1.5f * density

        bgPaint.color = if (isRailHighlighted) Color.WHITE else Color.parseColor("#F2030408")
        val glyphColor = if (isRailHighlighted) Color.BLACK else Color.WHITE
        strokePaint.color = glyphColor
        fillPaint.color = glyphColor

        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)

        val g = r * 0.56f
        val id = site.id.lowercase()
        when {
            id == "__close__" -> {
                val d = g * 0.56f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, strokePaint)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, strokePaint)
            }
            id.contains("youtube") -> {
                val rect = RectF(cx - g * 0.92f, cy - g * 0.65f, cx + g * 0.92f, cy + g * 0.65f)
                canvas.drawRoundRect(rect, 4f * density, 4f * density, strokePaint)
                val tri = Path().apply {
                    moveTo(cx - g * 0.24f, cy - g * 0.30f)
                    lineTo(cx + g * 0.38f, cy)
                    lineTo(cx - g * 0.24f, cy + g * 0.30f)
                    close()
                }
                canvas.drawPath(tri, fillPaint)
            }
            id.contains("facebook") -> {
                fillPaint.textSize = 20f * density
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
                val rect = RectF(cx - g * 0.78f, cy - g * 0.78f, cx + g * 0.78f, cy + g * 0.78f)
                canvas.drawRoundRect(rect, 5f * density, 5f * density, strokePaint)
                canvas.drawCircle(cx, cy, g * 0.36f, strokePaint)
                canvas.drawCircle(cx + g * 0.44f, cy - g * 0.44f, 1.4f * density, fillPaint)
            }
            id.contains("pinterest") -> {
                canvas.drawCircle(cx, cy, g * 0.80f, strokePaint)
                val p = Path().apply {
                    moveTo(cx - g * 0.16f, cy + g * 0.54f)
                    lineTo(cx - g * 0.06f, cy - g * 0.32f)
                    lineTo(cx + g * 0.22f, cy - g * 0.32f)
                    cubicTo(
                        cx + g * 0.50f, cy - g * 0.32f,
                        cx + g * 0.50f, cy + g * 0.14f,
                        cx + g * 0.16f, cy + g * 0.14f
                    )
                    lineTo(cx - g * 0.08f, cy + g * 0.14f)
                }
                canvas.drawPath(p, strokePaint)
            }
            id.contains("tiktok") -> {
                fillPaint.textSize = 18f * density
                val fm = fillPaint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText("♪", cx, baseline, fillPaint)
            }
            id == "x" || id.contains("twitter") -> {
                fillPaint.textSize = 18f * density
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
                fillPaint.textSize = 16.5f * density
                val fm = fillPaint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText(letter, cx, baseline, fillPaint)
            }
        }
    }
}
