package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * What a Bubble Supporter gets, to try on (1.51, owner 2026-12-10: "i would
 * just improve rings, and stuff supports get").
 *
 * The player's own bubble at the top wears whatever is tapped below it: the
 * Supporter rings, themes and win effects. A Supporter puts them on with that
 * tap; anyone else sees them on and has the price at the bottom. It replaces
 * the dialog of text every locked thing used to open, so [LEAD] says what they
 * had just reached for.
 */
class SupporterActivity : AppCompatActivity() {

    companion object {
        private const val LEAD = "lead"
        private const val FROM = "from"
        private const val RING = "ring"
        private const val THEME = "theme"
        /** Where the page was when a skin was put on it: the page is made again in its colours. */
        private var at = 0

        fun open(context: Context, from: String, lead: String? = null, ring: String? = null, theme: String? = null) {
            context.startActivity(Intent(context, SupporterActivity::class.java).putExtra(FROM, from).putExtra(LEAD, lead).putExtra(RING, ring).putExtra(THEME, theme))
        }
    }

    private lateinit var content: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var stage: FrameLayout
    private var ring: Rings.Ring = Rings.SUPPORTER
    private var theme: BubbleLook.Theme? = null
    private var active = false
    /** Bought while this page was open (1.53): the hero says welcome. */
    private var welcome = false
    /** The last closed purchase already asked about (Ads.closedAt). */
    private var askedAt = 0L
    private val handler = Handler(Looper.getMainLooper())

    /** The things to try on, each with whether it is the one worn now, so a tap moves the mark and rebuilds nothing. */
    private val cells = mutableListOf<Pair<() -> Boolean, (Boolean) -> Unit>>()
    private val from by lazy { intent.getStringExtra(FROM) ?: "" }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        active = Supporter.active(this)
        askedAt = Ads.closedAt
        ring = Rings.byId(intent.getStringExtra(RING)) ?: Rings.byId(BubbleLook.ring(this))?.takeIf { active } ?: Rings.SUPPORTERS[1]
        theme = BubbleLook.THEMES.firstOrNull { it.id == intent.getStringExtra(THEME) } ?: BubbleLook.theme(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = Ui.column(this).apply { setBackgroundResource(R.drawable.bg_screen) }
        root.addView(
            Ui.row(this, 6).apply {
                setPadding(Ui.px(context, 8), Ui.px(context, 4), Ui.px(context, 16), Ui.px(context, 4))
                addView(
                    FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(Ui.px(context, 48), Ui.px(context, 48))
                        contentDescription = getString(R.string.back)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { finish() }
                        addView(Ui.icon(context, R.drawable.ic_back, 26), FrameLayout.LayoutParams(Ui.px(context, 26), Ui.px(context, 26), Gravity.CENTER))
                    },
                )
                addView(Ui.text(context, "Bubble Supporter", 20f, Ui.GOLD, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }.grow())
            },
        )
        content = Ui.column(this).apply { setPadding(Ui.px(context, 16), Ui.px(context, 2), Ui.px(context, 16), Ui.px(context, 20)) }
        root.addView(
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        footer = Ui.column(this, 6).apply { setPadding(Ui.px(context, 16), Ui.px(context, 8), Ui.px(context, 16), Ui.px(context, 12)) }
        root.addView(footer)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        Stats.event(this, "app_offer", mapOf("from" to from, "page" to true))
        paint()
        FeedView.gameType(this, root)
        if (savedInstanceState != null && at > 0) {
            val y = at
            content.post { (content.parent as ScrollView).scrollTo(0, y) }
        }
        at = 0
    }

    /** A purchase is confirmed a moment after Play's sheet closes, and the price can arrive late: looked at for a while. */
    private val look = object : Runnable {
        var left = 0
        var price: String? = null
        override fun run() {
            if (isFinishing || isDestroyed) return
            val now = Supporter.active(this@SupporterActivity)
            if (now != active || price != Ads.price()) {
                // 1.53: bought on this page: a welcome, with confetti on their bubble.
                val bought = now && !active
                active = now
                price = Ads.price()
                if (bought) {
                    welcome = true
                    // The colours being looked at are theirs now.
                    Skins.trying?.let { Skins.set(this@SupporterActivity, it) }
                }
                paint()
                FeedView.gameType(this@SupporterActivity, findViewById(android.R.id.content))
                if (bought) {
                    Stats.event(this@SupporterActivity, "app_sup_welcome", mapOf("from" to from))
                    (content.parent as ScrollView).smoothScrollTo(0, 0)
                    stage.postDelayed({ if (!isFinishing && !isDestroyed) burst("confetti") }, 400)
                    stage.postDelayed({ if (!isFinishing && !isDestroyed) burst("crowns") }, 2200)
                }
            }
            // 2.7: back from Google's sheet without buying: one question, once (WhyNot).
            if (!now && Ads.closedAt > askedAt) {
                askedAt = Ads.closedAt
                if (WhyNot.due(this@SupporterActivity)) WhyNot.ask(this@SupporterActivity, from) {
                    ReaderActivity.open(this@SupporterActivity, "why_not")
                }
            }
            if (--left > 0) handler.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from Play's sheet (or just opened): what this account owns, and the price (2.5).
        Ads.recheck(this)
        look.left = 30
        look.price = Ads.price()
        handler.removeCallbacks(look)
        handler.postDelayed(look, 500)
        demo?.play()
    }

    override fun onPause() {
        handler.removeCallbacks(look)
        demo?.stop()
        // Looked at, not bought: the app behind this page goes back to its own colours.
        if (isFinishing) Skins.trying = null
        super.onPause()
    }

    private fun paint() {
        content.removeAllViews()
        cells.clear()
        // 2.7: whoever came for the draft reader sees it at work before anything else.
        // 11 of the 51 who came that way in December 2026 tapped Buy.
        // Everyone else too, but those who came for a ring or a theme: it is what most buyers came for.
        val forReader = !active && !welcome && intent.getStringExtra(RING) == null && intent.getStringExtra(THEME) == null && DraftReader.supported()
        if (forReader) showcase()
        hero()
        intent.getStringExtra(LEAD)?.takeIf { it.isNotEmpty() && !active }?.let { lead ->
            content.addView(
                Ui.text(this, lead, 14f).apply {
                    background = Ui.rounded(this@SupporterActivity, 0x33FFC53D, 12, 0)
                    setPadding(Ui.px(this@SupporterActivity, 13), Ui.px(this@SupporterActivity, 10), Ui.px(this@SupporterActivity, 13), Ui.px(this@SupporterActivity, 11))
                }.below(10),
            )
        }
        // 1.53 (owner 2026-12-14: "users need to realize it makes sense to buy it"):
        // a Supporter sees their perks at work, anyone else what is already waiting
        // for them and the free app beside the Supporter one.
        if (active) {
            readerStart()
            hub()
        } else {
            if (!forReader) showcase()
            // 2.5: their own games and draws first, then the table.
            waiting()
            compare()
        }
        cards()
        skins()
        icons()
        rings()
        themes()
        effects()
        rest()
        paintFooter()
    }

    // ------------------------------------------------------------- what it is worth

    private fun locale() = AppLang.locale(AppLang.current(this))

    private fun whole(n: Int) = java.text.NumberFormat.getIntegerInstance(locale()).format(n)

    private fun day(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale()))

    /** A line of the hub or of what is waiting: a picture, the words, and where a tap goes. */
    private fun perkRow(icon: Int, text: CharSequence, lit: Boolean, onTap: (() -> Unit)?): View = Ui.row(this, 12).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = Ui.px(this@SupporterActivity, 48)
        addView(Ui.iconTile(this@SupporterActivity, icon, 40, if (lit) 0xFF6B4A12.toInt() else getColor(R.color.surface_3)))
        addView(Ui.text(this@SupporterActivity, text, 14f, if (lit) 0xFFFFE6A8.toInt() else BattleUi.INK, bold = lit, lines = 3).grow())
        if (onTap != null) {
            addView(Ui.icon(this@SupporterActivity, R.drawable.ic_next, 18, Ui.MUTED))
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { onTap() }
        }
    }

    /** The app screen on one of its tabs (Tabs.ACTION_OPEN_*). */
    private fun openTab(action: String) {
        Stats.event(this, "app_sup_hub", mapOf("to" to action.substringAfterLast('_').lowercase()))
        startActivity(Intent(this, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    /**
     * A Supporter's perks at work (1.53): how many games are kept, the next
     * draw they are in, their profile's week, their story, room for friends.
     * Each line opens the thing it is about.
     */
    private fun hub() {
        val card = Ui.card(this, 4)
        card.addView(Ui.heading(this, R.drawable.fk_supporter, getString(R.string.sup_hub)))
        val kept = Kept.count(this)
        val since = Kept.since(this)
        card.addView(
            perkRow(
                R.drawable.fk_battles,
                if (kept > 0 && since != null) getString(R.string.kept_since, whole(kept), day(since)) else getString(R.string.kept_on),
                kept > 0,
            ) { openTab(Tabs.ACTION_OPEN_BATTLES) },
        )
        card.addView(perkRow(R.drawable.fk_podium, getString(R.string.sup_records), false) { openTab(Tabs.ACTION_OPEN_BESTS) })
        Giveaway.last(this)?.let { g ->
            val line = if (g.live) g.next?.let { getString(R.string.giveaway_in_next, Giveaway.until(this, it)) } ?: getString(R.string.giveaway_in) else getString(R.string.hub_giveaway_next)
            card.addView(perkRow(R.drawable.fk_gift, line, g.live) { openTab(Tabs.ACTION_OPEN_GIVEAWAY) })
        }
        Me.last(this)?.views?.let { v ->
            val kudos = Me.last(this)?.kudos?.week ?: 0
            card.addView(perkRow(R.drawable.fk_eyes, getString(R.string.hub_views, whole(v.week), whole(kudos)), v.week > 0) { openTab(Tabs.ACTION_OPEN_PROFILE) })
        }
        HomeYear.data?.takeIf { it.second == Account.tag(this) }?.first?.let { y ->
            card.addView(perkRow(R.drawable.fk_calendar, YearActivity.title(this, y), true) { YearActivity.open(this, month = y.month != 0) })
        }
        card.addView(
            perkRow(R.drawable.fk_club, getString(R.string.hub_friends, Friends.tags(this).size, Friends.MAX_SUPPORTER), false) { openTab(Tabs.ACTION_OPEN_SQUAD) },
        )
        content.addView(card.below(12))
    }

    /**
     * What a purchase would open today, from the player's own phone (1.53):
     * only lines that are true for them, so it reads as theirs, never as an ad.
     * The games are counted off the main thread and added when ready.
     */
    private fun waiting() {
        val tag = Account.tag(this)
        if (tag.isEmpty()) return
        val card = Ui.card(this, 4)
        card.addView(Ui.heading(this, R.drawable.fk_gift, getString(R.string.sup_waiting)))
        val rows = Ui.column(this, 4)
        card.addView(rows)
        HomeYear.data?.takeIf { it.second == tag }?.first?.let { y ->
            rows.addView(perkRow(R.drawable.fk_calendar, getString(R.string.sup_wait_story, YearActivity.title(this, y), whole(y.games)), true, null))
        }
        Season.archived(this, tag).size.takeIf { it > 0 }?.let {
            rows.addView(perkRow(R.drawable.fk_podium, getString(R.string.sup_wait_seasons, it), true, null))
        }
        Me.last(this)?.views?.takeIf { it.week > 0 }?.let {
            rows.addView(perkRow(R.drawable.fk_eyes, getString(R.string.sup_wait_views), true, null))
        }
        Giveaway.last(this)?.takeIf { it.live }?.next?.let {
            rows.addView(perkRow(R.drawable.fk_gift, getString(R.string.sup_wait_giveaway, Giveaway.until(this, it)), true, null))
        }
        content.addView(card.below(12))
        card.visibility = if (rows.childCount > 0) View.VISIBLE else View.GONE
        val app = applicationContext
        Thread {
            val games = runCatching { Battles.of(app, tag).size }.getOrDefault(0)
            runOnUiThread {
                if (isFinishing || isDestroyed || games < 10 || card.parent == null) return@runOnUiThread
                rows.addView(perkRow(R.drawable.fk_battles, getString(R.string.sup_wait_games, whole(games)), true, null), 0)
                card.visibility = View.VISIBLE
                FeedView.gameType(this, card)
            }
        }.start()
    }

    /** 2.5: the draft reader and the match plan at work, before anything else: the reason to buy. */
    private var demo: ReaderDemo? = null

    private fun showcase() {
        if (!DraftReader.supported()) return
        val card = Ui.card(this, 11)
        card.addView(Ui.heading(this, R.drawable.fk_draft, getString(R.string.reader_title)))
        card.addView(Ui.text(this, getString(R.string.sup_reader_plan), 14f))
        val stage = Ui.column(this, 11)
        card.addView(stage)
        content.addView(card.below(12))
        demo?.stop()
        demo = ReaderDemo(this, stage).also { it.load() }
    }

    /** 2.6: just bought, or never turned on: the draft reader, one tap away, before the rest. */
    private fun readerStart() {
        if (!DraftReader.supported() || DraftReader.wanted(this)) return
        val card = Ui.card(this, 11)
        card.addView(Ui.heading(this, R.drawable.fk_draft, getString(R.string.reader_title)))
        card.addView(Ui.text(this, getString(R.string.reader_page_body), 14f))
        card.addView(Ui.button(this, getString(R.string.reader_turn_on)) { DraftReader.turnOn(this, "supporter") })
        card.addView(Ui.text(this, getString(R.string.reader_how), 13f, Ui.MUTED))
        content.addView(card.below(12))
    }

    /** Every line of the table asked for. */
    private var allRows = false

    /** The free app beside the Supporter one (1.53), a line per difference. */
    private fun compare() {
        val card = Ui.card(this, 0)
        card.addView(Ui.heading(this, R.drawable.fk_supporter, getString(R.string.cmp_title)))
        val gold = 0x26FFC53D
        fun line(label: String, free: String, sup: String, head: Boolean = false) = card.addView(
            Ui.row(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                val pad = Ui.px(this@SupporterActivity, if (head) 6 else 9)
                addView(
                    Ui.text(this@SupporterActivity, label, if (head) 12f else 13.5f, if (head) Ui.MUTED else BattleUi.INK, bold = !head, lines = 2).apply {
                        setPadding(0, pad, Ui.px(this@SupporterActivity, 6), pad)
                    }.grow(1.25f),
                )
                addView(
                    Ui.text(this@SupporterActivity, free, if (head) 12f else 13f, Ui.MUTED, bold = head, lines = 2).apply {
                        gravity = Gravity.CENTER
                        setPadding(Ui.px(this@SupporterActivity, 4), pad, Ui.px(this@SupporterActivity, 4), pad)
                    }.grow(),
                )
                addView(
                    Ui.text(this@SupporterActivity, sup, if (head) 12f else 13.5f, Ui.GOLD, bold = true, lines = 2).apply {
                        gravity = Gravity.CENTER
                        setBackgroundColor(gold)
                        setPadding(Ui.px(this@SupporterActivity, 4), pad, Ui.px(this@SupporterActivity, 4), pad)
                    }.grow(),
                )
            },
        )
        line("", getString(R.string.cmp_free), getString(R.string.cmp_sup), head = true)
        val rows = listOf(
            Triple(getString(R.string.reader_title), "–", "✓"),
            Triple(getString(R.string.plan_title), "–", "✓"),
            Triple(getString(R.string.score_title), "–", "✓"),
            Triple(getString(R.string.record_title), "–", "✓"),
            Triple(getString(R.string.stuck_title), getString(R.string.stuck_cmp_free), getString(R.string.stuck_cmp_sup)),
            Triple(getString(R.string.pool_title), getString(R.string.pool_cmp_free), getString(R.string.pool_cmp_sup)),
            Triple(getString(R.string.cmp_ads), getString(R.string.cmp_ads_free), getString(R.string.cmp_ads_sup)),
            Triple(getString(R.string.cmp_games), getString(R.string.cmp_games_free), getString(R.string.cmp_games_sup)),
            Triple(getString(R.string.cmp_giveaway), getString(R.string.cmp_giveaway_free), getString(R.string.cmp_giveaway_sup)),
            Triple(getString(R.string.cmp_story), getString(R.string.cmp_story_free), getString(R.string.cmp_story_sup)),
            Triple(getString(R.string.cmp_friends), whole(Friends.MAX), whole(Friends.MAX_SUPPORTER)),
            Triple(getString(R.string.cmp_xp), "1×", "2×"),
            Triple(getString(R.string.card_title), getString(R.string.cmp_card_free), getString(R.string.cmp_card_sup, CardFinish.FOILS.size)),
            Triple(getString(R.string.lvl_title), getString(R.string.cmp_levels_free), getString(R.string.cmp_levels_sup)),
            Triple(getString(R.string.skin_title), whole(Skins.ALL.count { !it.supporter }), whole(Skins.ALL.size)),
            Triple(getString(R.string.look_icon), whole(AppIcons.ALL.count { !it.supporter }), whole(AppIcons.ALL.size)),
            Triple(getString(R.string.cmp_rings), getString(R.string.cmp_rings_free), getString(R.string.cmp_rings_sup, Rings.SUPPORTERS.size)),
            Triple(getString(R.string.cmp_profile), getString(R.string.cmp_profile_free), getString(R.string.cmp_profile_sup)),
        )
        fun add(some: List<Triple<String, String, String>>) = some.forEach { (label, free, sup) ->
            card.addView(Ui.line(this))
            line(label, free, sup)
        }
        // 2.5: the eight that matter most, the rest behind a tap: seventeen rows hid everything under them.
        val first = 9
        add(if (allRows) rows else rows.take(first))
        if (!allRows) {
            lateinit var more: View
            more = Ui.button(this, "${getString(R.string.widget_rewards_link)} (${whole(rows.size)})", gold = false) {
                allRows = true
                Stats.event(this, "app_sup_table")
                card.removeView(more)
                add(rows.drop(first))
                FeedView.gameType(this, card)
            }
            card.addView(more.below(12))
        }
        content.addView(card.below(12))
    }

    // ------------------------------------------------------------------- the bubble

    private fun hero() {
        val (frame, body) = Ui.hero(this, 0xFF7A4A12.toInt())
        body.gravity = Gravity.CENTER_HORIZONTAL
        frame.clipChildren = false
        stage = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        body.clipChildren = false
        body.clipToPadding = false
        body.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, if (active || welcome) 168 else 138)))
        val name = Me.last(this)?.name ?: getString(R.string.you)
        body.addView(Ui.text(this, name, 21f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        if (welcome) body.addView(Ui.text(this, getString(R.string.sup_welcome), 19f, 0xFFFFFFFF.toInt(), bold = true).apply { gravity = Gravity.CENTER })
        body.addView(Ui.text(this, getString(if (welcome) R.string.sup_welcome_body else if (active) R.string.ads_removed_sub else R.string.sup_try), 13f, 0xFFFFE9C2.toInt()).apply { gravity = Gravity.CENTER })
        content.addView(frame)
        dress()
    }

    /** The bubble on the stage, in the ring and theme picked. */
    private fun dress() {
        stage.removeAllViews()
        val view = Rings.preview(this, ring, Ui.px(this, 100), spin = true, theme = theme)
        stage.addView(view, FrameLayout.LayoutParams(view.minimumWidth, view.minimumHeight, Gravity.CENTER))
        view.scaleX = 0.86f
        view.scaleY = 0.86f
        view.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
    }

    private fun burst(style: String) {
        val side = Ui.px(this, 300)
        val fx = BubbleFx.preview(this, style, Ui.px(this, 60).toFloat())
        stage.addView(fx, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        fx.start { stage.removeView(fx) }
    }

    // ---------------------------------------------------------------------- to try on

    private fun group(title: Int, body: String?, fill: LinearLayout.() -> Unit) = content.addView(
        Ui.card(this, 10).apply {
            addView(Ui.text(this@SupporterActivity, getString(title), 17f, bold = true))
            if (body != null) addView(Ui.text(this@SupporterActivity, body, 13f, Ui.MUTED))
            fill()
        }.below(12),
    )

    private fun cell(worn: () -> Boolean, label: String, art: View, w: Int, onTap: () -> Unit): View = Ui.column(this, 5).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@SupporterActivity, w), LinearLayout.LayoutParams.WRAP_CONTENT)
        setPadding(Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8), Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8))
        isClickable = true
        isFocusable = true
        contentDescription = label
        setOnClickListener { onTap() }
        addView(art)
        val name = Ui.text(this@SupporterActivity, label, if (Ui.room(this@SupporterActivity) < 340) 10.5f else 12f, BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER }
        addView(name)
        val mark = { on: Boolean ->
            background = if (on) Ui.rounded(this@SupporterActivity, 0x33FFC53D, 14, 2, Ui.GOLD) else Ui.rounded(this@SupporterActivity, getColor(R.color.surface_2), 14, 2)
            // A new background brings its own padding.
            setPadding(Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8), Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8))
            isSelected = on
            name.setTextColor(if (on) Ui.GOLD else BattleUi.INK)
        }
        mark(worn())
        cells += worn to mark
    }

    private fun remark() = cells.forEach { (worn, mark) -> mark(worn()) }

    /** The player's own card in each foil (2.0). */
    private fun cards() {
        val tag = Account.tag(this).ifEmpty { return }
        val d = Rating.last(this, tag)?.takeIf { it.ready } ?: return
        group(R.string.card_finish, getString(R.string.sup_card)) {
            addView(
                Ui.strip(this@SupporterActivity, 10) {
                    for (f in CardFinish.FOILS) {
                        val small = PlayerCardView(this@SupporterActivity, compact = true).apply {
                            alive = true
                            show(this@SupporterActivity, d, f)
                            layoutParams = LinearLayout.LayoutParams(Ui.px(this@SupporterActivity, 96), Ui.px(this@SupporterActivity, 141))
                        }
                        addView(
                            cell({ active && Supporter.theme(this@SupporterActivity) == f.key }, getString(f.label), small, 110) {
                                if (active) {
                                    Supporter.setTheme(this@SupporterActivity, f.key)
                                    remark()
                                }
                                Stats.event(this@SupporterActivity, "app_card_finish", mapOf("finish" to f.key.ifEmpty { "gold" }, "supporter" to active, "from" to "supporter"))
                                PlayerCardActivity.open(this@SupporterActivity, tag, "supporter", f.key)
                            },
                        )
                    }
                },
            )
        }
    }

    /** The whole app in other colours (2.0): anyone's tap puts this page in them, a Supporter's keeps them. */
    private fun skins() {
        val on = Skins.current(this)
        group(R.string.skin_title, getString(R.string.sup_skins)) {
            addView(
                Ui.strip(this@SupporterActivity, 8) {
                    for (s in Skins.ALL) addView(
                        Skins.swatch(this@SupporterActivity, s, s.id == on.id, false) {
                            if (s.id == on.id) return@swatch
                            Stats.event(this@SupporterActivity, "app_skin", mapOf("skin" to s.id.ifEmpty { "blue" }, "locked" to !active, "from" to "supporter"))
                            if (Skins.canUse(this@SupporterActivity, s)) {
                                Skins.trying = null
                                Skins.set(this@SupporterActivity, s.id)
                            } else Skins.trying = s.id
                            at = (content.parent as ScrollView).scrollY
                            recreate()
                        },
                    )
                },
            )
        }
    }

    /** The icon on the home screen (2.0: seven for Supporters). */
    private fun icons() {
        var tried = ""
        group(R.string.look_icon, null) {
            addView(
                Ui.strip(this@SupporterActivity, 8) {
                    for (icon in AppIcons.ALL.filter { it.supporter }) addView(
                        cell(
                            { if (active) AppIcons.current(this@SupporterActivity).id == icon.id else tried == icon.id }, getString(icon.label),
                            android.widget.ImageView(this@SupporterActivity).apply {
                                setImageResource(icon.icon)
                                layoutParams = LinearLayout.LayoutParams(Ui.px(this@SupporterActivity, 60), Ui.px(this@SupporterActivity, 60))
                            },
                            86,
                        ) {
                            tried = icon.id
                            Stats.event(this@SupporterActivity, "app_icon", mapOf("icon" to icon.id, "locked" to !active, "from" to "supporter"))
                            if (active && AppIcons.set(this@SupporterActivity, icon.id)) {
                                android.widget.Toast.makeText(this@SupporterActivity, R.string.icon_changed, android.widget.Toast.LENGTH_LONG).show()
                                // The app shortcuts belong to the launcher entry: published again on the new one.
                                stage.postDelayed({ Shortcuts.publish(applicationContext) }, 1500)
                            }
                            remark()
                        },
                    )
                },
            )
        }
    }

    private fun rings() {
        val week = Pass.weekRing()
        group(R.string.sup_rings, getString(R.string.sup_rings_body, getString(week.name))) {
            addView(
                Ui.strip(this@SupporterActivity, 8) {
                    for (r in Rings.SUPPORTERS + listOf(week, Rings.PRISM, Rings.SUNRISE).distinct()) addView(
                        cell({ r.id == ring.id }, getString(r.name), Rings.preview(this@SupporterActivity, r, Ui.px(this@SupporterActivity, 48), spin = true), 92) {
                            ring = r
                            if (active) {
                                BubbleLook.setRing(this@SupporterActivity, r.id)
                                Stats.event(this@SupporterActivity, "app_ring_equip", mapOf("ring" to r.id, "from" to "supporter"))
                            }
                            dress()
                            remark()
                        },
                    )
                },
            )
            // 1.53: a new Supporter ring each month, and which one comes next.
            Rings.next()?.let { (r, day) ->
                val date = day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(AppLang.locale(AppLang.current(this@SupporterActivity))))
                addView(
                    Ui.row(this@SupporterActivity, 10).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(Rings.preview(this@SupporterActivity, r, Ui.px(this@SupporterActivity, 30), spin = true, locked = true))
                        addView(Ui.text(this@SupporterActivity, getString(R.string.ring_next, getString(r.name), date), 13.5f, Ui.MUTED).grow())
                    }.below(10),
                )
            }
        }
    }

    private fun themes() {
        group(R.string.sup_themes, null) {
            addView(
                Ui.row(this@SupporterActivity, 8).apply {
                    for (t in BubbleLook.THEMES.filter { it.supporter }) addView(
                        cell(
                            { t.id == theme?.id }, getString(t.label),
                            View(this@SupporterActivity).apply {
                                background = BubbleLook.badge(this@SupporterActivity, t)
                                layoutParams = LinearLayout.LayoutParams(Ui.px(this@SupporterActivity, 44), Ui.px(this@SupporterActivity, 44))
                            },
                            0,
                        ) {
                            theme = t
                            if (active) BubbleLook.setTheme(this@SupporterActivity, t.id)
                            dress()
                            remark()
                        }.grow(),
                    )
                },
            )
        }
    }

    private fun effects() {
        group(R.string.fx_title, getString(R.string.fx_body)) {
            // 1.53: seven effects, four to a row.
            for (line in BubbleFx.STYLES.chunked(4)) addView(
                Ui.row(this@SupporterActivity, 8).apply {
                    for ((id, label) in line) addView(
                        cell({ active && BubbleLook.fxStyle(this@SupporterActivity) == id }, getString(label), BubbleFx.sample(this@SupporterActivity, id), 0) {
                            if (active) {
                                BubbleLook.setFxStyle(this@SupporterActivity, id)
                                BubbleLook.setWinFx(this@SupporterActivity, true)
                                Stats.event(this@SupporterActivity, "app_fx_style", mapOf("style" to id))
                                remark()
                            }
                            (content.parent as ScrollView).smoothScrollTo(0, 0)
                            stage.postDelayed({ if (!isFinishing && !isDestroyed) burst(id) }, 280)
                        }.grow(),
                    )
                    // The last row keeps the same widths.
                    repeat(4 - line.size) { addView(View(this@SupporterActivity).grow()) }
                },
            )
        }
    }

    /** Everything that is not worn. */
    private fun rest() {
        group(if (active) R.string.sup_all_yours else R.string.sup_more, null) {
            val rows = listOf(
                // 2.4: the draft reader, first because it is the one that plays for you.
                R.drawable.fk_draft to R.string.sup_reader,
                R.drawable.fk_eyes to R.string.record_title,
                R.drawable.fk_up to R.string.sup_plan,
                R.drawable.fk_shield to R.string.sup_no_ads,
                // 1.53 (owner 2026-12-14).
                R.drawable.fk_battles to R.string.sup_kept,
                R.drawable.fk_podium to R.string.sup_records,
                R.drawable.fk_calendar to R.string.sup_year,
                R.drawable.fk_daily to R.string.sup_month,
                R.drawable.fk_gift to R.string.sup_giveaway,
                // 2.0.
                R.drawable.ic_brawlers to R.string.sup_card,
                R.drawable.fk_design to R.string.sup_skins,
                R.drawable.fk_club to R.string.sup_friends_see,
                R.drawable.fk_player to R.string.sup_profile,
                R.drawable.fk_eyes to R.string.sup_views,
                R.drawable.fk_up to R.string.sup_xp,
                R.drawable.fk_calendar to R.string.sup_seasons,
                R.drawable.fk_skins to R.string.sup_icons,
                R.drawable.pin_goat to R.string.sup_reactions,
            )
            // 1.53: the table above already has ads, games, giveaway, stories and XP.
            val inTable = setOf(R.string.sup_no_ads, R.string.sup_kept, R.string.sup_giveaway, R.string.sup_year, R.string.sup_month, R.string.sup_xp, R.string.sup_card, R.string.sup_skins, R.string.record_title)
            for ((icon, text) in rows.filter { active || it.second !in inTable }) addView(
                Ui.row(this@SupporterActivity, 11).apply {
                    addView(Ui.icon(this@SupporterActivity, icon, 28))
                    // 2.5: the reader can be seen at work before buying.
                    if (text == R.string.sup_reader) {
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { ReaderActivity.open(this@SupporterActivity, "supporter") }
                    }
                    addView(Ui.text(this@SupporterActivity, if (text == R.string.sup_friends_see) getString(text, Friends.MAX_SUPPORTER) else getString(text), 14f).grow())
                    if (text == R.string.sup_reader) addView(Ui.icon(this@SupporterActivity, R.drawable.ic_next, 20))
                },
            )
        }
    }

    private fun paintFooter() {
        footer.removeAllViews()
        footer.visibility = if (active) View.GONE else View.VISIBLE
        if (active) return
        val price = Ads.price()
        // 2.5 (owner 2026-12-21): 6 of 9 who tapped Buy closed Google's sheet, so the
        // three best reasons sit right above the button, in the moment of deciding.
        footer.addView(Ui.text(this, getString(R.string.sup_footer_perks), 13f, Ui.GOLD, bold = true).apply { gravity = Gravity.CENTER })
        footer.addView(
            Ui.button(this, if (price != null) getString(R.string.sup_buy, price) else getString(R.string.ads_offer_buy)) {
                Stats.event(this, "app_offer_buy", mapOf("from" to from, "page" to true))
                Ads.buy(this)
            },
        )
        footer.addView(Ui.text(this, getString(R.string.sup_once) + " " + getString(R.string.sup_any_phone), 12f, Ui.MUTED).apply { gravity = Gravity.CENTER })
    }
}
