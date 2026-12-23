package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Winter (2.1, owner 2026-12-16: "something for christmas, nothing too
 * crazy"): from 18 December to 6 January a little snow falls at the top of
 * Home, the bubble wears a cap of it, and everyone who opens the app gets the
 * Snowfall ring for good. One switch under Bubble look turns the snow off.
 */
internal object Winter {
    /** In BubbleLook's settings, so the running bubble hears of a change. */
    const val KEY = "winter_snow"
    private const val KEY_RING_SEEN = "winter_ring_seen"

    fun season(day: LocalDate = LocalDate.now()): Boolean =
        (day.monthValue == 12 && day.dayOfMonth >= 18) || (day.monthValue == 1 && day.dayOfMonth <= 6)

    fun chosen(context: Context): Boolean = BubbleLook.prefs(context).getBoolean(KEY, true)
    fun snows(context: Context): Boolean = season() && chosen(context)

    fun set(context: Context, on: Boolean) {
        BubbleLook.prefs(context).edit().putBoolean(KEY, on).apply()
        Stats.event(context, "app_winter", mapOf("on" to on))
    }

    /** Whether Home still has the ring to hand over: it is put away once the player has seen it. */
    fun offers(context: Context): Boolean = season() && !BubbleLook.prefs(context).getBoolean(KEY_RING_SEEN, false)
    fun putAway(context: Context) = BubbleLook.prefs(context).edit().putBoolean(KEY_RING_SEEN, true).apply()

    /** The ring, once, without the pass's own reveal: Home hands it over. */
    fun give(context: Context) {
        if (!season() || Rings.SNOWFALL.id in Pass.owned(context)) return
        Pass.grant(context, Rings.SNOWFALL.id, reveal = false)
        Stats.event(context, "app_winter_ring")
    }
}

/** Snow at the top of a page. It falls slowly, thins out on the way down and takes no taps. */
internal class SnowView(context: Context) : View(context) {
    private class Flake(val x: Float, val start: Float, val speed: Float, val size: Float, val sway: Float, val phase: Float, val strength: Float)

    private val random = Random(24)
    private val flakes = List(30) {
        val near = random.nextFloat()
        Flake(random.nextFloat(), random.nextFloat(), 0.5f + near * 0.6f, 1.3f + near * 2.6f, 4f + random.nextFloat() * 9f, random.nextFloat(), 0.4f + near * 0.55f)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private var t = 0f
    private val fall = ValueAnimator.ofFloat(0f, 100f).apply {
        // A hundred rounds of twelve seconds: the fraction in between is what moves a flake.
        duration = 1_200_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            if (!fall.isStarted) fall.start()
        } else {
            fall.cancel()
        }
    }

    override fun onDetachedFromWindow() {
        fall.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        for (f in flakes) {
            val k = (f.start + t * f.speed) % 1f
            val x = f.x * width + sin((k * 2 + f.phase) * 2 * PI).toFloat() * f.sway * d
            // Full at the top, gone at the foot.
            paint.alpha = (255 * f.strength * (1f - k) * minOf(1f, k * 12f)).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, k * height, f.size * d, paint)
        }
    }
}

/** A cap of snow on the bubble's upper edge, one still picture. The view is the size of the bubble's window. */
internal class SnowCap(context: Context, private val badge: Float) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val r = badge / 2f
        val cx = width / 2f
        val cy = height / 2f
        fun x(deg: Float, k: Float) = cx + r * k * cos(Math.toRadians(deg.toDouble())).toFloat()
        fun y(deg: Float, k: Float) = cy + r * k * sin(Math.toRadians(deg.toDouble())).toFloat()
        canvas.save()
        canvas.rotate(-13f, cx, cy)
        path.rewind()
        // The outer edge lies on the bubble from one side to the other, a little above it.
        val from = 212f
        val to = 328f
        path.moveTo(x(from, 1.02f), y(from, 1.02f))
        path.quadTo(x(from + 16, 1.2f), y(from + 16, 1.2f), x(from + 32, 1.12f), y(from + 32, 1.12f))
        path.quadTo(x(270f, 1.25f), y(270f, 1.25f), x(to - 32, 1.12f), y(to - 32, 1.12f))
        path.quadTo(x(to - 16, 1.2f), y(to - 16, 1.2f), x(to, 1.02f), y(to, 1.02f))
        // The lower edge hangs in three drops.
        path.quadTo(x(to - 10, 0.74f), y(to - 10, 0.74f), x(to - 26, 0.84f), y(to - 26, 0.84f))
        path.quadTo(x(to - 42, 0.6f), y(to - 42, 0.6f), x(270f, 0.83f), y(270f, 0.83f))
        path.quadTo(x(from + 38, 0.66f), y(from + 38, 0.66f), x(from + 24, 0.85f), y(from + 24, 0.85f))
        path.quadTo(x(from + 8, 0.78f), y(from + 8, 0.78f), x(from, 1.02f), y(from, 1.02f))
        path.close()
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = badge * 0.045f
        paint.shader = null
        paint.color = 0xCC12204F.toInt()
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, cy - r * 1.2f, 0f, cy - r * 0.45f, intArrayOf(0xFFFFFFFF.toInt(), 0xFFF4FAFF.toInt(), 0xFFB9DBFA.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPath(path, paint)
        paint.shader = null
        canvas.restore()
    }
}

/** The snow over Home, there only while Home is open. */
internal fun MainActivity.paintSnow() {
    val pages = findViewById<FrameLayout>(R.id.pages) ?: return
    val old = pages.findViewWithTag<View>(Winter.KEY)
    val want = tab == Tabs.HOME && Winter.snows(this)
    if (old != null) {
        old.visibility = if (want) View.VISIBLE else View.GONE
        return
    }
    if (want) pages.addView(
        SnowView(this).apply { tag = Winter.KEY },
        FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 330), Gravity.TOP),
    )
}

/** The winter ring, handed over on Home once. */
internal fun MainActivity.paintHomeWinter() {
    val box = findViewById<LinearLayout>(R.id.home_winter) ?: return
    box.removeAllViews()
    if (Account.tag(this).isNotEmpty()) Winter.give(this)
    if (!Winter.offers(this) || Rings.SNOWFALL.id !in Pass.owned(this)) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val ring = Rings.SNOWFALL
    val put = {
        Winter.putAway(this)
        paintHomeWinter()
    }
    // 2.5: one row, like the other cards here; it used to push the day's tiles off the screen.
    box.addView(
        Ui.row(this, 10).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF2C7BC9.toInt(), 0xFF173A86.toInt()),
            ).apply {
                cornerRadius = Ui.px(this@paintHomeWinter, 18).toFloat()
                setStroke(Ui.px(this@paintHomeWinter, 2), 0xFFD6F1FF.toInt())
            }
            setPaddingRelative(Ui.px(this@paintHomeWinter, 10), Ui.px(this@paintHomeWinter, 8), Ui.px(this@paintHomeWinter, 4), Ui.px(this@paintHomeWinter, 8))
            addView(Rings.preview(this@paintHomeWinter, ring, Ui.px(this@paintHomeWinter, 44), spin = true))
            addView(
                Ui.column(this@paintHomeWinter, 2).apply {
                    addView(Ui.text(this@paintHomeWinter, getString(R.string.winter_gift), 16f, bold = true, lines = 2))
                    addView(Ui.text(this@paintHomeWinter, getString(R.string.winter_gift_body, getString(ring.name)), 13f, 0xFFE3F3FF.toInt(), lines = 3))
                }.grow(),
            )
            addView(
                Ui.button(this@paintHomeWinter, getString(R.string.ring_equip)) {
                    BubbleLook.setRing(this@paintHomeWinter, ring.id)
                    Stats.event(this@paintHomeWinter, "app_winter_wear")
                    put()
                }.apply {
                    minHeight = Ui.px(this@paintHomeWinter, 42)
                    textSize = 14f
                    setPadding(Ui.px(this@paintHomeWinter, 16), Ui.px(this@paintHomeWinter, 6), Ui.px(this@paintHomeWinter, 16), Ui.px(this@paintHomeWinter, 8))
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            addView(
                Ui.icon(this@paintHomeWinter, R.drawable.ic_close, 40, 0xFFE3F3FF.toInt()).apply {
                    val p = Ui.px(this@paintHomeWinter, 11)
                    setPadding(p, p, p, p)
                    contentDescription = getString(R.string.news_ok)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { put() }
                },
            )
        },
    )
    gameType(box)
}

/** The switch under Bubble look, only while there is snow to turn off. */
internal fun MainActivity.paintWinterSwitch() {
    val box = findViewById<LinearLayout>(R.id.look_winter) ?: return
    box.removeAllViews()
    box.visibility = if (Winter.season()) View.VISIBLE else View.GONE
    if (!Winter.season()) return
    box.addView(
        Ui.card(this, 0).apply {
            setPadding(0, 0, 0, 0)
            addView(
                switchRow(R.drawable.fk_frost, getString(R.string.winter_snow), getString(R.string.winter_snow_body), Winter.chosen(this@paintWinterSwitch)) { on ->
                    Winter.set(this@paintWinterSwitch, on)
                    paintSnow()
                },
            )
        },
    )
    gameType(box)
}
