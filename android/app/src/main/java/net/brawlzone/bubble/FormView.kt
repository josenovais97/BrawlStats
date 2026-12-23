package net.brawlzone.bubble

import android.app.Activity
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow

/** The player's form (2.5): the win rate of every [Form.RUN] matches in a row, oldest first. */
internal object Form {
    const val RUN = 10
    /** Points on the line. */
    private const val MOST = 60
    /** Fewer say nothing about a trend. */
    private const val FEWEST = 10

    /** [results] newest first, without draws. Empty until there is a line to draw. */
    fun line(results: List<Boolean>): List<Double> {
        val old = results.take(MOST + RUN - 1).asReversed()
        if (old.size < RUN + FEWEST - 1) return emptyList()
        return old.windowed(RUN).map { w -> w.count { it } / RUN.toDouble() }
    }
}

/** The line over the half-way mark: green where more than half were won, red where fewer. */
internal class FormView(activity: Activity, private val points: List<Double>) : View(activity) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.px(activity, 3).toFloat()
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val half = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x66FFFFFF
        strokeWidth = Ui.px(activity, 1).toFloat()
        pathEffect = DashPathEffect(floatArrayOf(Ui.px(activity, 5).toFloat(), Ui.px(activity, 5).toFloat()), 0f)
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val area = Path()
    private val edge = Ui.px(activity, 7).toFloat()
    /** Only the part of the scale the line uses, with the half-way mark always in it: a good run used to leave the lower half empty. */
    private val low = (minOf(points.minOrNull() ?: 0.0, 0.5) - 0.1).coerceAtLeast(0.0)
    private val high = (maxOf(points.maxOrNull() ?: 1.0, 0.5) + 0.05).coerceAtMost(1.0)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.MUTED
        textSize = 10.5f * activity.resources.displayMetrics.scaledDensity
    }
    private val halfText = BattleUi.percent(activity, 0.5)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        path.reset()
        area.reset()
        if (points.size < 2 || w == 0 || h == 0) return
        for ((i, p) in points.withIndex()) if (i == 0) path.moveTo(x(i), y(p)) else path.lineTo(x(i), y(p))
        area.addPath(path)
        area.lineTo(x(points.lastIndex), y(0.5))
        area.lineTo(x(0), y(0.5))
        area.close()
        val middle = ((high - 0.5) / (high - low)).toFloat()
        val at = floatArrayOf(0f, middle, middle, 1f)
        fun both(alpha: Int) = intArrayOf(BattleUi.WIN, BattleUi.WIN, BattleUi.LOSE, BattleUi.LOSE).map { (it and 0x00FFFFFF) or (alpha shl 24) }.toIntArray()
        stroke.shader = LinearGradient(0f, edge, 0f, h - edge, both(0xFF), at, Shader.TileMode.CLAMP)
        fill.shader = LinearGradient(0f, edge, 0f, h - edge, both(0x38), at, Shader.TileMode.CLAMP)
    }

    private fun x(i: Int) = edge + (width - 2 * edge) * i / (points.size - 1)
    private fun y(p: Double) = edge + ((height - 2 * edge) * (high - p) / (high - low)).toFloat()

    override fun onDraw(canvas: Canvas) {
        if (points.size < 2) return
        canvas.drawPath(area, fill)
        canvas.drawLine(edge, y(0.5), width - edge, y(0.5), half)
        canvas.drawText(halfText, edge, y(0.5) + label.textSize * 1.15f, label)
        canvas.drawPath(path, stroke)
        dot.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(x(points.lastIndex), y(points.last()), edge * 0.85f, dot)
        dot.color = if (points.last() >= 0.5) BattleUi.WIN else BattleUi.LOSE
        canvas.drawCircle(x(points.lastIndex), y(points.last()), edge * 0.55f, dot)
    }
}

internal object FormUi {
    /** Null until there are matches enough. [matches] newest first. */
    fun card(a: Activity, matches: List<Battles.Match>): View? {
        val points = Form.line(matches.mapNotNull { it.win })
        if (points.isEmpty()) return null
        val now = points.last()
        return Ui.card(a, 9).apply {
            addView(
                Ui.row(a, 8).apply {
                    addView(Ui.icon(a, R.drawable.fk_up, 26))
                    addView(Ui.text(a, a.getString(R.string.form_title), 17f, bold = true, lines = 1).grow())
                    addView(Ui.text(a, BattleUi.percent(a, now), 20f, if (now >= 0.5) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1))
                },
            )
            addView(
                FormView(a, points).apply {
                    contentDescription = a.getString(R.string.form_title)
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(a, 104)),
            )
            addView(Ui.text(a, a.getString(R.string.form_note, Form.RUN), 12.5f, Ui.MUTED))
        }
    }
}
