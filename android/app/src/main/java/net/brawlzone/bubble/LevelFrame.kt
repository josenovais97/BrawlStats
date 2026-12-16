package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.core.content.res.ResourcesCompat
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * A brawler's picture in its level's frame (2.1, Levels). Each metal has its
 * own shape as well as its colour, so the four tell apart at 50 dp and
 * without seeing colours: bronze is a plain rim, silver has rivets and a
 * double line, gold heavy corners and a crown, diamond cut corners with a gem
 * in each. The number stands in a shield on the lower edge.
 *
 * A Supporter's frames move: light runs over the metal and glints at the
 * corners. The rest of the picture stays still.
 */
internal class LevelFrameView(context: Context) : View(context) {
    private val art = LevelArt(context)
    private var picture: Bitmap? = null

    var level = 0
        private set

    /** 0..1 through one sweep of light, or below 0 for none. FrameClock moves it. */
    var light = -1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** [large]: the sharp copy, for a frame that has the screen to itself. */
    fun show(activity: Activity, url: String?, level: Int, name: String? = null, large: Boolean = false) {
        this.level = level
        contentDescription = name?.let { if (level > 0) "$it, ${activity.getString(R.string.lvl_level, level)}" else it }
        if (tag != url) picture = null
        tag = url
        Ui.bitmap(activity, url, large) {
            if (tag == url) {
                picture = it
                invalidate()
            }
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * LevelArt.TALL).toInt())
    }

    override fun onDraw(canvas: Canvas) = art.draw(canvas, width.toFloat(), level, picture, light)
}

/** Moves the light over a page's frames: one clock for all of them, and only those on screen are drawn again. */
internal class FrameClock(private val host: View) : View.OnAttachStateChangeListener {
    private val frames = ArrayList<LevelFrameView>()
    private val seen = android.graphics.Rect()
    private val run = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = PERIOD
        repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { tick(it.animatedValue as Float) }
    }

    init {
        host.addOnAttachStateChangeListener(this)
        if (host.isAttachedToWindow) run.start()
    }

    fun add(frame: LevelFrameView) {
        if (frame.level > 0) frames += frame
    }

    fun clear() = frames.clear()

    private fun tick(t: Float) {
        for ((i, f) in frames.withIndex()) {
            if (!f.isShown || !f.getGlobalVisibleRect(seen)) continue
            // Each a little after the one before, so the light runs through the page.
            f.light = (t + 1f - (i % 8) * 0.06f) % 1f
        }
    }

    override fun onViewAttachedToWindow(v: View) = run.start()
    override fun onViewDetachedFromWindow(v: View) = run.cancel()

    private companion object {
        const val PERIOD = 3400L
    }
}

/** The drawing itself, also for shared pictures. Everything is a share of the width. */
internal class LevelArt(context: Context) {
    companion object {
        /** Height for a width of 1: the shield hangs below the frame. */
        const val TALL = 1.13f
        private const val EDGE = 0xFF050A1F.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        /** What the light is made of: white, with a breath of colour on both sides. */
        private val FOIL = intArrayOf(0x00FFFFFF, 0x66FF8AE0, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x665CE1FF, 0x00FFFFFF)
        private val FOIL_AT = floatArrayOf(0f, 0.22f, 0.42f, 0.58f, 0.78f, 1f)
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.lilita_one) ?: Typeface.DEFAULT_BOLD
    }
    private val grey = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    private val box = RectF()
    private val path = Path()
    private val matrix = Matrix()

    private fun ink(color: Int, shader: Shader? = null) = fill.apply {
        this.color = if (shader != null) WHITE else color
        this.shader = shader
        colorFilter = null
        alpha = if (shader != null) 255 else color ushr 24
    }

    private fun pen(width: Float, color: Int, shader: Shader? = null) = line.apply {
        strokeWidth = width
        this.color = if (shader != null) WHITE else color
        this.shader = shader
    }

    /** The frame's outline pulled in by [by]: round corners, or cut ones for diamond. */
    private fun shape(s: Float, by: Float, cut: Boolean): Path {
        box.set(s * 0.05f + by, s * 0.08f + by, s * 0.95f - by, s * 0.98f - by)
        path.rewind()
        if (!cut) {
            val r = max(0f, s * 0.17f - by)
            path.addRoundRect(box, r, r, Path.Direction.CW)
        } else {
            val k = max(0f, s * 0.2f - by * 0.6f)
            path.moveTo(box.left + k, box.top)
            path.lineTo(box.right - k, box.top)
            path.lineTo(box.right, box.top + k)
            path.lineTo(box.right, box.bottom - k)
            path.lineTo(box.right - k, box.bottom)
            path.lineTo(box.left + k, box.bottom)
            path.lineTo(box.left, box.bottom - k)
            path.lineTo(box.left, box.top + k)
            path.close()
        }
        return path
    }

    private fun metal(s: Float, t: Levels.Tier) = LinearGradient(
        s * 0.05f, s * 0.08f, s * 0.95f, s * 0.98f,
        intArrayOf(t.light, t.mid, t.light, t.mid, t.dark, t.mid), floatArrayOf(0f, 0.24f, 0.42f, 0.56f, 0.84f, 1f), Shader.TileMode.CLAMP,
    )

    fun draw(c: Canvas, s: Float, level: Int, picture: Bitmap?, light: Float = -1f) {
        if (s <= 0f) return
        val tier = Levels.Tier.of(level)
        val cut = tier == Levels.Tier.DIAMOND
        val thick = s * when (tier) {
            Levels.Tier.NONE -> 0.03f
            Levels.Tier.BRONZE -> 0.062f
            Levels.Tier.SILVER -> 0.072f
            Levels.Tier.GOLD -> 0.08f
            Levels.Tier.DIAMOND -> 0.085f
        }
        if (level == 0) {
            blank(c, s, thick, picture)
            return
        }
        // Gold and diamond glow a little into the margin.
        if (tier.from >= Levels.Tier.GOLD.from) {
            val glow = tier.mid and 0xFFFFFF
            c.drawPath(shape(s, 0f, cut), pen(s * 0.1f, (0x2E shl 24) or glow))
            c.drawPath(shape(s, 0f, cut), pen(s * 0.065f, (0x4D shl 24) or glow))
        }
        c.drawPath(shape(s, 0f, cut), pen(s * 0.04f, EDGE))
        c.drawPath(shape(s, 0f, cut), ink(0, metal(s, tier)))
        // The bevel: lit from above.
        c.drawPath(
            shape(s, s * 0.011f, cut),
            pen(s * 0.018f, 0, LinearGradient(0f, s * 0.08f, 0f, s * 0.98f, intArrayOf(0xE6FFFFFF.toInt(), 0x33FFFFFF, 0x59000000), null, Shader.TileMode.CLAMP)),
        )
        if (tier == Levels.Tier.SILVER) c.drawPath(shape(s, thick * 0.58f, false), pen(s * 0.01f, (0x99 shl 24) or (tier.dark and 0xFFFFFF)))
        portrait(c, s, thick, cut, picture, tier)
        when (tier) {
            Levels.Tier.SILVER -> for ((x, y) in corners(s, 0.115f)) rivet(c, s, x, y, tier)
            Levels.Tier.GOLD -> {
                brackets(c, s, tier)
                crown(c, s, tier)
            }
            Levels.Tier.DIAMOND -> {
                for ((x, y) in corners(s, 0.125f)) gem(c, x, y, s * 0.068f, tier)
                gem(c, s * 0.5f, s * 0.085f, s * 0.085f, tier)
            }
            else -> Unit
        }
        if (light >= 0f) shine(c, s, thick, cut, light)
        shield(c, s, level, tier)
        if (light >= 0f) glints(c, s, light)
    }

    private fun corners(s: Float, at: Float): List<Pair<Float, Float>> {
        val l = s * at
        val r = s - l
        val t = s * (at + 0.03f)
        val b = s * (1.03f - at)
        return listOf(l to t, r to t, l to b, r to b)
    }

    private fun portrait(c: Canvas, s: Float, thick: Float, cut: Boolean, picture: Bitmap?, tier: Levels.Tier) {
        val inner = shape(s, thick, cut)
        c.drawPath(inner, ink(0, LinearGradient(0f, 0f, 0f, s, BattleUi.mix(tier.mid, 0xFF0E1638.toInt(), 0.72f), BattleUi.mix(tier.mid, 0xFF0E1638.toInt(), 0.2f), Shader.TileMode.CLAMP)))
        if (picture != null) c.drawPath(inner, ink(0, cover(picture, s, thick)))
        c.drawPath(inner, pen(s * 0.022f, EDGE))
        c.drawPath(shape(s, thick + s * 0.016f, cut), pen(s * 0.014f, 0x40000000))
    }

    /** The picture scaled to fill the frame's inside. */
    private fun cover(b: Bitmap, s: Float, by: Float): Shader {
        val side = s * 0.9f - by * 2
        val k = side / minOf(b.width, b.height)
        matrix.setScale(k, k)
        matrix.postTranslate(s * 0.5f - b.width * k / 2f, s * 0.53f - b.height * k / 2f)
        return BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
    }

    /** Never played: the picture in the dark, waiting for its first win. */
    private fun blank(c: Canvas, s: Float, thick: Float, picture: Bitmap?) {
        c.drawPath(shape(s, 0f, false), ink(0xFF0C1330.toInt()))
        if (picture != null) {
            ink(0, cover(picture, s, 0f))
            fill.colorFilter = grey
            fill.alpha = 95
            c.drawPath(shape(s, 0f, false), fill)
            fill.alpha = 255
            fill.colorFilter = null
        }
        c.drawPath(shape(s, thick / 2, false), pen(thick, 0xFF26356C.toInt()))
    }

    private fun rivet(c: Canvas, s: Float, x: Float, y: Float, t: Levels.Tier) {
        c.drawCircle(x, y, s * 0.036f, ink(EDGE))
        c.drawCircle(x, y, s * 0.027f, ink(t.mid))
        c.drawCircle(x - s * 0.007f, y - s * 0.008f, s * 0.013f, ink(WHITE))
    }

    /** Gold's heavy corners. */
    private fun brackets(c: Canvas, s: Float, t: Levels.Tier) {
        for (right in listOf(false, true)) for (low in listOf(false, true)) {
            c.save()
            c.scale(if (right) -1f else 1f, if (low) -1f else 1f, s * 0.5f, s * 0.53f)
            path.rewind()
            path.moveTo(s * 0.025f, s * 0.31f)
            path.lineTo(s * 0.025f, s * 0.16f)
            path.quadTo(s * 0.025f, s * 0.055f, s * 0.13f, s * 0.055f)
            path.lineTo(s * 0.28f, s * 0.055f)
            path.lineTo(s * 0.235f, s * 0.135f)
            path.lineTo(s * 0.15f, s * 0.135f)
            path.quadTo(s * 0.105f, s * 0.135f, s * 0.105f, s * 0.18f)
            path.lineTo(s * 0.105f, s * 0.265f)
            path.close()
            c.drawPath(path, pen(s * 0.026f, EDGE))
            c.drawPath(path, ink(0, LinearGradient(0f, s * 0.05f, s * 0.2f, s * 0.3f, if (low) t.mid else t.light, if (low) t.dark else t.mid, Shader.TileMode.CLAMP)))
            c.restore()
        }
    }

    private fun crown(c: Canvas, s: Float, t: Levels.Tier) {
        val x = s * 0.5f
        path.rewind()
        path.moveTo(x - s * 0.105f, s * 0.15f)
        path.lineTo(x - s * 0.135f, s * 0.035f)
        path.lineTo(x - s * 0.06f, s * 0.085f)
        path.lineTo(x, s * 0.008f)
        path.lineTo(x + s * 0.06f, s * 0.085f)
        path.lineTo(x + s * 0.135f, s * 0.035f)
        path.lineTo(x + s * 0.105f, s * 0.15f)
        path.close()
        c.drawPath(path, pen(s * 0.032f, EDGE))
        c.drawPath(path, ink(0, LinearGradient(0f, 0f, 0f, s * 0.15f, t.light, t.mid, Shader.TileMode.CLAMP)))
        c.drawCircle(x, s * 0.108f, s * 0.021f, ink(0xFFE0234A.toInt()))
    }

    /** A cut stone: four facets, lit from the upper left. */
    private fun gem(c: Canvas, x: Float, y: Float, r: Float, t: Levels.Tier) {
        fun facet(color: Int, ax: Float, ay: Float, bx: Float, by: Float) {
            path.rewind()
            path.moveTo(x, y)
            path.lineTo(x + ax * r, y + ay * r)
            path.lineTo(x + bx * r, y + by * r)
            path.close()
            c.drawPath(path, ink(color))
        }
        path.rewind()
        path.moveTo(x, y - r)
        path.lineTo(x + r, y)
        path.lineTo(x, y + r)
        path.lineTo(x - r, y)
        path.close()
        c.drawPath(path, pen(r * 0.42f, EDGE))
        facet(WHITE, -1f, 0f, 0f, -1f)
        facet(t.mid, 0f, -1f, 1f, 0f)
        facet(0xFFB98CFF.toInt(), 1f, 0f, 0f, 1f)
        facet(t.dark, 0f, 1f, -1f, 0f)
    }

    private fun shield(c: Canvas, s: Float, level: Int, t: Levels.Tier) {
        val x = s * 0.5f
        val top = s * 0.845f
        val half = s * if (level >= 100) 0.25f else 0.2f
        path.rewind()
        path.moveTo(x - half, top)
        path.lineTo(x + half, top)
        path.lineTo(x + half, top + s * 0.155f)
        path.lineTo(x + half * 0.55f, top + s * 0.245f)
        path.lineTo(x - half * 0.55f, top + s * 0.245f)
        path.lineTo(x - half, top + s * 0.155f)
        path.close()
        c.drawPath(path, pen(s * 0.045f, EDGE))
        c.drawPath(path, ink(0, LinearGradient(0f, top, 0f, top + s * 0.245f, intArrayOf(t.light, t.mid, t.dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)))
        // A dark plate inside, so the number reads on every metal.
        val m = s * 0.026f
        path.rewind()
        path.moveTo(x - half + m, top + m)
        path.lineTo(x + half - m, top + m)
        path.lineTo(x + half - m, top + s * 0.145f)
        path.lineTo(x + half * 0.5f, top + s * 0.245f - m)
        path.lineTo(x - half * 0.5f, top + s * 0.245f - m)
        path.lineTo(x - half + m, top + s * 0.145f)
        path.close()
        c.drawPath(path, ink(BattleUi.mix(t.dark, 0xFF070B22.toInt(), 0.32f)))
        number.textSize = s * 0.185f
        number.color = EDGE
        c.drawText(level.toString(), x, top + s * 0.192f, number)
        number.color = if (t == Levels.Tier.BRONZE) t.light else WHITE
        c.drawText(level.toString(), x, top + s * 0.18f, number)
    }

    /** The light, only where there is metal: the band of it lies across the frame's path. */
    private fun shine(c: Canvas, s: Float, thick: Float, cut: Boolean, t: Float) {
        // It crosses in the first part of the sweep and rests for what is left.
        val k = t / 0.55f
        if (k >= 1f) return
        val wide = s * 0.55f
        val x = -wide + (s * 1.5f + wide) * k
        val band = LinearGradient(x, 0f, x + wide, wide * 0.6f, FOIL, FOIL_AT, Shader.TileMode.CLAMP)
        c.drawPath(shape(s, thick / 2, cut), pen(thick * 0.96f, 0, band))
    }

    private fun glints(c: Canvas, s: Float, t: Float) {
        glint(c, s * 0.13f, s * 0.17f, s * 0.085f, (t + 0.1f) % 1f)
        glint(c, s * 0.88f, s * 0.3f, s * 0.06f, (t + 0.55f) % 1f)
        glint(c, s * 0.82f, s * 0.9f, s * 0.07f, (t + 0.8f) % 1f)
    }

    private fun glint(c: Canvas, x: Float, y: Float, size: Float, t: Float) {
        if (t > 0.36f) return
        val r = size * sin(t / 0.36f * PI).toFloat()
        path.rewind()
        for (i in 0 until 8) {
            val a = i * PI / 4
            val d = if (i % 2 == 0) r else r * 0.22f
            val px = x + (d * kotlin.math.cos(a)).toFloat()
            val py = y + (d * sin(a)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.drawPath(path, ink(WHITE))
    }
}
