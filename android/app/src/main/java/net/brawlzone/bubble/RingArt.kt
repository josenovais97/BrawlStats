package net.brawlzone.bubble

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A ring made of still pictures (1.51, owner 2026-12-10: "i would just
 * improve rings"). Until 1.50 every ring but the Supporter one was a coloured
 * band with white dots; now each has its own art: flames on Ember, ice on
 * Frost, a planet round Galaxy, cracked rock on Lava, bolts on Storm.
 *
 * As with the Supporter ring, a layer is drawn once into a hardware layer and
 * then only turned, faded or breathed by property animations, so the GPU
 * moves cached pictures and a ring over the game costs the game nothing.
 */
class LayeredRingView(context: Context, layers: List<RingArt.Layer>, private val band: Float) : SpinnerView(context) {

    private val moving = mutableListOf<Pair<View, RingArt.Layer>>()

    init {
        clipChildren = false
        for (layer in layers) {
            val view = Picture(layer)
            addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            if (layer.turn != 0L || layer.breathes) moving += view to layer
        }
    }

    override fun motion(): List<android.animation.Animator> = buildList {
        for ((view, layer) in moving) {
            if (layer.turn != 0L) add(ObjectAnimator.ofFloat(view, View.ROTATION, 0f, if (layer.turn > 0) 360f else -360f).apply {
                duration = kotlin.math.abs(layer.turn)
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
            })
            if (layer.breathes) add(ObjectAnimator.ofFloat(view, View.ALPHA, 0.5f, 1f).apply {
                duration = layer.breath
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
            })
        }
    }

    private inner class Picture(private val layer: RingArt.Layer) : View(this@LayeredRingView.context) {
        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        override fun onDraw(canvas: Canvas) {
            val size = min(width, height).toFloat()
            // The band's centre line, where the badge's rim is in the bubble and in the previews.
            layer.draw(RingArt.Pen(canvas, width / 2f, height / 2f, size / 2f - band * 1.5f, band, size))
        }
    }
}

/** What each ring is made of, back to front. Lengths are in bands, angles in degrees. */
object RingArt {
    /** [turn]: ms a turn, the other way when negative, 0 stays still. [breath]: ms from half faded to full, 0 never. */
    class Layer(val turn: Long = 0L, val breath: Long = 0L, val draw: Pen.() -> Unit) {
        val breathes get() = breath > 0
    }

    private const val TAU = (2 * PI).toFloat()
    private const val EDGE = 0xCC050A1F.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    private fun ints(vararg c: Long) = IntArray(c.size) { c[it].toInt() }

    /** A brush and the ring it draws: centre, the band's radius [r] and width [b]. */
    class Pen(val c: Canvas, val cx: Float, val cy: Float, val r: Float, val b: Float, val size: Float) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        fun x(deg: Float, radius: Float) = cx + radius * cos(Math.toRadians(deg.toDouble())).toFloat()
        fun y(deg: Float, radius: Float) = cy + radius * sin(Math.toRadians(deg.toDouble())).toFloat()

        private fun line(width: Float, color: Int, shader: Shader?, round: Boolean = false) = stroke.apply {
            strokeWidth = width
            this.color = if (shader != null) WHITE else color
            this.shader = shader
            strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
            strokeJoin = if (round) Paint.Join.ROUND else Paint.Join.MITER
        }

        private fun ink(color: Int, shader: Shader? = null) = fill.apply {
            this.color = if (shader != null) WHITE else color
            this.shader = shader
        }

        fun sweep(colors: IntArray, stops: FloatArray? = null) = SweepGradient(cx, cy, colors, stops)

        fun glow(x: Float, y: Float, radius: Float, colors: IntArray, stops: FloatArray? = null) =
            RadialGradient(x, y, max(1f, radius), colors, stops, Shader.TileMode.CLAMP)

        fun ring(radius: Float, width: Float, color: Int = WHITE, shader: Shader? = null) = c.drawCircle(cx, cy, radius, line(width, color, shader))

        fun arc(radius: Float, width: Float, from: Float, len: Float, color: Int, round: Boolean = false) =
            c.drawArc(RectF(cx - radius, cy - radius, cx + radius, cy + radius), from, len, false, line(width, color, null, round))

        fun dot(x: Float, y: Float, radius: Float, color: Int = WHITE, shader: Shader? = null) = c.drawCircle(x, y, radius, ink(color, shader))

        fun poly(color: Int, vararg p: Float) = path(color) {
            moveTo(p[0], p[1])
            for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
            close()
        }

        fun path(color: Int, shader: Shader? = null, make: Path.() -> Unit) = c.drawPath(Path().apply(make), ink(color, shader))

        fun trace(path: Path, width: Float, color: Int, shader: Shader? = null, round: Boolean = true) = c.drawPath(path, line(width, color, shader, round))

        fun star(x: Float, y: Float, s: Float, color: Int = WHITE) {
            val k = s * 0.26f
            poly(color, x, y - s, x + k, y - k, x + s, y, x + k, y + k, x, y + s, x - k, y + k, x - s, y, x - k, y - k)
        }

        /** Draws at an angle on radius [radius], with up pointing out of the ring. */
        fun put(deg: Float, radius: Float, draw: () -> Unit) {
            c.save()
            c.translate(x(deg, radius), y(deg, radius))
            c.rotate(deg + 90f)
            draw()
            c.restore()
        }

        fun ellipseArc(rx: Float, ry: Float, from: Float, len: Float, width: Float, color: Int) =
            c.drawArc(RectF(-rx, -ry, rx, ry), from, len, false, line(width, color, null))
    }

    /** The same numbers every time, so a ring looks the same wherever it is drawn. */
    private class Dice(private var s: Long) {
        fun roll(): Float {
            s = (s * 1103515245L + 12345L) and 0x7fffffffL
            return s.toFloat() / 0x7fffffff
        }
    }

    // ---------------------------------------------------------------- the parts

    /** A slim band sits a little further in, so what stands on it has room. */
    private fun width(p: Pen, slim: Boolean) = if (slim) p.b * 0.72f else p.b
    private fun centre(p: Pen, slim: Boolean) = if (slim) p.r - p.b * 0.16f else p.r

    /** Metal: the gradient, a light line and a shade for depth. */
    private fun band(turn: Long, colors: IntArray, slim: Boolean = false) = Layer(turn) {
        val w = width(this, slim)
        val m = centre(this, slim)
        ring(m, w, shader = sweep(colors))
        shine(m, w)
    }

    private fun Pen.shine(m: Float, w: Float) {
        ring(m + w * 0.24f, w * 0.2f, 0x6BFFFFFF)
        ring(m - w * 0.36f, w * 0.28f, 0x38000000)
    }

    private fun edges(slim: Boolean = false) = Layer {
        val w = width(this, slim)
        val m = centre(this, slim)
        val e = b * 0.22f
        ring(m + w / 2 + e / 2, e, EDGE)
        ring(m - w / 2 - e / 2, e, EDGE)
    }

    private fun halo(color: Int, strength: Int = 0x8C, breath: Long = 1600L) = Layer(breath = breath) {
        val out = size / 2f
        val none = color and 0xFFFFFF
        dot(cx, cy, out, shader = glow(cx, cy, out, intArrayOf(none, none, (strength shl 24) or none, none), floatArrayOf(0f, (r - b) / out, (r + b * 0.35f) / out, 1f)))
    }

    private fun glint(turn: Long) = Layer(turn) {
        ring(r, b * 0.8f, shader = sweep(
            ints(0x00FFFFFF, 0x00FFFFFF, 0x59FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0xE6FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.36f, 0.4f, 0.44f, 0.86f, 0.93f, 1f),
        ))
    }

    private fun stars(turn: Long, n: Int, s: Float, glow: Int = 0x99FFFFFF.toInt(), off: Float = 0f, out: Float = 0f) = Layer(turn) {
        for (i in 0 until n) {
            val deg = 360f * i / n - 60f + off
            val x = x(deg, r + b * out)
            val y = y(deg, r + b * out)
            dot(x, y, b * s * 1.5f, shader = glow(x, y, b * s * 1.5f, intArrayOf(glow, glow and 0xFFFFFF)))
            star(x, y, b * s)
        }
    }

    private fun embers(turn: Long, n: Int, colors: IntArray, seed: Long, lo: Float, hi: Float, s: Float) = Layer(turn) {
        val q = Dice(seed)
        for (i in 0 until n) {
            val deg = q.roll() * 360f
            val out = r + b * (lo + q.roll() * (hi - lo))
            dot(x(deg, out), y(deg, out), b * s * (0.6f + q.roll() * 0.8f), colors[i % colors.size])
        }
    }

    /** Tongues of fire leaning one way, root to tip in three colours. */
    private fun flames(turn: Long, n: Int, tall: Float, colors: IntArray, lean: Float, off: Float = 0f, outline: Boolean = true) = Layer(turn) {
        for (i in 0 until n) put(360f * i / n + off, r + b * 0.05f) {
            val h = b * tall * (if (i % 2 == 1) 0.74f else 1f)
            val w = r * TAU / n * 0.86f
            fun tongue(k: Float): Path.() -> Unit = {
                val big = w + b * 0.26f * k
                val high = h + b * 0.16f * k
                moveTo(-big / 2, b * 0.3f)
                cubicTo(-big * 0.62f, -high * 0.3f, lean * big - big * 0.1f, -high * 0.5f, lean * big, -high)
                cubicTo(lean * big + big * 0.16f, -high * 0.55f, big * 0.62f, -high * 0.2f, big / 2, b * 0.3f)
                close()
            }
            if (outline) path(EDGE, make = tongue(1f))
            path(WHITE, LinearGradient(0f, -h * 0.1f, 0f, -h, colors, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP), tongue(0f))
        }
    }

    /** Spikes lit from one side: ice, the points of a crown, rays. [size] by place, 1 is the tallest. */
    private fun Pen.spike(h: Float, w: Float, light: Int, dark: Int) {
        poly(EDGE, -w * 1.25f, b * 0.17f, 0f, -h - b * 0.16f, w * 1.25f, b * 0.17f)
        poly(light, -w, 0f, 0f, -h, 0f, 0f)
        poly(dark, 0f, 0f, 0f, -h, w, 0f)
    }

    /** Six-armed flakes on the band, big and small in turn. */
    private fun snowflakes(turn: Long, n: Int) = Layer(turn) {
        for (i in 0 until n) {
            val big = if (i % 2 == 0) b * 0.92f else b * 0.62f
            val deg = 360f * i / n - 90f
            val x = x(deg, r + b * 0.12f)
            val y = y(deg, r + b * 0.12f)
            for ((wide, color) in listOf(big * 0.46f to EDGE, big * 0.2f to WHITE)) for (arm in 0 until 3) {
                val a = Math.toRadians(deg + arm * 60.0)
                val dx = (big * cos(a)).toFloat()
                val dy = (big * sin(a)).toFloat()
                trace(Path().apply { moveTo(x - dx, y - dy); lineTo(x + dx, y + dy) }, wide, color)
            }
            dot(x, y, big * 0.24f, 0xFF9FE0FF.toInt())
        }
    }

    private fun crystals(turn: Long) = Layer(turn) {
        val tall = floatArrayOf(1f, 0.6f, 0.82f, 0.55f)
        for (i in 0 until 16) put(360f * i / 16, r + b * 0.2f) { spike(b * 1.14f * tall[i % 4], b * 0.5f, WHITE, 0xFF7FD0FA.toInt()) }
    }

    private fun rays(turn: Long, n: Int, a: Int, z: Int) = Layer(turn) {
        for (i in 0 until n) put(360f * i / n, r + b * 0.2f) {
            val small = i % 2 == 1
            val color = if (small) z else a
            spike(b * 1.14f * (if (small) 0.66f else 1f), b * (if (small) 0.42f else 0.56f), color, color)
        }
    }

    private fun crown(turn: Long, n: Int, light: Int = 0xFFFFF0B0.toInt(), dark: Int = 0xFFE0971A.toInt(), pearl: Int = 0xFFFFF6D8.toInt()) = Layer(turn) {
        for (i in 0 until n) put(360f * i / n - 90f, r + b * 0.18f) {
            val h = b * 1.04f
            spike(h * 0.86f, b * 0.52f, light, dark)
            dot(0f, -h * 0.92f, b * 0.25f, EDGE)
            dot(0f, -h * 0.92f, b * 0.17f, pearl)
        }
    }

    /** Five-petal blossoms standing on the band, each with a gold heart. */
    private fun blossoms(turn: Long, n: Int, petal: Int, deep: Int) = Layer(turn) {
        for (i in 0 until n) put(360f * i / n + 22f, r + b * 0.15f) {
            val s = b * 0.62f
            val k = if (i % 2 == 1) 0.78f else 1f
            for (edge in listOf(true, false)) for (j in 0 until 5) {
                val a = Math.toRadians((72.0 * j - 90)).toFloat()
                val x = s * 0.62f * k * cos(a)
                val y = s * 0.62f * k * sin(a)
                if (edge) dot(x, y, s * 0.5f * k + b * 0.1f, EDGE)
                else dot(x, y, s * 0.5f * k, shader = glow(x, y, s * 0.5f * k, intArrayOf(WHITE, petal, deep), floatArrayOf(0f, 0.45f, 1f)))
            }
            dot(0f, 0f, s * 0.26f * k, 0xFFFFD24A.toInt())
        }
    }

    /** Petals drifting round the ring: small leaning ovals. */
    private fun petals(turn: Long, n: Int, seed: Long, colors: IntArray) = Layer(turn) {
        val q = Dice(seed)
        for (i in 0 until n) {
            val deg = q.roll() * 360f
            put(deg, r + b * (0.75f + q.roll() * 0.7f)) {
                c.rotate(q.roll() * 180f)
                val w = b * (0.16f + q.roll() * 0.1f)
                path(colors[i % colors.size]) { addOval(android.graphics.RectF(-w, -w * 1.8f, w, w * 1.8f), Path.Direction.CW) }
            }
        }
    }

    private fun bubbles(turn: Long, n: Int, seed: Long, light: Int, dark: Int) = Layer(turn) {
        val q = Dice(seed)
        for (i in 0 until n) {
            val deg = 360f * i / n + q.roll() * 14f
            val out = r + b * (0.1f + q.roll() * 0.75f)
            val x = x(deg, out)
            val y = y(deg, out)
            val s = b * (0.22f + q.roll() * 0.3f)
            dot(x, y, s + b * 0.1f, EDGE)
            dot(x, y, s, shader = glow(x - s * 0.3f, y - s * 0.3f, s * 1.4f, intArrayOf(light, dark)))
            dot(x - s * 0.32f, y - s * 0.36f, s * 0.26f, 0xE6FFFFFF.toInt())
        }
    }

    /** Cut stones: each a light, a middle and a dark face, and one that shines. */
    private fun gems(turn: Long, n: Int, w: Float, h: Float, sets: List<IntArray>, out: Float) = Layer(turn) {
        for (i in 0 until n) put(360f * i / n - 90f, r + b * out) {
            val (light, middle, dark) = sets[i % sets.size]
            val x = b * w
            val y = b * h
            val e = b * 0.2f
            poly(0xE6050A1F.toInt(), 0f, -y - e, x + e, 0f, 0f, y + e, -x - e, 0f)
            poly(light, 0f, -y, x, 0f, 0f, 0f)
            poly(WHITE, 0f, -y, -x, 0f, 0f, 0f)
            poly(dark, x, 0f, 0f, y, 0f, 0f)
            poly(middle, -x, 0f, 0f, y, 0f, 0f)
        }
    }

    /** Lava showing between plates of cooled rock. */
    private fun plates(turn: Long) = Layer(turn) {
        val q = Dice(3)
        val step = 360f / 9
        for (i in 0 until 9) {
            val len = step * (0.62f + q.roll() * 0.2f)
            val off = (q.roll() - 0.5f) * 0.16f
            arc(r + b * off, b * 0.86f, i * step, len, 0xFF2A1512.toInt())
            arc(r + b * (off + 0.28f), b * 0.12f, i * step + 1.5f, len - 3f, 0xFF6B3A2C.toInt())
        }
    }

    private fun tubes(turn: Long, at: Float, color: Int, off: Float) = Layer(turn) {
        val none = color and 0xFFFFFF
        for (i in 0 until 3) for ((w, ink) in listOf(0.95f to ((0x3C shl 24) or none), 0.5f to color, 0.17f to 0xF2FFFFFF.toInt())) {
            arc(r + b * at, b * w, 120f * i + off, 84f, ink, round = true)
        }
    }

    private fun ribbon(turn: Long, waves: Int, swing: Float, w: Float, colors: IntArray, phase: Float) = Layer(turn) {
        val path = Path()
        for (d in 0 until 360 step 4) {
            val out = r + b * swing * sin(Math.toRadians((d * waves + phase).toDouble())).toFloat()
            if (d == 0) path.moveTo(x(0f, out), y(0f, out)) else path.lineTo(x(d.toFloat(), out), y(d.toFloat(), out))
        }
        path.close()
        trace(path, b * w, WHITE, sweep(colors))
    }

    private fun bolts(turn: Long, seed: Long, off: Float, breath: Long, glow: Int = 0x554FA8FF, core: Int = 0xFF9FD4FF.toInt()) = Layer(turn, breath) {
        val q = Dice(seed)
        val along = floatArrayOf(0f, 0.3f, 0.38f, 0.66f, 0.74f, 1f)
        val lift = floatArrayOf(0.1f, 0.75f, -0.5f, 0.62f, -0.62f, 0.05f)
        for (i in 0 until 3) {
            val path = Path()
            for (k in along.indices) {
                val deg = 120f * i + off + 66f * along[k]
                val out = r + b * (lift[k] + (q.roll() - 0.5f) * 0.2f)
                if (k == 0) path.moveTo(x(deg, out), y(deg, out)) else path.lineTo(x(deg, out), y(deg, out))
            }
            trace(path, b * 0.62f, glow)
            trace(path, b * 0.3f, core)
            trace(path, b * 0.14f, WHITE)
        }
    }

    private fun stripes(turn: Long) = Layer(turn) {
        ring(r, b, 0xFFFFF7FB.toInt())
        val n = 14
        val w = 180f / n
        for (i in 0 until n) {
            val a = 360f * i / n
            val lo = r - b / 2
            val hi = r + b / 2
            poly(0xFFFF4F9E.toInt(), x(a, lo), y(a, lo), x(a + w, lo), y(a + w, lo), x(a + w + 12, hi), y(a + w + 12, hi), x(a + 12, hi), y(a + 12, hi))
        }
        shine(r, b)
    }

    private fun sweets(turn: Long) = Layer(turn) {
        val set = listOf(ints(0xFF6FE3FF, 0xFF1FA8E0), ints(0xFFFFE27A, 0xFFFFA91F), ints(0xFFB9FF8A, 0xFF4FC73D), ints(0xFFD7A8FF, 0xFF9A4DF0))
        for ((i, colors) in set.withIndex()) put(90f * i + 45f, r + b * 0.1f) {
            val s = b * 0.66f
            for (side in listOf(-1f, 1f)) {
                poly(EDGE, side * s * 0.7f, 0f, side * s * 1.95f, -s * 0.75f, side * s * 1.95f, s * 0.75f)
                poly(colors[1], side * s * 0.7f, 0f, side * s * 1.72f, -s * 0.5f, side * s * 1.72f, s * 0.5f)
            }
            dot(0f, 0f, s + b * 0.13f, EDGE)
            dot(0f, 0f, s, colors[0])
            ellipseArc(s * 0.52f, s * 0.52f, -30f, 230f, s * 0.3f, 0xF2FFFFFF.toInt())
        }
    }

    private fun facets(turn: Long, n: Int, colors: IntArray) = Layer(turn) {
        val step = 360f / n
        val lo = r - b / 2
        val hi = r + b * 0.52f
        for (i in 0 until n) {
            val a = step * i
            val mid = a + step / 2
            poly(colors[(2 * i) % colors.size], x(a, lo), y(a, lo), x(a + step, lo), y(a + step, lo), x(mid, hi), y(mid, hi))
            poly(colors[(2 * i + 1) % colors.size], x(mid, hi), y(mid, hi), x(mid + step, hi), y(mid + step, hi), x(a + step, lo), y(a + step, lo))
        }
    }

    private fun field(turn: Long) = Layer(turn) {
        val q = Dice(9)
        for (i in 0 until 34) {
            val deg = q.roll() * 360f
            val out = r + b * (q.roll() - 0.5f) * 0.85f
            dot(x(deg, out), y(deg, out), b * (0.05f + q.roll() * 0.09f), if (q.roll() > 0.75f) 0xFFFFE9A8.toInt() else 0xF2FFFFFF.toInt())
        }
    }

    /** A ringed planet and, across from it, a moon. */
    private fun planet(turn: Long) = Layer(turn) {
        put(-60f, r + b * 0.35f) {
            val s = b * 0.72f
            fun orbit(from: Float) {
                c.save()
                c.rotate(-28f)
                ellipseArc(s * 1.75f, s * 0.5f, from, 180f, b * 0.34f, EDGE)
                ellipseArc(s * 1.75f, s * 0.5f, from, 180f, b * 0.17f, 0xFFFFE0A8.toInt())
                c.restore()
            }
            orbit(180f)
            dot(0f, 0f, s + b * 0.13f, EDGE)
            dot(0f, 0f, s, shader = glow(-s * 0.3f, -s * 0.3f, s * 1.5f, ints(0xFFFFD1F3, 0xFFFF6FD0, 0xFF7A2CC9)))
            orbit(0f)
        }
        dot(x(130f, r + b * 0.5f), y(130f, r + b * 0.5f), b * 0.44f, EDGE)
        dot(x(130f, r + b * 0.5f), y(130f, r + b * 0.5f), b * 0.32f, 0xFFA8E8FF.toInt())
    }

    private fun sun(turn: Long) = Layer(turn) {
        val x = x(-90f, r + b * 0.2f)
        val y = y(-90f, r + b * 0.2f)
        dot(x, y, b * 1.4f, shader = glow(x, y, b * 1.4f, ints(0xE6FFF1C2, 0x80FFC53D, 0x00FFC53D)))
        dot(x, y, b * 0.72f, 0xFFFFC53D.toInt())
        dot(x, y, b * 0.5f, 0xFFFFF6D0.toInt())
    }

    private fun corona(turn: Long) = Layer(turn) {
        val q = Dice(12)
        for (i in 0 until 22) put(360f * i / 22 + q.roll() * 8f, r + b * 0.4f) {
            val h = b * (0.5f + q.roll() * 0.6f)
            val w = b * (0.5f + q.roll() * 0.5f)
            path(WHITE, LinearGradient(0f, 0f, 0f, -h, ints(0xE6FFE6BF, 0x00FFE6BF), null, Shader.TileMode.CLAMP)) {
                moveTo(-w, 0f)
                lineTo(0f, -h)
                lineTo(w, 0f)
                close()
            }
        }
    }

    // ---------------------------------------------------------------- the rings

    /** A ring's layers, or null for one drawn elsewhere (the Supporter ring). */
    fun of(id: String): List<Layer>? = when (id) {
        "spark" -> listOf(
            band(9000, ints(0xFFFFE37A, 0xFFFFFFFF, 0xFFFFC53D, 0xFFC9870A, 0xFFFFE37A)), edges(), glint(3400), stars(9000, 2, 0.8f, 0xB3FFE37A.toInt()),
        )
        "ember" -> listOf(
            flames(12000, 11, 1.36f, ints(0xFFFF3D1F, 0xFFFF8A1F, 0xFFFFD24A), 0.22f),
            band(9000, ints(0xFFFF5C2A, 0xFFFFB13D, 0xFFE02043, 0xFFFFB13D, 0xFFFF5C2A), slim = true), edges(slim = true),
        )
        "frost" -> listOf(crystals(14000), band(9000, ints(0xFF9BE8FF, 0xFFFFFFFF, 0xFF4FB8FF, 0xFFD6F6FF, 0xFF9BE8FF), slim = true), edges(slim = true))
        // 2.1: snowflakes and drifting snow on ice, the winter's gift (Winter).
        "snowfall" -> listOf(
            halo(0x9FE4FF, 0x8C), embers(-16000, 16, ints(0xFFFFFFFF, 0xFFD6F1FF), 24, 0.5f, 1.35f, 0.13f),
            band(11000, ints(0xFF2F7FD0, 0xFF9FE0FF, 0xFFFFFFFF, 0xFF5AB4F0, 0xFF2F7FD0), slim = true), edges(slim = true),
            snowflakes(11000, 6), glint(3200),
        )
        "toxic" -> listOf(
            band(9000, ints(0xFF7CFF4F, 0xFF3FB52A, 0xFFB44DFF, 0xFF3FB52A, 0xFF7CFF4F)), edges(), bubbles(11000, 9, 5, 0xFFD8FFB0.toInt(), 0xFF4FD62A.toInt()),
        )
        "rookie" -> listOf(band(9000, ints(0xFF5CFFD0, 0xFFFFFFFF, 0xFF2EC4B6, 0xFFBFFFF0, 0xFF5CFFD0)), edges(), stars(9000, 3, 0.75f, 0x995CFFD0.toInt()))

        "galaxy" -> listOf(
            halo(0xA45CFF), band(14000, ints(0xFF3A1D8A, 0xFFFF5CE1, 0xFF5A2FD0, 0xFF4FD8FF, 0xFF2A1466, 0xFF3A1D8A)), edges(), field(-20000), planet(6000),
        )
        "rainbow" -> listOf(
            halo(0xFFFFFF, 0x73),
            Layer(8000) {
                for ((i, k) in ints(0xFFFF4D5E, 0xFFFF9A2E, 0xFFFFE04A, 0xFF46E07C, 0xFF3FA8FF, 0xFFB45CFF).withIndex()) arc(r, b, i * 60f, 60.6f, k)
                shine(r, b)
            },
            edges(), glint(2600), stars(-5000, 3, 0.85f),
        )
        "lava" -> listOf(
            halo(0xFF5A1F, 0xB3, 1100),
            Layer(5000) { ring(r, b, shader = sweep(ints(0xFFFF3D00, 0xFFFFE04A, 0xFFFF6A00, 0xFFFFB300, 0xFFFF3D00))) },
            plates(18000), edges(), embers(-7000, 9, ints(0xFFFFD24A, 0xFFFF8A1F), 4, 0.55f, 1.25f, 0.16f),
        )
        "neon" -> listOf(
            halo(0x7A3CFF, 0x99, 900), Layer { ring(r, b * 1.5f, 0xE60A0F2A.toInt()) },
            tubes(5000, 0.36f, 0xFF00F5FF.toInt(), 0f), tubes(-5000, -0.36f, 0xFFFF2BD6.toInt(), 60f),
        )
        "royal" -> listOf(
            halo(0xFFC53D, 0x80), crown(16000, 10),
            band(16000, ints(0xFFFFD700, 0xFFFFF6C2, 0xFFB8860B, 0xFFFFE07A, 0xFFB8860B, 0xFFFFD700), slim = true), edges(slim = true),
            gems(16000, 5, 0.44f, 0.5f, listOf(ints(0xFFFF6F86, 0xFFE0234A, 0xFF8F0F2A), ints(0xFF6FC6FF, 0xFF1F78E0, 0xFF0D3F8F), ints(0xFF6FF0A8, 0xFF18B866, 0xFF0A6B3A)), -0.16f),
            glint(2800),
        )
        "aurora" -> listOf(
            halo(0x3DFFB4, 0x80, 2200), Layer { ring(r, b * 1.1f, 0xE60A1C3A.toInt()) },
            ribbon(9000, 5, 0.5f, 0.62f, ints(0xE63DFFB4, 0xE63DA9FF, 0xE6B47CFF, 0xE63DFFB4), 0f),
            ribbon(-12000, 7, 0.42f, 0.34f, ints(0xF2D6FFF0, 0xF29AD8FF, 0xF2FFB0F0, 0xF2D6FFF0), 90f), stars(7000, 3, 0.6f),
        )
        "storm" -> listOf(
            halo(0x4F7DFF, 0xA6, 500), band(14000, ints(0xFF2B3A7A, 0xFF55679F, 0xFF1A2350, 0xFF7F95D8, 0xFF2B3A7A)), edges(),
            bolts(7000, 6, 0f, 320), bolts(-9000, 11, 60f, 470),
        )
        "candy" -> listOf(halo(0xFF7AC8, 0x80), stripes(10000), edges(), sweets(10000))

        "prism" -> listOf(
            halo(0xC7A8FF, 0xA6), facets(12000, 15, ints(0xFFFFB3E6, 0xFFFFFFFF, 0xFFB3F0FF, 0xFFD9C2FF, 0xFFFFF3B0, 0xFFB8FFD9, 0xFF9AD8FF)), edges(),
            glint(2400), stars(-6000, 4, 0.8f),
        )
        "sunrise" -> listOf(
            halo(0xFF8A5C, 0x99), rays(20000, 18, 0xFFFFD76B.toInt(), 0xFFFF7A5C.toInt()),
            band(12000, ints(0xFFFF6B5C, 0xFFFFC53D, 0xFFFFF1C2, 0xFFFF8AC8, 0xFF8A7CFF, 0xFFFF6B5C), slim = true), edges(slim = true), sun(-8000),
        )

        // Bubble Supporter's own (1.51).
        "diamond" -> listOf(
            halo(0x7FE6FF, 0xB3), band(14000, ints(0xFFDFF3FF, 0xFF8FB6D8, 0xFFFFFFFF, 0xFF9FC4E0, 0xFFDFF3FF)), edges(),
            gems(14000, 9, 0.55f, 0.82f, listOf(ints(0xFFA8F0FF, 0xFF4FC8F5, 0xFF1F86C8), ints(0xFFD6FBFF, 0xFF7FE0FF, 0xFF3FA8E0)), 0.1f),
            glint(2200), stars(-6000, 3, 0.9f, 0xCCA8F0FF.toInt(), 20f, 0.6f),
        )
        "phoenix" -> listOf(
            halo(0xFF7A1F, 0xB3, 900),
            flames(10000, 13, 1.4f, ints(0xFFD4211F, 0xFFFF6A1F, 0xFFFFB13D), 0.5f),
            flames(10000, 13, 0.98f, ints(0xFFFFB31F, 0xFFFFE27A, 0xFFFFFFFF), 0.4f, 14f, outline = false),
            band(7000, ints(0xFFFFE9A8, 0xFFFF9A1F, 0xFFD43A1F, 0xFFFFC53D, 0xFFFFE9A8), slim = true), edges(slim = true),
            glint(2600), embers(-5000, 8, ints(0xFFFFF3C2, 0xFFFFD24A), 8, 0.8f, 1.35f, 0.17f),
        )
        "eclipse" -> listOf(
            halo(0xFFA85C, 0xA6, 2000), corona(24000),
            Layer(16000) {
                ring(r, b, shader = sweep(ints(0xFF171226, 0xFF2C2150, 0xFF0C0916, 0xFF2C2150, 0xFF171226)))
                ring(r + b * 0.5f, b * 0.2f, 0xFFFFF4E0.toInt())
                ring(r + b * 0.62f, b * 0.16f, 0x99FFB35C.toInt())
                ring(r - b * 0.5f, b * 0.1f, 0x8CB79AFF.toInt())
            },
            Layer(7000) {
                val x = x(-50f, r + b * 0.5f)
                val y = y(-50f, r + b * 0.5f)
                dot(x, y, b * 1.1f, shader = glow(x, y, b * 1.1f, ints(0xFFFFFFFF, 0x99FFE0B0, 0x00FFB35C), floatArrayOf(0f, 0.35f, 1f)))
                star(x, y, b * 0.9f)
            },
        )

        // Bubble Supporter's new rings (1.53, owner 2026-12-14: "more cool rings supporters only").
        "sakura" -> listOf(
            halo(0xFF8AC8, 0x99, 2200),
            band(14000, ints(0xFFFFD6EA, 0xFFFF8AC0, 0xFFFFFFFF, 0xFFFFA8D2, 0xFFFFD6EA), slim = true), edges(slim = true),
            blossoms(16000, 8, 0xFFFFB3D9.toInt(), 0xFFFF5C9E.toInt()),
            petals(-9000, 12, 17, ints(0xF2FFC2E0, 0xF2FFFFFF, 0xF2FF8AC0)),
        )
        "volt" -> listOf(
            halo(0xFFD23D, 0xA6, 600),
            band(12000, ints(0xFF2A2410, 0xFFFFD23D, 0xFF141006, 0xFFFFEB8A, 0xFF2A2410)), edges(),
            bolts(6000, 4, 0f, 300, 0x66FFC53D, 0xFFFFE27A.toInt()), bolts(-8000, 13, 60f, 420, 0x66FFC53D, 0xFFFFE27A.toInt()),
            glint(2000), embers(-5000, 10, ints(0xFFFFFFFF, 0xFFFFE27A), 6, 0.7f, 1.3f, 0.13f),
        )
        "abyss" -> listOf(
            halo(0x2FE0D0, 0x8C, 2400),
            band(16000, ints(0xFF06303A, 0xFF0F6E7A, 0xFF041C24, 0xFF1FA5A5, 0xFF06303A)), edges(),
            ribbon(9000, 6, 0.4f, 0.3f, ints(0xE63DFFE0, 0xE61FA8FF, 0xE6B0FFF4, 0xE63DFFE0), 0f),
            bubbles(-11000, 10, 21, 0xFFE0FFFF.toInt(), 0xFF3DC8E0.toInt()),
        )
        "shadow" -> listOf(
            halo(0x9B4DFF, 0xB3, 1300),
            crown(18000, 10, 0xFF6A4D9E.toInt(), 0xFF24163D.toInt(), 0xFFD9B8FF.toInt()),
            band(18000, ints(0xFF1E1233, 0xFF7B4DD6, 0xFF0C0716, 0xFFB38AFF, 0xFF1E1233), slim = true), edges(slim = true),
            gems(18000, 5, 0.44f, 0.5f, listOf(ints(0xFFE0B8FF, 0xFF9B4DFF, 0xFF4A1F8F), ints(0xFFFFB8E6, 0xFFE04DB3, 0xFF8F1F6B)), -0.16f),
            glint(3000),
        )

        // A new one each month (1.53, Rings.MONTHLY): January's ice, February's roses, March's jade.
        "glacier" -> listOf(
            halo(0x9BE8FF, 0xB3, 2400), crystals(16000),
            band(12000, ints(0xFFCFF6FF, 0xFF6FD3FF, 0xFFFFFFFF, 0xFF3FA8E0, 0xFFCFF6FF), slim = true), edges(slim = true),
            glint(2400), stars(-7000, 4, 0.8f, 0xCCE0FAFF.toInt()),
        )
        "rose" -> listOf(
            halo(0xFF5C7A, 0xA6, 1800),
            blossoms(16000, 6, 0xFFFF7A95.toInt(), 0xFFB8143A.toInt()),
            band(14000, ints(0xFFFF5C7A, 0xFFFFB3C6, 0xFFB8143A, 0xFFFF8AA6, 0xFFFF5C7A), slim = true), edges(slim = true),
            gems(16000, 6, 0.44f, 0.5f, listOf(ints(0xFFFF8AA6, 0xFFE0234A, 0xFF8F0F2A)), -0.16f),
            petals(-10000, 10, 29, ints(0xF2FF8AA6, 0xF2FFD6E0, 0xF2E0234A)),
        )
        "jade" -> listOf(
            halo(0x3DFFA0, 0x99, 2000),
            band(16000, ints(0xFF0B3D27, 0xFF1F8F5A, 0xFF7CF2B4, 0xFF146B42, 0xFF0B3D27)), edges(),
            ribbon(10000, 5, 0.4f, 0.32f, ints(0xE6B8FFD9, 0xE63DFFA0, 0xE6FFF3B0, 0xE6B8FFD9), 30f),
            gems(16000, 4, 0.5f, 0.6f, listOf(ints(0xFFB8FFD9, 0xFF3DD68A, 0xFF0B6B3A), ints(0xFFFFF3B0, 0xFFFFC53D, 0xFF9A6A00)), 0.1f),
            glint(2600),
        )
        else -> null
    }
}
