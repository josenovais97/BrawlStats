package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The stats bar over the game (2.7, owner 2026-12-29: "a nice overlay as
 * well, like showing games, won/loss for the season, elo, kd"): rank and elo,
 * today's record, the season's, and K/D, in one line the player puts where
 * they like. It is in a recording too.
 *
 * After a match the same line says how it went for a few seconds: the elo,
 * the kills and the deaths. No window of its own for that: the "report ready"
 * note was turned off by default because it came up over the next game.
 */
internal class GameBar(
    private val context: Context,
    private val windows: WindowManager,
    private val overlayType: Int,
    private val handler: Handler,
    private val text: (Int) -> String,
    private val drop: Drop,
) {
    /** 2.7.1: the X the bubble is closed on; the bar dropped there goes too. */
    interface Drop {
        /** The bar is being dragged, the finger at this place: shows the X; whether it is over it. */
        fun over(x: Float, y: Float): Boolean
        /** The drag is done. */
        fun hide()
        fun closed()
    }

    /** What the bar says; a null is left out. */
    data class Numbers(
        val rankIndex: Int?,
        val elo: Int?,
        val today: Review.Session?,
        val season: Record?,
        val kd: Double?,
        val badge: Bitmap? = null,
        /** The next rank's badge, at the end of the way to it. */
        val next: Bitmap? = null,
        /** Today's games, the oldest first, as many as [FORM]. */
        val form: List<Boolean> = emptyList(),
        /** Games won in a row up to now, today. */
        val streak: Int = 0,
        /** The ranks by name, in the app's language. */
        val names: List<String?> = emptyList(),
    )

    data class Record(val wins: Int, val losses: Int)

    /** One match, as the report has it. */
    data class Result(val win: Boolean, val elo: Int?, val kills: Int?, val deaths: Int?)

    companion object {
        const val KEY_ON = "bar_on"
        const val KEY_RECORDING = "bar_recording"
        const val KEY_ITEMS = "bar_items"
        private const val KEY_SEEN = "bar_seen"
        private const val KEY_X = "bar_x"
        private const val KEY_Y = "bar_y"

        const val RANK = "rank"
        const val TODAY = "today"
        const val SEASON = "season"
        const val KD = "kd"
        val ITEMS = listOf(RANK, TODAY, SEASON, KD)
        private val FIRST = setOf(RANK, TODAY, KD)

        private const val RESULT_MS = 8_000L
        const val FORM = 6
        const val HEIGHT = 48
        /** Under this many dp across (a phone held upright, the settings page) the small extras stay out. */
        private const val ROOMY = 560
        private const val WIN = 0xFF35D07F.toInt()
        private const val LOSS = 0xFFFF8797.toInt()
        private const val QUIET = 0xFFB8C2E0.toInt()

        private fun prefs(context: Context) = BubbleLook.prefs(context)
        fun on(context: Context) = prefs(context).getBoolean(KEY_ON, false)
        /** Its page was opened once: Home's tile stops asking for attention. */
        fun seen(context: Context) = on(context) || prefs(context).getBoolean(KEY_SEEN, false)
        fun saw(context: Context) = prefs(context).edit().putBoolean(KEY_SEEN, true).apply()
        fun setOn(context: Context, on: Boolean, from: String) {
            prefs(context).edit().putBoolean(KEY_ON, on).apply()
            Stats.event(context, "app_bar", mapOf("on" to on, "from" to from))
        }
        /** Up while a recording runs, whatever the switch says. */
        fun whenRecording(context: Context) = prefs(context).getBoolean(KEY_RECORDING, true)
        fun setWhenRecording(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_RECORDING, on).apply()
        fun items(context: Context): Set<String> = prefs(context).getStringSet(KEY_ITEMS, null)?.filter { it in ITEMS }?.toSet() ?: FIRST
        /** At least one stays: an empty bar would look broken. */
        fun toggle(context: Context, item: String) {
            val now = items(context)
            val next = if (item in now) now - item else now + item
            if (next.isNotEmpty()) prefs(context).edit().putStringSet(KEY_ITEMS, next).apply()
        }

        /**
         * The season's record: the site's count, and the games this phone saw
         * end since it was asked for.
         */
        internal fun season(games: Int, wins: Int, askedAt: Long, battles: List<Tally.Battle>): Record {
            val since = battles.filter { it.at > askedAt }
            val won = wins + since.count { it.win }
            return Record(won, games + since.size - won)
        }

        /** The games since [from], the oldest first. */
        internal fun form(battles: List<Tally.Battle>, from: Long): List<Boolean> = battles.filter { it.at >= from }.sortedBy { it.at }.map { it.win }

        /** How far [elo] is from its rank's floor to the next one's, 0 to 1; the last rank is full. */
        internal fun way(elo: Int): Float {
            val i = Ranks.index(elo)
            val floor = Ranks.FLOORS[i]
            val top = Ranks.FLOORS.getOrNull(i + 1) ?: return 1f
            return ((elo - floor).toFloat() / (top - floor)).coerceIn(0f, 1f)
        }

        /** Off the main thread. Null without a tag or anything to say. */
        fun read(context: Context): Numbers? {
            val tag = Account.tag(context).ifEmpty { return null }
            val now = SeasonData.last(context, SeasonPages.NOW)
            val battles = Tally.battles(context, tag)
            val elo = Review.elo(context) ?: Me.last(context)?.elo
            val fight = Season.startMillis(context)?.let { Combat.between(context, tag, it) }
            val index = elo?.let { Ranks.index(it) }
            val day = form(battles, java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
            return Numbers(
                rankIndex = index,
                elo = elo,
                today = Review.session(context),
                season = now?.takeIf { it.games > 0 }?.let { season(it.games, it.wins, SeasonData.askedAt(context, SeasonPages.NOW), battles) },
                kd = now?.mine?.kd?.takeIf { it.isFinite() } ?: fight?.takeIf { it.games >= Combat.MIN_GAMES }?.kd,
                badge = index?.let { badge(it) },
                next = index?.takeIf { it < Ranks.FLOORS.lastIndex }?.let { badge(it + 1) },
                form = day.takeLast(FORM),
                streak = day.takeLastWhile { it }.size,
                names = Me.last(context)?.rankNames ?: emptyList(),
            ).takeIf { it.elo != null || it.today != null || it.season != null || it.kd != null }
        }

        private val art = java.util.concurrent.ConcurrentHashMap<Int, Bitmap>()

        private fun badge(index: Int): Bitmap? {
            art[index]?.let { return it }
            val got = runCatching { Ranks.badge(index)?.let { Http.open(it).use { s -> android.graphics.BitmapFactory.decodeStream(s) } } }.getOrNull() ?: return null
            art[index] = got
            return got
        }

        /** Numbers to look at: the settings page before there are any, and the emulator check. Off the main thread. */
        fun sample(names: List<String?>, elo: Int = 6_480, wins: Int = 3, losses: Int = 1, moved: Int = 212, kd: Double = 1.84): Numbers {
            val index = Ranks.index(elo)
            return Numbers(
                index, elo, Review.Session(wins, losses, moved), Record(41, 29), kd, badge(index),
                if (index < Ranks.FLOORS.lastIndex) badge(index + 1) else null, List(losses) { false } + List(wins) { true }, wins, names,
            )
        }

        /** The player's own line of a match report (Review.Found). */
        fun result(found: Review.Found): Result {
            val j = found.json
            val mine = j.optJSONArray("mine")
            val own = mine?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optBoolean("you") } }?.optJSONObject("s")
            return Result(found.win, if (j.isNull("eloChange")) null else j.optInt("eloChange"), own?.optInt("k"), own?.optInt("d"))
        }
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * density).roundToInt()

    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var numbers: Numbers? = null
    private var hidden = false
    private var result: Result? = null
    private var screenW = 0
    private var screenH = 0
    private val back = Runnable {
        result = null
        paint()
    }

    val up: Boolean get() = root != null

    /** Where it stands on the screen, for the reader to leave out. */
    fun rect(): Rect? {
        val v = root?.takeIf { it.visibility == View.VISIBLE && it.width > 0 } ?: return null
        val p = params ?: return null
        return Rect(p.x, p.y, p.x + v.width, p.y + v.height)
    }

    fun hide(away: Boolean) {
        hidden = away
        root?.let { it.visibility = if (away || it.childCount == 0) View.INVISIBLE else View.VISIBLE }
    }

    fun show(n: Numbers, w: Int, h: Int) {
        numbers = n
        screenW = w
        screenH = h
        if (root == null && !add()) return
        paint()
    }

    /** A match ended: the bar says how it went, then goes back to the numbers. */
    fun ended(r: Result) {
        if (root == null) return
        result = r
        paint()
        handler.removeCallbacks(back)
        handler.postDelayed(back, RESULT_MS)
    }

    fun remove() {
        climb?.cancel()
        climb = null
        shownElo = null
        handler.removeCallbacks(back)
        result = null
        root?.let { runCatching { windows.removeView(it) } }
        // Taken away under the finger (a draft began): no X left behind.
        if (dragging) {
            dragging = false
            drop.hide()
        }
        root = null
        params = null
    }

    private fun add(): Boolean {
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, dp(HEIGHT), overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.LEFT }
        drag(view, p)
        // Its width is only known once laid out, and changes with what it says: kept round the same middle.
        view.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) handler.post { if (root === view) place() } }
        view.alpha = 0f
        params = p
        return runCatching { windows.addView(view, p) }.onSuccess {
            root = view
            view.animate().alpha(1f).setDuration(160).start()
        }.onFailure { params = null }.isSuccess
    }

    /** Where the player left it, as a share of the screen: the middle of the foot until they move it. */
    private fun place() {
        val v = root ?: return
        val p = params ?: return
        if (v.width == 0 || dragging) return
        val x = prefs(context).getFloat(KEY_X, 0.5f)
        val y = prefs(context).getFloat(KEY_Y, 1f)
        p.x = (x * screenW - v.width / 2f).roundToInt().coerceIn(0, (screenW - v.width).coerceAtLeast(0))
        p.y = (y * (screenH - p.height)).roundToInt().coerceIn(0, (screenH - p.height).coerceAtLeast(0))
        runCatching { windows.updateViewLayout(v, p) }
    }

    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    private fun drag(view: View, p: WindowManager.LayoutParams) {
        var fromX = 0f
        var fromY = 0f
        var startX = 0
        var startY = 0
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fromX = e.rawX
                    fromY = e.rawY
                    startX = p.x
                    startY = p.y
                }
                MotionEvent.ACTION_MOVE -> {
                    // Taken away under the finger: no new drag of a bar that is gone.
                    if (root === view && !dragging && abs(e.rawX - fromX) + abs(e.rawY - fromY) > dp(10)) dragging = true
                    if (dragging) {
                        p.x = (startX + e.rawX - fromX).roundToInt().coerceIn(0, (screenW - view.width).coerceAtLeast(0))
                        p.y = (startY + e.rawY - fromY).roundToInt().coerceIn(0, (screenH - p.height).coerceAtLeast(0))
                        runCatching { windows.updateViewLayout(view, p) }
                        view.alpha = if (drop.over(e.rawX, e.rawY)) 0.5f else 1f
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    dragging = false
                    view.alpha = 1f
                    val close = e.actionMasked == MotionEvent.ACTION_UP && drop.over(e.rawX, e.rawY)
                    drop.hide()
                    // Where it stood before is kept for the next time.
                    if (close) {
                        drop.closed()
                        return@setOnTouchListener true
                    }
                    prefs(context).edit()
                        .putFloat(KEY_X, (p.x + view.width / 2f) / screenW.coerceAtLeast(1))
                        .putFloat(KEY_Y, p.y.toFloat() / (screenH - p.height).coerceAtLeast(1))
                        .apply()
                }
            }
            true
        }
    }

    /** The elo on the bar now: a new one is counted up or down to, across a rank if it comes to that. */
    private var shownElo: Int? = null
    private var climb: ValueAnimator? = null

    private fun paint() {
        val line = root ?: return
        val n = numbers ?: return
        climb?.cancel()
        climb = null
        val r = result
        val roomy = screenW / density >= ROOMY
        val face = Face(context, line, text, roomy).apply { draw(n, r, items(context), shownElo ?: n.elo) }
        val from = shownElo
        val to = n.elo
        if (from != null && to != null && from != to && face.rank != null) {
            climb = ValueAnimator.ofInt(from, to).apply {
                duration = 1_100
                startDelay = 250
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    shownElo = it.animatedValue as Int
                    face.elo(n, it.animatedValue as Int)
                }
                start()
            }
        } else {
            shownElo = to
        }
        // Nothing of what was picked is known yet (no game today): no empty bar.
        line.visibility = if (hidden || line.childCount == 0) View.INVISIBLE else View.VISIBLE
        place()
    }

    /**
     * What the bar looks like (redrawn 2026-12-29, owner: "improve the hell of
     * that HUD, show rank, show kd"): a scoreboard of cells, a small label over
     * a big number. The rank comes first: its badge, the elo and the way to the
     * next one. The settings page draws the same thing.
     */
    class Face(private val context: Context, private val line: LinearLayout, private val text: (Int) -> String, private val roomy: Boolean) {
        private val density = context.resources.displayMetrics.density
        private fun dp(v: Number) = (v.toFloat() * density).roundToInt()
        private val digits = ResourcesCompat.getFont(context, R.font.lilita_one) ?: Typeface.DEFAULT_BOLD
        private val numbers = NumberFormat.getIntegerInstance(BattleUi.locale(context))

        /** The rank cell's parts, for the count to move. */
        class Rank(val badge: ImageView, val name: TextView, val elo: TextView, val way: Way, val next: ImageView)

        var rank: Rank? = null
            private set

        fun draw(n: Numbers, r: Result?, items: Set<String>, elo: Int?) {
            line.removeAllViews()
            rank = null
            line.orientation = LinearLayout.HORIZONTAL
            line.gravity = Gravity.CENTER_VERTICAL
            line.setPadding(dp(4), 0, dp(12), 0)
            val edge = when {
                r != null -> if (r.win) WIN else LOSS
                // The bubble's own colours: a Supporter's themes are a Supporter's here too.
                else -> BubbleLook.theme(context).bottom
            }
            line.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                when {
                    r == null -> intArrayOf(0xF2222B52.toInt(), 0xF20D1228.toInt())
                    r.win -> intArrayOf(0xF7178A4E.toInt(), 0xF70A3D26.toInt())
                    else -> intArrayOf(0xF7A32A40.toInt(), 0xF7470F1E.toInt())
                },
            ).apply {
                cornerRadius = dp(14).toFloat()
                setStroke(dp(2), edge)
            }
            if (RANK in items && elo != null) rankCell(n, elo)
            if (r != null) {
                resultCells(r)
                return
            }
            if (TODAY in items) n.today?.let { t ->
                cell(text(R.string.day_today), if (roomy) n.form else emptyList()) {
                    record(it, t.wins, t.losses)
                    t.elo?.takeIf { e -> e != 0 && roomy }?.let { e -> delta(it, e) }
                    if (n.streak >= 3 && roomy) art(it, R.drawable.fk_fire, 19, 5)
                }
            }
            if (KD in items) n.kd?.let { k ->
                cell(text(R.string.kd)) { big(it, Combat.ratio(k), if (k >= 1) WIN else Color.WHITE) }
            }
            if (SEASON in items) n.season?.let { s ->
                cell(text(R.string.squad_season)) {
                    record(it, s.wins, s.losses)
                    if (roomy) big(it, BattleUi.percent(context, s.wins.toDouble() / (s.wins + s.losses).coerceAtLeast(1)), if (s.wins >= s.losses) WIN else LOSS, 7, 14f)
                }
            }
        }

        /** Moves the rank cell to [now]; the badges change where a rank begins. */
        fun elo(n: Numbers, now: Int) {
            val cell = rank ?: return
            val at = Ranks.index(now)
            cell.elo.text = numbers.format(now)
            cell.name.text = n.names.getOrNull(at) ?: ""
            cell.name.setTextColor(Ranks.color(at))
            cell.name.visibility = if (cell.name.text.isEmpty()) View.GONE else View.VISIBLE
            cell.way.set(way(now), Ranks.color(at))
            // The new rank's own badge is loaded with the numbers; on the way there the old one stays.
            val badge = art[at]
            if (badge != null && cell.badge.tag != at) {
                val first = cell.badge.tag == null
                cell.badge.setImageBitmap(badge)
                cell.badge.tag = at
                if (!first) {
                    cell.badge.scaleX = 1.7f
                    cell.badge.scaleY = 1.7f
                    cell.badge.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(2.4f)).start()
                }
            }
            cell.next.setImageBitmap(art[at + 1])
            cell.next.visibility = if (art[at + 1] == null) View.GONE else View.VISIBLE
        }

        private fun rankCell(n: Numbers, now: Int) {
            val badge = ImageView(context).apply { n.badge?.let { setImageBitmap(it) } }
            line.addView(badge, LinearLayout.LayoutParams(dp(40), dp(40)))
            val column = column()
            val name = label("")
            column.addView(name)
            val figure = number(17f, Color.WHITE)
            column.addView(figure, wrap().apply { topMargin = dp(1) })
            val way = Way(context)
            column.addView(way, LinearLayout.LayoutParams(dp(62), dp(6)).apply { topMargin = dp(2) })
            line.addView(column, wrap().apply { leftMargin = dp(5) })
            val next = ImageView(context).apply { alpha = 0.6f }
            line.addView(next, LinearLayout.LayoutParams(dp(24), dp(24)).apply { leftMargin = dp(5) })
            rank = Rank(badge, name, figure, way, next)
            elo(n, now)
        }

        private fun resultCells(r: Result) {
            divider()
            line.addView(number(22f, Color.WHITE).apply { text = this@Face.text(if (r.win) R.string.reader_won else R.string.reader_lost) }, wrap())
            r.elo?.takeIf { it != 0 }?.let { delta(line, it, 17f, 9) }
            if (r.kills != null && r.deaths != null) {
                divider()
                art(line, R.drawable.fk_fist, 21, 0)
                big(line, r.kills.toString(), Color.WHITE, 4)
                art(line, R.drawable.fk_dead, 21, 11)
                big(line, r.deaths.toString(), Color.WHITE, 4)
            }
        }

        private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        private fun number(size: Float, color: Int) = TextView(context).apply {
            setTextColor(color)
            textSize = size
            typeface = digits
            includeFontPadding = false
            maxLines = 1
            setShadowLayer(dp(1).toFloat(), 0f, dp(1.5).toFloat(), 0x99000000.toInt())
        }

        private fun label(value: String) = TextView(context).apply {
            text = value
            setTextColor(QUIET)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            maxLines = 1
        }

        private fun big(row: LinearLayout, value: String, color: Int, gap: Int = 0, size: Float = 18f) =
            row.addView(number(size, color).apply { text = value }, wrap().apply { leftMargin = dp(gap) })

        private fun record(row: LinearLayout, wins: Int, losses: Int) {
            big(row, wins.toString(), WIN)
            big(row, "–", QUIET, 3)
            big(row, losses.toString(), LOSS, 3)
        }

        private fun delta(row: LinearLayout, elo: Int, size: Float = 13f, gap: Int = 7) = row.addView(
            number(size, if (elo > 0) WIN else LOSS).apply {
                text = BattleUi.signed(elo)
                setPadding(dp(5), dp(1), dp(5), dp(2))
                background = GradientDrawable().apply {
                    cornerRadius = dp(6).toFloat()
                    setColor(0x66000000)
                }
            },
            wrap().apply { leftMargin = dp(gap) },
        )

        private fun art(row: LinearLayout, res: Int, size: Int, gap: Int) =
            row.addView(ImageView(context).apply { setImageResource(res) }, LinearLayout.LayoutParams(dp(size), dp(size)).apply { leftMargin = dp(gap) })

        private fun divider() {
            if (line.childCount == 0) {
                line.addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                return
            }
            line.addView(
                View(context).apply { setBackgroundColor(0x33FFFFFF) },
                LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                    leftMargin = dp(11)
                    rightMargin = dp(11)
                },
            )
        }

        /** A label, today's games as pips beside it, and the number under them. */
        private fun cell(label: String, form: List<Boolean> = emptyList(), fill: (LinearLayout) -> Unit) {
            divider()
            val column = column()
            val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(label(label))
            form.forEachIndexed { i, win ->
                top.addView(
                    View(context).apply {
                        background = GradientDrawable().apply {
                            cornerRadius = dp(2).toFloat()
                            setColor(if (win) WIN else LOSS)
                        }
                    },
                    LinearLayout.LayoutParams(dp(7), dp(7)).apply { leftMargin = dp(if (i == 0) 6 else 3) },
                )
            }
            column.addView(top)
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            fill(row)
            column.addView(row, wrap().apply { topMargin = dp(2) })
            line.addView(column, wrap())
        }
    }

    /** The way to the next rank, in the rank's own colour. */
    class Way(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var share = 0f
        private var tint = Color.WHITE

        fun set(share: Float, color: Int) {
            this.share = share
            tint = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            paint.color = 0x80000000.toInt()
            canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
            paint.color = tint
            canvas.drawRoundRect(0f, 0f, (w * share).coerceAtLeast(h), h, h / 2, h / 2, paint)
            paint.color = 0x4DFFFFFF
            canvas.drawRoundRect(h * 0.3f, h * 0.18f, (w * share).coerceAtLeast(h) - h * 0.3f, h * 0.46f, h / 6, h / 6, paint)
        }
    }
}
