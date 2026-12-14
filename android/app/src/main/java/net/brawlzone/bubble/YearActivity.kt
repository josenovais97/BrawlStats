package net.brawlzone.bubble

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.brawlzone.bubble.Ui.below
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The year in review (1.53, YearReview), told like a story.
 *
 * Owner 2026-12-14, on the first plain version: "something like Spotify
 * Wrapped, needs to be really good". So every page has its own loud colour
 * and moving shapes behind one big number or one big picture; numbers count
 * up, words come in one after another, pages turn by themselves (hold to
 * pause, tap the right to skip, the left to go back) and the last one is a
 * summary card to share (the site's `/api/bubble/card?kind=year`).
 *
 * Everyone sees the opening and their games; a Supporter sees the rest, the
 * others the brawler of the year in shadow and the offer. The same story
 * tells a month (1.53, YearReview.monthOf): the first two weeks of each
 * month, the one just gone, without the peak elo (the app's all-time one).
 */
class YearActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_MONTH = "month"

        /** The year's review, or with [month] the month's story (1.53). */
        fun open(context: Context, month: Boolean = false) =
            context.startActivity(Intent(context, YearActivity::class.java).putExtra(EXTRA_MONTH, month))

        /** "Your 2026 in Brawl Stars", or "Your November in Brawl Stars". */
        internal fun title(context: Context, data: YearReview.Data): String =
            if (data.month == 0) context.getString(R.string.year_home_title, data.year)
            else context.getString(R.string.month_home_title, YearReview.monthName(context, data.month))
                .replaceFirstChar { it.titlecase(AppLang.locale(AppLang.current(context))) }

        private const val PAGE_MS = 6500L
        private const val INK = 0xFF1C1030.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val CREAM = 0xFFFFF1C2.toInt()
        private val TIME_COLORS = intArrayOf(0xFF0B8FA3.toInt(), 0xFF053A4A.toInt(), 0xFF2FD3E0.toInt(), 0xFFFFE27A.toInt())

        /** Full figures by brawler id (the site's `/api/bubble/brawlers` `body`), fetched once a run. */
        @Volatile private var bodies: Map<Int, String>? = null
    }

    /** A page: what it draws, its colours (background, two shapes, an accent), its shapes' layout, and whether it turns by itself. */
    private class Page(val draw: () -> Unit, val colors: IntArray, val style: Int, val ink: Int = WHITE, val auto: Boolean = true)

    private lateinit var data: YearReview.Data
    private lateinit var backdrop: Backdrop
    private lateinit var stage: LinearLayout
    private lateinit var bars: LinearLayout
    private lateinit var rain: FrameLayout
    private var pages: List<Page> = emptyList()
    private var at = 0
    private var supporter = false
    private var clock: ValueAnimator? = null
    private var downAt = 0L
    private var bodyView: ImageView? = null
    private var step = 0L
    private var ink = WHITE

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val monthly = intent.getBooleanExtra(EXTRA_MONTH, false)
        data = (if (monthly) YearReview.monthOf(this) else YearReview.of(this)) ?: run {
            finish()
            return
        }
        supporter = Supporter.active(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        val root = FrameLayout(this)
        backdrop = Backdrop(this)
        root.addView(backdrop, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        rain = FrameLayout(this).apply { clipChildren = false }
        root.addView(rain, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val column = Ui.column(this)
        bars = Ui.row(this, 4)
        column.addView(bars)
        column.addView(
            Ui.row(this, 8).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.icon(context, R.drawable.fk_podium, 26))
                addView(
                    Ui.text(context, title(context, data), 14f, WHITE, bold = true, lines = 1).apply { alpha = 0.9f },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(
                    FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(Ui.px(context, 44), Ui.px(context, 44))
                        contentDescription = getString(R.string.back)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { finish() }
                        addView(Ui.icon(context, R.drawable.ic_close, 22, WHITE), FrameLayout.LayoutParams(Ui.px(context, 22), Ui.px(context, 22), Gravity.CENTER))
                    },
                )
            }.below(8),
        )
        stage = Ui.column(this, 10).apply {
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
        }
        column.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(column) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left + Ui.px(this, 16), b.top + Ui.px(this, 10), b.right + Ui.px(this, 16), b.bottom + Ui.px(this, 14))
            insets
        }

        // Hold anywhere to pause; a short tap turns the page: the right two thirds on, the left third back (mirrored right to left).
        stage.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downAt = SystemClock.uptimeMillis()
                    clock?.pause()
                }
                MotionEvent.ACTION_UP -> {
                    if (SystemClock.uptimeMillis() - downAt < 250) {
                        val rtl = v.layoutDirection == View.LAYOUT_DIRECTION_RTL
                        val back = if (rtl) e.x > v.width * 2 / 3f else e.x < v.width / 3f
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        show(if (back) at - 1 else at + 1)
                    } else {
                        clock?.resume()
                    }
                    v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> clock?.resume()
            }
            true
        }

        val peakColor = Ranks.color(Ranks.index(data.peakElo))
        pages = if (supporter) listOfNotNull(
            Page(::intro, intArrayOf(0xFF2B0F5C.toInt(), 0xFFFF3D8B.toInt(), 0xFF5B2BD6.toInt(), 0xFFFFC53D.toInt()), 0),
            Page(::games, intArrayOf(0xFFFF2E7E.toInt(), 0xFF3B0A57.toInt(), 0xFFFF8AB8.toInt(), CREAM), 1),
            // 1.53 (owner: "time played, average damage compared to other players ... improve it a lot").
            Page(::time, TIME_COLORS, 2).takeIf { data.seconds > 0 },
            Page(::results, intArrayOf(0xFF0E9F6E.toInt(), 0xFF07563B.toInt(), 0xFF2FD18E.toInt(), 0xFFD8FF5C.toInt()), 3),
            Page(::brawler, intArrayOf(0xFFFF7A1A.toInt(), 0xFF8A2B00.toInt(), 0xFFFFA64D.toInt(), 0xFFFFE27A.toInt()), 0).takeIf { data.top.isNotEmpty() },
            Page(::mode, intArrayOf(0xFF5B2BD6.toInt(), 0xFF1E0B5C.toInt(), 0xFF8C5CFF.toInt(), 0xFF5CE1FF.toInt()), 1).takeIf { data.mode != null },
            Page(::mapAndDay, intArrayOf(0xFF2F6BFF.toInt(), 0xFF0D2A8A.toInt(), 0xFF5C8CFF.toInt(), 0xFF5CE1FF.toInt()), 2).takeIf { data.bestMap != null || data.bestDay != null },
            Page(::damage, intArrayOf(0xFFE0262E.toInt(), 0xFF5A0A12.toInt(), 0xFFFF6A3D.toInt(), 0xFFFFD23F.toInt()), 3).takeIf { data.damage > 0 },
            Page(::lobby, intArrayOf(0xFF101A3D.toInt(), 0xFF1F3A8A.toInt(), 0xFF0E9F6E.toInt(), 0xFFD8FF5C.toInt()), 0).takeIf { data.lobby != null },
            Page(::stars, intArrayOf(0xFFFFC53D.toInt(), 0xFFFF8A1F.toInt(), 0xFFFFE08A.toInt(), WHITE), 1, ink = INK),
            Page(::people, intArrayOf(0xFF7A3CFF.toInt(), 0xFF2A0E66.toInt(), 0xFFB07CFF.toInt(), 0xFFFF6BB5.toInt()), 2).takeIf { data.mate != null || data.nemesis != null },
            Page(::peak, intArrayOf(0xFF0B0D1F.toInt(), 0xFF1E1A4A.toInt(), (peakColor and 0x00FFFFFF) or 0x55000000, peakColor), 3).takeIf { data.peakElo > 0 && !monthly },
            Page(::summary, intArrayOf(0xFF1A0B3D.toInt(), 0xFF5B2BD6.toInt(), 0xFFFF3D8B.toInt(), 0xFFFFC53D.toInt()), 0, auto = false),
        ) else listOfNotNull(
            Page(::intro, intArrayOf(0xFF2B0F5C.toInt(), 0xFFFF3D8B.toInt(), 0xFF5B2BD6.toInt(), 0xFFFFC53D.toInt()), 0),
            Page(::games, intArrayOf(0xFFFF2E7E.toInt(), 0xFF3B0A57.toInt(), 0xFFFF8AB8.toInt(), CREAM), 1),
            // The time in battles for everyone: the page people screenshot, and a taste of the rest.
            Page(::time, TIME_COLORS, 2).takeIf { data.seconds > 0 },
            Page(::locked, intArrayOf(0xFF140A2E.toInt(), 0xFF3A1D8A.toInt(), 0xFFFF7A1A.toInt(), 0xFFFFC53D.toInt()), 3, auto = false),
        )
        for (i in pages.indices) bars.addView(Bar(this), LinearLayout.LayoutParams(0, Ui.px(this, 4), 1f))
        Stats.event(this, "app_year_open", mapOf("supporter" to supporter, "month" to monthly))
        if (bodies == null) {
            val app = applicationContext
            Thread {
                val got = runCatching {
                    val a = JSONObject(Http.text("${Http.SITE}/api/bubble/brawlers?lang=${AppLang.current(app)}")).optJSONArray("brawlers")
                    val map = HashMap<Int, String>()
                    if (a != null) for (i in 0 until a.length()) {
                        val o = a.optJSONObject(i) ?: continue
                        val body = o.optString("body")
                        if (body.startsWith("http")) map[o.optInt("id")] = body
                    }
                    map
                }.getOrNull() ?: return@Thread
                bodies = got
                runOnUiThread { if (!isFinishing && !isDestroyed) bodyView?.let { loadBody(it) } }
            }.start()
        }
        show(0)
    }

    override fun onPause() {
        super.onPause()
        clock?.pause()
    }

    override fun onResume() {
        super.onResume()
        clock?.resume()
    }

    override fun onDestroy() {
        clock?.cancel()
        if (::backdrop.isInitialized) backdrop.stop()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ turning pages

    private fun show(i: Int) {
        if (i >= pages.size) return finish()
        at = i.coerceAtLeast(0)
        val page = pages[at]
        for (k in pages.indices) (bars.getChildAt(k) as Bar).fill(if (k < at) 1f else 0f)
        clock?.cancel()
        clock = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = PAGE_MS
            interpolator = LinearInterpolator()
            val shown = at
            addUpdateListener { (bars.getChildAt(shown) as? Bar)?.fill(it.animatedValue as Float) }
            if (page.auto) addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled && !isFinishing && at == shown) show(shown + 1)
                }
            })
            start()
        }
        backdrop.show(page.colors, page.style)
        rain.removeAllViews()
        stage.removeAllViews()
        bodyView = null
        step = 0
        ink = page.ink
        page.draw()
        FeedView.gameType(this, stage)
        // Dark words on a light page: no drop shadow.
        if (ink != WHITE) walkText(stage) { it.setShadowLayer(0f, 0f, 0f, 0) }
    }

    private fun walkText(v: View, f: (TextView) -> Unit) {
        if (v is TextView) f(v)
        if (v is android.view.ViewGroup) for (k in 0 until v.childCount) walkText(v.getChildAt(k), f)
    }

    // ------------------------------------------------------------------ pieces

    private val locale get() = AppLang.locale(AppLang.current(this))
    private val monthly get() = data.month != 0

    /** The year's words, or the month's. */
    private fun say(year: Int, month: Int) = getString(if (monthly) month else year)
    private fun whole(n: Int) = java.text.NumberFormat.getIntegerInstance(locale).format(n)
    private fun pct(wins: Int, games: Int) = BattleUi.percent(this, wins.toDouble() / maxOf(1, games))
    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))

    /** The next entrance in the page's order. */
    private fun next(gap: Long = 260L): Long = step.also { step += gap }

    private fun enter(v: View, delay: Long, rise: Float = 36f) {
        v.alpha = 0f
        v.translationY = Ui.px(this, rise).toFloat()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(560).setInterpolator(DecelerateInterpolator(2.2f)).start()
    }

    private fun pop(v: View, delay: Long) {
        v.alpha = 0f
        v.scaleX = 0.4f
        v.scaleY = 0.4f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(delay).setDuration(620).setInterpolator(OvershootInterpolator(1.8f)).start()
    }

    private fun add(v: View, lp: LinearLayout.LayoutParams? = null): View {
        if (lp != null) stage.addView(v, lp) else stage.addView(v)
        return v
    }

    /** A short line above the big thing. */
    private fun kicker(text: String, size: Float = 22f): View =
        add(Ui.text(this, text, size, ink, bold = true, lines = 3).apply { gravity = Gravity.CENTER }).also { enter(it, next()) }

    private fun line(text: String, size: Float = 17f, color: Int = ink, bold: Boolean = false): View =
        add(Ui.text(this, text, size, color, bold = bold, lines = 3).apply { gravity = Gravity.CENTER }).also { enter(it, next(200)) }

    /** A huge number that counts up to [to]; [shown] writes it (a percent, say). */
    private fun huge(to: Int, color: Int = ink, shown: (Int) -> String = { whole(it) }): TextView {
        val text = shown(to)
        val room = Ui.room(this).toFloat()
        // Long ones ("3.16 مليون", "3,16 Mio.") a size down, so they keep clear of the edges.
        val size = (if (text.length <= 3) 132f else if (text.length <= 5) 108f else if (text.length <= 7) 84f else 66f) * min(1f, room / 400f)
        val view = Ui.text(this, shown(0), size, color, bold = true, lines = 1).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        add(view)
        val delay = next(420)
        pop(view, delay)
        ValueAnimator.ofInt(0, to).apply {
            duration = 1300
            startDelay = delay
            interpolator = DecelerateInterpolator(2.4f)
            addUpdateListener { view.text = shown(it.animatedValue as Int) }
            start()
        }
        return view
    }

    /** Icons falling down both sides, for the pages that celebrate. */
    private fun shower(icon: Int, count: Int) {
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        val random = java.util.Random(at * 31L + count)
        repeat(count) {
            val size = 18 + random.nextInt(22)
            val v = Ui.icon(this, icon, size)
            rain.addView(v, FrameLayout.LayoutParams(Ui.px(this, size), Ui.px(this, size)))
            // Down the sides only: through the middle they crossed the words.
            val band = (w * 0.16f).toInt().coerceAtLeast(1)
            val px = Ui.px(this, size)
            v.x = (if (random.nextBoolean()) random.nextInt(band) else w - px - random.nextInt(band)).toFloat()
            v.y = -Ui.px(this, 60).toFloat()
            v.rotation = random.nextInt(360).toFloat()
            v.alpha = 0.85f
            v.animate().y(h.toFloat() + Ui.px(this, 40)).rotationBy(180f + random.nextInt(180)).setStartDelay(400L + random.nextInt(2600))
                .setDuration(2600L + random.nextInt(2200)).setInterpolator(LinearInterpolator()).start()
        }
    }

    private fun face(id: Int, size: Int, rim: Int): View =
        BattleUi.face(this, Battles.meta(this), id, size, rim = rim).also {
            it.layoutParams = LinearLayout.LayoutParams(Ui.px(this, size), Ui.px(this, size)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        }

    private fun loadBody(view: ImageView) {
        val id = data.top.firstOrNull()?.brawler ?: return
        val url = bodies?.get(id) ?: return
        view.background = null
        view.layoutParams = FrameLayout.LayoutParams(Ui.px(this, 240), Ui.px(this, 240), Gravity.CENTER)
        Ui.load(this, view, url, large = true)
    }

    private fun gap(dp: Int) = add(View(this), LinearLayout.LayoutParams(1, Ui.px(this, dp)))

    // ------------------------------------------------------------------ the pages

    private fun intro() {
        kicker(title(this, data), 20f)
        if (monthly) {
            val name = YearReview.monthName(this, data.month).replaceFirstChar { it.titlecase(locale) }
            add(Ui.text(this, name, if (name.length > 8) 64f else 84f, CREAM, bold = true, lines = 1).apply { gravity = Gravity.CENTER; includeFontPadding = false }).also { pop(it, next(420)) }
            line(data.year.toString(), 26f, bold = true)
        } else {
            huge(data.year, CREAM) { it.toString() }
        }
        line(getString(R.string.year_from, day(data.from)), 16f)
        add(Ui.text(this, getString(R.string.year_tap), 13f, ink, lines = 1).apply { gravity = Gravity.CENTER; alpha = 0.7f }.below(28)).also { enter(it, next()) }
        shower(R.drawable.ic_sparkle, 10)
    }

    private fun games() {
        kicker(getString(R.string.year_games).replaceFirstChar { it.titlecase(locale) }, 28f)
        huge(data.games, CREAM)
        line(getString(R.string.year_days, data.days), 20f, bold = true)
    }

    private fun results() {
        val games = maxOf(1, data.wins + data.losses)
        kicker(getString(R.string.squad_rate), 26f)
        huge((data.wins * 100 + games / 2) / games, 0xFFD8FF5C.toInt()) { BattleUi.percent(this, it / 100.0) }
        // Wins against losses as one bar that grows in.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(context, 0x33000000, 10, 0)
            clipToOutline = true
        }
        bar.addView(View(this).apply { background = Ui.rounded(context, 0xFFD8FF5C.toInt(), 10, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, data.wins.toFloat().coerceAtLeast(0.01f)))
        bar.addView(View(this), LinearLayout.LayoutParams(Ui.px(this, 4), LinearLayout.LayoutParams.MATCH_PARENT))
        bar.addView(View(this).apply { background = Ui.rounded(context, 0xFFFF5C6C.toInt(), 10, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, data.losses.toFloat().coerceAtLeast(0.01f)))
        add(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 20)).apply { topMargin = Ui.px(this@YearActivity, 6) })
        bar.scaleX = 0f
        bar.animate().scaleX(1f).setStartDelay(next()).setDuration(900).setInterpolator(DecelerateInterpolator(2f)).start()
        line(getString(R.string.year_record, data.wins, data.losses), 18f, bold = true)
        if (data.streak >= 2) {
            val streak = Ui.row(this, 12).apply { gravity = Gravity.CENTER }
            streak.addView(Ui.icon(this, R.drawable.fk_streak, 64))
            streak.addView(
                Ui.column(this, 0).apply {
                    addView(Ui.text(this@YearActivity, whole(data.streak), 44f, 0xFFFFE27A.toInt(), bold = true, lines = 1))
                    addView(Ui.text(this@YearActivity, getString(R.string.year_streak), 15f, ink, lines = 2))
                },
            )
            add(streak.below(18)).also { pop(it, next(300)) }
        }
    }

    private fun brawler() {
        val meta = Battles.meta(this)
        val first = data.top.first()
        kicker(say(R.string.year_top, R.string.month_top), 26f)
        // The Fan Kit figure when the site has one; the face until it comes.
        val art = FrameLayout(this).apply { clipChildren = false }
        val glow = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = Ui.px(context, 130).toFloat()
                colors = intArrayOf(0xCCFFE27A.toInt(), 0x00FFE27A)
            }
        }
        art.addView(glow, FrameLayout.LayoutParams(Ui.px(this, 260), Ui.px(this, 260), Gravity.CENTER))
        val body = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        art.addView(body, FrameLayout.LayoutParams(Ui.px(this, 170), Ui.px(this, 170), Gravity.CENTER))
        if (bodies?.containsKey(first.brawler) == true) {
            loadBody(body)
        } else {
            body.background = Ui.rounded(this, 0x33000000, 40, 4, 0xFFFFE27A.toInt())
            body.clipToOutline = true
            Ui.load(this, body, BattleUi.faceUrl(meta, first.brawler), large = true)
            if (bodies == null) bodyView = body
        }
        add(art, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 250)))
        pop(art, next(380))
        glow.animate().scaleX(1.15f).scaleY(1.15f).setDuration(PAGE_MS / 2).setInterpolator(LinearInterpolator()).start()
        add(Ui.text(this, BattleUi.brawler(this, meta, first.brawler), 46f, ink, bold = true, lines = 1).apply { gravity = Gravity.CENTER }).also { enter(it, next()) }
        line(getString(R.string.year_top_line, first.games, pct(first.wins, first.games)), 18f, bold = true)
        if (data.top.size > 1) {
            val rest = Ui.row(this, 18).apply { gravity = Gravity.CENTER }
            for ((k, t) in data.top.drop(1).withIndex()) rest.addView(
                Ui.column(this, 4).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    // Labels wrap their text: a stretched one took the face's 60 dp and cut "12 Matches" (de).
                    val wrap = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
                    addView(Ui.text(this@YearActivity, "#${k + 2}", 14f, ink, bold = true, lines = 1).apply { gravity = Gravity.CENTER }, wrap())
                    addView(face(t.brawler, 60, 0xAAFFFFFF.toInt()))
                    addView(Ui.text(this@YearActivity, getString(R.string.games_n, t.games), 13f, ink, lines = 1).apply { gravity = Gravity.CENTER }, wrap())
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            add(rest.below(14)).also { enter(it, next()) }
        }
    }

    private fun mapAndDay() {
        data.bestMap?.let { (map, r) ->
            kicker(getString(R.string.year_map), 22f)
            add(Ui.text(this, BattleUi.map(Battles.meta(this), map) ?: map, 44f, 0xFF5CE1FF.toInt(), bold = true, lines = 2).apply { gravity = Gravity.CENTER }).also { pop(it, next(380)) }
            line(getString(R.string.year_top_line, r.games, pct(r.wins, r.games)), 17f, bold = true)
        }
        data.bestDay?.let { (d, r) ->
            gap(26)
            kicker(getString(R.string.records_best_day), 22f)
            add(Ui.text(this, d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)), 34f, CREAM, bold = true, lines = 2).apply { gravity = Gravity.CENTER }).also { pop(it, next(380)) }
            // A day's record the way Battle History writes it (8–1): no "1 losses".
            line("${r.wins}–${r.games - r.wins} · ${getString(R.string.year_top_line, r.games, pct(r.wins, r.games)).substringAfter(" · ")}", 17f, bold = true)
        }
    }

    private fun stars() {
        add(Ui.icon(this, R.drawable.ic_star, 92), LinearLayout.LayoutParams(Ui.px(this, 92), Ui.px(this, 92)).apply { gravity = Gravity.CENTER_HORIZONTAL }).also { pop(it, next(300)) }
        huge(data.stars, INK)
        kicker(getString(R.string.year_stars), 26f)
        if (data.kills > 0) {
            gap(18)
            add(Ui.text(this, whole(data.kills), 54f, 0xFFB3261E.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER }).also { pop(it, next(380)) }
            line(getString(R.string.year_kills), 20f, bold = true)
        }
        shower(R.drawable.ic_star, 16)
    }

    // ------------------------------------------------------------------ 1.53: time, mode, damage, the lobby

    private fun duration(ms: Long): String {
        val minutes = ms / 60_000
        val f = android.icu.text.MeasureFormat.getInstance(locale, android.icu.text.MeasureFormat.FormatWidth.SHORT)
        return if (minutes >= 60) {
            f.formatMeasures(android.icu.util.Measure(minutes / 60, android.icu.util.MeasureUnit.HOUR), android.icu.util.Measure(minutes % 60, android.icu.util.MeasureUnit.MINUTE))
        } else {
            f.format(android.icu.util.Measure(maxOf(1, minutes), android.icu.util.MeasureUnit.MINUTE))
        }
    }

    /** 12.4M, 76.6K: the way the locale shortens big numbers. */
    private fun compact(n: Long): String = android.icu.text.CompactDecimalFormat.getInstance(locale, android.icu.text.CompactDecimalFormat.CompactStyle.SHORT)
        .apply { maximumSignificantDigits = 3 }.format(n)

    private fun time() {
        kicker(getString(R.string.year_time), 26f)
        val hours = data.seconds / 3600
        if (hours >= 1) {
            huge(hours.toInt().coerceAtMost(99_999), 0xFFFFE27A.toInt())
            line(getString(R.string.year_hours), 22f, bold = true)
        } else {
            huge((data.seconds / 60).toInt(), 0xFFFFE27A.toInt())
            line(getString(R.string.year_minutes), 22f, bold = true)
        }
        val each = data.seconds / maxOf(1, data.games)
        val numeric = android.icu.text.MeasureFormat.getInstance(locale, android.icu.text.MeasureFormat.FormatWidth.NUMERIC)
            .formatMeasures(android.icu.util.Measure(each / 60, android.icu.util.MeasureUnit.MINUTE), android.icu.util.Measure(each % 60, android.icu.util.MeasureUnit.SECOND))
        line(getString(R.string.year_per_game, numeric), 16f)
        data.session?.let { (ms, games) ->
            gap(22)
            val row = Ui.row(this, 12).apply { gravity = Gravity.CENTER }
            row.addView(Ui.icon(this, R.drawable.fk_streak, 52))
            row.addView(
                Ui.column(this, 0).apply {
                    addView(Ui.text(this@YearActivity, getString(R.string.year_session), 14f, ink, lines = 1))
                    addView(Ui.text(this@YearActivity, duration(ms), 28f, 0xFFFFE27A.toInt(), bold = true, lines = 1))
                    addView(Ui.text(this@YearActivity, getString(R.string.games_n, games), 14f, ink, lines = 1))
                },
            )
            add(row).also { pop(it, next(320)) }
        }
        data.hour?.let { h ->
            gap(14)
            val at = java.time.LocalTime.of(h, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
            line(getString(R.string.year_hour, at), 17f, bold = true)
        }
        shower(R.drawable.fk_clock, 8)
    }

    private fun mode() {
        val (key, r) = data.mode ?: return
        val meta = Battles.meta(this)
        kicker(getString(R.string.year_mode), 26f)
        val icon = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        add(icon, LinearLayout.LayoutParams(Ui.px(this, 150), Ui.px(this, 150)).apply { gravity = Gravity.CENTER_HORIZONTAL }).also { pop(it, next(380)) }
        BattleUi.modeIcon(this, meta, key)?.let { Ui.load(this, icon, it, large = true) }
        add(Ui.text(this, BattleUi.mode(this, meta, key) ?: key, 44f, ink, bold = true, lines = 2).apply { gravity = Gravity.CENTER }).also { enter(it, next()) }
        line(getString(R.string.year_top_line, r.games, pct(r.wins, r.games)), 18f, bold = true)
        if (r.fought > 0) line("${getString(R.string.kd)} ${Combat.ratio(r.kills.toDouble() / maxOf(1, r.deaths))}", 16f)
    }

    private fun damage() {
        kicker(getString(R.string.year_damage), 26f)
        val total = data.damage
        // Counts up in whole thousands so the short form ticks like a meter.
        huge((total / 1000).toInt().coerceAtLeast(1), 0xFFFFE27A.toInt()) { compact(it * 1000L) }
        data.lobby?.let { l ->
            line(getString(R.string.year_damage_game, compact(l.damage.toLong())), 20f, bold = true)
            gap(20)
            val share = l.topDamage.toDouble() / maxOf(1, l.games)
            val row = Ui.row(this, 12).apply { gravity = Gravity.CENTER }
            row.addView(Ui.icon(this, R.drawable.fk_boom, 56))
            row.addView(
                Ui.column(this, 0).apply {
                    addView(Ui.text(this@YearActivity, BattleUi.percent(this@YearActivity, share), 40f, 0xFFFFE27A.toInt(), bold = true, lines = 1))
                    addView(Ui.text(this@YearActivity, getString(R.string.year_top_damage), 15f, ink, lines = 2))
                },
            )
            add(row).also { pop(it, next(320)) }
        }
        shower(R.drawable.fk_boom, 10)
    }

    private fun lobby() {
        val l = data.lobby ?: return
        kicker(getString(R.string.year_vs), 22f)
        val diff = l.damage / maxOf(1.0, l.othersDamage) - 1
        val sign = if (diff >= 0) "+" else "−"
        val points = (kotlin.math.abs(diff) * 100).toInt()
        // Left to right in every language: Arabic and Hebrew turned "+2%" into "2%+".
        huge(points, if (diff >= 0) 0xFFD8FF5C.toInt() else 0xFFFF8A8A.toInt()) { "$sign$it%" }.textDirection = View.TEXT_DIRECTION_LTR
        line(getString(R.string.year_vs_damage), 18f, bold = true)
        gap(18)
        val table = Ui.column(this, 10).apply {
            background = Ui.rounded(context, 0x33000000, 20, 0)
            val p = Ui.px(context, 16)
            setPadding(p, p, p, p)
        }
        fun row(label: String, you: String, them: String, good: Boolean?, head: Boolean = false) = table.addView(
            Ui.row(this, 8).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.text(this@YearActivity, label, if (head) 12.5f else 15f, ink, bold = !head, lines = 1).apply { alpha = if (head) 0.75f else 1f }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.5f))
                val mine = when (good) { true -> 0xFFD8FF5C.toInt(); false -> 0xFFFF8A8A.toInt(); null -> ink }
                addView(Ui.text(this@YearActivity, you, if (head) 12.5f else 20f, if (head) ink else mine, bold = true, lines = 1).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(Ui.text(this@YearActivity, them, if (head) 12.5f else 18f, ink, bold = head, lines = 1).apply { gravity = Gravity.CENTER; alpha = 0.75f }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            },
        )
        row("", getString(R.string.you), getString(R.string.others), null, head = true)
        row(getString(R.string.stat_damage_game), Combat.short(l.damage.toInt()), Combat.short(l.othersDamage.toInt()), l.damage >= l.othersDamage)
        row(getString(R.string.stat_kills), Combat.one(l.kills), Combat.one(l.othersKills), l.kills >= l.othersKills)
        row(getString(R.string.stat_deaths), Combat.one(l.deaths), Combat.one(l.othersDeaths), l.deaths <= l.othersDeaths)
        add(table, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)).also { enter(it, next()) }
        add(Ui.text(this, getString(R.string.year_vs_from, l.games), 12.5f, ink, lines = 2).apply { gravity = Gravity.CENTER; alpha = 0.7f }.below(10)).also { enter(it, next()) }
    }

    private fun people() {
        data.mate?.let { (name, games) ->
            kicker(say(R.string.year_mate, R.string.month_mate), 22f)
            add(Ui.text(this, name, 46f, 0xFFFFE27A.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER }).also { pop(it, next(380)) }
            line(getString(R.string.year_mate_line, games), 17f, bold = true)
        }
        data.nemesis?.let { (id, r) ->
            gap(26)
            kicker(getString(R.string.year_nemesis), 22f)
            add(face(id, 110, 0xFFFF6BB5.toInt())).also { pop(it, next(380)) }
            add(Ui.text(this, BattleUi.brawler(this, Battles.meta(this), id), 34f, 0xFFFF9AD0.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER }).also { enter(it, next()) }
            line(getString(R.string.year_nemesis_line, pct(r.wins, r.games), r.games), 16f)
        }
    }

    private fun peak() {
        val index = Ranks.index(data.peakElo)
        val color = Ranks.color(index)
        kicker(getString(R.string.year_peak), 22f)
        val art = FrameLayout(this).apply { clipChildren = false }
        val halo = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = Ui.px(context, 120).toFloat()
                colors = intArrayOf((color and 0x00FFFFFF) or (0xAA shl 24), color and 0x00FFFFFF)
            }
        }
        art.addView(halo, FrameLayout.LayoutParams(Ui.px(this, 240), Ui.px(this, 240), Gravity.CENTER))
        val badge = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        art.addView(badge, FrameLayout.LayoutParams(Ui.px(this, 180), Ui.px(this, 180), Gravity.CENTER))
        Ui.load(this, badge, Ranks.badge(index), large = true)
        add(art, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 240)))
        pop(art, next(420))
        halo.animate().scaleX(1.18f).scaleY(1.18f).setDuration(1400).setStartDelay(600).withEndAction {
            halo.animate().scaleX(1f).scaleY(1f).setDuration(1400).start()
        }.start()
        huge(data.peakElo, color)
        line("Elo", 18f, bold = true)
        // 1.53 (owner: "my top elo was Mythic III"): the game's all-time best, when higher.
        val rank = data.allTimeRank
        if (data.allTimeElo > data.peakElo && rank != null) {
            gap(14)
            line(getString(R.string.year_all_time, rank, whole(data.allTimeElo)), 16f)
        }
    }

    private fun summary() {
        kicker(say(R.string.year_share_title, R.string.month_share_title), 24f)
        val meta = Battles.meta(this)
        val card = Ui.column(this, 10).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF2A1466.toInt(), 0xFF141033.toInt())).apply {
                cornerRadius = Ui.px(context, 26).toFloat()
                setStroke(Ui.px(context, 3), 0xFFFFC53D.toInt())
            }
            val p = Ui.px(context, 18)
            setPadding(p, p, p, p)
        }
        val head = if (monthly) "${YearReview.monthName(this, data.month).replaceFirstChar { it.titlecase(locale) }} ${data.year}" else data.year.toString()
        card.addView(Ui.text(this, head, if (monthly) 32f else 40f, 0xFFFFC53D.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        data.top.firstOrNull()?.let { t ->
            card.addView(
                Ui.row(this, 12).apply {
                    gravity = Gravity.CENTER
                    addView(face(t.brawler, 64, 0xFFFFC53D.toInt()))
                    addView(
                        Ui.column(this@YearActivity, 0).apply {
                            addView(Ui.text(this@YearActivity, say(R.string.year_top, R.string.month_top), 12.5f, Ui.MUTED, lines = 1))
                            addView(Ui.text(this@YearActivity, BattleUi.brawler(this@YearActivity, meta, t.brawler), 24f, WHITE, bold = true, lines = 1))
                        },
                    )
                },
            )
        }
        val grid = listOfNotNull(
            whole(data.games) to getString(R.string.year_games),
            pct(data.wins, data.wins + data.losses) to getString(R.string.squad_rate),
            whole(data.streak) to getString(R.string.year_streak),
            whole(data.stars) to getString(R.string.year_stars),
            // 1.53: the time and the damage, when known.
            (if (data.seconds >= 3600) whole((data.seconds / 3600).toInt()) to getString(R.string.year_hours) else null),
            data.lobby?.let { Combat.short(it.damage.toInt()) to getString(R.string.stat_damage_game) },
        )
        for (pair in grid.chunked(2)) card.addView(
            Ui.row(this, 10).apply {
                for ((value, label) in pair) addView(
                    Ui.column(this@YearActivity, 0).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        background = Ui.rounded(context, 0x26FFFFFF, 16, 0)
                        val p = Ui.px(context, 10)
                        setPadding(p, p, p, p)
                        addView(Ui.text(this@YearActivity, value, 28f, WHITE, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                        addView(Ui.text(this@YearActivity, label, 12f, Ui.MUTED, lines = 2).apply { gravity = Gravity.CENTER })
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        if (data.peakElo > 0) {
            val index = Ranks.index(data.peakElo)
            card.addView(
                Ui.row(this, 10).apply {
                    gravity = Gravity.CENTER
                    val badge = Ui.image(this@YearActivity, 40, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    addView(badge, LinearLayout.LayoutParams(Ui.px(this@YearActivity, 40), Ui.px(this@YearActivity, 40)))
                    Ui.load(this@YearActivity, badge, Ranks.badge(index))
                    addView(Ui.text(this@YearActivity, "${whole(data.peakElo)} Elo", 20f, Ranks.color(index), bold = true, lines = 1))
                },
            )
        }
        add(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        pop(card, next(420))
        val button = Ui.button(this, say(R.string.year_share, R.string.month_share)) {}
        button.setOnClickListener {
            Stats.event(this, "app_year_share", mapOf("month" to monthly))
            Share.year(this, data) { busy -> button.isEnabled = !busy; button.alpha = if (busy) 0.6f else 1f }
        }
        add(button.below(8)).also { enter(it, next()) }
        line(getString(R.string.year_share_body), 13.5f)
        shower(R.drawable.ic_sparkle, 14)
    }

    private fun locked() {
        // The brawler of the year in shadow: what the offer opens.
        data.top.firstOrNull()?.let { first ->
            val art = FrameLayout(this)
            val body = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(0f, 0f, 0f, 0f, 10f, 0f, 0f, 0f, 0f, 6f, 0f, 0f, 0f, 0f, 30f, 0f, 0f, 0f, 1f, 0f)))
            }
            art.addView(body, FrameLayout.LayoutParams(Ui.px(this, 190), Ui.px(this, 190), Gravity.CENTER))
            art.addView(
                Ui.text(this, "?", 96f, 0xFFFFC53D.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
            )
            Ui.load(this, body, bodies?.get(first.brawler) ?: BattleUi.faceUrl(Battles.meta(this), first.brawler), large = true)
            add(art, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 200)))
            pop(art, next(380))
            kicker(say(R.string.year_top, R.string.month_top), 20f)
        }
        add(Ui.text(this, say(R.string.year_locked_title, R.string.month_locked_title), 30f, ink, bold = true, lines = 3).apply { gravity = Gravity.CENTER }).also { enter(it, next()) }
        line(say(R.string.year_locked_body, R.string.month_locked_body), 16f)
        add(
            Ui.button(this, getString(R.string.year_locked_button)) {
                Stats.event(this, "app_year_offer", mapOf("month" to monthly))
                SupporterActivity.open(this, if (monthly) "month" else "year", say(R.string.year_offer, R.string.month_offer))
            }.below(10),
        ).also { pop(it, next()) }
    }

    // ------------------------------------------------------------------ drawing

    /** A progress bar at the top: one per page, filling while it is shown. */
    private class Bar(context: Context) : FrameLayout(context) {
        private val inner = View(context).apply { background = Ui.rounded(context, WHITE, 3, 0) }

        init {
            background = Ui.rounded(context, 0x55FFFFFF, 3, 0)
            clipToOutline = true
            addView(inner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            inner.scaleX = 0f
        }

        fun fill(f: Float) {
            inner.pivotX = if (layoutDirection == LAYOUT_DIRECTION_RTL) width.toFloat() else 0f
            inner.scaleX = f.coerceIn(0f, 1f)
        }
    }

    /**
     * The page's colour and its shapes: two big circles that drift, a ring,
     * a band of stripes and a scatter of dots, placed four ways (`style`) so
     * pages next to each other never look alike. A new page grows its shapes
     * in over the last one's colour.
     */
    private class Backdrop(context: Context) : View(context) {
        private var colors = intArrayOf(0xFF2B0F5C.toInt(), 0, 0, 0)
        private var before = colors[0]
        private var layout = 0
        private var t = 0f
        private var grow = 1f
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val drift = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 16000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        fun show(c: IntArray, s: Int) {
            before = colors[0]
            colors = c
            layout = s
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 700
                interpolator = DecelerateInterpolator(2f)
                addUpdateListener {
                    grow = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stop() = drift.cancel()

        private fun blend(a: Int, b: Int, f: Float): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - f) + ((b shr shift) and 0xFF) * f).toInt()
            return Color.argb(255, ch(16), ch(8), ch(0))
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawColor(blend(before, colors[0], grow))
            val a = (t * 2 * Math.PI).toFloat()
            val flipX = layout == 1 || layout == 3
            val flipY = layout >= 2
            fun x(f: Float) = if (flipX) w - f * w else f * w
            fun y(f: Float) = if (flipY) h - f * h else f * h

            // Two big circles, drifting.
            fill.shader = null
            fill.color = colors[1]
            canvas.drawCircle(x(0.92f) + sin(a) * w * 0.04f, y(0.16f) + cos(a) * w * 0.03f, w * 0.62f * grow, fill)
            fill.color = colors[2]
            canvas.drawCircle(x(0.05f) + cos(a) * w * 0.05f, y(0.9f) + sin(a) * w * 0.04f, w * 0.55f * grow, fill)

            // A thick ring, turning slowly.
            pen.color = colors[3]
            pen.alpha = 150
            pen.strokeWidth = w * 0.045f
            val rx = x(0.18f)
            val ry = y(0.3f)
            val rr = w * 0.2f * grow
            canvas.save()
            canvas.rotate(t * 360f, rx, ry)
            canvas.drawArc(rx - rr, ry - rr, rx + rr, ry + rr, 20f, 250f, false, pen)
            canvas.restore()

            // A band of stripes across the lower half.
            pen.alpha = 46
            pen.strokeWidth = w * 0.035f
            canvas.save()
            canvas.rotate(-24f, w / 2, h * 0.72f)
            val shift = (t * w * 0.5f) % (w * 0.12f)
            var sx = -w + shift
            while (sx < w * 2) {
                canvas.drawLine(sx, y(0.64f), sx + w * 0.02f, y(0.64f) + h * 0.12f * grow, pen)
                sx += w * 0.12f
            }
            canvas.restore()

            // Dots.
            fill.color = colors[3]
            fill.alpha = 120
            for (k in 0 until 14) {
                val fx = (k * 0.137f + t * (0.02f + k % 3 * 0.01f)) % 1f
                val fy = (k * 0.291f + 0.1f) % 1f
                canvas.drawCircle(fx * w, fy * h, w * (0.008f + (k % 4) * 0.004f) * grow, fill)
            }

            // A soft light behind the middle, so the words always read.
            fill.alpha = 255
            fill.shader = RadialGradient(w / 2, h * 0.48f, w * 0.75f, intArrayOf(0x33FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            canvas.drawCircle(w / 2, h * 0.48f, w * 0.75f, fill)
            fill.shader = null
        }
    }
}
