package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The season's elo (1.50, owner 2026-12-10: "the graph is nice to look at,
 * although takes a while to load, and could be better").
 *
 * It was a bitmap (EloGraph, which the widget still uses) made after the
 * rest of the page; this draws itself from the readings the phone has, in the
 * frame the page appears. The ranks it climbs through are lines with their
 * badges at the side, and a finger on it reads any point: the elo, the rank
 * and the day.
 */
@SuppressLint("ViewConstructor")
internal class EloChart(private val activity: Activity) : View(activity) {

    private var points: List<Pair<Long, Int>> = emptyList()
    private var from = 0L
    private var to = 1L
    private var drawn = 1f
    private var held = -1
    private val badges = HashMap<Int, Bitmap>()

    private val d = resources.displayMetrics.density
    private val locale = BattleUi.locale(activity)
    private val whole = NumberFormat.getIntegerInstance(locale)
    private val dayMonth = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMM"), locale)
    private val clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    private val face: Typeface = (if (AppLang.byCode(AppLang.current(activity))?.latin == false) null
    else androidx.core.content.res.ResourcesCompat.getFont(activity, R.font.lilita_one)) ?: Typeface.DEFAULT_BOLD

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.GOLD
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * d
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val area = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = d }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.MUTED
        textSize = 11f * resources.displayMetrics.scaledDensity
    }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BattleUi.INK
        textSize = 14f * resources.displayMetrics.scaledDensity
        typeface = face
    }
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()

    private val left get() = 30 * d
    private val right get() = width - big.measureText(whole.format(points.lastOrNull()?.second ?: 0)) - 16 * d
    private val top get() = 24 * d
    private val bottom get() = height - 24 * d
    private var lo = 0f
    private var hi = 1f

    private fun x(t: Long) = left + (right - left) * ((t - from).toFloat() / (to - from).coerceAtLeast(1)).coerceIn(0f, 1f)
    private fun y(e: Float) = top + (bottom - top) * (1f - (e - lo) / (hi - lo))

    fun show(list: List<Pair<Long, Int>>, from: Long, to: Long, animate: Boolean) {
        points = list
        this.from = from
        this.to = to
        held = -1
        val min = list.minOf { it.second }
        val max = list.maxOf { it.second }
        val span = maxOf(max - min, 180)
        lo = (min - span * 0.14f).coerceAtLeast(0f)
        hi = max + span * 0.12f
        for (i in Ranks.FLOORS.indices) if (Ranks.FLOORS[i] > lo && Ranks.FLOORS[i] < hi || i == Ranks.index(list.last().second)) load(i)
        contentDescription = activity.getString(R.string.graph_desc) + ": " + whole.format(list.first().second) + " – " + whole.format(list.last().second)
        if (animate) {
            drawn = 0f
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 480
                addUpdateListener {
                    drawn = it.animatedValue as Float
                    invalidate()
                }
            }.start()
        }
        invalidate()
    }

    private fun load(i: Int) {
        if (badges.containsKey(i)) return
        Ui.bitmap(activity, Ranks.badge(i)) {
            badges[i] = it
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (points.size < 2 || width == 0) return
        // The ranks inside the range: a line each, its badge at the side, never two on top of each other.
        var last = Float.MAX_VALUE
        for (i in Ranks.FLOORS.indices) {
            val floor = Ranks.FLOORS[i].toFloat()
            if (floor <= lo || floor >= hi) continue
            val at = y(floor)
            if (last - at < BADGE_H * d) continue
            last = at
            grid.color = Ranks.color(i)
            grid.alpha = 110
            canvas.drawLine(left, at, right, at, grid)
            badges[i]?.let { drawBadge(canvas, it, 13 * d, at) }
        }
        // The days.
        val ticks = if (right - left < small.measureText("30 September") * 3.6f) 2 else 3
        for (i in 0..ticks) {
            val t = from + (to - from) * i / ticks
            val label = dayMonth.format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()))
            small.textAlign = if (i == 0) Paint.Align.LEFT else if (i == ticks) Paint.Align.RIGHT else Paint.Align.CENTER
            canvas.drawText(label, x(t), height - 6 * d, small)
        }

        path.reset()
        points.forEachIndexed { i, (t, e) -> if (i == 0) path.moveTo(x(t), y(e.toFloat())) else path.lineTo(x(t), y(e.toFloat())) }
        canvas.save()
        canvas.clipRect(0f, 0f, left + (right - left) * drawn + 4 * d, height.toFloat())
        val under = Path(path).apply {
            lineTo(x(points.last().first), bottom)
            lineTo(x(points.first().first), bottom)
            close()
        }
        area.shader = LinearGradient(0f, top, 0f, bottom, 0x4DFFC53D, 0x00FFC53D, Shader.TileMode.CLAMP)
        canvas.drawPath(under, area)
        canvas.drawPath(path, line)
        canvas.restore()
        if (drawn < 1f) return

        val peak = points.maxBy { it.second }
        val end = points.last()
        if (peak.second > end.second) mark(canvas, peak, 4f, 0xFFFFFFFF.toInt())
        mark(canvas, end, 5f, Ui.GOLD)
        big.textAlign = Paint.Align.LEFT
        canvas.drawText(whole.format(end.second), x(end.first) + 10 * d, y(end.second.toFloat()) + 5 * d, big)

        if (held in points.indices) reading(canvas, points[held])
    }

    /** A rank's badge round a point, in its own shape: they are taller than wide, and were drawn square (1.52). */
    private fun drawBadge(canvas: Canvas, art: Bitmap, cx: Float, cy: Float) {
        val k = minOf(BADGE_W * d / art.width, BADGE_H * d / art.height)
        val w = art.width * k / 2
        val h = art.height * k / 2
        canvas.drawBitmap(art, null, RectF(cx - w, cy - h, cx + w, cy + h), image)
    }

    /** A dot with a ring of the card's colour round it, so it stands off the line. */
    private fun mark(canvas: Canvas, p: Pair<Long, Int>, r: Float, color: Int) {
        dot.color = activity.getColor(R.color.surface)
        canvas.drawCircle(x(p.first), y(p.second.toFloat()), (r + 2) * d, dot)
        dot.color = color
        canvas.drawCircle(x(p.first), y(p.second.toFloat()), r * d, dot)
    }

    private fun reading(canvas: Canvas, p: Pair<Long, Int>) {
        val px = x(p.first)
        grid.color = BattleUi.INK
        grid.alpha = 150
        canvas.drawLine(px, top - 6 * d, px, bottom, grid)
        mark(canvas, p, 5f, 0xFFFFFFFF.toInt())
        val at = Instant.ofEpochMilli(p.first).atZone(ZoneId.systemDefault())
        val elo = whole.format(p.second)
        val day = dayMonth.format(at) + ", " + clock.format(at)
        val badge = badges[Ranks.index(p.second)]
        if (badge == null) load(Ranks.index(p.second))
        big.textAlign = Paint.Align.LEFT
        small.textAlign = Paint.Align.LEFT
        val art = if (badge == null) 0f else 30 * d
        val w = art + maxOf(big.measureText(elo), small.measureText(day)) + 20 * d
        val x0 = (px - w / 2).coerceIn(2 * d, width - w - 2 * d)
        val box = RectF(x0, 0f, x0 + w, 38 * d)
        dot.color = 0xFF0A1233.toInt()
        canvas.drawRoundRect(box, 10 * d, 10 * d, dot)
        if (badge != null) drawBadge(canvas, badge, x0 + 20 * d, 19 * d)
        canvas.drawText(elo, x0 + 9 * d + art, 17 * d, big)
        canvas.drawText(day, x0 + 9 * d + art, 31 * d, small)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (points.size < 2) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                pick(event.x)
            }
            MotionEvent.ACTION_MOVE -> {
                // Sideways the finger reads the line; up and down it scrolls the page.
                if (Math.abs(event.x - downX) > Math.abs(event.y - downY)) parent?.requestDisallowInterceptTouchEvent(true)
                pick(event.x)
            }
            MotionEvent.ACTION_CANCEL -> {
                held = -1
                invalidate()
            }
        }
        return true
    }

    private var downX = 0f
    private var downY = 0f

    private fun pick(px: Float) {
        val next = points.indices.minBy { Math.abs(x(points[it].first) - px) }
        if (next == held) return
        held = next
        invalidate()
    }

    private companion object {
        /** The room a rank's badge has at the side of the chart, in dp. */
        const val BADGE_W = 22
        const val BADGE_H = 28
    }
}
