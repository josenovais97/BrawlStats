package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * What the bubble does when a game's report arrives (1.47).
 *
 * The battle log only shows a game a minute or more after it ends, and the
 * bubble looks every minute or two, so nothing can happen the moment the
 * game ends. Rather than a late animation, the moment is the report's: a note
 * slides out of the bubble, "Game report ready" (everyone), and for a Bubble
 * Supporter the win effects go off with it: confetti on a win, a crown for
 * Star Player, fireworks on a rank-up.
 *
 * Both are their own overlay windows that take no touches, so a game being
 * played under them is never blocked. Android 12+ drops touches that pass
 * through another app's overlay drawn above 80% opacity, so both windows are
 * drawn at that opacity exactly.
 */
class BubbleFx(
    private val context: Context,
    private val windows: WindowManager,
    private val overlayType: Int,
) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * density).toInt()

    private var note: View? = null
    private var fx: View? = null

    enum class Kind { WIN, STAR, RANK_UP }

    /** Where the bubble is: its window's params and the screen. */
    data class Spot(val x: Int, val y: Int, val size: Int, val screenW: Int, val screenH: Int) {
        val onLeft get() = x + size / 2 < screenW / 2
        val cx get() = x + size / 2
        val cy get() = y + size / 2
    }

    private fun params(w: Int, h: Int) = WindowManager.LayoutParams(
        w,
        h,
        overlayType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        // See the class note: touches must pass through to the game.
        alpha = 0.8f
    }

    // ---------------------------------------------------------------- note

    /** "Game report ready", out of the bubble's inner side for a few seconds. */
    fun showNote(spot: Spot, win: Boolean, label: String) {
        hideNote()
        val color = if (win) 0xFF35D07F.toInt() else 0xFFFF5C72.toInt()
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xF5101733.toInt())
                setStroke(dp(2), color)
            }
            setPadding(dp(6), dp(6), dp(14), dp(6))
        }
        pill.addView(
            TextView(context).apply {
                text = if (win) "✓" else "✗"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
            },
            LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) },
        )
        pill.addView(
            TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
            },
        )
        val lp = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or (if (spot.onLeft) Gravity.START else Gravity.END)
            x = if (spot.onLeft) spot.x + spot.size - dp(2) else (spot.screenW - spot.x - dp(2)).coerceAtLeast(0)
            y = (spot.cy - dp(17)).coerceIn(0, max(0, spot.screenH - dp(40)))
        }
        val from = dp(if (spot.onLeft) -24 else 24).toFloat()
        pill.alpha = 0f
        pill.translationX = from
        runCatching { windows.addView(pill, lp) }.onSuccess {
            note = pill
            pill.animate().alpha(1f).translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
            pill.postDelayed({
                if (note === pill) {
                    pill.animate().alpha(0f).translationX(from).setDuration(220).withEndAction { if (note === pill) hideNote() }.start()
                }
            }, NOTE_MS)
        }
    }

    fun hideNote() {
        note?.let { v -> v.animate().cancel(); runCatching { windows.removeView(v) } }
        note = null
    }

    // ------------------------------------------------------------- effects

    /** A supporter's effect around the bubble; `kinds` play together (a rank-up win with Star Player: all three). */
    fun play(spot: Spot, kinds: Set<Kind>) {
        if (kinds.isEmpty()) return
        hideFx()
        val side = dp(FX_DP)
        val view = FxView(context, kinds, if (spot.onLeft) 1f else -1f, spot.size / 2f, BubbleLook.fxStyle(context))
        val lp = params(side, side).apply {
            x = spot.cx - side / 2
            y = spot.cy - side / 2
        }
        runCatching { windows.addView(view, lp) }.onSuccess {
            fx = view
            view.start { if (fx === view) hideFx() }
        }
    }

    fun hideFx() {
        (fx as? FxView)?.stop()
        fx?.let { runCatching { windows.removeView(it) } }
        fx = null
    }

    fun clear() {
        hideNote()
        hideFx()
    }

    /**
     * The effects, drawn on one canvas from one clock. `toward` is +1 when the
     * bubble rests on the left (bursts lean right, onto the screen), -1 on the
     * right. `bubbleR` is the bubble's radius, where everything starts.
     */
    class FxView internal constructor(context: Context, val kinds: Set<Kind>, val toward: Float, val bubbleR: Float, private val style: String = "confetti") : View(context) {
        private val d = context.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val crown = context.getDrawable(R.drawable.fk_crown)?.mutate()
        private var t = 0f // ms since start
        private var animator: ValueAnimator? = null

        private val confettiColors = colors(style)
        private val shape = shape(style)

        private class Bit(
            val angle: Float, val speed: Float, val spin: Float, val color: Int,
            val w: Float, val h: Float, val delay: Float,
        )

        private val confetti: List<Bit> = if (Kind.WIN in kinds) {
            List(if (Kind.RANK_UP in kinds) 56 else 40) {
                // Mostly upward, leaning onto the screen.
                val base = -Math.PI.toFloat() / 2 + toward * 0.55f
                Bit(
                    angle = base + (Random.nextFloat() - 0.5f) * 2.4f,
                    speed = (0.42f + Random.nextFloat() * 0.38f) * d, // px per ms
                    spin = (Random.nextFloat() - 0.5f) * 1.4f,
                    color = confettiColors[Random.nextInt(confettiColors.size)],
                    w = (if (shape == null) 4 + Random.nextFloat() * 4 else 5 + Random.nextFloat() * 5) * d,
                    h = (6 + Random.nextFloat() * 6) * d,
                    delay = Random.nextFloat() * 90f,
                )
            }
        } else emptyList()

        private class Burst(val dx: Float, val dy: Float, val at: Float, val color: Int)

        private val bursts: List<Burst> = if (Kind.RANK_UP in kinds) listOf(
            Burst(toward * 52f, -60f, 120f, 0xFFFFC53D.toInt()),
            Burst(toward * 8f, -92f, 360f, 0xFF6FE3FF.toInt()),
            Burst(toward * 78f, -24f, 600f, 0xFFFF6FB5.toInt()),
        ) else emptyList()

        fun start(done: () -> Unit) {
            val total = when {
                Kind.RANK_UP in kinds -> 2100L
                Kind.STAR in kinds -> 1800L
                else -> 1500L
            }
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            animator = ValueAnimator.ofFloat(0f, total.toFloat()).apply {
                duration = total
                interpolator = LinearInterpolator()
                addUpdateListener {
                    t = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = done()
                })
                start()
            }
        }

        fun stop() {
            animator?.removeAllListeners()
            animator?.cancel()
            animator = null
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            drawBursts(canvas, cx, cy)
            drawConfetti(canvas, cx, cy)
            if (Kind.STAR in kinds) drawCrown(canvas, cx, cy)
        }

        private fun drawConfetti(canvas: Canvas, cx: Float, cy: Float) {
            val g = 0.0011f * d // px per ms²
            for (b in confetti) {
                val tt = t - b.delay
                if (tt <= 0) continue
                val r0 = bubbleR * 0.8f
                val x = cx + cos(b.angle) * (r0 + b.speed * tt)
                val y = cy + sin(b.angle) * (r0 + b.speed * tt) + 0.5f * g * tt * tt
                val life = tt / 1350f
                if (life >= 1f) continue
                paint.color = b.color
                paint.alpha = (255 * (if (life > 0.65f) (1f - life) / 0.35f else 1f)).toInt().coerceIn(0, 255)
                canvas.save()
                canvas.translate(x, y)
                val flip = kotlin.math.abs(cos(tt * 0.012f + b.spin * 10))
                if (shape == null) {
                    canvas.rotate(tt * b.spin)
                    // A flake turning over: its height shrinks and grows.
                    canvas.drawRect(-b.w / 2, -b.h * flip / 2, b.w / 2, b.h * flip / 2, paint)
                } else {
                    // Gems and stars turn and glitter; hearts and crowns stay upright and sway.
                    canvas.rotate(if (style == "hearts" || style == "crowns") 18f * sin(tt * 0.006f + b.spin * 9) else tt * b.spin * 0.5f)
                    canvas.scale(b.w, b.w)
                    canvas.drawPath(shape, paint)
                    paint.color = Color.WHITE
                    paint.alpha = (if (life > 0.65f) 60 else 150 - (60 * flip).toInt()).coerceIn(0, 255)
                    canvas.scale(0.42f, 0.42f)
                    canvas.translate(-0.5f, -0.5f)
                    canvas.drawPath(shape, paint)
                }
                canvas.restore()
            }
        }

        private fun drawBursts(canvas: Canvas, cx: Float, cy: Float) {
            for (burst in bursts) {
                val tt = t - burst.at
                if (tt <= 0) continue
                val life = tt / 900f
                if (life >= 1f) continue
                val bx = cx + burst.dx * d
                val by = cy + burst.dy * d
                // A flash at the start.
                if (tt < 120) {
                    paint.color = Color.WHITE
                    paint.alpha = (200 * (1 - tt / 120f)).toInt()
                    canvas.drawCircle(bx, by, (10 + tt / 8f) * d, paint)
                }
                val reach = 46 * d * DecelerateInterpolator(1.6f).getInterpolation(min(1f, tt / 700f))
                val drop = 10 * d * life * life
                paint.strokeWidth = 2.6f * d
                paint.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 16) {
                    val a = (i / 16f) * 2 * Math.PI.toFloat()
                    val x1 = bx + cos(a) * reach
                    val y1 = by + sin(a) * reach + drop
                    val tail = reach * 0.72f
                    val x0 = bx + cos(a) * tail
                    val y0 = by + sin(a) * tail + drop
                    paint.color = if (i % 3 == 0) Color.WHITE else burst.color
                    paint.alpha = (255 * (1f - life)).toInt().coerceIn(0, 255)
                    canvas.drawLine(x0, y0, x1, y1, paint)
                }
            }
        }

        private fun drawCrown(canvas: Canvas, cx: Float, cy: Float) {
            // In at 150 ms with an overshoot, held, risen and faded out at the end.
            val tt = t - 150f
            if (tt <= 0) return
            val pop = when {
                tt < 180 -> 1.35f * (tt / 180f)
                tt < 320 -> 1.35f - 0.35f * ((tt - 180) / 140f)
                else -> 1f
            }
            val end = 1550f
            val fade = if (tt > end - 350) max(0f, (end - tt) / 350f) else 1f
            if (fade <= 0f) return
            val rise = min(tt, end) / end * 8 * d
            val size = 30 * d * pop
            val y = cy - bubbleR - 6 * d - rise
            // Sparkles round the crown.
            paint.color = 0xFFFFE79A.toInt()
            paint.alpha = (230 * fade).toInt()
            for (i in 0 until 6) {
                val a = (i / 6f) * 2 * Math.PI.toFloat() + tt * 0.004f
                val r = size * 0.75f
                val s = (2.2f + (i % 2) * 1.2f) * d * (0.6f + 0.4f * sin(tt * 0.02f + i))
                canvas.drawCircle(cx + cos(a) * r, y - size * 0.35f + sin(a) * r * 0.6f, s, paint)
            }
            crown?.let {
                val half = size * 0.62f
                val mid = y - size * 0.35f
                it.setBounds((cx - half).toInt(), (mid - half).toInt(), (cx + half).toInt(), (mid + half).toInt())
                it.alpha = (255 * fade).toInt()
                it.draw(canvas)
            }
        }
    }

    companion object {
        /** A Supporter's choice of win effect (1.51), by the id kept in BubbleLook. */
        val STYLES = listOf(
            "confetti" to R.string.fx_confetti,
            "gems" to R.string.count_gems,
            "stars" to R.string.count_stars,
            "hearts" to R.string.fx_hearts,
            // 1.53 (owner: "more stuff" for Supporters).
            "bolts" to R.string.fx_bolts,
            "crowns" to R.string.fx_crowns,
            "snow" to R.string.fx_snow,
        )

        internal fun colors(style: String): IntArray = when (style) {
            "gems" -> intArrayOf(0xFFB44DFF.toInt(), 0xFF6FE3FF.toInt(), 0xFF35D07F.toInt(), 0xFFFF5C7A.toInt(), 0xFFFFC53D.toInt())
            "stars" -> intArrayOf(0xFFFFC53D.toInt(), 0xFFFFE79A.toInt(), 0xFFFFA91F.toInt(), Color.WHITE)
            "hearts" -> intArrayOf(0xFFFF4F7B.toInt(), 0xFFFF8AC0.toInt(), 0xFFE0234A.toInt(), 0xFFFFB3D1.toInt())
            "bolts" -> intArrayOf(0xFFFFE27A.toInt(), 0xFFFFC53D.toInt(), 0xFF9FD4FF.toInt(), Color.WHITE)
            "crowns" -> intArrayOf(0xFFFFC53D.toInt(), 0xFFFFE79A.toInt(), 0xFFE0971A.toInt(), 0xFFFFF6D8.toInt())
            "snow" -> intArrayOf(Color.WHITE, 0xFFD6F3FF.toInt(), 0xFF9BE8FF.toInt(), 0xFFEAF8FF.toInt())
            else -> intArrayOf(0xFFFFC53D.toInt(), 0xFFFFE79A.toInt(), 0xFF35D07F.toInt(), 0xFFFF6FB5.toInt(), 0xFF6FE3FF.toInt(), Color.WHITE)
        }

        /** The piece thrown, about two units across; null is confetti's plain flake. */
        internal fun shape(style: String): android.graphics.Path? = when (style) {
            "gems" -> android.graphics.Path().apply {
                moveTo(0f, 1.1f)
                lineTo(-1f, -0.25f)
                lineTo(-0.55f, -0.9f)
                lineTo(0.55f, -0.9f)
                lineTo(1f, -0.25f)
                close()
            }
            "stars" -> android.graphics.Path().apply {
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 1.15f else 0.52f
                    val a = Math.toRadians(36.0 * i - 90)
                    if (i == 0) moveTo((r * cos(a)).toFloat(), (r * sin(a)).toFloat()) else lineTo((r * cos(a)).toFloat(), (r * sin(a)).toFloat())
                }
                close()
            }
            "hearts" -> android.graphics.Path().apply {
                moveTo(0f, 1f)
                cubicTo(-1.5f, -0.1f, -1.05f, -1.15f, -0.45f, -0.95f)
                cubicTo(-0.15f, -0.85f, 0f, -0.6f, 0f, -0.45f)
                cubicTo(0f, -0.6f, 0.15f, -0.85f, 0.45f, -0.95f)
                cubicTo(1.05f, -1.15f, 1.5f, -0.1f, 0f, 1f)
                close()
            }
            "bolts" -> android.graphics.Path().apply {
                moveTo(0.25f, -1.2f)
                lineTo(-0.7f, 0.15f)
                lineTo(-0.05f, 0.15f)
                lineTo(-0.3f, 1.2f)
                lineTo(0.75f, -0.25f)
                lineTo(0.08f, -0.25f)
                close()
            }
            "crowns" -> android.graphics.Path().apply {
                moveTo(-1f, 0.75f)
                lineTo(-1.1f, -0.7f)
                lineTo(-0.5f, -0.05f)
                lineTo(0f, -0.95f)
                lineTo(0.5f, -0.05f)
                lineTo(1.1f, -0.7f)
                lineTo(1f, 0.75f)
                close()
            }
            // Six thin arms: a star with twelve points, the inner ones close in.
            "snow" -> android.graphics.Path().apply {
                for (i in 0 until 12) {
                    val r = if (i % 2 == 0) 1.2f else 0.32f
                    val a = Math.toRadians(30.0 * i - 90)
                    if (i == 0) moveTo((r * cos(a)).toFloat(), (r * sin(a)).toFloat()) else lineTo((r * cos(a)).toFloat(), (r * sin(a)).toFloat())
                }
                close()
            }
            else -> null
        }

        /** The same burst inside the app, for the Supporter page: straight up from the middle. */
        fun preview(context: Context, style: String, bubbleR: Float): FxView = FxView(context, setOf(Kind.WIN), 0f, bubbleR, style)

        /** A small still of an effect: three of its pieces. */
        fun sample(context: Context, style: String): View = object : View(context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: Canvas) {
                val colors = colors(style)
                val piece = shape(style)
                val s = height * 0.19f
                for ((i, at) in listOf(Triple(0.26f, 0.62f, -16f), Triple(0.52f, 0.3f, 8f), Triple(0.76f, 0.66f, 20f)).withIndex()) {
                    paint.color = colors[i % colors.size]
                    canvas.save()
                    canvas.translate(width * at.first, height * at.second)
                    canvas.rotate(at.third)
                    if (piece == null) canvas.drawRect(-s * 0.55f, -s, s * 0.55f, s, paint)
                    else {
                        canvas.scale(s, s)
                        canvas.drawPath(piece, paint)
                    }
                    canvas.restore()
                }
            }
        }.apply {
            val d = context.resources.displayMetrics.density
            layoutParams = LinearLayout.LayoutParams((52 * d).toInt(), (44 * d).toInt())
        }

        const val NOTE_MS = 3200L
        /** The effects window, square round the bubble. */
        const val FX_DP = 280
    }
}
