package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.text.NumberFormat
import kotlin.random.Random

/**
 * "Outdraft the Bubble" (2.1, Outdraft): the opponent, the draft and the
 * verdict, on one page. Nothing is asked of the site once the numbers of the
 * chosen rank are on the phone, so a turn never waits for the network.
 */
class OutdraftActivity : AppCompatActivity() {

    companion object {
        private const val FROM = "from"
        private const val THINK_MS = 1050L
        private const val RED = 0xFFE5394F.toInt()
        private const val BLUE = 0xFF2F8BFF.toInt()

        private const val MAP = "weekly_map"

        fun open(context: Context, from: String) = context.startActivity(
            Intent(context, OutdraftActivity::class.java).putExtra(FROM, from).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )

        /** One of this week's five maps (2.2, Weekly), straight into the draft. */
        fun weekly(context: Context, map: Int) = context.startActivity(Intent(context, OutdraftActivity::class.java).putExtra(FROM, "weekly").putExtra(MAP, map))
    }

    private enum class Phase { BANS, PICKS, DONE }

    /** [week] and [map]: a draft of Weekly Outdraft, the week it counts in and which of its maps it is. */
    private class Game(val data: Outdraft.Data, val board: Outdraft.Board, val rank: String, youFirst: Boolean, val week: String? = null, val map: Int = 0) {
        val order = Outdraft.order(youFirst)
        val pool = board.pool.sortedBy { data.brawlers[it]?.name ?: "" }
        var phase = Phase.BANS
        var banned: List<Int> = emptyList()
        var banning: List<Int> = emptyList()
        val mine = ArrayList<Int>()
        val theirs = ArrayList<Int>()
        /** Tapped and not locked in yet. */
        val chosen = LinkedHashSet<Int>()
        /** The last brawler picked, which lands on the board with a bounce. */
        var fresh = 0
        val turn get() = mine.size + theirs.size
        val yours get() = phase == Phase.BANS || (phase == Phase.PICKS && order.getOrElse(turn) { false })
        val gone get() = banned.toSet() + banning + mine + theirs
        val open get() = pool.filter { it !in gone }
    }

    private lateinit var page: Page
    private lateinit var action: FrameLayout
    private var game: Game? = null
    private var rank = Outdraft.RANKS.first()
    private var loading = false
    private var failed = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ads.loadBetween(this)
        val weekly = intent.getIntExtra(MAP, -1)
        page = Page(this, getString(if (weekly >= 0) R.string.wk_title else R.string.od_title))
        // The button that locks a choice in stays in reach, under the board.
        action = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(getColor(R.color.background))
            val p = Ui.px(this@OutdraftActivity, 12)
            setPadding(p, Ui.px(this@OutdraftActivity, 8), p, Ui.px(this@OutdraftActivity, 10))
        }
        (page.scroll.parent as LinearLayout).addView(action, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        rank = Outdraft.rank(this)
        Stats.event(this, "app_outdraft_open", mapOf("from" to (intent.getStringExtra(FROM) ?: "")))
        if (weekly >= 0) {
            // Turned around mid-draft or opened twice: the week's page says how it stands.
            if (!start(weekly)) finish()
            return
        }
        lobby()
        Ui.enter(page.content)
        load()
    }

    override fun onResume() {
        super.onResume()
        // Back from the week's page: its card says how far the player is now.
        if (game == null && page.content.childCount > 0) lobby()
    }

    /** A weekly map's draft, from the start or from where it was left. False when it is not to be had. */
    private fun start(map: Int): Boolean {
        val week = Weekly.board(this) ?: return false
        val board = week.data.boards.getOrNull(map) ?: return false
        if (map in Weekly.drafts(this, week.week)) return false
        val g = Game(week.data, board, week.data.rank, Weekly.youFirst(map), week.week, map)
        game = g
        rank = week.data.rank
        Weekly.open(this, week.week, map)?.let { (bans, picks) ->
            g.banned = bans
            g.banning = Weekly.bans(week.week, board, map)
            g.mine += picks
            g.theirs += Weekly.play(week.week, week.data, board, map, bans, picks)
            g.phase = Phase.PICKS
        }
        page.scroll.scrollTo(0, 0)
        if (g.phase == Phase.BANS) draft() else next(g)
        Ui.enter(page.content)
        return true
    }

    /** The chosen rank's numbers, asked for when the phone has none or yesterday's. */
    private fun load() {
        if (loading || (Outdraft.last(this, rank) != null && !Outdraft.stale(this, rank))) return
        loading = true
        failed = false
        val app = applicationContext
        val wanted = rank
        Thread {
            val got = runCatching { Outdraft.fetch(app, wanted) }.getOrNull()
            runOnUiThread {
                loading = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                failed = got == null
                if (game == null) lobby()
                if (wanted != rank) load()
            }
        }.start()
    }

    private fun show(fill: LinearLayout.() -> Unit) {
        page.content.removeAllViews()
        page.content.fill()
        FeedView.gameType(this, page.content)
    }

    private fun name(slug: String): String = game?.data?.ranks?.get(slug)?.name?.takeIf { it.isNotEmpty() } ?: Outdraft.RANKS.firstNotNullOfOrNull { Outdraft.last(this, it)?.ranks?.get(slug)?.name }?.takeIf { it.isNotEmpty() } ?: slug.replaceFirstChar { it.uppercase() }

    /** The badge each opponent wears: the first of its league. */
    private fun badge(slug: String): String? = Ranks.badge(when (slug) { "masters" -> 18; "legendary" -> 15; else -> 12 })
    private fun metal(slug: String): Int = Ui.rankColor(when (slug) { "masters" -> 18; "legendary" -> 15; else -> 12 })

    // --------------------------------------------------------------- the opponent

    private fun lobby() {
        game = null
        action.visibility = View.GONE
        val ready = Outdraft.last(this, rank) != null
        show {
            WeeklyUi.card(this@OutdraftActivity)?.let { addView(it) }
            val (frame, body) = Ui.hero(this@OutdraftActivity, metal(rank))
            body.gravity = Gravity.CENTER_HORIZONTAL
            body.addView(
                Ui.row(this@OutdraftActivity, 18).apply {
                    gravity = Gravity.CENTER
                    clipChildren = false
                    addView(you(78))
                    addView(Ui.icon(this@OutdraftActivity, R.drawable.ic_versus, 46))
                    addView(bubble(78, rank))
                },
            )
            body.addView(Ui.text(this@OutdraftActivity, getString(R.string.od_sub), 16f, bold = true, lines = 3).apply { gravity = Gravity.CENTER }.below(4))
            val r = Outdraft.record(this@OutdraftActivity, rank)
            if (r.won + r.lost > 0) body.addView(
                Ui.row(this@OutdraftActivity, 8).apply {
                    addView(BattleUi.tile(this@OutdraftActivity, null, "${r.won}–${r.lost}", getString(R.string.stat_record)).grow())
                    addView(BattleUi.tile(this@OutdraftActivity, null, BattleUi.whole(this@OutdraftActivity, r.run), getString(R.string.od_run), Ui.GOLD).grow())
                    addView(BattleUi.tile(this@OutdraftActivity, null, BattleUi.whole(this@OutdraftActivity, r.best), getString(R.string.od_best)).grow())
                }.below(4),
            )
            addView(frame.below(if (childCount > 0) 12 else 0))
            addView(Ui.caption(this@OutdraftActivity, getString(R.string.od_pick_rank)))
            addView(
                Ui.row(this@OutdraftActivity, 10).apply {
                    for (slug in Outdraft.RANKS) addView(opponent(slug).grow())
                }.below(4),
            )
            if (ready) addView(Ui.button(this@OutdraftActivity, getString(R.string.od_start)) { start() }.below(14))
            else if (failed) addView(
                Ui.card(this@OutdraftActivity).apply {
                    addView(Ui.text(this@OutdraftActivity, getString(R.string.panel_retry), 15f).apply { gravity = Gravity.CENTER })
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        load()
                        lobby()
                    }
                }.below(14),
            )
            else addView(Ui.skeleton(this@OutdraftActivity, listOf(50)).below(14))
            addView(
                Ui.card(this@OutdraftActivity, 12).apply {
                    for ((icon, text) in listOf(R.drawable.ic_banned to R.string.od_how_ban, R.drawable.fk_draft to R.string.od_how_pick, R.drawable.fk_podium to R.string.od_how_score)) addView(
                        Ui.row(this@OutdraftActivity, 12).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            addView(Ui.iconTile(this@OutdraftActivity, icon, 40))
                            addView(Ui.text(this@OutdraftActivity, getString(text), 14f, lines = 3).grow())
                        },
                    )
                }.below(16),
            )
        }
    }

    private fun opponent(slug: String): View = Ui.column(this, 3).apply {
        val on = slug == rank
        gravity = Gravity.CENTER_HORIZONTAL
        background = Ui.rounded(this@OutdraftActivity, getColor(if (on) R.color.surface_3 else R.color.surface_2), 16, if (on) 3 else 2, if (on) Ui.GOLD else Ui.OUTLINE)
        setPadding(Ui.px(this@OutdraftActivity, 4), Ui.px(this@OutdraftActivity, 12), Ui.px(this@OutdraftActivity, 4), Ui.px(this@OutdraftActivity, 10))
        val art = Ui.image(this@OutdraftActivity, 52, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        addView(art)
        Ui.load(this@OutdraftActivity, art, badge(slug))
        addView(Ui.text(this@OutdraftActivity, name(slug), 14f, if (on) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        val r = Outdraft.record(this@OutdraftActivity, slug)
        if (Outdraft.played(this@OutdraftActivity) > 0) addView(Ui.text(this@OutdraftActivity, "${r.won}–${r.lost}", 12f, Ui.MUTED, lines = 1).apply { gravity = Gravity.CENTER })
        isSelected = on
        isClickable = true
        isFocusable = true
        setOnClickListener {
            if (slug != rank) {
                rank = slug
                Outdraft.choose(this@OutdraftActivity, slug)
                load()
                lobby()
            }
        }
    }

    /** The app's own bubble in a ring of its rank. */
    private fun bubble(size: Int, slug: String): View {
        val side = Ui.px(this, size)
        val band = side * 0.075f
        return FrameLayout(this).apply {
            clipChildren = false
            layoutParams = LinearLayout.LayoutParams(side, side)
            contentDescription = getString(R.string.od_bubble)
            val inner = (side - band * 4).toInt()
            addView(
                ImageView(this@OutdraftActivity).apply {
                    background = BubbleLook.badge(this@OutdraftActivity)
                    setImageResource(R.drawable.bubble_glyph)
                    val p = inner / 4
                    setPadding(p, p, p, p)
                },
                FrameLayout.LayoutParams(inner, inner, Gravity.CENTER),
            )
            val ring = Rings.byId(when (slug) { "masters" -> "royal"; "legendary" -> "lava"; else -> "galaxy" })!!
            val art = Rings.view(this@OutdraftActivity, ring, band)
            addView(art, FrameLayout.LayoutParams(side, side))
            (art as Spinner).spin()
        }
    }

    private fun you(size: Int): View {
        val icon = Me.last(this)?.iconUrl?.takeIf { Account.tag(this).isNotEmpty() }
            // Before the first answer: the icon kept for the bubble, else the plain player, round all the same.
            ?: return ImageView(this).apply {
                val side = Ui.px(this@OutdraftActivity, size)
                val edge = Ui.px(this@OutdraftActivity, size * 0.06f)
                layoutParams = LinearLayout.LayoutParams(side, side)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Ui.GOLD)
                }
                foreground = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setStroke(edge, Ui.GOLD)
                }
                clipToOutline = true
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                val kept = Account.savedIcon(this@OutdraftActivity)
                if (kept != null) setImageBitmap(kept) else setImageResource(R.drawable.fk_player)
            }
        // Round like the bubble opposite, whatever ring the player wears.
        return Rings.portrait(this, icon, Rings.own(this) ?: Rings.byId("spark"), size - 6, size / 4)
    }

    // ------------------------------------------------------------------ the draft

    private fun start() {
        val data = Outdraft.last(this, rank) ?: return
        game = Game(data, Outdraft.board(this, data), rank, youFirst = Random.nextBoolean())
        page.scroll.scrollTo(0, 0)
        draft()
        Ui.enter(page.content)
    }

    private fun draft() {
        val g = game ?: return
        val width = resources.configuration.screenWidthDp.coerceAtMost(560)
        show {
            addView(header(g))
            addView(team(g, width, you = false).below(10))
            addView(team(g, width, you = true).below(8))
            addView(
                Ui.text(
                    this@OutdraftActivity,
                    when {
                        g.phase == Phase.BANS -> getString(R.string.od_ban, Outdraft.BANS)
                        g.phase == Phase.DONE -> g.board.name
                        g.yours -> getString(R.string.od_your_pick)
                        else -> getString(R.string.od_thinking)
                    },
                    19f, if (g.yours) Ui.GOLD else BattleUi.INK, bold = true, lines = 2,
                ).apply { gravity = Gravity.CENTER }.below(14),
            )
            val across = if (width >= 480) 8 else 6
            for (group in g.pool.chunked(across)) addView(
                Ui.row(this@OutdraftActivity, 6).apply {
                    gravity = Gravity.TOP
                    for (id in group) addView(choice(g, id).grow())
                    for (i in group.size until across) addView(View(this@OutdraftActivity).grow())
                }.below(8),
            )
        }
        val need = if (g.phase == Phase.BANS) Outdraft.BANS else 1
        action.removeAllViews()
        action.visibility = View.VISIBLE
        val full = g.yours && g.chosen.size == need
        val label = when {
            g.phase == Phase.BANS -> "${getString(R.string.od_ban_go)} ${g.chosen.size}/$need"
            full -> getString(R.string.od_pick_go, g.data.brawlers[g.chosen.first()]?.name ?: "")
            else -> getString(if (g.yours) R.string.od_your_pick else R.string.od_thinking)
        }
        action.addView(
            Ui.button(this, label) { if (full) lock() }.apply {
                isEnabled = full
                alpha = if (full) 1f else 0.5f
            },
        )
        FeedView.gameType(this, action)
    }

    /** The map: its mode's colour, its name and its picture. */
    private fun header(g: Game): View {
        val mode = g.data.modes[g.board.mode]
        val (frame, body) = Ui.hero(this, BattleUi.mix(mode?.color ?: 0xFF3550B8.toInt(), 0xFF101A46.toInt(), 0.55f))
        body.setPaddingRelative(Ui.px(this, 14), Ui.px(this, 12), Ui.px(this, 96), Ui.px(this, 12))
        body.addView(
            Ui.row(this, 10).apply {
                gravity = Gravity.CENTER_VERTICAL
                val icon = Ui.image(this@OutdraftActivity, 40, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                addView(icon)
                Ui.load(this@OutdraftActivity, icon, mode?.icon)
                addView(
                    Ui.column(this@OutdraftActivity, 1).apply {
                        // An English map name still starts beside the icon when the app reads right to left.
                        addView(Ui.text(this@OutdraftActivity, g.board.name, 19f, bold = true, lines = 2).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                        addView(Ui.text(this@OutdraftActivity, listOfNotNull(mode?.name, name(g.rank)).joinToString(" · "), 12.5f, 0xFFE4EAFF.toInt(), lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                    }.grow(),
                )
            },
        )
        body.minimumHeight = Ui.px(this, 78)
        body.gravity = Gravity.CENTER_VERTICAL
        if (g.board.picture != null) {
            val map = object : ImageView(this) {
                // As tall as the words beside it: a big picture must not stretch the card.
                override fun onMeasure(w: Int, h: Int) =
                    if (View.MeasureSpec.getMode(h) == View.MeasureSpec.EXACTLY) super.onMeasure(w, h)
                    else setMeasuredDimension(View.MeasureSpec.getSize(w), 0)
            }.apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            frame.addView(map, 0, FrameLayout.LayoutParams(Ui.px(this, 88), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END))
            Ui.load(this, map, g.board.picture, large = true)
        }
        return frame
    }

    /** One side: who it is, its three places and its three bans. */
    private fun team(g: Game, width: Int, you: Boolean): View = Ui.row(this, 8).apply {
        gravity = Gravity.CENTER_VERTICAL
        val color = if (you) BLUE else RED
        val turn = g.phase == Phase.PICKS && g.turn < g.order.size && g.yours == you
        background = Ui.rounded(this@OutdraftActivity, BattleUi.mix(color, 0xFF0E1638.toInt(), if (turn) 0.42f else 0.2f), 16, if (turn) 3 else 2, if (turn) Ui.GOLD else Ui.OUTLINE)
        val p = Ui.px(this@OutdraftActivity, 9)
        setPadding(p, p, p, p)
        addView(if (you) you(46) else bubble(46, g.rank))
        // The page's and the row's edges, the portrait, three bans and the seven gaps between the eight of them.
        val slot = ((width - 32 - 18 - 46 - 3 * 24 - 7 * 8) / 3).coerceIn(30, 66)
        val picks = if (you) g.mine else g.theirs
        for (i in 0 until Outdraft.PICKS) {
            val id = picks.getOrNull(i)
            val next = turn && i == picks.size
            addView(
                if (id != null) face(g, id, slot, rim = color).apply { if (id == g.fresh) land(this) }
                else FrameLayout(this@OutdraftActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(Ui.px(this@OutdraftActivity, slot), Ui.px(this@OutdraftActivity, slot))
                    background = GradientDrawable().apply {
                        setColor(0x40000000)
                        cornerRadius = Ui.px(this@OutdraftActivity, slot * 0.24f).toFloat()
                        setStroke(Ui.px(this@OutdraftActivity, 2), if (next) Ui.GOLD else 0x66FFFFFF, Ui.px(this@OutdraftActivity, 5).toFloat(), Ui.px(this@OutdraftActivity, 4).toFloat())
                    }
                    if (next) pulse(this)
                },
            )
        }
        addView(View(this@OutdraftActivity).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        val bans = if (you) g.banned else g.banning
        for (i in 0 until Outdraft.BANS) addView(
            bans.getOrNull(i)?.let { face(g, it, 24, banned = true) } ?: View(this@OutdraftActivity).apply {
                layoutParams = LinearLayout.LayoutParams(Ui.px(this@OutdraftActivity, 24), Ui.px(this@OutdraftActivity, 24))
                background = Ui.rounded(this@OutdraftActivity, 0x40000000, 7, 0)
            },
        )
    }

    private fun land(v: View) {
        v.scaleX = 1.7f
        v.scaleY = 1.7f
        v.alpha = 0f
        v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(330).setInterpolator(OvershootInterpolator(1.4f)).start()
    }

    private fun pulse(v: View) {
        val beat = android.animation.ObjectAnimator.ofFloat(v, View.ALPHA, 0.45f, 1f).apply {
            duration = 620
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
        }
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = beat.start()
            override fun onViewDetachedFromWindow(v: View) = beat.cancel()
        })
    }

    private fun face(g: Game, id: Int, size: Int, rim: Int = Ui.OUTLINE, banned: Boolean = false): FrameLayout = FrameLayout(this).apply {
        val b = g.data.brawlers[id]
        contentDescription = b?.name
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@OutdraftActivity, size), Ui.px(this@OutdraftActivity, size))
        fill(this, b?.icon, size, rim, banned)
    }

    /** A brawler's picture in a rim, greyed and struck out when banned. */
    private fun fill(into: FrameLayout, icon: String?, size: Int, rim: Int, banned: Boolean) {
        val radius = (size * 0.24f).toInt()
        into.background = Ui.rounded(this, getColor(R.color.surface_3), radius, 2, rim)
        val edge = Ui.px(this, 2)
        into.setPadding(edge, edge, edge, edge)
        into.addView(
            ImageView(this).apply {
                background = Ui.rounded(this@OutdraftActivity, getColor(R.color.surface_3), radius - 2, 0)
                clipToOutline = true
                scaleType = ImageView.ScaleType.CENTER_CROP
                if (banned) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.1f) })
                Ui.load(this@OutdraftActivity, this, icon)
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        if (banned) into.addView(Ui.icon(this, R.drawable.ic_ban, size), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** One brawler of the board to tap. */
    private fun choice(g: Game, id: Int): View = Ui.column(this, 2).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val b = g.data.brawlers[id]
        val struck = id in g.banned || id in g.banning
        val taken = struck || id in g.mine || id in g.theirs
        val on = id in g.chosen
        addView(
            object : FrameLayout(this@OutdraftActivity) {
                // Square, whatever width its place in the row has.
                override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
            }.apply {
                fill(this, b?.icon, 48, if (on) Ui.GOLD else Ui.OUTLINE, struck)
                if (on) background = Ui.rounded(this@OutdraftActivity, Ui.GOLD, 12, 3, Ui.GOLD)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            },
        )
        addView(Ui.text(this@OutdraftActivity, b?.name ?: "", 10f, if (on) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        alpha = if (taken) 0.3f else if (g.yours) 1f else 0.7f
        if (on) {
            scaleX = 1.06f
            scaleY = 1.06f
        }
        if (!taken && g.yours) {
            isClickable = true
            isFocusable = true
            isSelected = on
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (g.phase == Phase.BANS) {
                    if (!g.chosen.remove(id) && g.chosen.size < Outdraft.BANS) g.chosen += id
                } else {
                    val again = id in g.chosen
                    g.chosen.clear()
                    if (!again) g.chosen += id
                }
                g.fresh = 0
                draft()
            }
        }
    }

    private fun lock() {
        val g = game ?: return
        page.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (g.phase == Phase.BANS) {
            g.banned = g.chosen.toList()
            g.banning = if (g.week != null) Weekly.bans(g.week, g.board, g.map) else Outdraft.ban(g.board, g.rank, Random.Default)
            g.phase = Phase.PICKS
        } else {
            val id = g.chosen.first()
            g.mine += id
            g.fresh = id
        }
        if (g.week != null) Weekly.keepOpen(this, g.week, g.map, g.banned, g.mine)
        g.chosen.clear()
        next(g)
    }

    /** On with the draft: the player's turn, the Bubble's, or the verdict. */
    private fun next(g: Game) {
        if (g.turn == Outdraft.PICKS * 2) {
            g.phase = Phase.DONE
            draft()
            action.visibility = View.GONE
            // 2.3: a full-screen ad first, at the pause a finished draft is (Ads.between).
            page.root.postDelayed({
                if (game === g && !isFinishing && !isDestroyed) {
                    Ads.between(this, if (g.week != null) "weekly" else "outdraft") { if (game === g && !isFinishing && !isDestroyed) verdict(g) }
                }
            }, 900)
            return
        }
        draft()
        if (g.yours) return
        page.root.postDelayed({
            if (game !== g || isFinishing || isDestroyed || g.phase != Phase.PICKS || g.yours) return@postDelayed
            val id = if (g.week != null) Weekly.pick(g.week, g.data, g.board, g.map, g.theirs, g.mine, g.open)
            else Outdraft.pick(g.data, g.board, g.rank, g.theirs, g.mine, g.open, Outdraft.PICKS - g.mine.size, Random.Default)
            g.theirs += id
            g.fresh = id
            page.root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            next(g)
        }, THINK_MS)
    }

    // ---------------------------------------------------------------- the verdict

    private fun verdict(g: Game) {
        val chance = Outdraft.chance(g.data, g.board, g.mine, g.theirs)
        val won = chance > 0.5
        val points = if (g.week != null) Weekly.points(g.data, g.board, g.mine, g.theirs) else null
        if (points != null) {
            Weekly.finish(this, g.week!!, g.map, g.banned, g.mine, points)
            Stats.event(this, "app_weekly", mapOf("map" to g.map, "points" to points))
        }
        val record = if (points != null) null else Outdraft.keep(this, g.rank, won, (chance * 1000).toInt())
        if (record != null) Stats.event(this, "app_outdraft", mapOf("rank" to g.rank, "won" to won, "chance" to (chance * 100).toInt(), "run" to record.run))
        val percent = NumberFormat.getPercentInstance(BattleUi.locale(this)).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
        page.scroll.scrollTo(0, 0)
        lateinit var card: FrameLayout
        show {
            val (frame, body) = Ui.hero(this@OutdraftActivity, if (won) 0xFF1B7A4B.toInt() else 0xFF8A2238.toInt())
            card = frame
            body.gravity = Gravity.CENTER_HORIZONTAL
            body.addView(Ui.text(this@OutdraftActivity, getString(if (won) R.string.od_won else R.string.od_lost), 24f, bold = true, lines = 2).apply { gravity = Gravity.CENTER })
            val big = Ui.text(this@OutdraftActivity, "", 54f, if (won) Ui.GOLD else 0xFFFFD5DB.toInt(), bold = true, lines = 1).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            body.addView(big)
            android.animation.ValueAnimator.ofFloat(0f, chance.toFloat()).apply {
                duration = 1100
                interpolator = android.view.animation.DecelerateInterpolator(2f)
                addUpdateListener { big.text = said(it.animatedValue as Float, points, percent) }
                start()
            }
            if (points != null) body.addView(Ui.text(this@OutdraftActivity, getString(R.string.wk_points), 15f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
            body.addView(
                Ui.text(this@OutdraftActivity, getString(R.string.od_chance, g.board.name) + if (points != null) ": ${percent.format(chance)}" else "", 13.5f, 0xFFF1F4FF.toInt(), lines = 2)
                    .apply { gravity = Gravity.CENTER },
            )
            body.addView(
                Ui.bar(this@OutdraftActivity, chance, BLUE, 14).apply { background = Ui.rounded(this@OutdraftActivity, RED, 14, 0) }.below(2),
            )
            body.addView(result(g, g.mine, g.theirs, BLUE, you(46), percent).below(8))
            body.addView(result(g, g.theirs, g.mine, RED, bubble(46, g.rank), percent).below(2))
            val mode = g.data.modes[g.board.mode]?.name
            body.addView(Ui.text(this@OutdraftActivity, listOfNotNull(mode, name(g.rank)).joinToString(" · "), 12.5f, 0xFFE4EAFF.toInt(), lines = 1).apply { gravity = Gravity.CENTER }.below(2))
            addView(frame)

            addView(
                Ui.card(this@OutdraftActivity, 8).apply {
                    val better = Outdraft.better(g.data, g.board, g.mine, g.theirs, g.open)
                    if (better == null) {
                        addView(
                            Ui.row(this@OutdraftActivity, 12).apply {
                                gravity = Gravity.CENTER_VERTICAL
                                addView(Ui.icon(this@OutdraftActivity, R.drawable.pin_goat, 44))
                                addView(Ui.text(this@OutdraftActivity, getString(R.string.od_perfect), 15.5f, bold = true, lines = 3).grow())
                            },
                        )
                    } else addView(
                        Ui.row(this@OutdraftActivity, 8).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            addView(face(g, better.out, 44).apply { alpha = 0.6f })
                            addView(Ui.icon(this@OutdraftActivity, R.drawable.ic_next, 16))
                            addView(face(g, better.into, 52, rim = Ui.GOLD))
                            addView(
                                Ui.column(this@OutdraftActivity, 1).apply {
                                    addView(Ui.text(this@OutdraftActivity, getString(R.string.od_better), 12.5f, Ui.MUTED, lines = 2))
                                    addView(Ui.text(this@OutdraftActivity, g.data.brawlers[better.into]?.name ?: "", 17f, bold = true, lines = 1))
                                }.grow(),
                            )
                            addView(Ui.text(this@OutdraftActivity, percent.format(better.chance), 18f, Ui.VICTORY, bold = true, lines = 1))
                        },
                    )
                }.below(12),
            )
            if (record != null) {
                addView(
                    Ui.row(this@OutdraftActivity, 8).apply {
                        addView(BattleUi.tile(this@OutdraftActivity, R.drawable.fk_fire, BattleUi.whole(this@OutdraftActivity, record.run), getString(R.string.od_run), if (record.run > 0) Ui.GOLD else BattleUi.INK).grow())
                        addView(BattleUi.tile(this@OutdraftActivity, R.drawable.ic_trophy, BattleUi.whole(this@OutdraftActivity, record.best), getString(R.string.od_best)).grow())
                        addView(BattleUi.tile(this@OutdraftActivity, R.drawable.fk_battles, "${record.won}–${record.lost}", getString(R.string.stat_record)).grow())
                    }.below(10),
                )
                addView(Ui.button(this@OutdraftActivity, getString(R.string.od_again)) { start() }.below(14))
            } else {
                val drafts = Weekly.drafts(this@OutdraftActivity, g.week!!)
                val left = (0 until Weekly.MAPS).filter { it !in drafts }
                addView(
                    Ui.row(this@OutdraftActivity, 8).apply {
                        addView(BattleUi.tile(this@OutdraftActivity, R.drawable.ic_trophy, BattleUi.whole(this@OutdraftActivity, drafts.values.sumOf { it.points }), getString(R.string.wk_so_far), Ui.GOLD).grow())
                        addView(BattleUi.tile(this@OutdraftActivity, R.drawable.fk_map, BattleUi.whole(this@OutdraftActivity, left.size), getString(R.string.wk_left)).grow())
                    }.below(10),
                )
                val next = left.firstOrNull { it > g.map } ?: left.firstOrNull()
                if (next != null) addView(Ui.button(this@OutdraftActivity, getString(R.string.wk_next)) { start(next) }.below(14))
                addView(Ui.button(this@OutdraftActivity, getString(R.string.wk_see), gold = next == null) { finish() }.below(if (next == null) 14 else 8))
            }
            addView(
                Ui.button(this@OutdraftActivity, getString(R.string.roast_share), gold = false) {
                    Stats.event(this@OutdraftActivity, "app_outdraft_share", mapOf("won" to won, "weekly" to (points != null)))
                    big.text = said(chance.toFloat(), points, percent)
                    ViewShot.share(
                        this@OutdraftActivity, card, "outdraft",
                        if (points != null) getString(R.string.wk_share_map, BattleUi.whole(this@OutdraftActivity, points), g.board.name) else getString(R.string.od_share_text, percent.format(chance)),
                    )
                }.below(8),
            )
            if (points == null) addView(
                Ui.text(this@OutdraftActivity, getString(R.string.od_pick_rank), 14f, Ui.MUTED, bold = true, lines = 1).apply {
                    gravity = Gravity.CENTER
                    minHeight = Ui.px(this@OutdraftActivity, 48)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        page.scroll.scrollTo(0, 0)
                        lobby()
                    }
                }.below(4),
            )
        }
        Ui.enter(page.content)
        page.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        if (won) {
            val fx = BubbleFx.preview(this, if (Supporter.active(this)) BubbleLook.fxStyle(this) else "confetti", Ui.px(this, 60).toFloat())
            val side = resources.displayMetrics.widthPixels
            page.root.addView(fx, FrameLayout.LayoutParams(side, side, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Ui.px(this@OutdraftActivity, 20) })
            fx.start { page.root.removeView(fx) }
        }
    }

    /** The big number: the chance, or a weekly map's points. */
    private fun said(chance: Float, points: Int?, percent: NumberFormat): String =
        if (points == null) percent.format(chance.toDouble()) else BattleUi.whole(this, minOf(points, Math.round(chance * 1000)))

    /** A line-up with each brawler's win rate on this map against the other three. */
    private fun result(g: Game, team: List<Int>, against: List<Int>, color: Int, who: View, percent: NumberFormat): View = Ui.row(this, 10).apply {
        gravity = Gravity.CENTER
        addView(who)
        for (id in team) addView(
            Ui.column(this@OutdraftActivity, 2).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(Ui.px(this@OutdraftActivity, 66), LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(face(g, id, 56, rim = color))
                val worth = Outdraft.worth(g.data, g.board, id, against)
                addView(Ui.text(this@OutdraftActivity, percent.format(worth), 12.5f, if (worth >= 0.5) 0xFFB6FFD2.toInt() else 0xFFFFC3CB.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER })
            },
        )
    }
}
