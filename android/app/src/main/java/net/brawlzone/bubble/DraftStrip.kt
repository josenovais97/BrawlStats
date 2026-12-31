package net.brawlzone.bubble

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The best picks on the game's own draft screen (2.5). The draft reader knows
 * where the game draws the draft, and the band under the brawler grid is
 * empty in all of it: this line stands there, so a pick is read without
 * opening the panel over the grid it is made on.
 *
 * Bans while bans are made, picks while brawlers are picked, the draft's
 * chance once both sides have one. It covers nothing of the game's and takes
 * no touch outside itself; a tap opens the panel's Draft tab.
 *
 * 2.6: a pick says why under its number ("Counters Gigi", "Safest pick"), as
 * room allows: a pick that would not fit with its reason comes without it.
 *
 * 2.7.1 (owner: "sometimes i don't want any of them"): an arrow at its end
 * opens the next best ones in rows above it, over the foot of the grid. They
 * go with a tap, or once the player has chosen a brawler.
 */
internal class DraftStrip(
    private val context: Context,
    private val windows: WindowManager,
    private val overlayType: Int,
    private val text: (Int) -> String,
    private val onOpen: () -> Unit,
    /** The player named the map on the plate. */
    private val onMap: (DraftReader.Board, String) -> Unit,
    /** The player chose whose matches the numbers come from; null is their own rank. */
    private val onRank: (DraftReader.Board, String?) -> Unit,
) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * density).roundToInt()

    private var root: HorizontalScrollView? = null
    private var row: LinearLayout? = null
    /** The view the window manager has. */
    private var added: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var answer: DraftHelp.Answer? = null
    private var hidden = false
    /** The ranks are shown in place of the picks, to choose one. */
    private var choosing = false
    private var screen = 0
    /** The next best are open over the bar, in a window of their own. */
    private var opened = false
    private var list: LinearLayout? = null
    private var listParams: WindowManager.LayoutParams? = null
    /** Those the bar had no room for, best first. */
    private var rest: List<DraftHelp.Face> = emptyList()

    /** Where it stands on the screen, for the reader to leave out. */
    fun rect(): Rect? {
        val v = root?.takeIf { it.visibility == View.VISIBLE && it.width > 0 } ?: return null
        val p = params ?: return null
        return Rect(p.x, p.y, p.x + v.width, p.y + v.height)
    }

    /** The same for the open list of more picks. */
    fun moreRect(): Rect? {
        val p = listParams?.takeIf { list?.visibility == View.VISIBLE } ?: return null
        return Rect(p.x, p.y, p.x + p.width, p.y + p.height)
    }

    /** Out of sight for a moment (the panel is open, a clean look), without losing what it says. */
    fun hide(away: Boolean) {
        hidden = away
        root?.visibility = if (away) View.INVISIBLE else View.VISIBLE
        list?.visibility = if (away) View.INVISIBLE else View.VISIBLE
    }

    fun show(next: DraftHelp.Answer, screenW: Int) {
        // The next best are on their way: the ones from before until then, so an open list does not blink.
        val a = if (next.more != null) next else {
            val there = (next.picks + next.bans).map { it.id }.toSet() + next.board.gone + setOfNotNull(next.board.mine)
            next.with(answer?.more?.filter { it.id !in there })
        }
        answer = a
        screen = screenW
        val b = a.board
        val height = (b.unit * HEIGHT).roundToInt().coerceIn(dp(28), dp(52))
        val left = b.left + (b.unit * FROM).roundToInt()
        val room = screenW - (b.unit * CHAT).roundToInt() - left
        if (room < dp(120) || !fill(a, height, room)) {
            remove()
            return
        }
        val p = params ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, height, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).also {
            it.gravity = Gravity.TOP or Gravity.LEFT
            params = it
        }
        p.x = left
        p.y = b.top + (b.unit * TOP).roundToInt()
        p.height = height
        val view = root ?: return
        view.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        // Added counts from addView on: the view reads as attached only a frame later, and an answer that came
        // in between added it again, failed, and left the first bar on the screen under the next one.
        if (added === view) {
            runCatching { windows.updateViewLayout(view, p) }
        } else {
            view.alpha = 0f
            runCatching { windows.addView(view, p) }.onSuccess { added = view; view.animate().alpha(1f).setDuration(160).start() }.onFailure { root = null }
        }
        if (added === view) showMore(p, room) else closeMore()
    }

    /** The rest in rows over the bar, or nothing when the arrow is not open. */
    private fun showMore(bar: WindowManager.LayoutParams, room: Int) {
        if (!opened || choosing || rest.isEmpty()) return closeMore()
        val pad = dp(4)
        val columns = ((room - 2 * pad) / dp(CELL)).coerceIn(2, 6)
        val cell = (room - 2 * pad) / columns
        val shown = rest.take(columns * ROWS)
        val inner = bar.height - dp(8)
        val box = list ?: LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(pad, pad, pad, pad)
            background = frame()
            // Read and done: a tap frees the grid under it.
            setOnClickListener { toggleMore(false) }
        }
        box.removeAllViews()
        val banning = answer?.board?.banning == true
        for (line in shown.chunked(columns)) {
            box.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    for (f in line) addView(
                        face(f, inner, first = false, tone = if (banning) RED_TEXT else Color.WHITE, why = reason(f), tall = bar.height, wide = cell - inner - dp(12)),
                        LinearLayout.LayoutParams(cell, LinearLayout.LayoutParams.WRAP_CONTENT),
                    )
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, bar.height),
            )
        }
        val p = listParams ?: WindowManager.LayoutParams(0, 0, overlayType, bar.flags, PixelFormat.TRANSLUCENT).also { it.gravity = Gravity.TOP or Gravity.LEFT }
        p.width = minOf(shown.size, columns) * cell + 2 * pad
        p.height = (shown.size + columns - 1) / columns * bar.height + 2 * pad
        p.x = bar.x
        p.y = (bar.y - dp(4) - p.height).coerceAtLeast(0)
        box.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        if (list === box) {
            runCatching { windows.updateViewLayout(box, p) }
        } else {
            box.alpha = 0f
            runCatching { windows.addView(box, p) }.onSuccess {
                list = box
                listParams = p
                box.animate().alpha(1f).setDuration(120).start()
            }
        }
    }

    private fun closeMore() {
        list?.let { v ->
            v.animate().cancel()
            runCatching { windows.removeView(v) }
        }
        list = null
        listParams = null
    }

    private fun toggleMore(on: Boolean) {
        opened = on
        if (on) Stats.event(context, "app_strip_more")
        // Not under the finger's own event: the bar is filled anew.
        root?.post { answer?.let { show(it, screen) } }
    }

    /** At once, before the new numbers: nobody who was just banned or picked, and nothing from the draft before. */
    fun board(b: DraftReader.Board, screenW: Int) {
        val a = answer ?: return
        if (a.board.draft != b.draft || a.board.map != b.map || a.board.banning != b.banning) {
            remove()
            return
        }
        val gone = b.gone + setOfNotNull(b.mine)
        val same = !b.asks(a.board)
        // They chose: the grid is theirs again.
        if (b.mine != null && b.mine != a.board.mine) opened = false
        // A choice changed to another of the picks: its number is known already.
        val own = (listOfNotNull(a.mine) + a.picks + a.more.orEmpty()).firstOrNull { it.id == b.mine && it.id !in b.gone }
            // A pick's reason is not a word on their choice: that comes with the next numbers.
            ?.let { if (it === a.mine) it else DraftHelp.Face(it.id, it.name, it.rate, it.art) }
        // 2.6: a reason about a brawler who is no longer there goes now, not with the next numbers.
        fun fresh(f: DraftHelp.Face) = if (PickWhy.holds(f.why, b.enemies, b.allies)) f else DraftHelp.Face(f.id, f.name, f.rate, f.art)
        show(
            DraftHelp.Answer(
                b, a.picks.filter { it.id !in gone }.map(::fresh), a.bans.filter { it.id !in gone }, a.chance.takeIf { same }, a.maps, a.plan.takeIf { same },
                mine = own?.let(::fresh), rank = a.rank, badge = a.badge, ranks = a.ranks, more = a.more?.filter { it.id !in gone }?.map(::fresh),
            ),
            screenW,
        )
    }

    fun remove() {
        answer = null
        root?.let { v ->
            v.animate().cancel()
            runCatching { windows.removeView(v) }
        }
        added = null
        root = null
        row = null
        choosing = false
        opened = false
        rest = emptyList()
        closeMore()
    }

    /** False when there is nothing to say. */
    private fun fill(a: DraftHelp.Answer, height: Int, room: Int): Boolean {
        val banning = a.board.banning == true
        val faces = if (banning) a.bans else a.picks
        if (faces.isEmpty() && a.mine == null && a.chance == null && a.plan == null && a.board.map != null) return false
        val line = row ?: build()
        line.removeAllViews()
        rest = emptyList()
        val inner = height - dp(8)
        var used = dp(8)
        val own = a.mine?.takeIf { !banning }
        // With the player's own pick on it too, the bar is short of room: the picks come before words and gaps.
        val tight = own != null && faces.size > 1
        fun add(v: View, space: Int = if (tight) 5 else 8) {
            v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            line.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(space) })
            used += v.measuredWidth + dp(space)
        }
        if (a.board.map == null) {
            add(label(text(R.string.strip_map), GOLD))
            for ((key, name) in a.maps) add(chip(name) { onMap(a.board, key) }, 6)
            return true
        }
        if (choosing) {
            for ((slug, name) in a.ranks) add(chip(name, on = slug == a.rank) { chose(a, slug) }, 6)
            add(chip(text(R.string.widget_rank_name)) { chose(a, null) }, 6)
            return true
        }
        // Whose matches the numbers are from: tap for another rank.
        if (a.ranks.size > 1 && a.plan == null) add(rankButton(a, inner, arrow = !tight))
        own?.let {
            if (!tight) add(label(text(R.string.you), GREEN))
            // 2.6: a word on the brawler they are about to lock (PickWhy.check), or the face alone when it does not fit.
            val word = reason(it)
            var v = face(it, inner, first = true, tone = GREEN, frame = GREEN, why = word, tall = height)
            if (word != null) {
                v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                if (used + v.measuredWidth + dp(8) > room / 2) v = face(it, inner, first = true, tone = GREEN, frame = GREEN)
            }
            add(v)
        }
        if (faces.isNotEmpty()) add(label(text(if (banning) R.string.strip_ban else R.string.strip_pick), if (banning) RED else GOLD))
        val chance = a.chance?.let { c ->
            word(text(R.string.strip_team) + "  " + (c * 100).roundToInt() + "%", if (c >= 0.5) GREEN else RED_TEXT).apply { measure(0, 0) }
        }
        // The arrow's place is kept while there may be more than fits.
        val arrow = if (faces.size > 1 || !a.more.isNullOrEmpty()) dp(MORE_WIDE + 8) else 0
        val keep = (chance?.let { it.measuredWidth + dp(12) } ?: 0) + arrow
        val gap = dp(if (tight) 5 else 8)
        var shown = 0
        for ((i, f) in faces.withIndex()) {
            fun make(why: String?) = face(f, inner, first = i == 0 && !banning, tone = if (banning) RED_TEXT else if (i == 0) GOLD else Color.WHITE, why = why, tall = height).apply {
                measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            }
            val why = reason(f)
            var v = make(why)
            // No room for its reason: the pick without it, rather than one pick fewer.
            if (why != null && used + v.measuredWidth + gap + keep > room) v = make(null)
            if (i > 0 && used + v.measuredWidth + gap + keep > room) break
            add(v)
            shown++
        }
        rest = faces.drop(shown) + a.more.orEmpty()
        if (rest.isNotEmpty()) add(moreButton(inner))
        a.plan?.let { p ->
            /** Its word and pictures, or nothing of it when they do not all fit. */
            fun part(word: Int, color: Int, faces: List<DraftHelp.Face>) {
                if (faces.isEmpty()) return
                val views = listOf(label(text(word), color)) + faces.map { picture(it, inner) }
                val wide = views.sumOf { it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED); it.measuredWidth + dp(6) }
                if (used + wide + keep <= room) for (v in views) add(v, 6)
            }
            part(R.string.strip_watch, RED, p.hard)
            part(R.string.strip_go, GREEN, p.easy)
            part(R.string.strip_build, GOLD, p.build)
        }
        chance?.let { add(it, 4) }
        return true
    }

    private fun chose(a: DraftHelp.Answer, slug: String?) {
        choosing = false
        onRank(a.board, slug)
        answer?.let { show(it, screen) }
    }

    private fun build(): LinearLayout {
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(4), 0, dp(4), 0)
            isClickable = true
            // Between two ranks a near miss is not a wish for the panel.
            setOnClickListener { if (!choosing) onOpen() }
        }
        root = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            background = frame()
            clipToOutline = true
            addView(line, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        }
        row = line
        return line
    }

    private fun frame() = GradientDrawable().apply {
        cornerRadius = dp(9).toFloat()
        setColor(0xF0101426.toInt())
        setStroke(dp(1.5), 0xFF05070F.toInt())
    }

    /** Opens the next best over the bar, and closes them: the bar's whole height to tap, like the rank. */
    private fun moreButton(size: Int): View = word(if (opened) "\u25BE" else "\u25B4", Color.WHITE, 18f).apply {
        gravity = Gravity.CENTER
        minimumHeight = size + dp(6)
        minHeight = size + dp(6)
        minWidth = dp(MORE_WIDE)
        contentDescription = this@DraftStrip.text(R.string.strip_more)
        background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setColor(0xFF2A3358.toInt()) }
        setOnClickListener { toggleMore(!opened) }
    }

    private fun word(value: String, color: Int, size: Float = 13f) = TextView(context).apply {
        this.text = value
        setTextColor(color)
        textSize = size
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        maxLines = 1
        includeFontPadding = false
        GameType.apply(context, this)
    }

    private fun label(value: String, color: Int) = word(value, 0xFF14182B.toInt(), 12f).apply {
        setShadowLayer(0f, 0f, 0f, 0)
        background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(color) }
        setPadding(dp(8), dp(5), dp(8), dp(5))
    }

    private fun chip(value: String, on: Boolean = false, onTap: () -> Unit) = word(value, if (on) 0xFF14182B.toInt() else Color.WHITE, 12f).apply {
        if (on) setShadowLayer(0f, 0f, 0f, 0)
        background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(if (on) GOLD else 0xFF2A3358.toInt()) }
        setPadding(dp(9), dp(6), dp(9), dp(6))
        setOnClickListener { onTap() }
    }

    /** The rank's badge with an arrow, the bar's whole height to tap: right beside it a tap opens the panel. */
    private fun rankButton(a: DraftHelp.Answer, size: Int, arrow: Boolean): View = LinearLayout(context).apply {
        val name = a.ranks.toMap()[a.rank].orEmpty()
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = size + dp(6)
        minimumWidth = dp(if (arrow) 52 else 40)
        gravity = Gravity.CENTER
        contentDescription = name
        background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setColor(0xFF2A3358.toInt()) }
        setPadding(dp(if (arrow) 8 else 5), 0, dp(if (arrow) 8 else 5), 0)
        addView(picture(DraftHelp.Face(0, name, 0.0, a.badge), size))
        if (arrow) addView(word("\u25BE", 0xFFB9C2E8.toInt(), 14f), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(5) })
        setOnClickListener {
            choosing = true
            answer?.let { show(it, screen) }
        }
    }

    /** Fixed size: a plain picture has none of its own to measure. */
    private fun picture(f: DraftHelp.Face, size: Int): View = LinearLayout(context).apply {
        contentDescription = f.name
        if (f.art == null) addView(word(f.name, Color.WHITE)) else addView(
            ImageView(context).apply {
                setImageBitmap(f.art)
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            LinearLayout.LayoutParams(size, size),
        )
    }

    /** What it says under the pick's number (2.6), or null: a reason naming a brawler needs its name. */
    private fun reason(f: DraftHelp.Face): String? {
        val w = f.why ?: return null
        fun named(id: Int) = f.whyName.takeIf { it.isNotBlank() }?.let { text(id).replace("%1\$s", it) }
        fun counted(id: Int) = text(id).replace("%1\$d", w.count.toString()).replace("%2\$d", w.of.toString())
        return when (w.kind) {
            PickWhy.Kind.COUNTERS -> named(R.string.why_counters)
            PickWhy.Kind.FITS -> named(R.string.why_fits)
            PickWhy.Kind.SAFEST -> text(R.string.why_safest)
            PickWhy.Kind.MAP -> text(R.string.why_map)
            PickWhy.Kind.YOURS -> counted(R.string.why_yours)
            PickWhy.Kind.GOOD -> text(R.string.why_good)
            PickWhy.Kind.COUNTERED -> named(R.string.why_countered)
            PickWhy.Kind.WEAK -> text(R.string.why_weak)
            PickWhy.Kind.BEATS_YOU -> counted(R.string.why_beats_you)
        }
    }

    /** A reason's colour: theirs in gold, a good word in green, a warning in red, the rest quiet. */
    private fun tint(kind: PickWhy.Kind?): Int = when (kind) {
        PickWhy.Kind.YOURS -> GOLD
        PickWhy.Kind.GOOD -> GREEN
        PickWhy.Kind.COUNTERED, PickWhy.Kind.WEAK, PickWhy.Kind.BEATS_YOU -> RED_TEXT
        else -> WHY
    }

    /** [why] under the number, both sized to the bar's height [tall] so the two lines always fit in it. */
    private fun face(f: DraftHelp.Face, size: Int, first: Boolean, tone: Int, frame: Int = GOLD, why: String? = null, tall: Int = 0, wide: Int = dp(WHY_WIDE)) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val rate = if (f.rate < 0) "" else "${(f.rate * 100).roundToInt()}%"
        contentDescription = listOf(f.name, rate, why.orEmpty()).filter { it.isNotEmpty() }.joinToString(" ")
        val rim = dp(if (first) 2 else 1)
        addView(
            ImageView(context).apply {
                setImageBitmap(f.art)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(rim, rim, rim, rim)
                background = GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(if (first) frame else 0xFF05070F.toInt()) }
            },
            LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(4) },
        )
        // Without its picture a number means nobody.
        val said = if (f.art == null && f.name.isNotEmpty()) "${f.name} $rate".trim() else rate
        if (why == null) {
            if (said.isNotEmpty()) addView(word(said, tone))
            return@apply
        }
        val metrics = context.resources.displayMetrics
        fun px(sp: Float, share: Float) = minOf(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics), tall * share)
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                if (said.isNotEmpty()) addView(word(said, tone).apply { setTextSize(TypedValue.COMPLEX_UNIT_PX, px(13f, 0.40f)) })
                addView(
                    word(why, tint(f.why?.kind)).apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(10.5f, 0.30f))
                        maxWidth = wide
                        ellipsize = TextUtils.TruncateAt.END
                    },
                )
            },
        )
    }

    companion object {
        /** In the game's heights, measured on recorded drafts: the band under the grid, right of the enemy panel, left of the chat. */
        private const val TOP = 0.912f
        private const val HEIGHT = 0.080f
        // 2.6 (owner: "You have lots of space"): from just right of the enemy panel to just left of the chat, measured
        // on three recorded drafts (the panel ends at 0.75-0.78 of the height, the chat starts 0.14 from the right).
        private const val FROM = 0.80f
        private const val CHAT = 0.155f

        private val GOLD = 0xFFFFC53D.toInt()
        private val RED = 0xFFFF6B7D.toInt()
        private val RED_TEXT = 0xFFFF8797.toInt()
        private val GREEN = 0xFF4EE09A.toInt()
        /** A reason's colour: quieter than the number above it. */
        private val WHY = 0xFFB3BEEA.toInt()
        /** The widest a reason gets before it is cut short. */
        private const val WHY_WIDE = 100
        /** The arrow's width, the least a pick gets in the open list, and the most rows it has. */
        private const val MORE_WIDE = 44
        private const val CELL = 125
        private const val ROWS = 3
    }
}
