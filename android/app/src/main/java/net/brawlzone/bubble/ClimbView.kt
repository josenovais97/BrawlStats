package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.res.ResourcesCompat
import kotlin.math.abs
import kotlin.math.sin

/**
 * The Climb (2.0): the 22 ranks as a road going up, from Bronze I to Pro.
 *
 * What is behind the player is gold, what is ahead is dotted. Their face
 * stands where their elo is, the squad's faces where theirs are, a crown marks
 * the season's highest point, and each rank reached this season has its day
 * under it. It took the place of the strip of ranks reached, which showed the
 * same days without where anyone was going. A tap on a rank says what it
 * takes; a tap on a friend opens them.
 */
@SuppressLint("ViewConstructor")
internal class ClimbView(private val activity: Activity) : View(activity) {

    class Climber(val tag: String, val icon: String?, val elo: Int, val you: Boolean, val gold: Boolean)

    private val d = resources.displayMetrics.density
    private val step = 92 * d
    private val edge = 58 * d
    private var climbers: List<Climber> = emptyList()
    private var days: Map<Int, String> = emptyMap()
    private var peak = 0f
    private var here = 0f
    /** How far up the gold has been drawn, when the page opens. */
    private var walked = 1f
    private var picked = -1
    var onRank: (Int) -> Unit = {}
    var onFriend: (String) -> Unit = {}

    private val road = Path()
    private var measure = PathMeasure()
    private val badges = HashMap<Int, Bitmap>()
    private val faces = HashMap<String, Bitmap>()
    private val spots = mutableListOf<Pair<RectF, Climber>>()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val face: Typeface = (if (AppLang.byCode(AppLang.current(activity))?.latin == false) null else ResourcesCompat.getFont(activity, R.font.lilita_one)) ?: Typeface.DEFAULT_BOLD
    private val crown = Icons.bitmap(activity, R.drawable.fk_crown, 26)
    private var climb: ValueAnimator? = null

    fun show(climbers: List<Climber>, days: Map<Int, String>, peakElo: Int, animate: Boolean) {
        this.climbers = climbers
        this.days = days
        peak = place(peakElo)
        here = climbers.firstOrNull { it.you }?.let { place(it.elo) } ?: 0f
        for (i in 0..LAST) Ui.bitmap(activity, Ranks.badge(i)) {
            badges[i] = it
            invalidate()
        }
        for (c in climbers) Ui.bitmap(activity, c.icon) {
            faces[c.tag] = it
            invalidate()
        }
        if (animate) climb = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener {
                walked = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /** Where on the road the player is, in pixels, for the page to scroll to. */
    fun hereX(): Int = x(here).toInt()

    override fun onDetachedFromWindow() {
        climb?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((edge * 2 + step * LAST).toInt(), MeasureSpec.getSize(heightMeasureSpec).takeIf { it > 0 } ?: (232 * d).toInt())

    private fun x(t: Float) = edge + step * t

    /** Up from the bottom left, with a bend between every two ranks. */
    private fun y(t: Float): Float {
        val low = height - 62 * d
        val high = 78 * d
        return low + (high - low) * t / LAST + sin(t * 1.9f) * 17 * d
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        road.reset()
        var t = 0f
        road.moveTo(x(0f), y(0f))
        while (t < LAST) {
            t += 0.1f
            road.lineTo(x(t), y(t))
        }
        measure = PathMeasure(road, false)
        // The sky over each stretch is the colour of its rank.
        val colors = IntArray(LAST + 1) { BattleUi.mix(Ui.rankColor(it), 0xFF050A1F.toInt(), 0.62f) }
        sky = LinearGradient(0f, 0f, w.toFloat(), 0f, colors, null, Shader.TileMode.CLAMP)
        ground = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0x33FFFFFF, 0x00FFFFFF, 0x66050A1F), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    private var sky: Shader? = null
    private var ground: Shader? = null

    override fun onDraw(canvas: Canvas) {
        paint.shader = sky
        paint.alpha = 255
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = ground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        hills(canvas)

        // The road: dark under everything, dotted ahead, gold behind.
        stroke.pathEffect = null
        stroke.strokeWidth = 13 * d
        stroke.color = 0xB3050A1F.toInt()
        canvas.drawPath(road, stroke)
        stroke.strokeWidth = 3.5f * d
        stroke.color = 0x59FFFFFF
        stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(0.1f, 11 * d), 0f)
        canvas.drawPath(road, stroke)
        stroke.pathEffect = null
        val done = Path()
        val at = here * walked
        // The path is measured along itself; the bends make that a little longer than the way across.
        measure.getSegment(0f, along(at), done, true)
        stroke.strokeWidth = 7 * d
        stroke.color = Ui.GOLD
        canvas.drawPath(done, stroke)

        for (i in 0..LAST) rank(canvas, i, i <= at + 0.001f)
        if (peak > here + 0.15f) crown?.let { canvas.drawBitmap(it, x(peak) - it.width / 2f, y(peak) - it.height - 6 * d, paint) }
        people(canvas, at)
    }

    private fun along(t: Float): Float {
        // Ten straight pieces to a rank: whole ones, then the part of the last.
        var sum = 0f
        var u = 0f
        while (u + 0.1f <= t) {
            sum += kotlin.math.hypot(x(u + 0.1f) - x(u), y(u + 0.1f) - y(u))
            u += 0.1f
        }
        return sum + kotlin.math.hypot(x(t) - x(u), y(t) - y(u))
    }

    private fun hills(canvas: Canvas) {
        for ((n, shade) in intArrayOf(0x14FFFFFF, 0x1F000000).withIndex()) {
            val p = Path()
            p.moveTo(0f, height.toFloat())
            var i = 0
            while (i * 70 * d <= width + 70 * d) {
                val k = (i * 37 + n * 53) % 100 / 100f
                val base = height * (0.72f - 0.34f * (i * 70 * d / width)) + n * 22 * d
                p.lineTo(i * 70 * d, if (i % 2 == 0) base - (26 + 44 * k) * d else base + 14 * d)
                i++
            }
            p.lineTo(width.toFloat(), height.toFloat())
            p.close()
            paint.color = shade
            canvas.drawPath(p, paint)
        }
        paint.color = 0xFFFFFFFF.toInt()
    }

    private fun rank(canvas: Canvas, i: Int, reached: Boolean) {
        val cx = x(i.toFloat())
        val cy = y(i.toFloat())
        val size = (if (i % 3 == 0 || i == LAST) 50 else 42) * d
        if (i == picked) {
            paint.color = 0x40FFC53D
            canvas.drawCircle(cx, cy, size * 0.74f, paint)
            paint.color = 0xFFFFFFFF.toInt()
        }
        badges[i]?.let { b ->
            val k = size / maxOf(b.width, b.height)
            paint.alpha = if (reached) 255 else 105
            canvas.drawBitmap(b, null, RectF(cx - b.width * k / 2, cy - b.height * k / 2, cx + b.width * k / 2, cy + b.height * k / 2), paint)
            paint.alpha = 255
        }
        days[i]?.let { day ->
            paint.typeface = face
            paint.textSize = 11.5f * resources.displayMetrics.scaledDensity
            paint.textAlign = Paint.Align.CENTER
            paint.color = 0xFFFFE6A8.toInt()
            canvas.drawText(day, cx, cy + size / 2 + 14 * d, paint)
            paint.color = 0xFFFFFFFF.toInt()
        }
    }

    /** The squad in small, then the player, each over their spot. Friends close together stand one above the other. */
    private fun people(canvas: Canvas, at: Float) {
        spots.clear()
        val taken = mutableListOf<RectF>()
        for (c in climbers.filter { !it.you }.sortedBy { it.elo }) {
            val t = place(c.elo)
            val r = 14 * d
            val box = RectF(x(t) - r, y(t) - 34 * d - 2 * r, x(t) + r, y(t) - 34 * d)
            while (taken.any { RectF.intersects(it, box) } && box.top > 4 * d) box.offset(0f, -(2 * r + 3 * d))
            if (box.top < 2 * d) box.offset(0f, 2 * d - box.top)
            taken += RectF(box)
            pin(canvas, box, x(t), y(t) - 24 * d, c, if (c.gold) Ui.GOLD else 0xFFBFD0FF.toInt())
            spots += box to c
        }
        val you = climbers.firstOrNull { it.you } ?: return
        val r = 22 * d
        val box = RectF(x(at) - r, y(at) - 26 * d - 2 * r, x(at) + r, y(at) - 26 * d)
        if (box.top < 4 * d) box.offset(0f, 4 * d - box.top)
        paint.color = 0x4DFFC53D
        canvas.drawCircle(box.centerX(), box.centerY(), r * 1.28f, paint)
        pin(canvas, box, x(at), y(at) - 4 * d, you, Ui.GOLD)
        spots += box to you
    }

    private fun pin(canvas: Canvas, box: RectF, tipX: Float, tipY: Float, c: Climber, rim: Int) {
        val r = box.width() / 2
        paint.color = rim
        val tail = Path().apply {
            moveTo(box.centerX() - r * 0.45f, box.centerY() + r * 0.75f)
            lineTo(box.centerX() + r * 0.45f, box.centerY() + r * 0.75f)
            lineTo(tipX, tipY)
            close()
        }
        canvas.drawPath(tail, paint)
        canvas.drawCircle(box.centerX(), box.centerY(), r + 2.5f * d, paint)
        paint.color = 0xFF22316C.toInt()
        canvas.drawCircle(box.centerX(), box.centerY(), r, paint)
        paint.color = 0xFFFFFFFF.toInt()
        faces[c.tag]?.let { b ->
            val shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val k = 2 * r / minOf(b.width, b.height)
            shader.setLocalMatrix(Matrix().apply {
                setScale(k, k)
                postTranslate(box.centerX() - b.width * k / 2, box.centerY() - b.height * k / 2)
            })
            paint.shader = shader
            canvas.drawCircle(box.centerX(), box.centerY(), r, paint)
            paint.shader = null
        }
    }

    private val taps = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            performClick()
            val grown = 8 * d
            spots.lastOrNull { (box, c) -> !c.you && e.x >= box.left - grown && e.x <= box.right + grown && e.y >= box.top - grown && e.y <= box.bottom + grown }?.let {
                onFriend(it.second.tag)
                return true
            }
            val i = Math.round((e.x - edge) / step).coerceIn(0, LAST)
            if (abs(e.x - x(i.toFloat())) < 40 * d) {
                picked = i
                invalidate()
                onRank(i)
            }
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = taps.onTouchEvent(event)

    override fun performClick(): Boolean = super.performClick()

    companion object {
        const val LAST = 21

        /** An elo as a place on the road: 13.4 is two fifths of the way through the fourteenth rank. */
        fun place(elo: Int): Float {
            val i = Ranks.index(elo)
            val next = Ranks.FLOORS.getOrNull(i + 1) ?: return LAST.toFloat()
            return i + (elo - Ranks.FLOORS[i]).coerceAtLeast(0).toFloat() / (next - Ranks.FLOORS[i])
        }
    }
}
