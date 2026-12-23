package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * Weekly Outdraft's page (2.2, Weekly): the player's points and place, the
 * five maps of the week, and the friends who drafted them too. A map opens
 * its draft (OutdraftActivity), a friend what they picked.
 */
class WeeklyActivity : AppCompatActivity() {

    companion object {
        private const val FROM = "from"
        /** Back to the page when it is already open under this one: the week and the free draft lead to each other. */
        fun open(context: Context, from: String) = context.startActivity(
            Intent(context, WeeklyActivity::class.java).putExtra(FROM, from).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private lateinit var page: Page
    private var board: Weekly.Board? = null
    private var top: View? = null
    private var failed = false
    private var loading = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Account.tag(this).isEmpty()) {
            finish()
            return
        }
        page = Page(this, getString(R.string.wk_title), Triple(R.drawable.ic_share, getString(R.string.roast_share)) { share() })
        Stats.event(this, "app_weekly_open", mapOf("from" to (intent.getStringExtra(FROM) ?: "")))
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        val first = page.content.childCount == 0
        paint()
        if (first) Ui.enter(page.content)
        load()
    }

    private fun load() {
        if (loading) return
        loading = true
        val app = applicationContext
        Thread {
            val got = Weekly.board(app) ?: runCatching { Weekly.fetch(app) }.getOrNull()
            // The maps first: the points may take longer, or the phone may be offline.
            runOnUiThread { if (!isFinishing && !isDestroyed && board == null) paint(failed = got == null) }
            val scores = got != null && runCatching { Weekly.sync(app) }.getOrDefault(false)
            runOnUiThread {
                loading = false
                if (!isFinishing && !isDestroyed && scores) paint()
            }
        }.start()
    }

    private fun paint(failed: Boolean = this.failed) {
        this.failed = failed
        board = Weekly.board(this)
        val content = page.content
        val y = page.scroll.scrollY
        content.removeAllViews()
        val b = board
        if (b == null) {
            if (failed) content.addView(
                Ui.card(this).apply {
                    addView(Ui.text(this@WeeklyActivity, getString(R.string.panel_retry), 15f).apply { gravity = Gravity.CENTER })
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        paint(failed = false)
                        load()
                    }
                }.below(4),
            ) else content.addView(Ui.skeleton(this, listOf(190, 86, 86, 86, 86, 86)).below(4))
            FeedView.gameType(this, content)
            return
        }
        val drafts = Weekly.drafts(this, b.week)
        val scores = Weekly.last(this, b.week)
        content.addView(hero(b, drafts, scores).also { top = it })
        content.addView(Ui.text(this, getString(R.string.wk_sub), 14f, Ui.MUTED).apply { gravity = Gravity.CENTER }.below(12))
        for (i in 0 until Weekly.MAPS) content.addView(map(b, i, drafts[i]).below(if (i == 0) 14 else 8))
        friends(content, b, drafts, scores)
        content.addView(free().below(16))
        content.addView(Ui.text(this, getString(R.string.wk_sent), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }.below(14))
        FeedView.gameType(this, content)
        page.scroll.post { page.scroll.scrollTo(0, y) }
    }

    /** The points so far, the place once all five are drafted, and how long the week still runs. */
    private fun hero(b: Weekly.Board, drafts: Map<Int, Weekly.Draft>, scores: Weekly.Scores?): View {
        val (frame, body) = Ui.hero(this, 0xFF5B2AA8.toInt())
        body.gravity = Gravity.CENTER_HORIZONTAL
        val total = drafts.values.sumOf { it.points }
        val left = Weekly.MAPS - drafts.size
        val number = Ui.text(this, "", 52f, Ui.GOLD, bold = true, lines = 1).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        body.addView(number)
        Ui.countTo(number, "weekly_${b.week}", total.toDouble()) { BattleUi.whole(this, it.toInt()) }
        body.addView(Ui.text(this, getString(R.string.wk_points), 15f, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        // Five steps, filled by the points of each map.
        body.addView(
            Ui.row(this, 6).apply {
                for (i in 0 until Weekly.MAPS) addView(steps(drafts[i]), LinearLayout.LayoutParams(0, Ui.px(this@WeeklyActivity, 12), 1f))
            }.below(4),
        )
        body.addView(
            Ui.row(this, 8).apply {
                addView(
                    if (left > 0) BattleUi.tile(this@WeeklyActivity, R.drawable.fk_map, BattleUi.whole(this@WeeklyActivity, left), getString(R.string.wk_left)).grow()
                    else BattleUi.tile(
                        this@WeeklyActivity, R.drawable.fk_podium,
                        if (scores != null && scores.place > 0) "#${BattleUi.whole(this@WeeklyActivity, scores.place)}" else "–",
                        if (scores != null && scores.of > 0) getString(R.string.wk_of, BattleUi.whole(this@WeeklyActivity, scores.of)) else getString(R.string.wk_place), Ui.GOLD,
                    ).grow(),
                )
                addView(BattleUi.tile(this@WeeklyActivity, R.drawable.ic_trophy, BattleUi.whole(this@WeeklyActivity, maxOf(Weekly.best(this@WeeklyActivity), total)), getString(R.string.wk_best)).grow())
                addView(BattleUi.tile(this@WeeklyActivity, R.drawable.fk_clock, Giveaway.until(this@WeeklyActivity, b.next), getString(R.string.wk_new_maps)).grow())
            }.below(6),
        )
        return frame
    }

    private fun steps(d: Weekly.Draft?): View = View(this).apply {
        background = Ui.rounded(this@WeeklyActivity, if (d == null) 0x40000000 else WeeklyUi.color(d.points), 6, 2)
    }

    /** One map: its picture, how the draft went, or the way into it. */
    private fun map(b: Weekly.Board, i: Int, d: Weekly.Draft?): View {
        val m = b.data.boards[i]
        val mode = b.data.modes[m.mode]
        val started = d == null && Weekly.openMap(this, b.week) == i
        return Ui.row(this, 11).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(BattleUi.mix(mode?.color ?: 0xFF3550B8.toInt(), 0xFF141F52.toInt(), 0.42f), 0xFF141F52.toInt()),
            ).apply {
                cornerRadius = Ui.px(this@WeeklyActivity, 18).toFloat()
                setStroke(Ui.px(this@WeeklyActivity, 2), if (started) Ui.GOLD else Ui.OUTLINE)
            }
            val p = Ui.px(this@WeeklyActivity, 10)
            setPadding(p, p, p, p)
            minimumHeight = Ui.px(this@WeeklyActivity, 84)
            addView(WeeklyUi.picture(this@WeeklyActivity, m.picture, 62))
            addView(
                Ui.column(this@WeeklyActivity, 4).apply {
                    addView(Ui.text(this@WeeklyActivity, m.name, 17f, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                    if (d == null) addView(
                        Ui.row(this@WeeklyActivity, 6).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            val icon = Ui.image(this@WeeklyActivity, 20, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                            addView(icon)
                            Ui.load(this@WeeklyActivity, icon, mode?.icon)
                            addView(Ui.text(this@WeeklyActivity, mode?.name ?: "", 13f, 0xFFE4EAFF.toInt(), lines = 1).grow())
                        },
                    ) else addView(WeeklyUi.faces(this@WeeklyActivity, b, d.picks, 32))
                }.grow(),
            )
            if (d != null) addView(WeeklyUi.points(this@WeeklyActivity, d.points))
            else addView(BattleUi.pill(this@WeeklyActivity, getString(if (started) R.string.wk_continue else R.string.wk_go), Ui.GOLD, getColor(R.color.brand_ink)).apply {
                textSize = 14f
                minHeight = Ui.px(this@WeeklyActivity, 36)
            })
            if (d == null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { OutdraftActivity.weekly(this@WeeklyActivity, i) }
            }
        }
    }

    // ----------------------------------------------------------------- the friends

    private fun friends(content: LinearLayout, b: Weekly.Board, drafts: Map<Int, Weekly.Draft>, scores: Weekly.Scores?) {
        val rows = Friends.ladder(this).mapNotNull { r ->
            val s = if (r.you) Weekly.Score((0 until Weekly.MAPS).map { drafts[it] }) else scores?.by?.get(r.data.tag) ?: return@mapNotNull null
            r to s
        }.sortedByDescending { it.second.total }
        content.addView(Ui.heading(this, R.drawable.fk_podium, getString(R.string.wk_friends)).below(18))
        if (rows.count { !it.first.you } == 0) {
            val none = Friends.tags(this).isEmpty()
            content.addView(
                Ui.card(this, 10).apply {
                    addView(Ui.text(this@WeeklyActivity, getString(if (none) R.string.wk_add_friends else R.string.wk_nobody), 14.5f).apply { gravity = Gravity.CENTER })
                    if (none) addView(Ui.button(this@WeeklyActivity, getString(R.string.welcome_friend_title)) {
                        startActivity(Intent(this@WeeklyActivity, MainActivity::class.java).setAction(Feed.ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }) else addView(Ui.button(this@WeeklyActivity, getString(R.string.roast_share), gold = false) { share() })
                }.below(6),
            )
            return
        }
        content.addView(
            Ui.card(this, 2).apply {
                for ((i, row) in rows.withIndex()) {
                    if (i > 0) addView(Ui.line(this@WeeklyActivity))
                    addView(friend(i, row.first, row.second, b, drafts))
                }
            }.below(6),
        )
    }

    private fun friend(i: Int, r: Friends.Row, s: Weekly.Score, b: Weekly.Board, drafts: Map<Int, Weekly.Draft>): View = Ui.row(this, 10).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = Ui.px(this@WeeklyActivity, 58)
        setPaddingRelative(Ui.px(this@WeeklyActivity, 4), Ui.px(this@WeeklyActivity, 4), Ui.px(this@WeeklyActivity, 8), Ui.px(this@WeeklyActivity, 4))
        if (r.you) background = Ui.rounded(this@WeeklyActivity, 0x33FFC53D, 12, 0)
        if (i == 0 && s.done > 0) addView(Ui.icon(this@WeeklyActivity, R.drawable.fk_crown, 24))
        else addView(
            Ui.text(this@WeeklyActivity, BattleUi.whole(this@WeeklyActivity, i + 1), 15f, Ui.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(Ui.px(this@WeeklyActivity, 24), LinearLayout.LayoutParams.WRAP_CONTENT)
            },
        )
        addView(Rings.portrait(this@WeeklyActivity, r.data.iconUrl, if (r.you) Rings.own(this@WeeklyActivity) else Rings.shown(r.data.supporter, r.data.ring), 40, 12))
        addView(
            Ui.column(this@WeeklyActivity, 6).apply {
                addView(Ui.text(this@WeeklyActivity, if (r.you) getString(R.string.you) else r.data.name, 15f, if (r.you || r.data.supporter) Ui.GOLD else BattleUi.INK, bold = true, lines = 1))
                addView(
                    Ui.row(this@WeeklyActivity, 4).apply {
                        for (d in s.drafts) addView(steps(d), LinearLayout.LayoutParams(0, Ui.px(this@WeeklyActivity, 9), 1f))
                    },
                )
            }.grow(),
        )
        addView(
            Ui.text(this@WeeklyActivity, BattleUi.whole(this@WeeklyActivity, s.total), 18f, if (i == 0 && s.done > 0) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(Ui.px(this@WeeklyActivity, 64), LinearLayout.LayoutParams.WRAP_CONTENT)
            },
        )
        if (!r.you) {
            isClickable = true
            isFocusable = true
            setOnClickListener { compare(r, s, b, drafts) }
        }
    }

    /** A friend's week beside the player's, map by map. Their picks only where the player has drafted too. */
    private fun compare(r: Friends.Row, s: Weekly.Score, b: Weekly.Board, drafts: Map<Int, Weekly.Draft>) {
        Stats.event(this, "app_weekly_friend")
        val card = Ui.card(this, 10)
        card.addView(
            Ui.row(this, 10).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Rings.portrait(this@WeeklyActivity, r.data.iconUrl, Rings.shown(r.data.supporter, r.data.ring), 46, 13))
                addView(Ui.text(this@WeeklyActivity, r.data.name, 20f, bold = true, lines = 1).grow())
                addView(Ui.text(this@WeeklyActivity, BattleUi.whole(this@WeeklyActivity, s.total), 24f, Ui.GOLD, bold = true, lines = 1))
            },
        )
        for ((i, theirs) in s.drafts.withIndex()) {
            val own = drafts[i]
            card.addView(Ui.line(this))
            card.addView(
                Ui.column(this, 6).apply {
                    addView(Ui.text(this@WeeklyActivity, b.data.boards[i].name, 14f, Ui.MUTED, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                    when {
                        theirs == null -> addView(Ui.text(this@WeeklyActivity, getString(R.string.wk_not_yet), 13.5f, Ui.MUTED))
                        own == null -> addView(Ui.text(this@WeeklyActivity, getString(R.string.wk_locked), 13.5f, Ui.GOLD))
                        else -> {
                            addView(side(b, r.data.name, theirs, theirs.points >= own.points))
                            addView(side(b, getString(R.string.you), own, own.points >= theirs.points))
                        }
                    }
                },
            )
        }
        lateinit var dialog: AlertDialog
        card.addView(Ui.button(this, getString(R.string.news_ok), gold = false) { dialog.dismiss() }.below(6))
        FeedView.gameType(this, card)
        dialog = AlertDialog.Builder(this).setView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(card)
        }).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
    }

    private fun side(b: Weekly.Board, name: String, d: Weekly.Draft, ahead: Boolean): View = Ui.row(this, 8).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(Ui.text(this@WeeklyActivity, name, 14f, if (ahead) BattleUi.INK else Ui.MUTED, bold = ahead, lines = 1).grow())
        addView(WeeklyUi.faces(this@WeeklyActivity, b, d.picks, 34).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT) })
        addView(
            Ui.text(this@WeeklyActivity, BattleUi.whole(this@WeeklyActivity, d.points), 16f, if (ahead) Ui.GOLD else Ui.MUTED, bold = true, lines = 1).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(Ui.px(this@WeeklyActivity, 46), LinearLayout.LayoutParams.WRAP_CONTENT)
            },
        )
    }

    /** The draft without a count, as often as one likes. */
    private fun free(): View = Ui.row(this, 12).apply {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.card_surface)
        val p = Ui.px(this@WeeklyActivity, 12)
        setPadding(p, p, p, p)
        addView(Ui.iconTile(this@WeeklyActivity, R.drawable.fk_draft, 44, 0xFFB0324A.toInt()))
        addView(
            Ui.column(this@WeeklyActivity, 1).apply {
                addView(Ui.text(this@WeeklyActivity, getString(R.string.od_title), 16f, bold = true, lines = 1))
                addView(Ui.text(this@WeeklyActivity, getString(R.string.wk_free), 13f, Ui.MUTED, lines = 2))
            }.grow(),
        )
        addView(Ui.icon(this@WeeklyActivity, R.drawable.ic_next, 18))
        isClickable = true
        isFocusable = true
        setOnClickListener { OutdraftActivity.open(this@WeeklyActivity, "weekly") }
    }

    private fun share() {
        val card = top ?: return
        val b = board ?: return
        Stats.event(this, "app_weekly_share")
        ViewShot.share(this, card, "weekly-outdraft", getString(R.string.wk_share_text, BattleUi.whole(this, Weekly.drafts(this, b.week).values.sumOf { it.points })))
    }
}

/** What the week looks like on other pages, and the pieces they share. */
internal object WeeklyUi {

    /** Green for a draft that was won, yellow for a close one, red for the rest. */
    fun color(points: Int): Int = when {
        points > 500 -> Ui.VICTORY
        points >= 430 -> Ui.GOLD
        else -> 0xFFFF7A5C.toInt()
    }

    fun points(activity: Activity, points: Int): View = Ui.text(activity, BattleUi.whole(activity, points), 24f, color(points), bold = true, lines = 1).apply {
        gravity = Gravity.END
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        setPaddingRelative(0, 0, Ui.px(activity, 4), 0)
    }

    fun faces(activity: Activity, b: Weekly.Board, ids: List<Int>, size: Int): LinearLayout = Ui.row(activity, 5).apply {
        for (id in ids) addView(face(activity, b.data.brawlers[id], size))
    }

    fun face(activity: Activity, b: Brawlers.One?, size: Int, rim: Int = Ui.OUTLINE): FrameLayout = FrameLayout(activity).apply {
        val radius = (size * 0.24f).toInt()
        contentDescription = b?.name
        layoutParams = LinearLayout.LayoutParams(Ui.px(activity, size), Ui.px(activity, size))
        background = Ui.rounded(activity, activity.getColor(R.color.surface_3), radius, 2, rim)
        val edge = Ui.px(activity, 2)
        setPadding(edge, edge, edge, edge)
        addView(
            ImageView(activity).apply {
                background = Ui.rounded(activity, activity.getColor(R.color.surface_3), radius - 2, 0)
                clipToOutline = true
                scaleType = ImageView.ScaleType.CENTER_CROP
                Ui.load(activity, this, b?.icon)
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
    }

    /** A map's picture, cut square. */
    fun picture(activity: Activity, url: String?, size: Int): View = Ui.image(activity, size, 14).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        foreground = GradientDrawable().apply {
            setColor(0)
            cornerRadius = Ui.px(activity, 14).toFloat()
            setStroke(Ui.px(activity, 2), Ui.OUTLINE)
        }
        Ui.load(activity, this, url)
    }

    /** How the week stands, in a line: the maps left, or the points. */
    fun line(context: Context): String {
        val week = Weekly.board(context)?.week 
            // The first sentence: the tile has no room for the second.
            ?: return context.getString(R.string.wk_sub).split(Regex("(?<=[.。])")).first()
        val drafts = Weekly.drafts(context, week)
        return if (drafts.size < Weekly.MAPS) "${context.getString(R.string.wk_left)}: ${BattleUi.whole(context, Weekly.MAPS - drafts.size)}"
        else "${context.getString(R.string.wk_points)}: ${BattleUi.whole(context, drafts.values.sumOf { it.points })}"
    }

    fun done(context: Context): Boolean = Weekly.board(context)?.let { Weekly.drafts(context, it.week).size >= Weekly.MAPS } ?: false

    /** On the free draft's page: the way to the week. Null without a tag, as the points belong to one. */
    fun card(activity: Activity): View? {
        if (Account.tag(activity).isEmpty()) return null
        return Ui.row(activity, 12).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7A3BD6.toInt(), 0xFF34197A.toInt())).apply {
                cornerRadius = Ui.px(activity, 18).toFloat()
                setStroke(Ui.px(activity, 2), if (done(activity)) Ui.OUTLINE else Ui.GOLD)
            }
            val p = Ui.px(activity, 12)
            setPadding(p, p, p, p)
            addView(Ui.iconTile(activity, R.drawable.fk_podium, 46, 0xFF4A1F9E.toInt()))
            addView(
                Ui.column(activity, 1).apply {
                    addView(Ui.text(activity, activity.getString(R.string.wk_title), 17f, bold = true, lines = 1))
                    addView(Ui.text(activity, line(activity), 13.5f, 0xFFE9DFFF.toInt(), lines = 2))
                }.grow(),
            )
            addView(Ui.icon(activity, R.drawable.ic_next, 20))
            isClickable = true
            isFocusable = true
            setOnClickListener { WeeklyActivity.open(activity, "outdraft") }
        }
    }
}
