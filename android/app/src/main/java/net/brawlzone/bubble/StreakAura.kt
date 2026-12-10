package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The bubble's streak look (1.48, owner 2026-12-09: "if you are with +3 wins
 * in a row it lights on fire, ... if you're in 2 losses gets freezing").
 *
 * Three Ranked wins in a row and the bubble catches fire: small flames at 3,
 * a full blaze with rising embers at 5, and from 8 the flames burn blue-white
 * hot. Two losses in a row and frost creeps round it; at 3 it is frozen solid,
 * ice shards out, frost over the face, a few snowflakes. When a win breaks
 * the ice it cracks apart; when a loss ends the fire it goes out in a puff of
 * smoke. A streak cools off on its own 90 minutes after its last game
 * (Review.streak).
 *
 * Made to sit over a match:
 * - Its own overlay window, NOT_TOUCHABLE and at 80% opacity like BubbleFx,
 *   so the game under it gets every touch (Android 12+ drops touches through
 *   another app's overlay drawn stronger than that). The bubble's window,
 *   which does take touches, never grows.
 * - Lively for [LIVELY_MS] when it appears, changes or the bubble is touched
 *   (flicker, embers, a glint, snow), then still: a flame flickering by the
 *   joystick for a whole match would be the very pop-up 1.48 turned off.
 * - Nothing is drawn per frame. The flames are three pictures made once and
 *   cross-faded, and every movement is a view property the GPU applies to a
 *   cached layer.
 * - It rests with the bubble (fades to the same idle strength) and follows it
 *   when it is dragged, tucked or snapped to an edge (BubbleService calls
 *   [follow] after every move of its window).
 */
class StreakAura(
    private val context: Context,
    private val windows: WindowManager,
    private val overlayType: Int,
) {
    enum class Mood(val fire: Boolean) { WARM(true), FIRE(true), BLAZE(true), CHILL(false), FROZEN(false) }

    /** How a look leaves: gently, the fire put out, the ice broken, or at once. */
    enum class End { FADE, EXTINGUISH, SHATTER, NOW }

    companion object {
        const val LIVELY_MS = 10_000L

        fun moodFor(win: Boolean, count: Int): Mood? = when {
            win && count >= 8 -> Mood.BLAZE
            win && count >= 5 -> Mood.FIRE
            win && count >= 3 -> Mood.WARM
            !win && count >= 3 -> Mood.FROZEN
            !win && count >= 2 -> Mood.CHILL
            else -> null
        }

        private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Number) = v.toFloat() * density
    private val main = Handler(Looper.getMainLooper())
    private val random = Random(System.nanoTime())

    var mood: Mood? = null
        private set

    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var side = 0
    private var radius = 0f
    /** How far the flames reach out of the rim, from the bubble's size (not the window's). */
    private var reach = 0f
    private var frames: List<ImageView> = emptyList()
    private var glint: View? = null
    private var shown = 0
    private var lively = false
    private var breath: ValueAnimator? = null
    private var spin: ValueAnimator? = null
    private val leaving = mutableListOf<View>()

    private val flicker = object : Runnable {
        override fun run() {
            if (!lively || frames.size < 2) return
            val next = (shown + 1 + random.nextInt(frames.size - 1)) % frames.size
            frames[shown].animate().alpha(0f).setDuration(110).start()
            frames[next].animate().alpha(1f).setDuration(110).start()
            shown = next
            main.postDelayed(this, 115L + random.nextInt(80))
        }
    }

    private val sparks = object : Runnable {
        override fun run() {
            if (!lively) return
            when (mood) {
                Mood.FIRE, Mood.BLAZE -> ember()
                Mood.FROZEN -> snowflake()
                else -> return
            }
            main.postDelayed(this, if (mood == Mood.FROZEN) 650L + random.nextInt(400) else 240L + random.nextInt(220))
        }
    }

    private val calmDown = Runnable { calm() }

    // ------------------------------------------------------------ in and out

    /**
     * Puts [m] round the bubble whose window is at [x], [y] and [size] wide,
     * with a badge [badge] px across, at [strength] (the bubble's own alpha
     * when resting). The same look again only livens it up, unless [force]
     * (the bubble was rebuilt and sits above the old window now).
     */
    fun show(m: Mood, x: Int, y: Int, size: Int, badge: Int, strength: Float, force: Boolean = false) {
        if (m == mood && root != null && !force) {
            liven()
            return
        }
        removeNow()
        mood = m
        radius = badge / 2f
        reach = (size * 0.95f - radius) * 0.94f * if (m == Mood.WARM) 0.6f else 1f
        side = sideFor(m, radius, reach)
        val view = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        frames = if (m.fire) {
            List(3) { i ->
                ImageView(context).apply {
                    setImageBitmap(fireFrame(m, side, radius, 11 + i * 37))
                    alpha = if (i == 0) 1f else 0f
                }
            }
        } else {
            listOf(ImageView(context).apply { setImageBitmap(frostFrame(m, side, radius)) })
        }
        shown = 0
        for (f in frames) view.addView(f, FrameLayout.LayoutParams(side, side))
        glint = if (m.fire) null else View(context).apply {
            background = glintDrawable(side, radius)
        }.also { view.addView(it, FrameLayout.LayoutParams(side, side)) }

        val p = WindowManager.LayoutParams(
            side,
            side,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 0.8f
        }
        place(p, x, y, size)
        val added = runCatching { windows.addView(view, p) }.isSuccess
        if (!added) {
            mood = null
            frames = emptyList()
            glint = null
            return
        }
        root = view
        params = p
        // In: the fire flares up out of the rim, the frost closes in on it.
        view.alpha = 0f
        view.scaleX = if (m.fire) 0.7f else 1.25f
        view.scaleY = view.scaleX
        view.animate().alpha(strength).scaleX(1f).scaleY(1f)
            .setDuration(if (m.fire) 420L else 520L)
            .setInterpolator(if (m.fire) OvershootInterpolator(1.6f) else DecelerateInterpolator())
            .start()
        liven()
    }

    /** Takes the look away, the way [how] says. */
    fun clear(how: End) {
        val view = root ?: return
        val was = mood
        stopMotion()
        val flames = frames
        root = null
        params = null
        mood = null
        frames = emptyList()
        glint = null
        if (how == End.NOW || was == null) {
            runCatching { windows.removeView(view) }
            return
        }
        leaving += view
        val gone = {
            leaving.remove(view)
            runCatching { windows.removeView(view) }
            Unit
        }
        when (how) {
            End.EXTINGUISH -> {
                // The flames sink into the rim, and a puff of smoke rises off it.
                // The flames move, not the window, so the smoke keeps its own shape.
                view.scaleY = 1f
                for (f in flames) {
                    f.pivotX = side / 2f
                    f.pivotY = side / 2f + radius
                    f.animate().scaleY(0.25f).scaleX(0.85f).alpha(0f).setDuration(420)
                        .setInterpolator(AccelerateInterpolator()).start()
                }
                smoke(view)
                main.postDelayed({ gone() }, 1100)
            }
            End.SHATTER -> {
                // The ice bursts: a quick swell and fade, and shards fly off.
                view.animate().scaleX(1.1f).scaleY(1.1f).alpha(0f).setDuration(320)
                    .setInterpolator(DecelerateInterpolator()).start()
                shards(view)
                main.postDelayed({ gone() }, 800)
            }
            else -> view.animate().alpha(0f).setDuration(600).withEndAction { gone() }.start()
        }
    }

    /** Everything off the screen now (the service is going). */
    fun clearAll() {
        clear(End.NOW)
        main.removeCallbacksAndMessages(null)
        for (v in leaving.toList()) runCatching { windows.removeView(v) }
        leaving.clear()
    }

    private fun removeNow() {
        val view = root ?: return
        stopMotion()
        runCatching { windows.removeView(view) }
        root = null
        params = null
        mood = null
    }

    /**
     * The window's side: twice the farthest anything is drawn from the
     * centre, plus room for the fire's breath (5% taller) and the flare-up's
     * overshoot, and a few dp spare. Owner, 2026-12-09: the look was "cut
     * out ... like a square". The tallest flames, the embers and the smoke
     * reached past the 1.9x window it had, and a window cuts what it draws
     * along its square edge.
     */
    private fun sideFor(m: Mood, r: Float, reach: Float): Int {
        val extent = if (m.fire) {
            // A flame's tip: from 0.92r on the rim, at most 1.15 reach long, plus its sway.
            maxOf(r * 0.92f + reach * 1.25f, r + reach * 0.85f)
        } else {
            // The shards flying off when the ice breaks (the frozen look's own reach 1.66r).
            r * 2.05f
        }
        return (2 * (extent * 1.08f + dp(4))).toInt()
    }

    // ------------------------------------------------------------ following the bubble

    private fun place(p: WindowManager.LayoutParams, x: Int, y: Int, size: Int) {
        p.x = x + size / 2 - side / 2
        p.y = y + size / 2 - side / 2
    }

    /** The bubble's window moved: the look goes with it. */
    fun follow(bubble: WindowManager.LayoutParams) {
        val view = root ?: return
        val p = params ?: return
        val x = bubble.x + bubble.width / 2 - side / 2
        val y = bubble.y + bubble.height / 2 - side / 2
        if (p.x == x && p.y == y) return
        p.x = x
        p.y = y
        runCatching { windows.updateViewLayout(view, p) }
    }

    /** The bubble rests at [strength]: so does the look, and it goes still. */
    fun rest(strength: Float) {
        val view = root ?: return
        view.animate().alpha(strength).setDuration(400).start()
        calm()
    }

    /** The bubble woke (a touch, a new report): full strength, lively again. */
    fun wake() {
        val view = root ?: return
        view.animate().alpha(1f).setDuration(120).start()
        liven()
    }

    // ------------------------------------------------------------ motion

    private fun liven() {
        val view = root ?: return
        main.removeCallbacks(calmDown)
        main.postDelayed(calmDown, LIVELY_MS)
        if (lively) return
        lively = true
        for (f in frames) f.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        if (mood?.fire == true) {
            main.removeCallbacks(flicker)
            main.post(flicker)
            // A slow swell from the rim up, the way a fire breathes.
            view.pivotX = side / 2f
            view.pivotY = side / 2f + radius
            breath = ValueAnimator.ofFloat(1f, 1.05f).apply {
                // After the flare-up in show(), which animates the same scale.
                startDelay = 450
                duration = 650
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { view.scaleY = it.animatedValue as Float }
                start()
            }
        } else {
            glint?.let { g ->
                g.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                spin = ValueAnimator.ofFloat(g.rotation, g.rotation + 360f).apply {
                    duration = 3200
                    interpolator = LinearInterpolator()
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { g.rotation = it.animatedValue as Float }
                    start()
                }
            }
        }
        main.removeCallbacks(sparks)
        main.post(sparks)
    }

    /** Still: one flame picture, no glint turning, nothing rising or falling. */
    private fun calm() {
        if (!lively) return
        stopMotion()
        if (frames.isNotEmpty()) {
            for ((i, f) in frames.withIndex()) {
                f.animate().cancel()
                f.alpha = if (i == 0) 1f else 0f
            }
            shown = 0
        }
        root?.scaleY = 1f
    }

    private fun stopMotion() {
        lively = false
        main.removeCallbacks(flicker)
        main.removeCallbacks(sparks)
        main.removeCallbacks(calmDown)
        breath?.cancel()
        breath = null
        spin?.cancel()
        spin = null
        for (f in frames) f.setLayerType(View.LAYER_TYPE_NONE, null)
        glint?.setLayerType(View.LAYER_TYPE_NONE, null)
    }

    /** One ember off the top of the fire, drifting up and out. */
    private fun ember() {
        val view = root ?: return
        val m = mood ?: return
        val size = dp(2.2f + random.nextFloat() * 1.8f).toInt().coerceAtLeast(2)
        val hot = if (m == Mood.BLAZE) intArrayOf(0xFFBFF4FF.toInt(), 0xFF6FD3FF.toInt()) else intArrayOf(0xFFFFE08A.toInt(), 0xFFFF9A3D.toInt())
        val dot = View(context).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(hot[random.nextInt(hot.size)])
            }
        }
        val angle = (random.nextFloat() - 0.5f) * 1.9f
        val c = side / 2f
        val sx = c + sin(angle) * radius * 1.02f
        val sy = c - cos(angle) * radius * 1.02f
        view.addView(dot, FrameLayout.LayoutParams(size, size).apply {
            leftMargin = (sx - size / 2f).toInt()
            topMargin = (sy - size / 2f).toInt()
        })
        val rise = reach * (0.55f + random.nextFloat() * 0.3f)
        dot.animate()
            .translationY(-rise)
            .translationX((random.nextFloat() - 0.5f) * dp(14))
            .alpha(0f)
            .scaleX(0.4f)
            .scaleY(0.4f)
            .setDuration(850L + random.nextInt(450))
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { view.removeView(dot) }
            .start()
    }

    private var flake: Bitmap? = null

    /** One snowflake drifting down past the bubble. */
    private fun snowflake() {
        val view = root ?: return
        val px = dp(9).toInt()
        val bmp = flake ?: snowBitmap(px).also { flake = it }
        val img = ImageView(context).apply {
            setImageBitmap(bmp)
            alpha = 0f
        }
        val c = side / 2f
        val sx = c + (random.nextFloat() - 0.5f) * radius * 2.6f
        val sy = c - radius * (1.0f + random.nextFloat() * 0.5f)
        view.addView(img, FrameLayout.LayoutParams(px, px).apply {
            leftMargin = (sx - px / 2f).toInt()
            topMargin = (sy - px / 2f).toInt()
        })
        img.animate().alpha(1f).setDuration(300).withEndAction {
            img.animate().alpha(0f).setDuration(900).setStartDelay(600).start()
        }.start()
        img.animate()
            .translationY(radius * 2.2f)
            .translationX((random.nextFloat() - 0.5f) * dp(10))
            .rotation(90f + random.nextFloat() * 90f)
            .setDuration(1800)
            .setInterpolator(LinearInterpolator())
            .withEndAction { view.removeView(img) }
            .start()
    }

    /** The puff when a fire goes out: grey, swelling and rising off the rim. */
    private fun smoke(view: FrameLayout) {
        val c = side / 2f
        repeat(3) { i ->
            val size = (radius * (0.6f + i * 0.2f)).toInt()
            val puff = View(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT
                    gradientRadius = size / 2f
                    colors = intArrayOf(0xAA9AA0AA.toInt(), 0x009AA0AA)
                }
                alpha = 0.9f
                scaleX = 0.5f
                scaleY = 0.5f
            }
            val dx = (i - 1) * radius * 0.45f
            view.addView(puff, FrameLayout.LayoutParams(size, size).apply {
                leftMargin = (c + dx - size / 2f).toInt()
                topMargin = (c - radius * 0.9f - size / 2f).toInt()
            })
            // The view above is shrinking into the rim; the puffs keep their own size.
            puff.animate()
                .translationY(-radius * (0.4f + i * 0.2f))
                .scaleX(1.4f)
                .scaleY(1.4f)
                .alpha(0f)
                .setStartDelay(i * 90L)
                .setDuration(900)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    /** Ice shards flying off when a win breaks the frost. */
    private fun shards(view: FrameLayout) {
        val c = side / 2f
        val n = 9
        repeat(n) { i ->
            val a = 2 * PI * i / n + random.nextDouble(-0.25, 0.25)
            val len = (radius * (0.28f + random.nextFloat() * 0.2f)).toInt().coerceAtLeast(4)
            val shard = ImageView(context).apply { setImageBitmap(shardBitmap(len)) }
            view.addView(shard, FrameLayout.LayoutParams(len, len).apply {
                leftMargin = (c + sin(a).toFloat() * radius - len / 2f).toInt()
                topMargin = (c - cos(a).toFloat() * radius - len / 2f).toInt()
            })
            val fly = radius * (0.4f + random.nextFloat() * 0.2f)
            shard.rotation = Math.toDegrees(a).toFloat()
            // Counter the parent's swell so the shards travel their own way.
            shard.animate()
                .translationX(sin(a).toFloat() * fly)
                .translationY(-cos(a).toFloat() * fly + radius * 0.3f)
                .rotationBy(random.nextFloat() * 240f - 120f)
                .alpha(0f)
                .setDuration(620)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    // ------------------------------------------------------------ pictures

    /** Film art (WIP branch only): the look's pictures round a badge [badge] px across, to a map of name to bitmap. */
    internal fun art(m: Mood, badge: Int): Map<String, Bitmap> {
        radius = badge / 2f
        reach = (badge * 1.22f * 0.95f - radius) * 0.94f * if (m == Mood.WARM) 0.6f else 1f
        val s = sideFor(m, radius, reach)
        return if (m.fire) (0 until 6).associate { "$it" to fireFrame(m, s, radius, 11 + it * 37) }
        else mapOf(
            "0" to frostFrame(m, s, radius),
            "glint" to (glintDrawable(s, radius) as android.graphics.drawable.BitmapDrawable).bitmap,
            "snow" to snowBitmap(120),
            "shard" to shardBitmap(200),
        )
    }

    private fun palette(m: Mood): IntArray = when (m) {
        // Outer, middle, core.
        Mood.BLAZE -> intArrayOf(0xFF2A6BFF.toInt(), 0xFF53C8FF.toInt(), 0xFFF2FDFF.toInt())
        Mood.FIRE -> intArrayOf(0xFFFF4512.toInt(), 0xFFFFA020.toInt(), 0xFFFFF0A0.toInt())
        else -> intArrayOf(0xFFFF3B1F.toInt(), 0xFFFF8424.toInt(), 0xFFFFCF4A.toInt())
    }

    /**
     * One picture of the fire: a warm glow, a ring of fire on the rim, and
     * tongues of flame from the top two thirds of it, leaning up, longest at
     * the top. The three pictures differ only in [seed] (the tongues' length,
     * lean and place), so cross-fading them flickers.
     */
    private fun fireFrame(m: Mood, s: Int, r: Float, seed: Int): Bitmap {
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = s / 2f
        val (outer, mid, core) = palette(m).let { Triple(it[0], it[1], it[2]) }
        val rnd = Random(seed)

        val glowR = r + reach * 0.85f
        canvas.drawCircle(c, c, glowR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                c, c, glowR,
                intArrayOf(Color.TRANSPARENT, withAlpha(outer, if (m == Mood.WARM) 0x70 else 0x9A), Color.TRANSPARENT),
                floatArrayOf((r * 0.86f / glowR).coerceIn(0f, 0.9f), (r * 1.03f / glowR).coerceIn(0.05f, 0.95f), 1f),
                Shader.TileMode.CLAMP,
            )
        })

        val n = if (m == Mood.WARM) 11 else 15
        val jitter = FloatArray(n) { (rnd.nextFloat() - 0.5f) * 12f }
        val length = FloatArray(n) { 0.7f + rnd.nextFloat() * 0.45f }
        val wobble = FloatArray(n) { (rnd.nextFloat() - 0.5f) * 0.9f }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path()
        val colors = intArrayOf(outer, mid, core)
        val lengthK = floatArrayOf(1f, 0.7f, 0.42f)
        val widthK = floatArrayOf(1f, 0.66f, 0.4f)
        for (layer in 0..2) {
            for (i in 0 until n) {
                // From the top, clockwise; the bottom 90 degrees carry only the ring.
                val phi = Math.toRadians(-135.0 + 270.0 * i / (n - 1) + jitter[i])
                val ox = sin(phi).toFloat()
                val oy = -cos(phi).toFloat()
                val f = (0.38 + 0.62 * cos(phi / 1.55)).toFloat().coerceAtLeast(0.28f)
                val len = reach * f * length[i] * lengthK[layer]
                var dx = ox * 0.5f
                var dy = oy * 0.5f - 0.8f
                val norm = sqrt(dx * dx + dy * dy)
                dx /= norm
                dy /= norm
                val bx = c + ox * r * 0.92f
                val by = c + oy * r * 0.92f
                val w = r * 0.29f * widthK[layer] * (0.75f + 0.4f * f)
                val tx = -oy
                val ty = ox
                val tipX = bx + dx * len + tx * w * wobble[i]
                val tipY = by + dy * len + ty * w * wobble[i]
                path.reset()
                path.moveTo(bx + tx * w, by + ty * w)
                path.quadTo(bx + tx * w * 0.85f + dx * len * 0.55f, by + ty * w * 0.85f + dy * len * 0.55f, tipX, tipY)
                path.quadTo(bx - tx * w * 0.85f + dx * len * 0.55f, by - ty * w * 0.85f + dy * len * 0.55f, bx - tx * w, by - ty * w)
                path.close()
                paint.shader = LinearGradient(
                    bx, by, tipX, tipY,
                    intArrayOf(colors[layer], withAlpha(colors[layer], 0xD8), withAlpha(colors[layer], 0)),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawPath(path, paint)
            }
        }
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.13f
        paint.color = withAlpha(mid, 0xD8)
        canvas.drawCircle(c, c, r * 0.97f, paint)
        paint.strokeWidth = r * 0.045f
        paint.color = withAlpha(core, 0xF0)
        canvas.drawCircle(c, c, r * 0.97f, paint)
        return bmp
    }

    /**
     * The frost: an icy glow and band on the rim, shards of ice out of it
     * (longer and more of them when frozen), and when frozen, frost creeping
     * in over the face from the edge.
     */
    private fun frostFrame(m: Mood, s: Int, r: Float): Bitmap {
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = s / 2f
        val frozen = m == Mood.FROZEN
        val ice = 0xFF9EE6FF.toInt()
        val deep = 0xFF4AAEEB.toInt()
        val white = Color.WHITE
        val rnd = Random(7)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Over the face, from the edge in.
        paint.shader = RadialGradient(
            c, c, r,
            intArrayOf(Color.TRANSPARENT, withAlpha(ice, if (frozen) 0x38 else 0x14), withAlpha(white, if (frozen) 0x96 else 0x50)),
            floatArrayOf(if (frozen) 0.42f else 0.6f, if (frozen) 0.76f else 0.86f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(c, c, r, paint)

        val glowR = r * 1.5f
        paint.shader = RadialGradient(
            c, c, glowR,
            intArrayOf(Color.TRANSPARENT, withAlpha(ice, 0x70), Color.TRANSPARENT),
            floatArrayOf(0.62f, 0.69f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(c, c, glowR, paint)

        val path = Path()
        fun shard(angle: Double, from: Float, len: Float, w: Float, alpha: Int) {
            val ox = sin(angle).toFloat()
            val oy = -cos(angle).toFloat()
            val bx = c + ox * from
            val by = c + oy * from
            val tipX = bx + ox * len
            val tipY = by + oy * len
            path.reset()
            path.moveTo(bx - oy * w, by + ox * w)
            path.lineTo(tipX, tipY)
            path.lineTo(bx + oy * w, by - ox * w)
            path.close()
            paint.shader = LinearGradient(
                bx, by, tipX, tipY,
                intArrayOf(withAlpha(white, alpha), withAlpha(ice, alpha * 3 / 4), withAlpha(deep, alpha / 3)),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
        }

        val n = if (frozen) 20 else 12
        for (i in 0 until n) {
            val a = 2 * PI * i / n + (rnd.nextFloat() - 0.5f) * 0.22
            val len = r * if (frozen) 0.28f + rnd.nextFloat() * 0.36f else 0.16f + rnd.nextFloat() * 0.2f
            shard(a, r * 0.98f, len, r * 0.085f, 0xF0)
            if (frozen && i % 2 == 0) {
                // A smaller shard off each long one, splayed.
                val splay = if (rnd.nextBoolean()) 0.32 else -0.32
                shard(a + splay, r * 1.02f, len * 0.55f, r * 0.055f, 0xD0)
            }
        }
        if (frozen) {
            // Frost reaching in over the face.
            for (i in 0 until 12) {
                val a = 2 * PI * i / 12 + (rnd.nextFloat() - 0.5f) * 0.3
                val ox = sin(a).toFloat()
                val oy = -cos(a).toFloat()
                val len = r * (0.14f + rnd.nextFloat() * 0.16f)
                val bx = c + ox * r * 0.98f
                val by = c + oy * r * 0.98f
                path.reset()
                path.moveTo(bx - oy * r * 0.05f, by + ox * r * 0.05f)
                path.lineTo(bx - ox * len, by - oy * len)
                path.lineTo(bx + oy * r * 0.05f, by - ox * r * 0.05f)
                path.close()
                paint.shader = null
                paint.color = withAlpha(white, 0x88)
                canvas.drawPath(path, paint)
            }
        }

        paint.shader = SweepGradient(c, c, intArrayOf(withAlpha(ice, 0xF0), withAlpha(white, 0xF0), withAlpha(deep, 0xE0), withAlpha(ice, 0xF0)), null)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * (if (frozen) 0.16f else 0.11f)
        canvas.drawCircle(c, c, r * 0.97f, paint)
        paint.shader = null
        paint.strokeWidth = r * 0.035f
        paint.color = withAlpha(white, 0xE8)
        canvas.drawCircle(c, c, r * 0.9f, paint)
        return bmp
    }

    /** The glint that runs round the ice: a short bright arc, turned by the view. */
    private fun glintDrawable(s: Int, r: Float): android.graphics.drawable.Drawable {
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = s / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = r * 0.12f
            strokeCap = Paint.Cap.ROUND
            shader = SweepGradient(c, c, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, 0xCCFFFFFF.toInt(), Color.TRANSPARENT), floatArrayOf(0f, 0.8f, 0.9f, 1f))
        }
        canvas.drawCircle(c, c, r * 0.97f, paint)
        return android.graphics.drawable.BitmapDrawable(context.resources, bmp)
    }

    private fun snowBitmap(px: Int): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = px / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF0F4FCFF.toInt()
            strokeWidth = px / 10f
            strokeCap = Paint.Cap.ROUND
        }
        for (k in 0 until 6) {
            val a = PI / 3 * k
            val ex = c + sin(a).toFloat() * c * 0.9f
            val ey = c - cos(a).toFloat() * c * 0.9f
            canvas.drawLine(c, c, ex, ey, paint)
            val mx = c + sin(a).toFloat() * c * 0.55f
            val my = c - cos(a).toFloat() * c * 0.55f
            for (turn in listOf(-0.6, 0.6)) {
                canvas.drawLine(mx, my, mx + sin(a + turn).toFloat() * c * 0.28f, my - cos(a + turn).toFloat() * c * 0.28f, paint)
            }
        }
        return bmp
    }

    private fun shardBitmap(px: Int): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val path = Path().apply {
            moveTo(px / 2f, 0f)
            lineTo(px * 0.78f, px * 0.62f)
            lineTo(px / 2f, px.toFloat())
            lineTo(px * 0.24f, px * 0.55f)
            close()
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), 0xF0FFFFFF.toInt(), 0xC09EE6FF.toInt(), Shader.TileMode.CLAMP)
        })
        return bmp
    }
}
