package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.DownloadManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Environment
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The floating bubble, and the panel it opens.
 *
 * Three windows, and the flags on each are the whole design.
 *
 * The bubble is `FLAG_NOT_FOCUSABLE`, so taps that miss it reach the game. The
 * close target is additionally `FLAG_NOT_TOUCHABLE` — it is feedback, never a
 * touch target. The panel is the subtle one: it must take focus so the WebView
 * scrolls and the back key closes it, but a focusable window is **touch-modal
 * by default**, which means it intercepts every touch on the screen rather than
 * only the ones inside its own bounds. Version 0.6 shipped without
 * `FLAG_NOT_TOUCH_MODAL` and the panel swallowed the bubble's own taps: the
 * bubble stopped responding, the drag stopped working, and revoking the overlay
 * permission was the only way out.
 */
class BubbleService : Service() {

    private lateinit var windows: WindowManager

    private var bubble: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    /** The badge inside the bubble's window: what fades and what scales. */
    private var bubbleArt: ImageView? = null

    /** Whether the bubble is resting: faded and, if asked, tucked. */
    private var resting = false
    /** A finger is on the bubble; nothing may rest it underneath one. */
    private var touching = false
    private var slide: ValueAnimator? = null
    private val rest = Runnable { restBubble() }

    /*
     * Settings changed in the app while the bubble is up. Held in a field:
     * SharedPreferences keeps its listeners in a weak map, so a lambda passed
     * inline is collected and silently stops being called.
     */
    private val lookListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            handler.post {
                when (key) {
                    BubbleLook.KEY_SIZE, BubbleLook.KEY_FACE, BubbleLook.KEY_RING, Winter.KEY -> rebuildBubble()
                    // 1.42: a new theme repaints the ring and the panel's accent.
                    BubbleLook.KEY_THEME -> {
                        rebuildBubble()
                        syncBar()
                        panelWeb?.evaluateJavascript("window.__bzTheme&&window.__bzTheme('${BubbleLook.theme(this).id}')", null)
                        if (panelRoot != null) dressPanel()
                    }
                    BubbleLook.KEY_IDLE, BubbleLook.KEY_TUCK -> {
                        wakeBubble(animate = false)
                        scheduleRest()
                    }
                    BubbleLook.KEY_STREAK -> applyStreak(runCatching { Review.streak(this) }.getOrNull())
                    GameBar.KEY_ON, GameBar.KEY_ITEMS, GameBar.KEY_RECORDING -> syncBar()
                }
            }
        }
    private val langListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            handler.post { onLanguageChanged() }
        }

    /** Strings in the app's language, which can change while the service runs. */
    private var textContext: Pair<String, Context>? = null

    private fun str(id: Int): String {
        val lang = AppLang.current(this)
        val cached = textContext
        val ctx = if (cached != null && cached.first == lang) {
            cached.second
        } else {
            AppLang.wrap(this).also { textContext = lang to it }
        }
        return ctx.getString(id)
    }
    private var panel: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var closeTarget: View? = null
    private var closeTargetArt: ImageView? = null

    /**
     * Where the user last put the panel, kept across open/close.
     *
     * A window that springs back to its anchor every time it reopens is not
     * really movable — the position has to outlive the window for dragging it
     * to mean anything.
     */
    private var panelX: Int? = null
    private var panelY: Int? = null

    /**
     * When an outside touch last closed the panel.
     *
     * A tap on the bubble while the panel is open is delivered to *both*
     * windows: the panel gets `ACTION_OUTSIDE` (because it asked to watch for
     * them) and the bubble gets the tap itself. The panel closed, then the
     * bubble's toggle found `panel == null` and opened a new one — so the panel
     * appeared to survive the tap, and the window was silently recreated each
     * time. Verified on an emulator: the window id changed on every tap.
     *
     * Handling the two events in the same gesture as one action is what makes
     * the tap collapse the panel and leave it collapsed.
     */
    private var outsideClosedAt = 0L

    /*
     * The panel's views, built once and kept across opens -- see `buildPanel`.
     * `panel` above is only set while the panel is on screen; these outlive it.
     */
    private var panelRoot: PanelFrame? = null
    private var panelWeb: WebView? = null
    private var panelBar: PanelBar? = null
    private var panelSpinner: ProgressBar? = null
    private var panelRetry: TextView? = null
    private var panelOffline: TextView? = null

    /** The kept page's state: loaded at all, failed, or served from the cache. */
    private var panelLoaded = false
    private var panelFailed = false
    private var panelFromCache = false
    /** When it was last loaded, and for which account settings. */
    private var panelLoadedAt = 0L
    private var panelAccount: String? = null

    /**
     * Bumped on every open and every teardown, so removals queued by a
     * collapse can tell whether the panel has been reopened since.
     */
    private var panelGeneration = 0

    private val handler = Handler(Looper.getMainLooper())

    private val density get() = resources.displayMetrics.density

    /*
     * Read from the window manager, not from `displayMetrics`.
     *
     * A Service's `resources.displayMetrics` is not reliably updated when the
     * device rotates — it can keep reporting the orientation the service was
     * created in. Everything here positions windows in screen coordinates, so
     * stale metrics put the bubble off-screen and size the panel for the wrong
     * axis. `currentWindowMetrics` is the display's own answer, asked fresh.
     */
    private val screenW: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windows.currentWindowMetrics.bounds.width()
        } else {
            resources.displayMetrics.widthPixels
        }

    private val screenH: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windows.currentWindowMetrics.bounds.height()
        } else {
            resources.displayMetrics.heightPixels
        }

    private val landscape get() = screenW > screenH

    private fun dp(value: Number) = (value.toFloat() * density).roundToInt()

    override fun onBind(intent: Intent?): IBinder? = null

    /** The Supporter page over whatever is open, from the panel. */
    private fun openSupporterPage(from: String, lead: String?) {
        handler.post {
            runCatching {
                startActivity(
                    Intent(this, SupporterActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra("from", from)
                        .putExtra("lead", lead),
                )
            }
            Stats.event(this, "app_supporter_from_panel", mapOf("from" to from))
        }
    }

    // ------------------------------------------------------------ draft reader

    /** Set once the reader exists, so enterForeground in onCreate does not make it early. */
    private var readerReady = false

    /** 2.4: the draft reader (DraftReader), for Bubble Supporters. */
    private val reader: DraftReader by lazy {
        readerReady = true
        DraftReader(this, handler, object : DraftReader.Host {
            override fun screen() = Triple(screenW, screenH, resources.displayMetrics.densityDpi)

            override fun overlays(): List<android.graphics.Rect> = listOfNotNull(
                bubbleParams?.takeIf { bubble?.visibility == View.VISIBLE }?.let {
                    android.graphics.Rect(it.x, it.y, it.x + it.width, it.y + it.height)
                },
                panelRect(),
                if (panel == null) strip?.rect() else null,
                if (panel == null) strip?.moreRect() else null,
                if (panel == null) bar?.rect() else null,
                stoppedRect(),
            )

            override fun panelRect(): android.graphics.Rect? {
                val view = panel?.takeIf { it.visibility == View.VISIBLE && it.isAttachedToWindow } ?: return null
                val at = IntArray(2)
                view.getLocationOnScreen(at)
                if (view.width <= 0 || view.height <= 0) return null
                return android.graphics.Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
            }

            override fun foreground(withCapture: Boolean) = enterForeground(withCapture)

            override fun toPage(json: String) {
                if (panelLoaded) panelWeb?.evaluateJavascript("window.__bzReader&&window.__bzReader($json)", null)
            }

            override fun hideOverlays(hide: Boolean) {
                val v = if (hide) View.INVISIBLE else View.VISIBLE
                panel?.visibility = v
                bubble?.visibility = v
                strip?.hide(hide || panel != null)
                bar?.hide(hide || panel != null)
                stoppedPill?.visibility = v
            }

            override fun onStatus(status: DraftReader.Status) {
                if (status == DraftReader.Status.WAITING) help.warm()
                // Views on the main thread, whichever thread the status changed on; posts keep their order.
                val reading = status == DraftReader.Status.DRAFT
                handler.post {
                    // Reading again (or turned off): nothing to restart.
                    if (status != DraftReader.Status.STOPPED && status != DraftReader.Status.CONSENT) readerBack()
                    paintReadingLed(reading)
                }
            }

            override fun onBoard(board: DraftReader.Board?) = onDraft(board)

            override fun onLost() = readerStopped()

            override fun onRecording(on: Boolean) {
                // The notification carries the stop button for as long as it records.
                enterForeground()
                if (on) toast(str(R.string.record_on))
                // A new recording: the bar closed in the last one is back.
                barClosed = false
                syncBar()
            }

            override fun onRecorded(saved: Boolean?) = toast(
                str(when (saved) { true -> R.string.record_saved; false -> R.string.record_failed; null -> R.string.record_space }),
            )
        })
    }

    /** 2.5: the picks on the game's own draft screen (DraftStrip), and where they come from. */
    private var strip: DraftStrip? = null
    private var draftNow: DraftReader.Board? = null
    private var helpReady = false
    private val help: DraftHelp by lazy {
        helpReady = true
        DraftHelp(this, handler) { answer ->
            runCatching { DraftLog.note(this, answer) }
            if (draftNow != null && DraftReader.strip(this)) {
                val s = strip ?: DraftStrip(
                    this, windows, overlayType(), ::str,
                    onOpen = { openPanelOn("draft") },
                    onMap = { board, map -> reader.learnPlate(board.draft, board.mode, map) },
                    onRank = { board, slug ->
                        DraftReader.chooseRank(this, slug, "bar")
                        help.again(draftNow ?: board)
                    },
                ).also { strip = it }
                s.hide(panel != null)
                s.show(answer, screenW)
            }
        }
    }

    private fun onDraft(board: DraftReader.Board?) {
        val was = draftNow != null
        draftNow = board
        if (was != (board != null)) syncBar()
        if (board == null || !landscape) {
            strip?.remove()
            if (helpReady) help.update(null)
            return
        }
        if (DraftReader.strip(this)) strip?.board(board, screenW) else strip?.remove()
        help.update(board)
    }

    override fun onCreate() {
        super.onCreate()
        Film.init(this)
        windows = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        enterForeground()

        /*
         * The permission is re-checked here, not just in the activity.
         *
         * Without this the service would call `addView` regardless, and
         * `WindowManager` throws `BadTokenException` when the overlay
         * permission is absent — which killed the service, which the system
         * then restarted, which threw again.
         */
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        showBubble()
        syncBar()
        BubbleLook.prefs(this).registerOnSharedPreferenceChangeListener(lookListener)
        AppLang.prefs(this).registerOnSharedPreferenceChangeListener(langListener)
        running = true
        BubbleTileService.refresh(this)
        Welcome.bubbleUsed(this)
        Stats.event(this, "app_bubble_start")

        /*
         * Start loading the panel now, so the first tap opens a list rather
         * than a spinner. Delayed a moment so the bubble itself appears first,
         * and skipped if the service is already gone.
         */
        handler.postDelayed({ if (bubble != null) buildPanel() }, PANEL_PRELOAD_DELAY_MS)

        // The hourly reward and season check (1.40), in case the app screen never ran.
        AlertJob.schedule(this)

        // The post-game review (1.40): a look at the battle log every two minutes.
        handler.postDelayed(reviewLoop, REVIEW_FIRST_MS)

        // 2.4: the draft reader asks Android now, while the game is still loading, never in a draft.
        handler.postDelayed({ if (bubble != null) reader.onBubbleStart() }, READER_ASK_DELAY_MS)
    }

    // ------------------------------------------------------- post-game review

    /** The review the panel has not shown yet, as the JSON it is handed. */
    private var reviewPending: String? = null
    private var reviewWin = false
    private var reviewBadge: View? = null
    private var sessionBadge: View? = null
    private val reviewBusy = java.util.concurrent.atomic.AtomicBoolean(false)

    private val reviewLoop = object : Runnable {
        override fun run() {
            pollReview()
            // 1.47: every minute during a session, every two otherwise.
            handler.postDelayed(this, Review.nextPoll(applicationContext))
        }
    }

    /** 1.47: the "Game report ready" note and a supporter's win effects (BubbleFx). */
    private val fx by lazy { BubbleFx(this, windows, overlayType()) }
    /** 1.48: on fire after 3 wins in a row, frozen after 2 losses (StreakAura). */
    private val aura by lazy { StreakAura(this, windows, overlayType()) }

    /** Skipped with the screen off or no tag: nobody is about to look. */
    private fun pollReview() {
        if (bubble == null || Account.tag(this).isEmpty()) return
        if (getSystemService(PowerManager::class.java)?.isInteractive == false) return
        if (!reviewBusy.compareAndSet(false, true)) return
        val app = applicationContext
        Thread {
            val found = try {
                runCatching { Review.poll(app) }.getOrNull()
            } finally {
                reviewBusy.set(false)
            }
            val session = runCatching { Review.session(app) }.getOrNull()
            val losses = runCatching { Review.lossStreak(app) }.getOrNull()
            val streak = runCatching { Review.streak(app) }.getOrNull()
            handler.post {
                paintSessionBadge(session)
                maybeTilt(losses)
                applyStreak(streak)
                syncBar()
            }
            if (found != null) handler.post { onNewReview(found) }
        }.start()
    }

    // ------------------------------------------------------------ the stats bar (2.7)

    private var bar: GameBar? = null
    private var barAsked = 0
    /** 2.7.1: dropped on the X while only a recording had it up: away until the next one. */
    private var barClosed = false

    private val barDrop = object : GameBar.Drop {
        override fun over(x: Float, y: Float): Boolean {
            showCloseTarget()
            // By the finger, not the bar: it is as wide as the X's whole surroundings, and rests just under it.
            val over = kotlin.math.hypot(x - screenW / 2f, y - (screenH - dp(72) - dp(32))) < dp(56)
            setCloseTargetActive(over)
            return over
        }

        override fun hide() = hideCloseTarget()

        override fun closed() {
            buzz(bubble, "success")
            barClosed = true
            if (GameBar.on(this@BubbleService)) GameBar.setOn(this@BubbleService, false, "drag") else syncBar()
            toast(str(R.string.bar_closed))
        }
    }

    /** Up when the player wants it, in the game's landscape and out of a draft; its numbers are read again every time. */
    private fun syncBar() {
        val asked = ++barAsked
        val wanted = bubble != null && landscape && draftNow == null &&
            (GameBar.on(this) || DraftReader.recordingNow && GameBar.whenRecording(this) && !barClosed)
        if (!wanted) {
            bar?.remove()
            barResult = null
            return
        }
        val app = applicationContext
        Thread {
            fun put() {
                val n = runCatching { GameBar.read(app) }.getOrNull() ?: return
                handler.post {
                    // Something changed meanwhile: a newer look is on its way.
                    if (asked != barAsked || bubble == null) return@post
                    val b = bar ?: GameBar(this, windows, overlayType(), handler, ::str, barDrop).also { bar = it }
                    b.hide(panel != null)
                    b.show(n, screenW, screenH)
                    barResult?.let { b.ended(it) }
                    barResult = null
                }
            }
            put()
            if (SeasonData.isStale(app, SeasonPages.NOW) && runCatching { SeasonData.fetch(app, SeasonPages.NOW) }.getOrNull() != null) put()
        }.start()
    }

    /** A match that ended while the bar was away (a draft had begun): not told late. */
    private var barResult: GameBar.Result? = null

    // ------------------------------------------------------------ the reader stopped (2.7)

    private var stoppedPill: View? = null
    private var readerLost = false
    private val hideStopped = Runnable { removeStopped() }

    /**
     * Android ended the reader (the screen locked, the stop chip): 27 of 79
     * sessions in a week ended so, and nothing said it until the next draft
     * came without picks. A line by the bubble restarts it; after that a red
     * light stays on the bubble until it reads again.
     */
    private fun readerStopped() {
        readerLost = true
        paintReadingLed(false)
        removeStopped()
        val params = bubbleParams ?: return
        val onLeft = params.x + params.width / 2 < screenW / 2
        val pill = TextView(this).apply {
            text = str(R.string.reader_stopped)
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xF2101733.toInt())
                setStroke(dp(2), 0xFFFF5C72.toInt())
            }
            setOnClickListener {
                buzz(it)
                removeStopped()
                Stats.event(this@BubbleService, "app_reader_restart")
                reader.turnOn()
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or (if (onLeft) Gravity.LEFT else Gravity.RIGHT)
            x = if (onLeft) params.x + params.width else (screenW - params.x).coerceAtLeast(0)
            y = params.y.coerceIn(0, (screenH - dp(60)).coerceAtLeast(0))
        }
        runCatching { windows.addView(pill, lp) }.onSuccess { stoppedPill = pill }
        countStopped()
    }

    /** Its time only runs with the screen on: locking the phone is what most often ends the reader. */
    private fun countStopped() {
        handler.removeCallbacks(hideStopped)
        handler.removeCallbacks(waitStopped)
        if (stoppedPill == null) return
        if (getSystemService(PowerManager::class.java)?.isInteractive == false) handler.postDelayed(waitStopped, 2_000L)
        else handler.postDelayed(hideStopped, STOPPED_SHOW_MS)
    }
    private val waitStopped = Runnable { countStopped() }

    private fun removeStopped() {
        handler.removeCallbacks(hideStopped)
        handler.removeCallbacks(waitStopped)
        stoppedPill?.let { runCatching { windows.removeView(it) } }
        stoppedPill = null
    }

    private fun stoppedRect(): android.graphics.Rect? {
        val v = stoppedPill?.takeIf { it.visibility == View.VISIBLE && it.width > 0 } ?: return null
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        return android.graphics.Rect(at[0], at[1], at[0] + v.width, at[1] + v.height)
    }

    private fun readerBack() {
        readerLost = false
        removeStopped()
    }

    private fun onNewReview(found: Review.Found) {
        if (bubble == null) return
        reviewPending = found.json.toString()
        reviewWin = found.win
        paintReviewBadge()
        pulseBubble(found.win)
        // 2.7: on the stats bar too, if it is up; never late, after a draft that has begun.
        val r = GameBar.result(found)
        if (bar?.up == true) {
            bar?.ended(r)
            // The new elo, counted up to on the bar.
            syncBar()
        } else if (draftNow == null) {
            barResult = r
        }
        // Already open (rare: the game just ended with the panel up): show it now.
        if (panel != null && panelLoaded) applyPendingReview()
        if (panel == null) celebrate(found)
    }

    /**
     * 1.47: the report's moment. The game ended a minute or more ago (the
     * battle log is that slow), so the bubble says the report is ready rather
     * than pretending the game just ended; a supporter's win effects go off
     * with it. 1.48: the note only for those who turn it on (owner: it pops
     * up over the next game); the bubble's own badge and pulse still say it.
     */
    private fun celebrate(found: Review.Found) {
        val params = bubbleParams ?: return
        val spot = BubbleFx.Spot(params.x, params.y, params.width, screenW, screenH)
        if (BubbleLook.reportNote(this)) runCatching { fx.showNote(spot, found.win, str(R.string.report_ready)) }
        if (!BubbleLook.winFx(this)) return
        val kinds = buildSet {
            if (found.win) add(BubbleFx.Kind.WIN)
            if (found.star) add(BubbleFx.Kind.STAR)
            if (found.win && found.rankUp) add(BubbleFx.Kind.RANK_UP)
        }
        if (kinds.isEmpty()) return
        runCatching { fx.play(spot, kinds) }
        buzz(bubble, "success")
    }

    private fun resultColor(win: Boolean) = if (win) 0xFF35D07F.toInt() else 0xFFFF5C72.toInt()

    /**
     * 1.48: the streak look for the run the newest games make. A fire a loss
     * ends goes out in smoke, ice a win breaks shatters, a streak that went
     * cold fades. Never put up while the panel is open (its window would sit
     * above the panel): the next look, after it closes, puts it up. [force]:
     * the bubble was just rebuilt, so the look goes back on above it.
     */
    private fun applyStreak(streak: Review.Streak?, force: Boolean = false) {
        val params = bubbleParams
        val on = BubbleLook.streakFx(this)
        val want = if (params != null && on && streak != null) StreakAura.moodFor(streak.win, streak.count) else null
        val had = aura.mood
        if (want == null) {
            if (had != null) {
                aura.clear(
                    when {
                        params == null -> StreakAura.End.NOW
                        !on -> StreakAura.End.FADE
                        had.fire && streak?.win == false -> StreakAura.End.EXTINGUISH
                        !had.fire && streak?.win == true -> StreakAura.End.SHATTER
                        else -> StreakAura.End.FADE
                    },
                )
            }
            return
        }
        // The same look as before: left as it is (a poll must not set it flickering mid-game).
        if (params == null || (want == had && !force)) return
        if (panel != null) return
        // From fire straight to frost (or back), several games in one look: the old one leaves its way.
        if (had != null && had.fire != want.fire) aura.clear(if (had.fire) StreakAura.End.EXTINGUISH else StreakAura.End.SHATTER)
        val badge = dp(BubbleLook.badgeDp(BubbleLook.size(this)))
        val strength = if (resting) bubbleArt?.alpha ?: 1f else 1f
        aura.show(want, params.x, params.y, params.width, badge, strength, force)
    }

    /** A small ✓ or ✗ on the bubble's corner until the review has been seen. */
    private fun paintReviewBadge() {
        val host = bubble as? FrameLayout ?: return
        reviewBadge?.let { host.removeView(it) }
        reviewBadge = null
        if (reviewPending == null) {
            if (readingOn || readerLost) paintReadingLed()
            return
        }
        host.clipToPadding = false
        host.clipChildren = false
        val size = dp(18)
        val dot = TextView(this).apply {
            text = if (reviewWin) "✓" else "✗"
            setTextColor(Color.WHITE)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(resultColor(reviewWin))
                setStroke(dp(2), 0xFF050A1F.toInt())
            }
            elevation = dp(9).toFloat()
        }
        val lp = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
            topMargin = -dp(5)
            marginEnd = -dp(5)
        }
        host.addView(dot, lp)
        reviewBadge = dot
        if (readingOn || readerLost) paintReadingLed()
    }

    /**
     * Today's Ranked score across the foot of the bubble, "4–2 +38" (1.41):
     * the record on this phone and the elo moved since the day began. Nothing
     * before the day's first Ranked game, so a quiet day is a clean bubble.
     * Inside the window's padding, so nothing is clipped.
     */
    private fun paintSessionBadge(session: Review.Session?) {
        val host = bubble as? FrameLayout ?: return
        sessionBadge?.let { host.removeView(it) }
        sessionBadge = null
        if (session == null) return
        host.clipToPadding = false
        host.clipChildren = false
        val record = "${session.wins}–${session.losses}"
        val moved = session.elo?.takeIf { it != 0 }
        val delta = moved?.let { if (it > 0) " +$it" else " −${-it}" }.orEmpty()
        val label = SpannableString(record + delta).apply {
            if (moved != null) {
                setSpan(ForegroundColorSpan(resultColor(moved > 0)), record.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val pill = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            setPadding(dp(5), dp(1), dp(5), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(0xF0050A1F.toInt())
                setStroke(dp(1), 0x55FFFFFF)
            }
            elevation = dp(9).toFloat()
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply { bottomMargin = -dp(5) }
        host.addView(pill, lp)
        sessionBadge = pill
    }

    /** 2.6: the orange light on the bubble while the draft reader reads a draft. */
    private var readingLed: View? = null
    private var readingPulse: ValueAnimator? = null
    private var readingOn = false

    /**
     * 2.6 (owner, 2026-12-24: "a small indicator when it's reading the map like
     * a orange led light"): lit and breathing while the draft reader reads a
     * draft, out the moment it stops. On the top corner facing the screen, so
     * it shows with the bubble tucked half off the edge; on the other one when
     * the result badge has that corner. A view of its own: it stays bright
     * while the bubble rests and fades.
     */
    private fun paintReadingLed(on: Boolean = readingOn) {
        readingOn = on
        readingPulse?.cancel()
        readingPulse = null
        val host = bubble as? FrameLayout
        readingLed?.let { led -> (led.parent as? FrameLayout)?.removeView(led) }
        readingLed = null
        // 2.7: red and still while the reader is stopped and should not be.
        val lost = !on && readerLost
        if (!on && !lost || host == null) return
        val params = bubbleParams ?: return
        // Absolute sides: the bubble's edge is a place on the screen, whatever the language's direction.
        val onLeftEdge = params.x + params.width / 2 < screenW / 2
        val badgeRight = host.layoutDirection != View.LAYOUT_DIRECTION_RTL
        val right = if (reviewBadge != null && badgeRight == onLeftEdge) !onLeftEdge else onLeftEdge
        val glowSize = dp(18)
        val dotSize = dp(10)
        val glow = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (lost) 0x99FF3B4E.toInt() else 0x99FF9A1F.toInt())
            }
        }
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setGradientType(GradientDrawable.RADIAL_GRADIENT)
                setGradientRadius(dotSize * 0.62f)
                setColors(if (lost) intArrayOf(0xFFFFC2C8.toInt(), 0xFFFF3B4E.toInt(), 0xFFB00020.toInt()) else intArrayOf(0xFFFFE6B5.toInt(), 0xFFFF9A1F.toInt(), 0xFFE56500.toInt()))
                setStroke(dp(1.5), 0xFF050A1F.toInt())
            }
        }
        val led = FrameLayout(this).apply {
            elevation = dp(10).toFloat()
            outlineProvider = null
            contentDescription = str(if (lost) R.string.reader_stopped else R.string.reader_led)
            addView(glow, FrameLayout.LayoutParams(glowSize, glowSize, Gravity.CENTER))
            addView(dot, FrameLayout.LayoutParams(dotSize, dotSize, Gravity.CENTER))
        }
        host.clipToPadding = false
        host.clipChildren = false
        host.addView(
            led,
            FrameLayout.LayoutParams(glowSize, glowSize, Gravity.TOP or (if (right) Gravity.RIGHT else Gravity.LEFT)).apply {
                topMargin = -dp(5)
                if (right) {
                    rightMargin = -dp(5)
                } else {
                    leftMargin = -dp(5)
                }
            },
        )
        readingLed = led
        if (lost) return
        readingPulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val v = it.animatedValue as Float
                glow.alpha = 0.15f + 0.65f * v
                glow.scaleX = 0.7f + 0.3f * v
                glow.scaleY = glow.scaleX
                dot.alpha = 0.75f + 0.25f * v
            }
            start()
        }
    }

    /** One pulse: a bounce, and a ring in the result's colour growing out and fading. */
    private fun pulseBubble(win: Boolean) {
        val art = bubbleArt ?: return
        val host = bubble as? FrameLayout ?: return
        wakeBubble(animate = true)
        host.clipToPadding = false
        host.clipChildren = false
        val size = art.layoutParams.width
        val ring = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(3), resultColor(win))
            }
            // Behind the bubble and without a shadow: only the part growing past it shows.
            outlineProvider = null
        }
        host.addView(ring, 0, FrameLayout.LayoutParams(size, size))
        ring.animate().scaleX(1.22f).scaleY(1.22f).alpha(0f).setDuration(750)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { host.removeView(ring) }
            .start()
        art.animate().cancel()
        art.alpha = 1f
        art.animate().scaleX(1.2f).scaleY(1.2f).setDuration(150).withEndAction {
            art.animate().scaleX(0.94f).scaleY(0.94f).setDuration(130).withEndAction {
                art.animate().scaleX(1.08f).scaleY(1.08f).setDuration(110).withEndAction {
                    art.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
                }.start()
            }.start()
        }.start()
        scheduleRest()
    }

    /** Hands the review to the page, which reports back once it is on screen. */
    private fun applyPendingReview() {
        val json = reviewPending ?: return
        val script = "(function(r){var n=0;var i=setInterval(function(){" +
            "if(window.__bzShowReview){window.__bzShowReview(r);clearInterval(i)}" +
            "else if(++n>50){clearInterval(i)}},100)})(" + json + ")"
        panelWeb?.evaluateJavascript(script, null)
    }

    /** A spoken question for Ask (1.42), waiting for the page's hook. */
    private var pendingHeard: String? = null

    private fun applyPendingHeard() {
        val text = pendingHeard ?: return
        pendingHeard = null
        if (text.isEmpty()) return
        val script = "(function(q){var n=0;var i=setInterval(function(){" +
            "if(window.__bzAskHear){window.__bzAskHear(q);clearInterval(i)}" +
            "else if(++n>60){clearInterval(i)}},100)})(" + org.json.JSONObject.quote(text) + ")"
        panelWeb?.evaluateJavascript(script, null)
    }

    /** A tab the panel should switch to once its page can hear it (1.40). */
    private var pendingTab: String? = null

    /** With the Counters tab: the brawler a widget tap asked for. */
    private var pendingBrawler: Int? = null

    private fun openPanelOn(tab: String?, brawler: Int? = null) {
        pendingTab = tab?.takeIf { it in setOf("meta", "draft", "comps", "counters", "trophies", "history", "ask") }
        pendingBrawler = brawler
        if (panel == null) showPanel()
        if (panelLoaded) applyPendingTab()
    }

    /**
     * Asks the page to switch tab. The page registers its hook once React has
     * mounted, which can be after `onPageFinished`, so the script waits for it
     * (up to five seconds) instead of assuming.
     */
    private fun applyPendingTab() {
        val tab = pendingTab ?: return
        val brawler = pendingBrawler ?: 0
        pendingTab = null
        pendingBrawler = null
        // The brawler goes first: the Counters tab reads it as it mounts, and
        // takes it through its hook when it is already showing.
        val script = "(function(t,b){if(b>0){window.__bzPendingCounter=b;" +
            "if(window.__bzOpenCounter)window.__bzOpenCounter(b)}" +
            "var n=0;var i=setInterval(function(){" +
            "if(window.__bzOpenTab){window.__bzOpenTab(t);clearInterval(i)}" +
            "else if(++n>50){clearInterval(i)}},100)})(" + org.json.JSONObject.quote(tab) + "," + brawler + ")"
        panelWeb?.evaluateJavascript(script, null)
    }

    /**
     * Never resurrect on its own. The default `START_STICKY` tells Android to
     * restart a dead service, which for an overlay repeats whatever fault
     * killed it. An overlay should appear only when a person asks for it.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            // 2.4: the answer to "share your screen?" (ReaderConsentActivity).
            DraftReader.ACTION_GRANTED -> if (bubble != null) reader.onGranted(intent!!) else enterForeground(false)
            DraftReader.ACTION_TURN_ON -> if (bubble != null) reader.turnOn()
            DraftReader.ACTION_TURN_OFF -> if (bubble != null) reader.setWanted(false)
            DraftReader.ACTION_RECORD -> if (bubble != null) reader.toggleRecord()
            DraftReader.ACTION_DENIED -> if (bubble != null) reader.onDenied()
            // From the notification's Panel action: the same thing as tapping
            // the bubble, for a reader whose hand is already in the shade.
            ACTION_TOGGLE_PANEL -> if (bubble != null) togglePanel()
            // The "Counters" shortcut (1.40): the panel open on that tab.
            ACTION_OPEN_PANEL -> if (bubble != null) {
                openPanelOn(intent?.getStringExtra(EXTRA_TAB), intent?.getIntExtra(EXTRA_BRAWLER, 0)?.takeIf { it > 0 })
            }
            // Ask Bubble by voice (1.42, VoiceActivity): Ask opens with what was said.
            ACTION_ASK_HEARD -> if (bubble != null) {
                pendingHeard = intent?.getStringExtra(EXTRA_TEXT).orEmpty()
                openPanelOn("ask")
                if (panelLoaded) applyPendingHeard()
            }
            // 1.43: the Home tab's "Full review": a stored review, shown in the panel now.
            ACTION_SHOW_REVIEW -> if (bubble != null) {
                intent?.getStringExtra(EXTRA_TEXT)?.takeIf { it.startsWith("{") }?.let { json ->
                    reviewPending = json
                    reviewWin = runCatching { org.json.JSONObject(json).optString("result") == "victory" }.getOrDefault(false)
                    if (panel == null) showPanel()
                    if (panelLoaded) applyPendingReview()
                }
            }
            // 1.48, test build: every streak look in turn, 3.5 s each, then back to the real one.
            ACTION_TEST_STREAK -> if (bubble != null && BuildConfig.BUILD_TYPE == "qa") {
                val demo = listOf(
                    Review.Streak(true, 3, 0L), Review.Streak(true, 5, 0L), Review.Streak(true, 8, 0L),
                    Review.Streak(false, 1, 0L), Review.Streak(false, 2, 0L), Review.Streak(false, 3, 0L),
                    Review.Streak(true, 1, 0L),
                )
                demo.forEachIndexed { i, s -> handler.postDelayed({ if (bubble != null) applyStreak(s) }, i * 3500L) }
                handler.postDelayed({ if (bubble != null) applyStreak(runCatching { Review.streak(this) }.getOrNull()) }, demo.size * 3500L)
            }
            // 2.4, test build: the map list the panel sends, for a phone that cannot load the panel.
            ACTION_TEST_MAPS -> if (bubble != null && BuildConfig.BUILD_TYPE == "qa") {
                intent?.getStringExtra("json")?.takeIf { it.length <= 20_000 }?.let { reader.setMaps(it) }
                // 2.7: the session ends as if Android had ended it.
                if (intent?.getStringExtra("lose") == "1") reader.testLose()
                // 2.7: the stats bar with numbers to look at ("elo,wins,losses,moved"), then a match that ended.
                intent?.getStringExtra("bar")?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 4 }?.let { (elo, wins, losses, moved) ->
                    val ended = intent.getStringExtra("ended") == "1"
                    Thread {
                        val n = GameBar.sample(List(22) { i -> "Rank ${i + 1}" }, elo, wins, losses, moved, 1.61)
                        handler.post {
                            if (ended) bar?.ended(GameBar.Result(true, 100, 2, 1))
                            bar?.show(n, screenW, screenH)
                        }
                    }.start()
                }
                // The emulator check has no draft with all six in: the one on screen, with these enemies ("none": no
                // enemy yet) and this map; since 2.6 also another brawler of the player's ("mine"), or the bans ("banning" 1).
                intent?.getStringExtra("foes")?.let { ids ->
                    draftNow?.let { b ->
                        val foes = ids.split(',').mapNotNull { it.toIntOrNull() }
                        onDraft(
                            b.copy(
                                enemies = foes, map = intent.getStringExtra("map") ?: b.map, banning = intent.getStringExtra("banning") == "1",
                                mine = intent.getStringExtra("mine")?.toIntOrNull() ?: b.mine,
                            ),
                        )
                    }
                }
                // The emulator check cannot open the app's own pages from outside.
                when (intent?.getStringExtra("page")) {
                    "maps" -> MapsActivity::class.java
                    "reader" -> ReaderActivity::class.java
                    "bar" -> BarActivity::class.java
                    "stuck" -> StuckActivity::class.java
                    "supporter" -> SupporterActivity::class.java
                    else -> null
                }?.let { startActivity(Intent(this, it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            ACTION_TEST_REVIEW -> if (bubble != null && BuildConfig.BUILD_TYPE == "qa") {
                val app = applicationContext
                Thread {
                    val found = runCatching { Review.test(app) }.getOrNull()
                    handler.post {
                        if (found != null) onNewReview(found) else toast("No Ranked game in the battle log to review")
                    }
                }.start()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        if (readerReady) runCatching { reader.destroy() }
        strip?.remove()
        strip = null
        if (helpReady) runCatching { help.close() }
        hideQuickMenu()
        hideTiltCard()
        removeStopped()
        bar?.remove()
        bar = null
        runCatching { fx.clear() }
        runCatching { aura.clearAll() }
        BubbleLook.prefs(this).unregisterOnSharedPreferenceChangeListener(lookListener)
        AppLang.prefs(this).unregisterOnSharedPreferenceChangeListener(langListener)
        slide?.cancel()
        BubbleTileService.refresh(this)
        runCatching { installWatcher?.let { unregisterReceiver(it) } }
        installWatcher = null
        handler.removeCallbacksAndMessages(null)
        readingPulse?.cancel()
        readingPulse = null
        destroyPanel()
        hideCloseTarget()
        bubble?.let { runCatching { windows.removeView(it) } }
        bubble = null
        bubbleArt = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- bubble

    /**
     * Puts the bubble up. `at` is where a rebuilt bubble goes: its old y and
     * the side it rested on, so changing the size in the app does not throw
     * it back to the default corner.
     */
    private fun showBubble(at: Pair<Boolean, Int>? = null) {
        // One bubble, ever. A second `addView` on a restart would leave the
        // first orphaned on screen with nothing holding a reference to remove it.
        if (bubble != null) return

        val badge = dp(BubbleLook.badgeDp(BubbleLook.size(this)))
        val pad = dp(6) // room inside the window for the drop shadow to render

        /*
         * The player's own icon when an account is set, inside the gold ring;
         * the BrawlZone mark otherwise.
         *
         * The bubble sits over the game for a whole session, and wearing the
         * player's icon is what makes it theirs at a glance. Cropped to a
         * circle so it sits inside the ring rather than over it; the ring is
         * the badge, which stays the brand's mark around any face.
         */
        val playerIcon = Face.bitmap(this)
        val art = ImageView(this).apply {
            background = BubbleLook.badge(this@BubbleService)
            if (playerIcon != null) {
                setImageDrawable(
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                        .create(resources, playerIcon)
                        .apply { isCircular = true },
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                val ring = dp(4)
                setPadding(ring, ring, ring, ring)
            } else {
                setImageResource(R.drawable.bubble_glyph)
                // A quarter of the badge, which is 13dp at the normal size.
                val inset = badge / 4
                setPadding(inset, inset, inset, inset)
            }
            elevation = dp(6).toFloat()
        }

        val host = FrameLayout(this).apply {
            setPadding(pad, pad, pad, pad)
            // 1.48: the ring and the badge's shadow live in this padding. A
            // FrameLayout clips to its padding by default, which cut the ring
            // to a square until a result badge or a pulse switched it off.
            clipToPadding = false
            clipChildren = false
            addView(art, FrameLayout.LayoutParams(badge, badge))
        }
        /*
         * A Bubble Pass ring (1.43): on the badge's edge, filling the window's
         * shadow margin, above the art and under the corner badges. Legendary
         * rings turn on a hardware layer: the GPU rotates a cached picture.
         */
        Rings.byId(BubbleLook.ring(this))?.let { ring ->
            val ringView = Rings.view(this, ring, pad * 0.62f).apply {
                elevation = dp(7).toFloat()
                outlineProvider = null
            }
            host.addView(
                ringView,
                FrameLayout.LayoutParams(badge + pad * 2, badge + pad * 2).apply { setMargins(-pad, -pad, -pad, -pad) },
            )
            if (ring.legendary) (ringView as Spinner).spin()
        }
        // 2.1: a cap of snow over the holidays (Winter).
        if (Winter.snows(this)) host.addView(
            SnowCap(this, badge.toFloat()).apply {
                elevation = dp(8).toFloat()
                outlineProvider = null
            },
            FrameLayout.LayoutParams(badge + pad * 2, badge + pad * 2).apply { setMargins(-pad, -pad, -pad, -pad) },
        )

        val params = WindowManager.LayoutParams(
            badge + pad * 2,
            badge + pad * 2,
            overlayType(),
            // Not focusable: taps that miss the bubble must reach the game.
            // LAYOUT_IN_SCREEN so x/y are screen-absolute — without it the y is
            // measured below the status bar while MotionEvent.rawY is not, and
            // the two disagree by the inset height wherever they are compared.
            //
            // LAYOUT_NO_LIMITS is for tucking: without it the window manager
            // clamps an overlay to the screen, and "half off the edge" is
            // quietly moved back on.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val size = badge + pad * 2
            val onLeft = at?.first ?: false
            x = if (onLeft) 0 else screenW - size
            y = (at?.second ?: dp(160)).coerceIn(0, (screenH - size).coerceAtLeast(0))
        }

        /*
         * Drag and tap on one view, separated by distance rather than by timing.
         * A time-based split makes a slow deliberate tap register as a drag,
         * which is exactly what happens when someone is concentrating on a match.
         */
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        var startedTucked = false
        val slop = dp(10)

        host.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touching = true
                    // Held still for a moment: the quick menu (1.41).
                    longPressed = false
                    hideQuickMenu()
                    handler.removeCallbacks(longPress)
                    handler.postDelayed(longPress, LONG_PRESS_MS)
                    // Back to full strength under the finger, and out from
                    // the edge if it was tucked.
                    wakeBubble(animate = true)
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    startedTucked = params.x < 0 || params.x > screenW - params.width
                    dragging = false
                    art.animate().scaleX(0.90f).scaleY(0.90f).setDuration(90).start()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (longPressed) return@setOnTouchListener true
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        handler.removeCallbacks(longPress)
                        // Pressed while tucked: the slide out may still be
                        // running. The drag takes over from the edge, from
                        // where the finger is now, so the bubble never jumps.
                        if (startedTucked) {
                            slide?.cancel()
                            settleOnEdge(params)
                            startX = params.x
                            downX = event.rawX
                        }
                        // Close the panel the moment a drag starts: a panel
                        // anchored to a bubble that is moving looks broken.
                        removePanel()
                        showCloseTarget()
                    }
                    if (dragging) {
                        params.x = (startX + dx).roundToInt()
                            .coerceIn(0, screenW - params.width)
                        params.y = (startY + dy).roundToInt()
                            .coerceIn(0, screenH - params.height)
                        runCatching { windows.updateViewLayout(host, params) }
                        aura.follow(params)
                        setCloseTargetActive(overCloseTarget(params))
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touching = false
                    handler.removeCallbacks(longPress)
                    art.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    // The menu is open: lifting the finger leaves it there.
                    if (longPressed) {
                        scheduleRest()
                        return@setOnTouchListener true
                    }
                    val onTarget = dragging && overCloseTarget(params)
                    hideCloseTarget()

                    when {
                        onTarget -> {
                            buzz(host, "success")
                            stopSelf()
                        }
                        dragging -> {
                            snapToEdge(host, params)
                            if (readingOn || readerLost) paintReadingLed()
                        }
                        else -> {
                            buzz(host)
                            togglePanel()
                        }
                    }
                    scheduleRest()
                    true
                }

                else -> false
            }
        }

        bubble = host
        bubbleParams = params
        bubbleArt = art
        resting = false
        runCatching { windows.addView(host, params) }
            .onSuccess {
                scheduleRest()
                paintReviewBadge()
                paintSessionBadge(runCatching { Review.session(this) }.getOrNull())
                // 1.48: the streak look, back on above the (re)built bubble.
                applyStreak(runCatching { Review.streak(this) }.getOrNull(), force = true)
                // 2.6: and the reading light, if a draft is being read.
                paintReadingLed()
            }
            .onFailure {
                bubble = null
                bubbleParams = null
                bubbleArt = null
                stopSelf()
            }
    }

    /** A new size: the bubble is rebuilt where it was, panel closed first. */
    private fun rebuildBubble() {
        val view = bubble ?: return
        val params = bubbleParams ?: return
        val onLeft = params.x + params.width / 2 < screenW / 2
        val y = params.y
        handler.removeCallbacks(rest)
        slide?.cancel()
        removePanel()
        runCatching { windows.removeView(view) }
        bubble = null
        bubbleParams = null
        bubbleArt = null
        showBubble(onLeft to y)
    }

    // ------------------------------------------------------------ resting

    /** The bubble's x against its nearer edge, fully on screen. */
    private fun edgeX(params: WindowManager.LayoutParams): Int =
        if (params.x + params.width / 2 < screenW / 2) 0 else screenW - params.width

    /** The same edge, with half the badge past it. */
    private fun tuckedX(params: WindowManager.LayoutParams): Int {
        val half = params.width / 2
        return if (params.x + params.width / 2 < screenW / 2) -half else screenW - params.width + half
    }

    private fun settleOnEdge(params: WindowManager.LayoutParams) {
        if (params.x < 0 || params.x > screenW - params.width) {
            params.x = edgeX(params)
            bubble?.let { runCatching { windows.updateViewLayout(it, params) } }
            aura.follow(params)
        }
    }

    /**
     * Rest the bubble a few seconds after the last touch -- unless it is in
     * use. With the panel open the bubble is the way to close it, so it stays
     * where and how it is.
     */
    private fun scheduleRest() {
        handler.removeCallbacks(rest)
        if (bubble == null) return
        if (BubbleLook.idle(this) >= 100 && !BubbleLook.tuck(this)) return
        handler.postDelayed(rest, BubbleLook.IDLE_AFTER_MS)
    }

    private fun restBubble() {
        val art = bubbleArt ?: return
        val params = bubbleParams ?: return
        if (panel != null || touching || closeTarget != null) return
        resting = true
        art.animate().alpha(BubbleLook.idle(this) / 100f).setDuration(400).start()
        aura.rest(BubbleLook.idle(this) / 100f)
        // Not tucked while a review waits: the badge would be off the screen.
        if (BubbleLook.tuck(this) && reviewPending == null) slideTo(params, tuckedX(params), 260)
    }

    /** Full strength and fully on screen. */
    private fun wakeBubble(animate: Boolean) {
        handler.removeCallbacks(rest)
        val art = bubbleArt ?: return
        val params = bubbleParams ?: return
        resting = false
        art.animate().cancel()
        if (animate) art.animate().alpha(1f).setDuration(120).start() else art.alpha = 1f
        aura.wake()
        val target = edgeX(params)
        val outside = params.x < 0 || params.x > screenW - params.width
        if (!outside) return
        if (animate) {
            slideTo(params, target, 120)
        } else {
            slide?.cancel()
            params.x = target
            bubble?.let { runCatching { windows.updateViewLayout(it, params) } }
            aura.follow(params)
        }
    }

    private fun slideTo(params: WindowManager.LayoutParams, target: Int, ms: Long) {
        val view = bubble ?: return
        slide?.cancel()
        if (params.x == target) return
        slide = ValueAnimator.ofInt(params.x, target).apply {
            duration = ms
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                params.x = it.animatedValue as Int
                runCatching { windows.updateViewLayout(view, params) }
                aura.follow(params)
            }
            start()
        }
    }

    /** Rest against whichever side is nearer, the way every bubble on Android does. */
    private fun snapToEdge(view: View, params: WindowManager.LayoutParams) {
        val target = if (params.x + params.width / 2 < screenW / 2) 0 else screenW - params.width
        ValueAnimator.ofInt(params.x, target).apply {
            duration = 180
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                params.x = it.animatedValue as Int
                runCatching { windows.updateViewLayout(view, params) }
                aura.follow(params)
            }
        }.start()
    }

    // ---------------------------------------------------------- close target

    /**
     * A visible place to drop the bubble.
     *
     * Previously the dismiss gesture was "drag below 85% of the screen", which
     * is a rule the app knew and the user did not — so the only discoverable way
     * to close the bubble was to revoke its permission in Settings. A target
     * that appears when a drag begins makes the gesture teach itself.
     */
    private fun showCloseTarget() {
        if (closeTarget != null) return
        val size = dp(64)

        val art = ImageView(this).apply {
            setBackgroundResource(R.drawable.close_target)
            setImageResource(R.drawable.ic_close)
            val inset = dp(18)
            setPadding(inset, inset, inset, inset)
        }
        closeTargetArt = art

        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayType(),
            // Feedback, never a touch target: the bubble under the finger owns
            // the gesture, so this window must not intercept any of it.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(72)
        }

        art.alpha = 0f
        closeTarget = art
        runCatching { windows.addView(art, params) }
            .onSuccess { art.animate().alpha(1f).setDuration(140).start() }
            .onFailure { closeTarget = null }
    }

    private fun hideCloseTarget() {
        closeTarget?.let { runCatching { windows.removeView(it) } }
        closeTarget = null
        closeTargetArt = null
    }

    private fun setCloseTargetActive(active: Boolean) {
        // One tick on the way in, so the drop zone is felt as well as seen.
        if (active && !closeTargetHot) buzz(bubble, "drag")
        closeTargetHot = active
        closeTargetArt?.setBackgroundResource(
            if (active) R.drawable.close_target_active else R.drawable.close_target,
        )
    }

    private var closeTargetHot = false

    // ---------------------------------------------------------- quick menu

    private var quickMenu: View? = null
    private var longPressed = false
    private val longPress = Runnable { onLongPress() }

    private fun onLongPress() {
        if (bubble == null) return
        longPressed = true
        bubbleArt?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start()
        buzz(bubble, "long")
        showQuickMenu()
    }

    /**
     * Long-press the bubble (1.41): a short menu beside it to go straight to
     * a panel tab, or to My season in the app, instead of the panel opening
     * on whatever tab was used last. A tap outside closes it.
     */
    private fun showQuickMenu() {
        hideQuickMenu()
        removePanel()
        val params = bubbleParams ?: return
        // Supporters, like the reader it shares the screen with. First while it records: that is what the menu is opened for.
        val record = if (DraftReader.allowed(this)) "record" to (if (DraftReader.recordingNow) R.string.record_stop else R.string.record_start) else null
        val items = listOfNotNull(
            record.takeIf { DraftReader.recordingNow },
            "draft" to R.string.menu_draft,
            "counters" to R.string.menu_counters,
            "meta" to R.string.menu_meta,
            "trophies" to R.string.menu_trophies,
            "history" to R.string.menu_history,
            "season" to R.string.menu_season,
            "bar" to (if (GameBar.on(this)) R.string.bar_hide else R.string.bar_title),
            record.takeIf { !DraftReader.recordingNow },
        )
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xF2101733.toInt())
                setStroke(dp(2), 0xFF050A1F.toInt())
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            elevation = dp(10).toFloat()
        }
        for ((key, label) in items) {
            column.addView(
                TextView(this).apply {
                    text = str(label)
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(14), dp(10), dp(20), dp(10))
                    isClickable = true
                    setOnTouchListener { v, e ->
                        when (e.actionMasked) {
                            MotionEvent.ACTION_DOWN -> v.setBackgroundColor(0x33FFC53D)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.setBackgroundColor(Color.TRANSPARENT)
                        }
                        false
                    }
                    setOnClickListener {
                        buzz(it)
                        hideQuickMenu()
                        if (key == "record") {
                            Stats.event(this@BubbleService, "app_record_tap", mapOf("from" to "bubble", "on" to DraftReader.recordingNow))
                            reader.toggleRecord()
                        } else if (key == "bar") {
                            GameBar.setOn(this@BubbleService, !GameBar.on(this@BubbleService), "bubble")
                        } else if (key == "season") {
                            runCatching {
                                startActivity(Intent(this@BubbleService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        } else {
                            openPanelOn(key)
                        }
                    }
                },
            )
        }
        val onLeft = params.x + params.width / 2 < screenW / 2
        val menuParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or (if (onLeft) Gravity.START else Gravity.END)
            x = if (onLeft) params.x + params.width else (screenW - params.x).coerceAtLeast(0)
            y = params.y.coerceIn(0, (screenH - dp(340)).coerceAtLeast(0))
        }
        column.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                hideQuickMenu()
                true
            } else {
                false
            }
        }
        column.alpha = 0f
        runCatching { windows.addView(column, menuParams) }
            .onSuccess {
                quickMenu = column
                column.animate().alpha(1f).setDuration(120).start()
            }
    }

    private fun hideQuickMenu() {
        quickMenu?.let { runCatching { windows.removeView(it) } }
        quickMenu = null
    }

    // ---------------------------------------------------------- tilt guard

    private var tiltCard: View? = null
    private val hideTilt = Runnable { hideTiltCard() }

    /**
     * Three Ranked losses in a row (1.41): a small card beside the bubble
     * suggesting a short break. Once per losing streak (keyed on the newest
     * loss), at most twice a day, gone after 15 s or a tap. Kind, not a nag.
     * "Don't show again" on the card, or the switch in the app (1.42), turns
     * it off for good.
     */
    private fun maybeTilt(losses: Pair<Int, Long>?) {
        if (!BubbleLook.tilt(this)) return
        val (streak, at) = losses ?: return
        if (streak < TILT_AFTER || bubble == null) return
        // Only a streak still being played: not three losses from this morning.
        if (System.currentTimeMillis() - at > 30 * 60 * 1000L) return
        val p = getSharedPreferences(TILT_PREFS, MODE_PRIVATE)
        if (p.getLong("last", 0L) >= at) return
        val today = java.time.LocalDate.now().toString()
        val count = if (p.getString("day", null) == today) p.getInt("count", 0) else 0
        if (count >= TILT_PER_DAY) return
        p.edit().putLong("last", at).putString("day", today).putInt("count", count + 1).apply()
        showTiltCard(streak)
    }

    private fun showTiltCard(streak: Int) {
        hideTiltCard()
        val params = bubbleParams ?: return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xF2101733.toInt())
                setStroke(dp(2), 0xFF050A1F.toInt())
            }
            setPadding(dp(12), dp(10), dp(14), dp(10))
            elevation = dp(10).toFloat()
        }
        card.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.pin_phew)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(10) }
            },
        )
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(
            TextView(this).apply {
                text = str(R.string.tilt_title).format(streak)
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
            },
        )
        words.addView(
            TextView(this).apply {
                text = str(R.string.tilt_text)
                setTextColor(0xFFB8C2E0.toInt())
                textSize = 12f
                maxWidth = dp(200)
            },
        )
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        actions.addView(
            TextView(this).apply {
                text = str(R.string.tilt_ok)
                setTextColor(0xFFFFC53D.toInt())
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
            },
        )
        // Its own tap target: the rest of the card only closes it.
        actions.addView(
            TextView(this).apply {
                text = str(R.string.tilt_never)
                setTextColor(0xFF8F9AC0.toInt())
                textSize = 12f
                setPadding(dp(16), dp(4), dp(4), dp(4))
                setOnClickListener {
                    buzz(it)
                    BubbleLook.setTilt(this@BubbleService, false)
                    hideTiltCard()
                    Toast.makeText(this@BubbleService, str(R.string.tilt_off), Toast.LENGTH_LONG).show()
                }
            },
        )
        words.addView(actions)
        card.addView(words)
        card.setOnClickListener {
            buzz(it)
            hideTiltCard()
        }
        card.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                hideTiltCard()
                true
            } else {
                false
            }
        }
        val onLeft = params.x + params.width / 2 < screenW / 2
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or (if (onLeft) Gravity.START else Gravity.END)
            x = if (onLeft) params.x + params.width else (screenW - params.x).coerceAtLeast(0)
            y = params.y.coerceIn(0, (screenH - dp(120)).coerceAtLeast(0))
        }
        card.alpha = 0f
        card.translationY = dp(8).toFloat()
        runCatching { windows.addView(card, lp) }
            .onSuccess {
                tiltCard = card
                buzz(bubble, "drag")
                card.animate().alpha(1f).translationY(0f).setDuration(220).start()
                handler.removeCallbacks(hideTilt)
                handler.postDelayed(hideTilt, TILT_SHOW_MS)
            }
    }

    private fun hideTiltCard() {
        handler.removeCallbacks(hideTilt)
        tiltCard?.let { runCatching { windows.removeView(it) } }
        tiltCard = null
    }

    /**
     * A short haptic tick through the view's own feedback (1.41): no VIBRATE
     * permission, and it follows the phone's touch-feedback setting.
     */
    private fun buzz(view: View?, kind: String = "tap") {
        val constant = when (kind) {
            "success" -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
            "error" -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            "drag" -> HapticFeedbackConstants.CLOCK_TICK
            "long" -> HapticFeedbackConstants.LONG_PRESS
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        runCatching { view?.performHapticFeedback(constant) }
    }

    /** Whether the bubble's centre is inside the drop zone around the target. */
    private fun overCloseTarget(params: WindowManager.LayoutParams): Boolean {
        val cx = params.x + params.width / 2f
        val cy = params.y + params.height / 2f
        val targetX = screenW / 2f
        val targetY = screenH - dp(72) - dp(32)
        return abs(cx - targetX) < dp(80) && abs(cy - targetY) < dp(80)
    }

    // ----------------------------------------------------------------- panel

    /** Whether a screen coordinate falls inside the bubble's window. */
    private fun onBubble(x: Float, y: Float): Boolean {
        val bp = bubbleParams ?: return false
        return x >= bp.x && x <= bp.x + bp.width && y >= bp.y && y <= bp.y + bp.height
    }

    /**
     * How big the panel should be right now.
     *
     * Brawl Stars is played in landscape, which is where this is actually used
     * and the one case the first version got wrong: `screenH * 0.62` is 520dp
     * of a portrait phone but only 255dp of a landscape one, so the panel
     * arrived barely three tier rows tall with everything else below the fold.
     *
     * Landscape has height to spare nowhere and width to spare everywhere, so
     * it takes nearly the full height and grows sideways instead.
     */
    /**
     * Where the panel goes, given where the bubble is.
     *
     * Beside the bubble first, underneath only as a fallback. Anchoring below
     * works in portrait and is impossible in landscape: the panel is nearly the
     * full height of the screen, so "below the bubble" lands off-screen and the
     * clamp that pulls it back drops it squarely *on top of* the bubble. The
     * panel then swallowed the taps meant for the bubble, and the only way to
     * reopen it was to rotate back — measured on an emulator, bubble at
     * (0,420) under a panel occupying (0,95) to (1208,1080).
     *
     * Beside also reads better: the bubble stays visible as the thing the panel
     * belongs to, instead of being hidden by its own panel.
     */
    private fun placePanel(params: WindowManager.LayoutParams, w: Int, h: Int) {
        val bp = bubbleParams
        if (bp == null) {
            params.x = ((screenW - w) / 2).coerceAtLeast(0)
            params.y = ((screenH - h) / 2).coerceAtLeast(0)
            return
        }

        val gap = dp(8)
        // The draft reader on, in landscape: the panel stands on the brawler
        // grid only. Right of the team board (it ends about 0.8 of the game's
        // height from the left) and below the mode and map plate (the top
        // tenth), clear of a bubble on the right edge, so the reader sees
        // everything it reads with the panel open.
        if (landscape && readerReady && reader.capturing) {
            val top = (screenH * 0.115f).roundToInt() + gap
            // Where the reader found the draft's column: it moves with the phone's cut-out.
            val column = draftNow
            val boardRight = (if (column != null) column.left + (column.unit * 0.82f).roundToInt() else (screenH * 0.80f).roundToInt()) + gap
            val bubbleLeft = bp.x + bp.width / 2 < screenW / 2
            var right = if (bubbleLeft) screenW - gap else bp.x - gap
            var width = minOf(w, right - boardRight)
            if (width < dp(320)) {
                right = screenW - gap
                width = minOf(w, right - boardRight).coerceAtLeast(minOf(w, dp(320)))
            }
            params.width = width
            params.x = (right - width).coerceAtLeast(0)
            params.height = minOf(h, screenH - top - gap)
            params.y = top
            return
        }
        val onLeft = bp.x + bp.width / 2 < screenW / 2
        val beside = if (onLeft) bp.x + bp.width + gap else bp.x - w - gap

        if (beside >= 0 && beside + w <= screenW) {
            params.x = beside
            // Centred on the bubble vertically, so the two read as one object.
            params.y = (bp.y + bp.height / 2 - h / 2).coerceIn(0, (screenH - h).coerceAtLeast(0))
            return
        }

        params.x = (bp.x + bp.width / 2 - w / 2).coerceIn(0, (screenW - w).coerceAtLeast(0))
        val below = bp.y + bp.height + gap
        params.y = if (below + h <= screenH) below else (bp.y - h - gap).coerceAtLeast(0)
    }

    private fun panelSize(): Pair<Int, Int> =
        if (landscape) {
            minOf(dp(460), screenW - dp(48)) to minOf(dp(520), screenH - dp(36))
        } else {
            minOf(dp(360), screenW - dp(24)) to minOf(dp(520), (screenH * 0.62f).roundToInt())
        }

    /**
     * Rotation. The game is landscape, so this fires in normal use, not as an
     * edge case.
     *
     * Both windows hold absolute coordinates that were valid for the previous
     * orientation: after a rotation the bubble's x can sit past the new width,
     * and the panel is sized for the wrong axis. Nothing recomputed either, so
     * turning the phone to play was enough to strand both off-screen.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        bubbleParams?.let { params ->
            params.x = params.x.coerceIn(0, (screenW - params.width).coerceAtLeast(0))
            params.y = params.y.coerceIn(0, (screenH - params.height).coerceAtLeast(0))
            // Rest against whichever edge is now nearer, so it never lands
            // stranded in the middle of the play area.
            slide?.cancel()
            params.x = if (params.x + params.width / 2 < screenW / 2) 0 else screenW - params.width
            bubble?.let { runCatching { windows.updateViewLayout(it, params) } }
            aura.follow(params)
            syncBar()
            // Untucked by the snap above; it rests again in a moment.
            bubbleArt?.alpha = 1f
            resting = false
            scheduleRest()
        }

        // The remembered position belongs to the orientation it was chosen in.
        panelX = null
        panelY = null

        panel?.let { view ->
            val params = panelParams ?: return@let
            val (w, h) = panelSize()
            params.width = w
            params.height = h
            placePanel(params, w, h)
            runCatching { windows.updateViewLayout(view, params) }
        }
    }

    private fun togglePanel() {
        Log.d(TAG, "togglePanel: panel=" + (panel != null) +
            " sinceOutside=" + (SystemClock.uptimeMillis() - outsideClosedAt))
        if (panel != null) {
            collapsePanel()
            return
        }
        // The outside-touch of this same gesture already closed it; opening now
        // would undo the close the user just asked for.
        if (SystemClock.uptimeMillis() - outsideClosedAt < SAME_GESTURE_MS) return
        showPanel()
    }

    /** Immediate teardown. Used where an animation would be wrong: the service
     *  shutting down, or a drag that has already started moving the anchor.
     *
     *  Only the *window* goes. The panel's views and its loaded page are kept
     *  for the next open; `destroyPanel` is what lets go of them. */
    private fun removePanel() {
        panelGeneration += 1
        // The kept view rather than `panel`: a collapse clears `panel` before
        // its animation finishes, and bumping the generation above cancels
        // that collapse's own removal -- so a drag that starts mid-collapse
        // would otherwise leave the window on screen with nothing to take it
        // down.
        (panel ?: panelRoot)?.let { view ->
            view.animate().cancel()
            if (view.isAttachedToWindow) runCatching { windows.removeView(view) }
        }
        panel = null
        panelParams = null
        strip?.hide(false)
        bar?.hide(false)
    }

    /** Lets go of the kept panel and its WebView. Only when the service ends. */
    private fun destroyPanel() {
        removePanel()
        panelWeb?.let { web ->
            runCatching {
                web.stopLoading()
                web.destroy()
            }
        }
        panelWeb = null
        panelBar = null
        panelRoot = null
        panelSpinner = null
        panelRetry = null
        panelOffline = null
    }

    /**
     * Collapse into the bubble rather than vanish.
     *
     * Scaling toward the bubble's own position is what makes the bubble read as
     * where the panel *went*, instead of two unrelated things one of which
     * disappeared. The pivot is the bubble's centre expressed in the panel's
     * coordinate space, so the panel converges on the bubble wherever either
     * one happens to be parked.
     *
     * `panel` is cleared before the animation runs, so a second tap during
     * those few frames reopens straight away -- see the generation check below.
     */
    private fun collapsePanel() {
        val view = panel ?: return
        val params = panelParams
        panel = null
        panelParams = null
        val generation = ++panelGeneration
        strip?.hide(false)
        bar?.hide(false)
        Log.d(TAG, "collapsePanel: animating out")

        val bp = bubbleParams
        if (params != null && bp != null) {
            view.pivotX = (bp.x + bp.width / 2 - params.x).toFloat()
            view.pivotY = (bp.y + bp.height / 2 - params.y).toFloat()
        }

        /*
         * The removal must not depend on the animation finishing.
         *
         * `withEndAction` never runs if the animation is cancelled or never
         * ticks — and a WebView stalling the render thread is enough to do
         * that. Measured on an emulator: the panel collapsed once, then its
         * window stayed on screen forever with `panel` already null, so every
         * later tap toggled a field that no longer matched what was displayed.
         *
         * So the animation is decoration and the delayed removal is the
         * contract. `drop` is idempotent, so whichever arrives first wins.
         *
         * And it only acts for *this* collapse. Since 1.25 the same view is
         * reused, so a tap that reopens the panel inside these few frames puts
         * this very view back on screen -- and without the generation check
         * the removals still queued from the collapse would take the reopened
         * panel straight down again.
         */
        var dropped = false
        val drop = {
            if (!dropped) {
                dropped = true
                if (generation == panelGeneration) {
                    Log.d(TAG, "collapsePanel: removing window")
                    runCatching { windows.removeView(view) }
                }
            }
        }

        view.animate()
            .scaleX(0.12f)
            .scaleY(0.12f)
            .alpha(0f)
            .setDuration(COLLAPSE_MS)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction(drop)
            .start()

        view.postDelayed(drop, COLLAPSE_MS + 60)
        handler.postDelayed(drop, COLLAPSE_MS + 120)
        scheduleRest()
    }

    /**
     * What the loaded page was told about the account, so a change can be
     * noticed. The page reads the tag and the filters once, when it loads.
     */
    private fun accountKey(): String =
        Account.tag(this) + "|" + Account.filter(this) + "|" + Account.hide(this) +
            "|" + AppLang.chosen(this) + "|" + Skins.current(this).id

    /**
     * The panel's views, built once and reused for every open.
     *
     * Until 1.24 every tap built a new WebView and fetched the page again, so
     * the panel opened on a spinner -- a third of a second on Wi-Fi in the
     * recording, and much longer on mobile data, mid-draft, against a pick
     * timer, which is the one moment the panel exists for. The tab, mode, map
     * and draft were already kept in the page's localStorage, so nothing was
     * lost by reloading -- only time. Keeping the views means reopening is
     * just putting the window back.
     *
     * Detaching a WebView from its window does not unload it: the page, its
     * scroll position and its state all survive until `destroyPanel`.
     */
    private fun buildPanel(): PanelFrame {
        panelRoot?.let { return it }

        val root = PanelFrame(this).apply {
            clipToOutline = true
            elevation = dp(12).toFloat()
        }

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        /*
         * One bar (2.0): the handle, who is playing, Ask, more and close. All
         * of it but the buttons is the grab area, so the touch target is far
         * larger than the handle that advertises it.
         */
        val grab = PanelBar(
            this,
            onCard = { panelCall("__bzCard") },
            onAsk = { panelWeb?.evaluateJavascript("window.__bzOpenTab&&window.__bzOpenTab('ask')", null) },
            onMore = { panelCall("__bzMore") },
            onClose = { collapsePanel() },
        )
        column.addView(grab, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(PanelBar.HEIGHT),
        ))

        /*
         * Said when the list on screen is the saved copy rather than a fresh
         * one. A stale list presented as live is worse than no list, so the
         * fallback below is only acceptable because this says what it is.
         */
        val offline = TextView(this).apply {
            text = str(R.string.panel_offline)
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFC53D"))
            setBackgroundColor(Color.parseColor("#1F1A0B"))
            setPadding(dp(8), dp(4), dp(8), dp(4))
            visibility = View.GONE
        }
        column.addView(offline, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        /* A spinner over the WebView, because a blank dark rectangle while the
           page loads is indistinguishable from a panel that failed to open.
           Only ever shown before the first load: a refresh happens behind the
           page already on screen. */
        val body = FrameLayout(this)
        val spinner = ProgressBar(this).apply {
            isIndeterminate = true
        }

        /* Shown in place of the page when the load fails and there is no saved
           copy to fall back on; tapping reloads. */
        val retry = TextView(this).apply {
            text = str(R.string.panel_retry)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#98A3C4"))
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        val web = PanelWebView(this).apply {
            alpha = 0f
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    view?.evaluateJavascript(Account.bootstrapScript(this@BubbleService), null)
                    view?.evaluateJavascript("document.documentElement.setAttribute('data-hd','1')", null)
                    wearSkin()
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    spinner.visibility = View.GONE
                    if (panelFailed) return
                    panelLoaded = true
                    wearSkin()
                    applyPendingTab()
                    applyPendingReview()
                    applyPendingHeard()
                    offline.visibility = if (panelFromCache) View.VISIBLE else View.GONE
                    // Back to normal caching for the next load: the cache-only
                    // mode is for this one fallback, never a setting that sticks.
                    view?.settings?.cacheMode = WebSettings.LOAD_DEFAULT
                    if (view != null && view.alpha < 1f) {
                        view.animate().alpha(1f).setDuration(160).start()
                    }
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    if (!request.isForMainFrame) return
                    // Offline with nothing saved yet, or online and the site is
                    // unreachable. Either way there is no list to show.
                    panelFailed = true
                    panelLoaded = false
                    view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                    spinner.visibility = View.GONE
                    offline.visibility = View.GONE
                    retry.visibility = View.VISIBLE
                    view.visibility = View.GONE
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val url = request.url
                    if (url.path?.startsWith("/bubble/panel") == true) return false
                    openExternally(url)
                    return true
                }
            }

            setDownloadListener { url, _, _, _, _ -> openExternally(Uri.parse(url)) }

            addJavascriptInterface(AppBridge(), "BrawlZoneApp")
        }
        body.addView(web, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        body.addView(spinner, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        ))
        body.addView(retry, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.CENTER,
        ))
        retry.setOnClickListener {
            retry.visibility = View.GONE
            web.visibility = View.VISIBLE
            web.alpha = 0f
            spinner.visibility = View.VISIBLE
            loadPanel()
        }
        column.addView(body, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))

        root.addView(column, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))

        /*
         * Dragging the panel itself. Same distance-based split as the bubble, so
         * a press that drifts a couple of pixels still counts as a press on the
         * close button rather than becoming a drag.
         *
         * Reads the live `panelParams` rather than capturing one: the views
         * outlive any single open, and each open builds its own params.
         */
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        val slop = dp(8)
        var moving = false

        grab.setOnTouchListener { _, event ->
            val params = panelParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moving = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moving && (abs(dx) > slop || abs(dy) > slop)) moving = true
                    if (moving) {
                        params.x = (startX + dx).roundToInt()
                            .coerceIn(0, (screenW - params.width).coerceAtLeast(0))
                        params.y = (startY + dy).roundToInt()
                            .coerceIn(0, (screenH - params.height).coerceAtLeast(0))
                        runCatching { windows.updateViewLayout(root, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Remembered only when it actually moved, so a stray tap on
                    // the header does not pin the panel to its current spot.
                    if (moving) {
                        panelX = params.x
                        panelY = params.y
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) grab.performClick()
                    true
                }

                else -> false
            }
        }

        /*
         * Ask the window for the keyboard's height, and react when it changes.
         *
         * `ime()` insets are the only reliable answer: the older tricks measure
         * a *resizing* window against the screen, and this window never resizes
         * because its size is written into its LayoutParams. Below API 30 there
         * is no ime() type, and no repositioning happens — the keyboard covers
         * the panel there exactly as it did before, which is the same behaviour
         * those devices already had rather than a regression.
         */
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                fitPanelAroundIme(insets.getInsets(WindowInsets.Type.ime()).bottom)
                insets
            }
        }

        panelRoot = root
        panelWeb = web
        panelBar = grab
        panelSpinner = spinner
        panelRetry = retry
        panelOffline = offline

        dressPanel()
        loadPanel()
        return root
    }

    /** The panel in the app's colours (2.0) and the bubble's theme; looked at again on every open. */
    private fun dressPanel() {
        val skin = Skins.wrap(this)
        val round = dp(22).toFloat()
        panelRoot?.background = GradientDrawable().apply {
            setColor(skin.getColor(R.color.background))
            cornerRadius = round
        }
        // Over the page, not under it: the rim has to survive what it frames.
        panelRoot?.foreground = GradientDrawable().apply {
            cornerRadius = round
            setStroke(dp(2), BubbleLook.theme(this@BubbleService).bottom)
        }
        panelWeb?.setBackgroundColor(skin.getColor(R.color.background))
        panelBar?.dress(skin)
    }

    private fun wearSkin() {
        Skins.script(Skins.wrap(this)).takeIf { it.isNotEmpty() }?.let { panelWeb?.evaluateJavascript(it, null) }
    }

    /** One of the page's own hooks, when the page has it. */
    private fun panelCall(hook: String) {
        panelWeb?.evaluateJavascript("window.$hook&&window.$hook()", null)
    }

    /** (Re)loads the page into the kept WebView, behind whatever it shows now. */
    private fun loadPanel() {
        val web = panelWeb ?: return
        panelFailed = false
        panelLoadedAt = SystemClock.elapsedRealtime()
        panelAccount = accountKey()
        /*
         * Out of signal: the copy the WebView already has, rather than an
         * error. Mid-draft is when the panel is needed most and reachable
         * least, and the list from an hour ago is a far better answer than
         * "could not reach" -- the data only moves every two hours anyway.
         *
         * Decided before loading rather than as a retry after a failure. A
         * failed load finishes on WebView's own error page, in an order relative
         * to the error callback that is not guaranteed, and retrying from there
         * could flash that page in the panel.
         */
        panelFromCache = !isOnline()
        web.settings.cacheMode =
            if (panelFromCache) WebSettings.LOAD_CACHE_ELSE_NETWORK else WebSettings.LOAD_DEFAULT
        // 1.42: the bubble's theme rides in the hash too, so the panel opens in it.
        // 2.0: hd=1, the app draws the header (PanelBar) and the page leaves its own out.
        web.loadUrl(PANEL_URL + "&hd=1&th=" + BubbleLook.theme(this).id)
    }

    /**
     * Whether the page on screen should be fetched again as the panel opens.
     *
     * The account is the important one: the page reads the tag and the filters
     * once, on load, so a page kept alive across a change in the app's own
     * screen would carry on filtering for the old account.
     */
    private fun panelNeedsRefresh(): Boolean {
        // Offline, a page already on screen is the best there is: reloading it
        // could only swap a good list for an error. Without one, try the cache.
        if (!isOnline()) return !panelLoaded
        return panelFailed ||
            panelFromCache ||
            panelAccount != accountKey() ||
            SystemClock.elapsedRealtime() - panelLoadedAt > PANEL_STALE_MS
    }

    /** Whether there is a network that claims to reach the internet. */
    private fun isOnline(): Boolean = runCatching {
        val connectivity = getSystemService(ConnectivityManager::class.java)
            ?: return@runCatching true
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    /**
     * The panel is a WebView pointed at the site's own compact view.
     *
     * Deliberately not a reimplementation of the picks in Kotlin. The numbers,
     * the sampling caveats and the wording all live in one place already, and a
     * second copy in an app that ships on its own schedule would drift from the
     * site within a patch or two.
     */
    private fun showPanel() {
        val params = bubbleParams ?: return
        // The panel has the whole draft; the strip waits under it.
        strip?.hide(true)
        bar?.hide(true)
        removeStopped()
        // 1.47: the report note and effects make way for the panel.
        runCatching { fx.clear() }
        // One more draft with the bubble, for the review prompt (1.40).
        Alerts.countDraft(this)
        // On the edge and solid before anything is placed against it: the panel
        // sits beside the bubble, and beside a tucked one is half off-screen.
        wakeBubble(animate = false)
        handler.removeCallbacks(rest)
        val root = buildPanel()

        // A collapse still animating out holds the same view. Take it down now
        // rather than waiting; bumping the generation makes the collapse's own
        // queued removals leave the reopened panel alone.
        if (root.isAttachedToWindow) {
            panelGeneration += 1
            root.animate().cancel()
            runCatching { windows.removeView(root) }
        }

        dressPanel()
        val reloading = panelNeedsRefresh()
        if (reloading) {
            if (!panelLoaded) {
                panelRetry?.visibility = View.GONE
                panelWeb?.visibility = View.VISIBLE
                panelSpinner?.visibility = View.VISIBLE
            }
            loadPanel()
        } else if (panelLoaded && !isOnline()) {
            // The page kept from earlier is the saved list now; say so.
            panelOffline?.visibility = View.VISIBLE
        }
        // A waiting post-game review (1.40); a page being reloaded gets it when it finishes.
        if (!reloading && panelLoaded) applyPendingReview()

        val (width, height) = panelSize()

        val panelParams = WindowManager.LayoutParams(
            width,
            height,
            overlayType(),
            /*
             * Focusable so the WebView scrolls and BACK reaches us, but NOT
             * touch-modal, so every touch outside these bounds still reaches the
             * bubble and the game beneath. WATCH_OUTSIDE_TOUCH turns those
             * outside touches into a dismiss.
             */
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            /*
             * Ask the system to make room rather than draw over us. On its own
             * this does nothing to a fixed-size overlay, but it is what makes
             * the window a participant in IME insets at all, which is how
             * `fitPanelAroundIme` ever hears that the keyboard opened.
             */
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        /*
         * A position the user dragged the panel to survives; otherwise it is
         * placed beside the bubble. Both go through the same clamp, so a spot
         * remembered from a previous orientation can never strand the panel
         * off-screen after a rotation.
         */
        val rememberedX = panelX
        val rememberedY = panelY
        if (rememberedX != null && rememberedY != null) {
            panelParams.x = rememberedX.coerceIn(0, (screenW - width).coerceAtLeast(0))
            panelParams.y = rememberedY.coerceIn(0, (screenH - height).coerceAtLeast(0))
        } else {
            placePanel(panelParams, width, height)
        }

        root.animate().cancel()
        root.alpha = 0f
        root.scaleX = 0.12f
        root.scaleY = 0.12f
        root.pivotX = (params.x + params.width / 2 - panelParams.x).toFloat()
        root.pivotY = (params.y + params.height / 2 - panelParams.y).toFloat()

        panel = root
        this.panelParams = panelParams
        panelGeneration += 1
        runCatching { windows.addView(root, panelParams) }
            .onSuccess {
                root.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(180)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            .onFailure {
                panel = null
                this.panelParams = null
            }
    }

    /**
     * A WebView that will not let the keyboard take the screen.
     *
     * In landscape Android's IME defaults to "extract" mode: it covers the whole
     * display with its own full-width text field and its own editor, on the
     * reasonable assumption that a short screen has no room to show the app
     * behind it. For an app that is a 375dp-tall overlay over a game, that
     * assumption produces exactly the reported symptom — searching covers
     * everything.
     *
     * The two flags are the documented way to decline it, and they have to be
     * set on the editor rather than the window, which for a WebView means
     * overriding the input connection it hands the IME.
     */
    private inner class PanelWebView(context: Context) : WebView(context) {
        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            val connection = super.onCreateInputConnection(outAttrs)
            outAttrs.imeOptions =
                outAttrs.imeOptions or
                    EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                    EditorInfo.IME_FLAG_NO_FULLSCREEN
            return connection
        }
    }

    /**
     * Moves the panel clear of the keyboard, and puts it back afterwards.
     *
     * An overlay window has a fixed size in its LayoutParams, so `adjust=resize`
     * has nothing to resize and `adjust=pan` has nothing to pan — the keyboard
     * simply draws over whatever the panel was showing. Nothing repositions it
     * but us.
     *
     * So when the IME appears the panel goes to the top of the screen and
     * shrinks to the gap above the keyboard, and when it goes it returns to
     * where the reader had put it. The remembered position is untouched
     * throughout: a keyboard is a temporary visitor, not a decision.
     */
    private fun fitPanelAroundIme(imeHeight: Int) {
        val view = panel ?: return
        val params = panelParams ?: return
        val (width, height) = panelSize()

        if (imeHeight <= 0) {
            params.width = width
            params.height = height
            placePanel(params, width, height)
        } else {
            val available = screenH - imeHeight - dp(8)
            // Never smaller than a couple of rows; below that the panel is not
            // showing anything and would be better closed than squeezed.
            params.height = height.coerceAtMost(available.coerceAtLeast(dp(140)))
            params.width = width
            params.x = params.x.coerceIn(0, (screenW - width).coerceAtLeast(0))
            params.y = 0
        }

        runCatching { windows.updateViewLayout(view, params) }
    }

    /**
     * Hands a URL to the browser and gets out of the way.
     *
     * The panel is collapsed first: the browser is about to come to the front,
     * and an overlay left floating over it is exactly the behaviour that makes
     * people uninstall this class of app.
     */
    /**
     * Sends a link somewhere it can actually be dealt with.
     *
     * The APK goes to DownloadManager, and that is the fix for a button that
     * had been dead through three releases. `startActivity` from a *service* is
     * a background activity launch, and Android blocks those — silently. No
     * exception, nothing to catch, nothing in this app's log: the panel closed
     * and absolutely nothing else happened, which is exactly what the reader
     * described. Removing the `download` attribute from the link got the click
     * this far and no further, because the wall was never in the WebView.
     *
     * DownloadManager needs no activity and no permission for the public
     * Downloads folder. It fetches in the background, puts a real progress
     * notification in the shade, and — with the APK mime type set — tapping
     * that notification opens the installer. That is the same path a download
     * from the site takes, which is the workaround this replaces.
     *
     * Everything else still tries an activity, because a web link genuinely
     * wants a browser, and a Toast says so either way: a control that has
     * visibly done nothing is worse than one that failed out loud.
     */
    private fun openExternally(uri: Uri) {
        collapsePanel()

        val isApk = uri.lastPathSegment?.endsWith(".apk", ignoreCase = true) == true
        if (isApk && BuildConfig.STORE == "play") {
            // The Play build never fetches an APK (1.30): Play's policy allows
            // no update route but Play's own, so an APK link opens the listing.
            openExternally(Uri.parse(PLAY_LISTING))
            return
        }
        if (isApk && downloadApk(uri)) return

        val opened = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrElse { false }

        if (!opened) {
            Log.d(TAG, "no handler for $uri")
            toast(str(R.string.toast_no_link))
        }
    }

    /**
     * Offers the finished download to the package installer.
     *
     * DownloadManager's own notification is the usual way in, and it is exactly
     * the part that disappears when POST_NOTIFICATIONS is not granted — which
     * is how this button "did nothing" while succeeding: the file arrived and
     * nothing on screen ever mentioned it. So the app watches for its own
     * download and opens the installer itself rather than relying on a
     * notification the reader may never see.
     *
     * Unregistered as soon as it fires. A receiver kept alive for a download
     * that already happened is a leak with a long memory.
     */
    private var installWatcher: BroadcastReceiver? = null

    private fun watchForInstall(id: Long) {
        runCatching { installWatcher?.let { unregisterReceiver(it) } }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != id) return
                runCatching { unregisterReceiver(this) }
                installWatcher = null

                val manager = getSystemService(DownloadManager::class.java) ?: return
                val file = runCatching { manager.getUriForDownloadedFile(id) }.getOrNull()
                if (file == null) {
                    toast(str(R.string.toast_downloaded))
                    return
                }
                val opened = runCatching {
                    startActivity(
                        Intent(Intent.ACTION_VIEW)
                            .setDataAndType(file, "application/vnd.android.package-archive")
                            .addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            ),
                    )
                    true
                }.getOrElse { false }
                if (!opened) toast(str(R.string.toast_downloaded))
            }
        }
        installWatcher = receiver
        runCatching {
            registerReceiver(
                receiver,
                IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                Context.RECEIVER_EXPORTED,
            )
        }
    }

    private fun downloadApk(uri: Uri): Boolean = runCatching {
        val manager = getSystemService(DownloadManager::class.java) ?: return false
        val name = uri.lastPathSegment ?: "brawlzone-bubble.apk"
        val request = DownloadManager.Request(uri)
            .setTitle(str(R.string.download_title))
            .setDescription(str(R.string.download_description))
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
            )
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        watchForInstall(manager.enqueue(request))
        /*
         * Says where it went, not just that it started.
         *
         * The completion notification is the normal way to install what this
         * just fetched, and it is invisible without POST_NOTIFICATIONS — which
         * for anyone who declined that prompt is a download that finishes into
         * silence. A Toast is not subject to it, so this names the folder: with
         * notifications on it is redundant, and without them it is the only
         * thing standing between the reader and the file.
         */
        toast(str(R.string.toast_downloading))
        true
    }.getOrElse {
        Log.w(TAG, "download manager refused $uri", it)
        false
    }

    private fun toast(message: String) {
        handler.post { runCatching { Toast.makeText(this, message, Toast.LENGTH_LONG).show() } }
    }

    /**
     * The panel's root, which exists to handle the two ways out that a focusable
     * window makes available: the back key, and a touch landing outside it.
     */
    private inner class PanelFrame(context: Context) : FrameLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                collapsePanel()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                /*
                 * A touch on the bubble belongs to the bubble.
                 *
                 * Both windows are notified of the same press, and closing here
                 * as well let the bubble's toggle find `panel` already null and
                 * open a fresh one — the panel appeared to ignore the tap. This
                 * was first guarded by "the two events are within 300ms", which
                 * is the wrong kind of rule: measured on a loaded device the gap
                 * reached 350ms and the panel reopened. Both windows now carry
                 * FLAG_LAYOUT_IN_SCREEN, so the question "did this land on the
                 * bubble" has an exact answer and does not need a stopwatch.
                 */
                if (onBubble(event.rawX, event.rawY)) return true

                outsideClosedAt = SystemClock.uptimeMillis()
                collapsePanel()
                return true
            }
            return super.onTouchEvent(event)
        }
    }

    // ---------------------------------------------------------------- bridge

    /**
     * What the panel's page may ask the app to do. Kept to one method.
     *
     * This is what remains of the scan bridge after the scan was removed in
     * 1.14. It stays because the update banner's own Download button was dead
     * for exactly the reason it exists: the panel cannot rely on what a WebView
     * build decides a link means, and a button that cannot deliver an update is
     * the worst one to leave broken — the people who see it are by definition
     * running the version you are trying to replace. The page checks for this
     * name first and the old `BrawlZoneScan` second, so an older install still
     * gets its update through the same door.
     */
    private inner class AppBridge {
        @JavascriptInterface
        fun openExternal(url: String) {
            val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
            if (uri.scheme != "https") return
            handler.post { openExternally(uri) }
        }

        /**
         * The panel's language picker, so the app follows it (1.28).
         *
         * The page already shows the new language, so the stored key is
         * moved along with it: otherwise the next open would see a changed
         * account key and reload a page that is already right.
         */
        /**
         * A haptic tick for a tap in the panel (1.41): "tap", "success" or
         * "error". The page calls it instead of navigator.vibrate, which a
         * WebView without the VIBRATE permission ignores.
         */
        @JavascriptInterface
        fun haptic(kind: String) {
            handler.post { buzz(panelWeb, kind) }
        }

        /** The page's words for the bar over it (2.0). */
        @JavascriptInterface
        fun head(json: String) {
            if (json.length > 2000) return
            handler.post { panelBar?.say(json) }
        }

        /** The panel put the post-game review on screen (1.40): the badge can go. */
        @JavascriptInterface
        fun reviewSeen() {
            handler.post {
                reviewPending = null
                paintReviewBadge()
            }
            // 1.43: a post-game review read counts toward Bubble Pass.
            val app = applicationContext
            Thread { runCatching { Pass.event(app, "review") } }.start()
        }

        /** The panel reports a Bubble Pass app quest (1.43): "draft", "ask" or "counters". */
        @JavascriptInterface
        fun quest(kind: String) {
            if (kind !in setOf("draft", "ask", "counters")) return
            val app = applicationContext
            Thread { runCatching { Pass.event(app, kind) } }.start()
        }

        /**
         * Ask Bubble's mic (1.42): the panel folds away so the phone's voice
         * input can show, and comes back on Ask with the question.
         */
        @JavascriptInterface
        fun listen(lang: String) {
            handler.post {
                if (panel != null) collapsePanel()
                VoiceActivity.start(this@BubbleService, lang.ifEmpty { AppLang.current(this@BubbleService) })
            }
        }

        // ---- 2.4: the draft reader (DraftReader) ----

        /** What the panel's reader switch can offer: supported, allowed, on, status. */
        @JavascriptInterface
        fun readerInfo(): String = if (readerReady || DraftReader.allowed(this@BubbleService)) reader.info() else
            org.json.JSONObject().put("supported", DraftReader.supported()).put("allowed", false).put("on", false).put("status", "locked").toString()

        /** The switch: on asks Android at once, off ends the session. */
        @JavascriptInterface
        fun readerSet(on: Boolean) {
            handler.post { reader.setWanted(on) }
        }

        /** Asks again after Android ended a session (the screen locked, the stop chip). */
        @JavascriptInterface
        fun readerAsk() {
            handler.post { reader.askNow() }
        }

        /** Not a Supporter: the Supporter page, led by the reader. */
        @JavascriptInterface
        fun readerUnlock() {
            openSupporterPage("reader", getString(R.string.reader_sup_lead))
        }

        /** 2.4: whether this phone has Bubble Supporter (the panel's full upgrade plan). */
        @JavascriptInterface
        fun isSupporter(): Boolean = Supporter.active(this@BubbleService)

        /** 2.4: the Supporter page from the panel (the upgrade plan's lock). */
        @JavascriptInterface
        fun openSupporter(from: String) {
            val safe = from.take(20).filter { it.isLetterOrDigit() || it == '_' }
            openSupporterPage(safe, if (safe == "plan") getString(R.string.plan_sup_lead) else null)
        }

        /** The page's hook is in: send it the board as it stands. */
        @JavascriptInterface
        fun readerReady() {
            handler.post { if (readerReady || DraftReader.allowed(this@BubbleService)) reader.pageReady() }
        }

        /** A fresh read with our windows out of the frame (the whole screen is shared and the panel is up). */
        @JavascriptInterface
        fun readerNow() {
            handler.post { reader.readNow() }
        }

        /** Brawler ids the page knows, for a brawler newer than the app's list. */
        @JavascriptInterface
        fun readerRoster(json: String) {
            if (json.length > 20_000) return
            val ids = runCatching {
                val a = org.json.JSONArray(json)
                (0 until a.length()).map { a.getInt(it) }
            }.getOrNull() ?: return
            handler.post { reader.addRoster(ids) }
        }

        /** The Ranked maps the panel knows, by mode: the reader matches the plate's map name against them. */
        @JavascriptInterface
        fun readerMaps(json: String) {
            if (json.length > 20_000) return
            handler.post { reader.setMaps(json) }
        }

        /** The player set a slot by hand: the reader learns this phone's pixels for it. */
        @JavascriptInterface
        fun readerLearn(draft: Int, kind: String, index: Int, brawlerId: Int) {
            handler.post { reader.learn(draft, kind, index, brawlerId) }
        }

        /** The player picked the mode or map: the plate on screen is filed under it. */
        @JavascriptInterface
        fun readerPlate(draft: Int, mode: String?, map: String?) {
            handler.post { reader.learnPlate(draft, mode?.takeIf { it.isNotEmpty() }, map?.takeIf { it.isNotEmpty() }) }
        }

        /** 2.5: the rank the panel answers for, so the strip in the game shows the same numbers. */
        @JavascriptInterface
        fun readerRank(slug: String) {
            if (slug == "all" || slug in MapGuide.RANKS) DraftReader.setRank(this@BubbleService, slug)
        }

        @JavascriptInterface
        fun setLanguage(code: String) {
            handler.post {
                if (AppLang.set(this@BubbleService, code) && panelLoaded) {
                    panelAccount = accountKey()
                }
            }
        }
    }

    /** The notification and the panel's own few words, in the new language. */
    private fun onLanguageChanged() {
        panelOffline?.text = str(R.string.panel_offline)
        panelRetry?.text = str(R.string.panel_retry)
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification())
        }
    }

    // ---------------------------------------------------------- notification

    /**
     * Enters the foreground with the service type passed explicitly.
     *
     * Explicit, not inferred: the two-argument `startForeground` takes the type
     * from the manifest, and in 1.8 — when the manifest briefly declared
     * `mediaProjection` as well — that made every ordinary start ask Android
     * for a capture type without holding a capture, which API 34 refuses and
     * reports as the app crashing. The manifest now declares only
     * `specialUse`, but passing the type stays: it is the one line that
     * prevents that class of crash regardless of what the manifest says.
     */
    private fun enterForeground(withCapture: Boolean = readerReady && reader.capturing): Boolean {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return runCatching { startForeground(NOTIFICATION_ID, notification) }.isSuccess
        }
        /*
         * 2.4: with the capture type for as long as the draft reader has a
         * session. Android 14 refuses the session without it, and leaving it
         * out of a later call while a session is up ends that session: every
         * call goes through here, so none can.
         */
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (withCapture) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        return runCatching {
            startForeground(NOTIFICATION_ID, notification, types)
        }.onFailure { Log.e(TAG, "startForeground($types) refused", it) }.isSuccess
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                str(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
            (getSystemService(NotificationManager::class.java)).createNotificationChannel(channel)
        }

        /*
         * A Stop action, and it is not a nicety. While any app draws an overlay,
         * Android disables the permission toggles in Settings to prevent
         * tapjacking — so an overlay app can block the one screen that would
         * switch it off. The shade is the escape hatch that always works.
         */
        val stop = PendingIntent.getService(
            this,
            0,
            Intent(this, BubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

        // Opens or closes the panel without finding the bubble first. The
        // bubble can be under a finger, under the game's own UI, or on the far
        // edge in landscape; the shade is always one swipe away.
        val panel = PendingIntent.getService(
            this,
            2,
            Intent(this, BubbleService::class.java).setAction(ACTION_TOGGLE_PANEL),
            PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(str(R.string.notification_title))
            .setContentText(str(R.string.notification_text))
            .setSmallIcon(R.drawable.ic_bubble_mono)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null as Icon?, str(R.string.notification_panel), panel).build())
            .addAction(Notification.Action.Builder(null as Icon?, str(R.string.stop), stop).build())
            .setOngoing(true)
        if (DraftReader.recordingNow) {
            val record = PendingIntent.getService(this, 4, Intent(this, BubbleService::class.java).setAction(DraftReader.ACTION_RECORD), PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(null as Icon?, str(R.string.record_stop), record).build())
        }
        // Test builds only, never translated: what the draft reader named, to send.
        // An activity, not the service: Android 12 refuses activities started
        // from a service a notification button ran.
        if (ReaderLog.on) {
            val report = PendingIntent.getActivity(
                this,
                3,
                Intent(this, ReaderReportActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(Notification.Action.Builder(null as Icon?, "Send report", report).build())
        }
        return builder.build()
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    companion object {
        private const val CHANNEL_ID = "brawlzone-bubble"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "net.brawlzone.bubble.STOP"
        /** 2.4: how long after the bubble appears the draft reader asks to share the screen. */
        private const val READER_ASK_DELAY_MS = 2500L
        const val ACTION_TOGGLE_PANEL = "net.brawlzone.bubble.TOGGLE_PANEL"
        /** Held this long without moving: the quick menu (1.41). */
        private const val LONG_PRESS_MS = 450L
        /** Tilt guard (1.41): this many Ranked losses in a row, at most so often a day, shown so long. */
        private const val TILT_AFTER = 3
        private const val TILT_PER_DAY = 2
        /** How long "reader stopped" stands by the bubble. */
        private const val STOPPED_SHOW_MS = 45_000L
        private const val TILT_SHOW_MS = 15_000L
        private const val TILT_PREFS = "brawlzone-tilt"
        const val ACTION_OPEN_PANEL = "net.brawlzone.bubble.OPEN_PANEL"

        /** The test build's button: replay the newest Ranked game as a post-game review. */
        const val ACTION_TEST_REVIEW = "net.brawlzone.bubble.TEST_REVIEW"
        const val ACTION_TEST_STREAK = "net.brawlzone.bubble.TEST_STREAK"
        const val ACTION_TEST_MAPS = "net.brawlzone.bubble.TEST_MAPS"
        const val ACTION_SHOW_REVIEW = "net.brawlzone.bubble.SHOW_REVIEW"
        const val ACTION_ASK_HEARD = "net.brawlzone.bubble.ASK_HEARD"
        const val EXTRA_TEXT = "text"
        const val EXTRA_TAB = "tab"
        const val EXTRA_BRAWLER = "brawler"

        /**
         * Whether the bubble is up, for anything outside the service that has
         * to say so — the Quick Settings tile, and the app's own screen.
         *
         * A flag rather than a bind, because the tile's whole point is to work
         * without the app open and a bound connection is exactly the kind of
         * lifecycle that a foreground service is trying not to have. Set on
         * `onCreate` after the overlay is actually showing and cleared on
         * `onDestroy`, so it is never true for a service that failed to start.
         */
        @Volatile
        var running = false
            private set

        /**
         * Backstop only. The coordinate test above is the real rule; this
         * catches a press whose ACTION_OUTSIDE carried no usable coordinates.
         * Generous on purpose: a stalled main thread stretched the gap between
         * the two events to 350ms on a device under load.
         */
        private const val SAME_GESTURE_MS = 700L

        private const val COLLAPSE_MS = 170L

        /**
         * How old the kept page may get before an open refreshes it. The
         * panel's data moves every two hours and the page is cached for ten
         * minutes, so a quarter of an hour never shows anything meaningfully
         * stale and never refetches what cannot have changed.
         */
        private const val PANEL_STALE_MS = 15 * 60 * 1000L

        /** How long after the bubble appears the panel starts loading. */
        private const val PANEL_PRELOAD_DELAY_MS = 1200L

        /** The review's first look, after the bubble has settled (1.40). */
        private const val REVIEW_FIRST_MS = 15_000L

        private const val TAG = "BrawlZoneBubble"

        /**
         * A view built for this window rather than a page borrowed from the
         * site: the Ranked tier list, filterable by mode.
         *
         * It previously loaded /events, which renders the full site — header,
         * hero, footer — into 360x520dp, so the panel opened on chrome and the
         * answer was below the fold. `?app=bubble` marks the traffic as coming
         * from the overlay rather than a browser.
         *
         * The version rides in the **hash**, and that placement is the whole
         * design. A hash is never sent to the server, so the page stays one
         * fully cached URL for every install; a query parameter would opt the
         * route out of caching entirely. The page compares it in the browser
         * and says so when a newer build exists — which is the only way an app
         * can be told about an update it does not contain.
         */
        private val PANEL_URL =
            BuildConfig.PANEL_ORIGIN + "/bubble/panel?app=bubble#v=" + BuildConfig.VERSION_CODE +
                // Which build is asking (1.30): the Play build is updated by
                // Play, so the panel offers no download to it.
                "&s=" + BuildConfig.STORE

        private const val PLAY_LISTING =
            "https://play.google.com/store/apps/details?id=net.brawlzone.bubble"
    }
}
