package net.brawlzone.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields

/**
 * Every day played, as a calendar (2.0, Battle History's Stats): a square a
 * day, a column a week, green for a winning day and red for a losing one,
 * stronger the more games it had. A hundred days fit a phone's screen; a
 * Supporter's goes back as far as their games do. A tap opens the day.
 */
@SuppressLint("ViewConstructor")
internal class HeatView(context: Context, private val days: Map<LocalDate, BattleSums.Rate>, private val first: LocalDate, private val today: LocalDate, private val cell: Float, private val onDay: (LocalDate) -> Unit) : View(context) {

    private val d = resources.displayMetrics.density
    private val locale = BattleUi.locale(context)
    private val starts: DayOfWeek = WeekFields.of(locale).firstDayOfWeek
    /** The first column's first day. */
    private val from = first.minusDays(((first.dayOfWeek.value - starts.value + 7) % 7).toLong())
    private val weeks = (ChronoUnit.DAYS.between(from, today) / 7 + 1).toInt()
    private val head = 18 * d
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val most = days.values.maxOfOrNull { it.games }?.coerceAtLeast(1) ?: 1

    var open: LocalDate? = null
        set(value) {
            field = value
            invalidate()
        }

    init {
        contentDescription = days.size.toString()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((weeks * cell).toInt(), (head + 7 * cell).toInt())

    /** Right to left too: the newest week is where reading ends. */
    private fun left(week: Int): Float = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - (week + 1) * cell else week * cell

    override fun onDraw(canvas: Canvas) {
        val gap = cell * 0.09f
        var month = -1
        paint.textSize = 10.5f * resources.displayMetrics.scaledDensity
        paint.textAlign = if (layoutDirection == LAYOUT_DIRECTION_RTL) Paint.Align.RIGHT else Paint.Align.LEFT
        for (w in 0 until weeks) {
            for (n in 0 until 7) {
                val day = from.plusDays(w * 7L + n)
                if (day.isAfter(today)) break
                if (day.isBefore(first)) continue
                if (day.dayOfMonth <= 7 && day.monthValue != month) {
                    month = day.monthValue
                    // No room for a name at the very end.
                    if (w < weeks - 1) {
                        paint.color = Ui.MUTED
                        val name = day.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale)
                        canvas.drawText(name, if (layoutDirection == LAYOUT_DIRECTION_RTL) left(w) + cell else left(w), 11 * d, paint)
                    }
                }
                box.set(left(w) + gap, head + n * cell + gap, left(w) + cell - gap, head + (n + 1) * cell - gap)
                paint.color = color(days[day])
                canvas.drawRoundRect(box, cell * 0.2f, cell * 0.2f, paint)
                if (day == open) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2 * d
                    paint.color = Ui.GOLD
                    canvas.drawRoundRect(box, cell * 0.2f, cell * 0.2f, paint)
                    paint.style = Paint.Style.FILL
                }
            }
        }
    }

    private fun color(r: BattleSums.Rate?): Int {
        if (r == null || r.games == 0) return Ui.TRACK
        val share = r.wins.toFloat() / r.games
        val ink = if (share >= 0.5f) BattleUi.mix(BattleUi.WIN, 0xFFFFC53D.toInt(), ((share - 0.5f) * 4).coerceIn(0f, 1f)) else BattleUi.mix(0xFFFF5C72.toInt(), 0xFFFFC53D.toInt(), ((0.5f - share) * 4).coerceIn(0f, 1f))
        val strength = 0.5f + 0.5f * (r.games.toFloat() / minOf(most, 14)).coerceAtMost(1f)
        return (ink and 0x00FFFFFF) or ((255 * strength).toInt() shl 24)
    }

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            performClick()
            val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - e.x else e.x
            val n = ((e.y - head) / cell).toInt()
            if (e.y < head || n !in 0..6) return true
            val day = from.plusDays((x / cell).toInt() * 7L + n)
            if (days[day]?.let { it.games > 0 } == true) {
                open = day
                onDay(day)
            }
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = taps.onTouchEvent(event)

    override fun performClick(): Boolean = super.performClick()

    companion object {
        /** Weeks on screen at once. */
        const val WEEKS = 15

        fun days(games: List<Battles.Game>): Map<LocalDate, BattleSums.Rate> {
            val out = LinkedHashMap<LocalDate, BattleSums.Rate>()
            for (g in games) out.getOrPut(BattleUi.day(g.at)) { BattleSums.Rate() }.add(g)
            return out.filterValues { it.games > 0 }
        }

        fun dayName(context: Context, day: LocalDate): String {
            val locale = BattleUi.locale(context)
            return day.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale))
        }
    }
}
