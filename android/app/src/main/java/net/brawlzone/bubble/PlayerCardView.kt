package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.res.ResourcesCompat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * How a Player Card is finished (2.0): the metal of its frame and the colours
 * behind the brawler. Everyone's card wears their rank; a Bubble Supporter's
 * wears the colour of their profile, in foil that moves with the phone.
 */
internal class CardFinish(
    val key: String,
    val label: Int,
    /** The frame, light to dark. */
    val metal: IntArray,
    /** Behind the brawler: the light in the middle, then the edge. */
    val glow: Int,
    val deep: Int,
    /** The foil's colours in turn, or null for a plain card. */
    val foil: IntArray? = null,
) {
    companion object {
        /** A Supporter's five, by the site's theme keys (Supporter.THEMES). */
        val FOILS = listOf(
            CardFinish("", R.string.theme_gold, intArrayOf(0xFFFFF4C2.toInt(), 0xFFFFC53D.toInt(), 0xFFB86A00.toInt()), 0xFFE8930C.toInt(), 0xFF3A1E00.toInt(), intArrayOf(0xFFFFF4C2.toInt(), 0xFFFF9B3D.toInt(), 0xFFFFE37A.toInt(), 0xFFFF6BB5.toInt(), 0xFFFFD75E.toInt())),
            CardFinish("diamond", R.string.theme_diamond, intArrayOf(0xFFEAFCFF.toInt(), 0xFF7FDCFF.toInt(), 0xFF1F78C8.toInt()), 0xFF2F9BE0.toInt(), 0xFF06264A.toInt(), intArrayOf(0xFFEAFCFF.toInt(), 0xFF5CE1FF.toInt(), 0xFFB98CFF.toInt(), 0xFF7CF5E0.toInt(), 0xFFFFFFFF.toInt())),
            CardFinish("ruby", R.string.theme_ruby, intArrayOf(0xFFFFE0E6.toInt(), 0xFFFF5C7A.toInt(), 0xFFA3122F.toInt()), 0xFFE0234A.toInt(), 0xFF3D0011.toInt(), intArrayOf(0xFFFFE0E6.toInt(), 0xFFFF3D8B.toInt(), 0xFFFF9B3D.toInt(), 0xFFFF5C7A.toInt(), 0xFFFFC0D8.toInt())),
            CardFinish("emerald", R.string.theme_emerald, intArrayOf(0xFFDCFFEA.toInt(), 0xFF41E08A.toInt(), 0xFF0D8048.toInt()), 0xFF18B866.toInt(), 0xFF00301A.toInt(), intArrayOf(0xFFDCFFEA.toInt(), 0xFF2FD3E0.toInt(), 0xFFD8FF5C.toInt(), 0xFF41E08A.toInt(), 0xFFFFFFFF.toInt())),
            CardFinish("galaxy", R.string.theme_galaxy, intArrayOf(0xFFF3E8FF.toInt(), 0xFFB98CFF.toInt(), 0xFF5B2FD6.toInt()), 0xFF8B5CF6.toInt(), 0xFF1E0B45.toInt(), intArrayOf(0xFFFF6BB5.toInt(), 0xFFFFD23F.toInt(), 0xFF5CFFA1.toInt(), 0xFF5CE1FF.toInt(), 0xFFB98CFF.toInt())),
        )

        fun foil(theme: String?): CardFinish = FOILS.firstOrNull { it.key == theme } ?: FOILS[0]

        /** The rank's own metal: what every card wears. */
        fun rank(rankIndex: Int): CardFinish {
            val light = if (rankIndex >= 0) Ranks.color(rankIndex) else 0xFF8FA6F0.toInt()
            val body = Ui.rankColor(rankIndex)
            return CardFinish("rank", R.string.season_page_rank, intArrayOf(BattleUi.mix(light, 0xFFFFFFFF.toInt(), 0.45f), light, BattleUi.mix(light, 0xFF000000.toInt(), 0.45f)), BattleUi.mix(body, light, 0.65f), BattleUi.mix(body, 0xFF000000.toInt(), 0.35f))
        }

        fun of(d: Rating.Data): CardFinish = if (d.supporter) foil(d.theme) else rank(d.rankIndex)
    }
}

/**
 * The Player Card (2.0), drawn by hand at any size: the big one on its page,
 * the small ones on Home and in Squad ([compact]: the number, the brawler and
 * the name) and the picture that is shared.
 *
 * The drawing is laid out on a card 320 wide and 470 high and scaled to the
 * view. [tiltX] and [tiltY] (-1 to 1) move the light, the foil and the brawler
 * a little against each other, which is what makes it look solid; turning the
 * view itself is up to whoever holds it.
 */
internal class PlayerCardView(context: Context, private val compact: Boolean = false) : View(context) {

    private var data: Rating.Data? = null
    private var finish: CardFinish = CardFinish.rank(-1)
    private var art: Bitmap? = null
    private var badge: Bitmap? = null
    private val icons = HashMap<String, Bitmap?>()

    var tiltX = 0f
        private set
    var tiltY = 0f
        private set

    /** Face down until it is opened. */
    var faceUp = true
        set(value) {
            field = value
            invalidate()
        }

    /** The number on the card while it counts up; null shows the real one. */
    var counting: Int? = null
        set(value) {
            field = value
            invalidate()
        }

    /** How many of the six stats are out, with the newest one still landing (2.4 is two and a bit). */
    var dealt = 6f
        set(value) {
            field = value
            invalidate()
        }

    /** 0-1 where the foil is in its slow drift, so a still phone shows it moving too. */
    private var drift = 0f
    private var drifting: ValueAnimator? = null
    /** Whether the foil drifts by itself while on screen. */
    var alive = false

    private val lilita: Typeface = ResourcesCompat.getFont(context, R.font.lilita_one) ?: Typeface.DEFAULT_BOLD
    /** Lilita One has Latin letters only; other scripts keep the system's bold. */
    private val words: Typeface = if (AppLang.byCode(AppLang.current(context))?.latin == false) Typeface.DEFAULT_BOLD else lilita

    fun show(activity: android.app.Activity, d: Rating.Data, finish: CardFinish = CardFinish.of(d)) {
        data = d
        this.finish = finish
        contentDescription = if (d.ready) "${d.name}, ${d.overall}, ${context.getString(Rating.type(d.type))}" else d.name
        if (!compact && icons.isEmpty()) for (k in Rating.STATS) icons[k.key] = Icons.bitmap(context, k.icon, 40)
        Ui.bitmap(activity, d.art, large = true) {
            art = it
            invalidate()
        }
        Ui.bitmap(activity, d.rankIcon) {
            badge = it
            invalidate()
        }
        invalidate()
        drifts()
    }

    /** Drawn once from pictures already at hand (the widget), without an activity. */
    fun still(d: Rating.Data?, finish: CardFinish, art: Bitmap?, badge: Bitmap?) {
        data = d
        this.finish = finish
        this.art = art
        this.badge = badge
        if (!compact) for (k in Rating.STATS) icons[k.key] = Icons.bitmap(context, k.icon, 40)
        tiltX = 0.16f
        tiltY = 0.1f
    }

    /** The pictures already loaded, for a copy that is drawn once (the shared picture). */
    fun copyFrom(other: PlayerCardView) {
        data = other.data
        finish = other.finish
        art = other.art
        badge = other.badge
        icons.putAll(other.icons)
    }

    fun tilt(x: Float, y: Float) {
        val nx = x.coerceIn(-1f, 1f)
        val ny = y.coerceIn(-1f, 1f)
        if (abs(nx - tiltX) < 0.004f && abs(ny - tiltY) < 0.004f) return
        tiltX = nx
        tiltY = ny
        invalidate()
    }

    private fun drifts() {
        val on = alive && finish.foil != null && isAttachedToWindow && seen
        if (on == (drifting != null)) return
        drifting?.cancel()
        drifting = null
        if (on) drifting = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 7000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                // Every other frame is plenty for something this slow, and none while scrolled away.
                val now = android.os.SystemClock.uptimeMillis()
                if (now - drawnAt < 30 || !getLocalVisibleRect(seenRect)) return@addUpdateListener
                drawnAt = now
                drift = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private var drawnAt = 0L
    private val seenRect = android.graphics.Rect()
    /** On a tab or a page that is showing: nothing moves behind the others. */
    private var seen = false

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        seen = isVisible
        drifts()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        drifts()
    }

    override fun onDetachedFromWindow() {
        drifting?.cancel()
        drifting = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val scale = when {
            MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED -> w / W
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED -> h / H
            else -> min(w / W, h / H)
        }
        setMeasuredDimension((W * scale).toInt(), (H * scale).toInt())
    }

    // ------------------------------------------------------------------ drawing

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val type = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) }
    private val box = RectF()
    private val turn = Matrix()

    override fun onDraw(canvas: Canvas) {
        val s = width / W
        if (s <= 0f) return
        still(s)?.let { canvas.drawBitmap(it, 0f, 0f, plain) }
        canvas.save()
        canvas.scale(s, s)
        canvas.clipPath(INNER)
        if (faceUp) face(canvas) else back(canvas)
        canvas.restore()
    }

    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private var kept: Bitmap? = null
    private var keptFor: Any? = null
    /** The foil's stars on two sheets that light up in turn: two pictures a frame instead of 46 shapes. */
    private var sheets: List<Bitmap> = emptyList()

    /** What never moves, drawn once: the frame, the light behind the brawler and its rays, the stars. */
    private fun still(s: Float): Bitmap? {
        val now = Triple(width, finish, faceUp)
        if (keptFor == now) return kept
        keptFor = now
        kept = runCatching {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                val c = Canvas(it)
                c.scale(s, s)
                frame(c)
                c.clipPath(INNER)
                if (faceUp) behind(c)
            }
        }.getOrNull()
        sheets = if (finish.foil == null || !faceUp) emptyList() else runCatching {
            List(2) { n ->
                // Half the size is enough for points of light.
                Bitmap.createBitmap(width / 2 + 1, height / 2 + 1, Bitmap.Config.ARGB_8888).also {
                    val c = Canvas(it)
                    c.scale(s / 2, s / 2)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    val colors = finish.foil!!
                    for ((i, at) in STARS.withIndex()) if (i % 2 == n) {
                        p.color = BattleUi.mix(colors[i % colors.size], 0xFFFFFFFF.toInt(), 0.35f)
                        c.save()
                        c.translate(at[0], at[1])
                        c.scale(at[2], at[2])
                        c.drawPath(STAR, p)
                        c.restore()
                    }
                }
            }
        }.getOrDefault(emptyList())
        return kept
    }

    private fun frame(canvas: Canvas) {
        // The outline, the metal, then the dark edge of the face inside it.
        fill.reset(0xFF050A1F.toInt())
        canvas.drawPath(OUTER, fill)
        canvas.save()
        canvas.scale(0.976f, 0.982f, W / 2, H / 2)
        fill.shader = LinearGradient(0f, 0f, W, H, intArrayOf(finish.metal[0], finish.metal[1], finish.metal[2], finish.metal[1], finish.metal[0]), floatArrayOf(0f, 0.28f, 0.55f, 0.78f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPath(OUTER, fill)
        canvas.restore()
        fill.reset(0xFF050A1F.toInt())
        canvas.save()
        canvas.scale(0.928f, 0.948f, W / 2, H / 2)
        canvas.drawPath(OUTER, fill)
        canvas.restore()
    }

    private fun Paint.reset(color: Int) {
        shader = null
        alpha = 255
        this.color = color
    }

    /** The light behind the brawler, and the rays it comes in. */
    private fun behind(canvas: Canvas) {
        fill.reset(finish.deep)
        canvas.drawRect(0f, 0f, W, H, fill)
        fill.shader = RadialGradient(190f, 160f, 260f, intArrayOf(BattleUi.mix(finish.glow, 0xFFFFFFFF.toInt(), 0.28f), finish.glow, finish.deep), floatArrayOf(0f, 0.36f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, W, H, fill)
        fill.reset(0x1FFFFFFF)
        for (k in 0 until 14) if (k % 2 == 0) canvas.drawPath(ray(k, 14, 190f, 170f), fill)
    }

    private fun face(canvas: Canvas) {
        val d = data
        finish.foil?.let { foil(canvas, it) }

        // The brawler, a little in front of the rest.
        art?.let { b ->
            val room = RectF(if (compact) 60f else 78f, 20f, 318f, if (compact) 356f else 300f)
            val k = min(room.width() / b.width, room.height() / b.height)
            val w = b.width * k
            val h = b.height * k
            val x = room.right - w - (room.width() - w) / 2 - tiltX * 9
            val y = room.bottom - h + tiltY * 6
            box.set(x, y, x + w, y + h)
            fill.reset(0xFFFFFFFF.toInt())
            canvas.drawBitmap(b, null, box, fill)
        }

        // The ground the words stand on.
        val from = if (compact) 250f else 208f
        fill.reset(0xFF000000.toInt())
        fill.shader = LinearGradient(0f, from, 0f, from + 108f, intArrayOf(0x00050A1F, 0xE6050A1F.toInt(), 0xF2050A1F.toInt()), floatArrayOf(0f, 0.82f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, from, W, H, fill)

        if (d != null) if (compact) smallWords(canvas, d) else words(canvas, d)
        shine(canvas)
    }

    /** The overall, its rank and name, the kind of player, six numbers. */
    private fun words(canvas: Canvas, d: Rating.Data) {
        big(canvas, if (d.ready) (counting ?: d.overall).toString() else "–", 74f, 96f, 82f)
        badge(canvas, 74f, 139f, 68f)
        name(canvas, d.name, 160f, 312f, 33f, 262f)
        type.typeface = words
        type.textAlign = Paint.Align.CENTER
        type.color = finish.metal[1]
        type.textSize = 16.5f
        type.clearShadowLayer()
        // 2.1: the rank in words too, since it counts most.
        val label = listOfNotNull(d.rank, if (d.ready) context.getString(Rating.type(d.type)) else null).joinToString(" · ")
        fit(type, label, 250f, 11f)
        canvas.drawText(label, 160f, 334f, type)
        for ((i, stat) in d.stats.withIndex()) {
            val part = (dealt - i).coerceIn(0f, 1f)
            if (part <= 0f) continue
            val x = 78f + (i % 3) * 82f
            val y = if (i < 3) 366f else 400f
            canvas.save()
            // Each lands from a little above its size.
            val k = 1f + (1f - part) * 0.9f
            canvas.scale(k, k, x, y)
            fill.reset(0xFFFFFFFF.toInt())
            fill.alpha = (255 * part).toInt()
            icons[stat.key]?.let { canvas.drawBitmap(it, null, RectF(x - 34f, y - 13f, x - 8f, y + 13f), fill) }
            type.typeface = lilita
            type.textAlign = Paint.Align.LEFT
            type.textSize = 25f
            type.color = if (stat.score >= 90) 0xFFFFD75E.toInt() else 0xFFFFFFFF.toInt()
            type.alpha = (255 * part).toInt()
            canvas.drawText(stat.score.toString(), x - 2f, y + 9f, type)
            canvas.restore()
        }
        type.alpha = 255
        type.typeface = lilita
        type.textAlign = Paint.Align.CENTER
        type.textSize = 10.5f
        type.color = 0xB3FFFFFF.toInt()
        canvas.drawText("brawlzone.net", 160f, 438f, type)
    }

    private fun smallWords(canvas: Canvas, d: Rating.Data) {
        big(canvas, if (d.ready) (counting ?: d.overall).toString() else "–", 88f, 118f, 108f)
        badge(canvas, 88f, 168f, 76f)
        name(canvas, d.name, 160f, 392f, 52f, 262f)
    }

    /** The number in the frame's metal with a dark edge. */
    private fun big(canvas: Canvas, text: String, x: Float, y: Float, size: Float) {
        type.typeface = lilita
        type.textAlign = Paint.Align.CENTER
        type.textSize = size
        type.style = Paint.Style.STROKE
        type.strokeJoin = Paint.Join.ROUND
        type.strokeWidth = size * 0.13f
        type.color = 0xFF050A1F.toInt()
        canvas.drawText(text, x, y + size * 0.035f, type)
        type.style = Paint.Style.FILL
        type.shader = LinearGradient(0f, y - size * 0.75f, 0f, y, finish.metal[0], finish.metal[1], Shader.TileMode.CLAMP)
        canvas.drawText(text, x, y, type)
        type.shader = null
    }

    private fun badge(canvas: Canvas, x: Float, y: Float, size: Float) {
        val b = badge ?: return
        val k = size / maxOf(b.width, b.height)
        box.set(x - b.width * k / 2, y - b.height * k / 2, x + b.width * k / 2, y + b.height * k / 2)
        fill.reset(0xFFFFFFFF.toInt())
        canvas.drawBitmap(b, null, box, fill)
    }

    private fun name(canvas: Canvas, name: String, x: Float, y: Float, size: Float, room: Float) {
        type.typeface = lilita
        type.textAlign = Paint.Align.CENTER
        type.textSize = size
        fit(type, name, room, size * 0.5f)
        val shown = TextUtils.ellipsize(name, type, room, TextUtils.TruncateAt.END).toString()
        type.style = Paint.Style.STROKE
        type.strokeWidth = size * 0.16f
        type.color = 0xFF050A1F.toInt()
        canvas.drawText(shown, x, y + 1.5f, type)
        type.style = Paint.Style.FILL
        type.color = 0xFFFFFFFF.toInt()
        canvas.drawText(shown, x, y, type)
    }

    private fun fit(paint: TextPaint, text: String, room: Float, least: Float) {
        while (paint.measureText(text) > room && paint.textSize > least) paint.textSize -= 1f
    }

    // --------------------------------------------------------------------- light

    /** Where the foil's colours are now: the phone's tilt, and the drift of a still one. */
    private fun phase() = tiltX * 0.9f + tiltY * 0.55f + drift

    /** A band of the foil's colours running across the card, and stars that catch the light one after the other. */
    private fun foil(canvas: Canvas, colors: IntArray) {
        val band = LinearGradient(0f, 0f, 230f, 170f, colors + colors[0], null, Shader.TileMode.REPEAT)
        turn.setTranslate(phase() * 286f, 0f)
        band.setLocalMatrix(turn)
        light.shader = band
        light.alpha = 120
        canvas.drawRect(0f, 0f, W, H, light)
        light.shader = null
        for ((n, sheet) in sheets.withIndex()) {
            val lit = (sin(phase() * 2 * PI + n * PI) + 1) / 2
            light.alpha = (35 + 220 * lit * lit).toInt()
            box.set(0f, 0f, W, H)
            canvas.drawBitmap(sheet, null, box, light)
        }
        light.alpha = 255
    }

    /** The glare on top of everything: soft on a plain card, a hard streak across a foil one. */
    private fun shine(canvas: Canvas) {
        light.alpha = 255
        light.shader = RadialGradient(160f + tiltX * 170f, 130f - tiltY * 190f, 210f, intArrayOf(0x52FFFFFF, 0x1AFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, W, H, light)
        if (finish.foil == null) return
        val x = ((phase() * 0.8f) % 1f + 1f) % 1f * 900f - 290f
        light.shader = LinearGradient(x, 0f, x + 120f, 46f, intArrayOf(0x00FFFFFF, 0x59FFFFFF, 0x1FFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.45f, 0.6f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, W, H, light)
    }

    /** Face down: the app's bubble on its own blue. */
    private fun back(canvas: Canvas) {
        fill.reset(0xFF101C52.toInt())
        fill.shader = RadialGradient(160f, 215f, 300f, intArrayOf(0xFF4A6AE0.toInt(), 0xFF22337A.toInt(), 0xFF0A1233.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, W, H, fill)
        fill.reset(0x14FFFFFF)
        for (k in 0 until 20) if (k % 2 == 0) canvas.drawPath(ray(k, 20, 160f, 215f), fill)
        // A ring of gold round the bubble, and stars in the corners.
        line.color = finish.metal[1]
        line.strokeWidth = 7f
        canvas.drawCircle(160f, 215f, 88f, line)
        line.color = 0xFF050A1F.toInt()
        line.strokeWidth = 3f
        canvas.drawCircle(160f, 215f, 93f, line)
        canvas.drawCircle(160f, 215f, 83f, line)
        val logo = logo()
        fill.reset(0xFFFFFFFF.toInt())
        if (logo != null) canvas.drawBitmap(logo, null, RectF(82f, 137f, 238f, 293f), fill)
        fill.reset(finish.metal[1])
        for (p in arrayOf(floatArrayOf(62f, 74f), floatArrayOf(258f, 74f), floatArrayOf(62f, 366f), floatArrayOf(258f, 366f))) {
            canvas.save()
            canvas.translate(p[0], p[1])
            canvas.scale(15f, 15f)
            canvas.drawPath(STAR, fill)
            canvas.restore()
        }
        shine(canvas)
    }

    private fun logo(): Bitmap? = icons.getOrPut("logo") { Icons.bitmap(context, R.mipmap.ic_launcher_round, 120) }

    private fun ray(k: Int, of: Int, x: Float, y: Float): Path {
        val a = 2 * PI * k / of
        val b = 2 * PI * (k + 1) / of
        return Path().apply {
            moveTo(x, y)
            lineTo(x + (600 * cos(a)).toFloat(), y + (600 * sin(a)).toFloat())
            lineTo(x + (600 * cos(b)).toFloat(), y + (600 * sin(b)).toFloat())
            close()
        }
    }

    companion object {
        const val W = 320f
        const val H = 470f

        /** A shield: a low crown on top, straight sides, a point at the bottom. */
        private val OUTER = Path().apply {
            moveTo(24f, 13f)
            lineTo(112f, 13f)
            cubicTo(132f, 13f, 138f, 2f, 160f, 2f)
            cubicTo(182f, 2f, 188f, 13f, 208f, 13f)
            lineTo(296f, 13f)
            cubicTo(309f, 13f, 317f, 21f, 317f, 34f)
            lineTo(317f, 398f)
            cubicTo(317f, 432f, 236f, 438f, 160f, 468f)
            cubicTo(84f, 438f, 3f, 432f, 3f, 398f)
            lineTo(3f, 34f)
            cubicTo(3f, 21f, 11f, 13f, 24f, 13f)
            close()
        }

        private val INNER = Path().apply {
            val m = Matrix().apply { setScale(0.912f, 0.937f, W / 2, H / 2) }
            OUTER.transform(m, this)
        }

        /** A four-point star one unit to its tips. */
        private val STAR = Path().apply {
            moveTo(0f, -1f)
            quadTo(0.14f, -0.14f, 1f, 0f)
            quadTo(0.14f, 0.14f, 0f, 1f)
            quadTo(-0.14f, 0.14f, -1f, 0f)
            quadTo(-0.14f, -0.14f, 0f, -1f)
            close()
        }

        /** Where the foil's stars are and how big: the same on every card. */
        private val STARS: List<FloatArray> = java.util.Random(20).let { r ->
            List(46) { i -> floatArrayOf(24f + (i % 7) * 46f + r.nextInt(30), 30f + (i / 7) * 44f + r.nextInt(30), 4f + r.nextInt(11)) }
        }
    }
}
