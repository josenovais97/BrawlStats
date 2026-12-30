package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.grow
import kotlin.math.roundToInt

/**
 * The draft reader's own page (2.5): what it does on a sample draft, its
 * switches, and the drafts it read with how they ended. Until now it only
 * existed inside the bubble, where few people ever saw it.
 */
class ReaderActivity : AppCompatActivity() {

    companion object {
        private const val FROM = "from"
        private const val SHOWN = 12
        /** Games on each side before "with a best pick" says anything. */
        private const val ENOUGH = 5
        /** The drafts the score is of. */
        private const val LATEST = 10
        private const val GOOD = 80
        /** The page's own card: reading, or not. */
        private val ON = 0xFF1B7A4B.toInt()
        private val OFF = 0xFF5B2C9A.toInt()

        fun open(context: Context, from: String) = context.startActivity(Intent(context, ReaderActivity::class.java).putExtra(FROM, from))
    }

    private lateinit var page: Page
    private lateinit var stage: LinearLayout
    private lateinit var demo: ReaderDemo

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Skins.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, getString(R.string.reader_title))
        if (savedInstanceState == null) Stats.event(this, "app_reader_page", mapOf("from" to (intent.getStringExtra(FROM) ?: ""), "allowed" to DraftReader.allowed(this)))
        stage = Ui.card(this, 12)
        demo = ReaderDemo(this, stage)
        demo.load()
    }

    override fun onResume() {
        super.onResume()
        paint()
        demo.play()
    }

    override fun onPause() {
        demo.stop()
        super.onPause()
    }

    /** The two halves of the page for a Supporter: the reader itself, and the drafts it read. */
    private var onDrafts = false

    private fun paint() {
        val box = page.content
        box.removeAllViews()
        if (!DraftReader.supported() || !DraftReader.allowed(this)) {
            offer(box)
        } else {
            tabs(box)
            if (onDrafts) drafts(box) else reader(box)
        }
        FeedView.gameType(this, box)
    }

    private fun tabs(box: LinearLayout) = box.addView(
        Ui.row(this).apply {
            background = Ui.rounded(context, Ui.TRACK, 14)
            val p = Ui.px(context, 4)
            setPadding(p, p, p, p)
            for ((v, label) in listOf(false to R.string.reader_title, true to R.string.reader_drafts)) addView(
                Ui.text(context, getString(label), 15f, if (onDrafts == v) getColor(R.color.brand_ink) else BattleUi.INK, bold = true, lines = 1).apply {
                    gravity = Gravity.CENTER
                    minHeight = Ui.px(context, 40)
                    if (onDrafts == v) background = Ui.rounded(context, Ui.GOLD, 11, 0)
                    isSelected = onDrafts == v
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (onDrafts != v) {
                            onDrafts = v
                            page.scroll.scrollTo(0, 0)
                            paint()
                        }
                    }
                }.grow(),
            )
        }, gap(8),
    )

    private fun hero(box: LinearLayout, color: Int, title: String, body: String, below: Int) {
        val (frame, column) = Ui.hero(this, color)
        column.minimumHeight = Ui.px(this, 132)
        column.gravity = Gravity.CENTER_VERTICAL
        column.addView(Ui.text(this, title, 22f, bold = true))
        column.addView(Ui.text(this, body, 14f, 0xFFE4EAFF.toInt()))
        Ui.heroArt(this, frame, SeasonData.last(this, SeasonPages.NOW)?.hero, 150)
        box.addView(frame, gap(below))
    }

    /** Not a Supporter, or a phone too old for it: what it does, at work, and the way to it. */
    private fun offer(box: LinearLayout) {
        val can = DraftReader.supported()
        hero(box, OFF, getString(R.string.reader_title), getString(if (can) R.string.reader_page_body else R.string.reader_old_android), 8)
        if (can) box.addView(Ui.button(this, getString(R.string.reader_get)) { SupporterActivity.open(this, "reader_page") }, gap(12))
        box.addView(stage, gap(14))
        if (can) box.addView(
            flat {
                addView(plainRow(R.drawable.fk_draft, getString(R.string.reader_strip), getString(R.string.reader_strip_body), null))
                addView(plainRow(R.drawable.fk_player, getString(R.string.reader_own), getString(R.string.reader_own_body), null))
                addView(plainRow(R.drawable.fk_eyes, getString(R.string.record_title), getString(R.string.record_body), null))
            }, gap(12),
        )
    }

    private fun reader(box: LinearLayout) {
        val live = DraftReader.live && BubbleService.running
        hero(
            box, if (live) ON else OFF,
            getString(if (live) R.string.reader_is_on else R.string.reader_is_off),
            getString(if (live) R.string.reader_is_on_body else R.string.reader_page_body), 12,
        )
        box.addView(Ui.button(this, getString(if (live) R.string.play_button else R.string.reader_turn_on)) { DraftReader.turnOn(this, "page") }, gap(12))
        if (live || DraftReader.wanted(this)) box.addView(
            Ui.button(this, getString(R.string.reader_turn_off), gold = false) {
                DraftReader.turnOff(this)
                // The bubble's service does it, a moment later.
                box.postDelayed({ if (!isFinishing) paint() }, 500)
            }, gap(8),
        )
        if (!live) box.addView(Ui.text(this, getString(R.string.reader_asks), 13f, Ui.MUTED).apply { gravity = Gravity.CENTER }, gap(8))

        val recording = DraftReader.recordingNow
        box.addView(
            homeGrid(
                listOf(
                    HomeTile(getString(R.string.record_title), getString(if (recording) R.string.record_stop else R.string.record_start), R.drawable.fk_eyes, 0xFFA3303F.toInt(), lit = recording) {
                        DraftReader.record(this, "page")
                        // Stopping is done by the bubble's service, a moment later.
                        box.postDelayed({ if (!isFinishing) paint() }, 800)
                    },
                    HomeTile(getString(R.string.bar_title), "${getString(R.string.season_page_rank)}, ${getString(R.string.day_today)}, ${getString(R.string.kd)}", R.drawable.fk_podium, 0xFF1C6A8A.toInt()) {
                        BarActivity.open(this, "reader")
                    },
                ),
            ), gap(16),
        )
        box.addView(
            flat {
                addView(switchRow(R.drawable.fk_draft, getString(R.string.reader_strip), getString(R.string.reader_strip_body), DraftReader.strip(this@ReaderActivity)) { DraftReader.setStrip(this@ReaderActivity, it) })
                addView(Ui.line(context))
                addView(switchRow(R.drawable.fk_player, getString(R.string.reader_own), getString(R.string.reader_own_body), DraftReader.ownOnly(this@ReaderActivity)) { DraftReader.setOwnOnly(this@ReaderActivity, it) })
            }, gap(12),
        )
        ranks(box)
        // What it looks like, until they have seen it on a draft of their own.
        if (DraftLog.all(this).isEmpty()) box.addView(stage, gap(12))
    }

    /** A card whose rows bring their own room. */
    private fun flat(fill: LinearLayout.() -> Unit) = Ui.card(this, 0).apply {
        setPadding(0, 0, 0, 0)
        fill()
    }

    /** Whose matches the picks and bans come from. */
    private fun ranks(box: LinearLayout) {
        val now = DraftReader.rank(this)
        val chosen = DraftReader.chosenRank(this)
        val named = MapGuide.last(this, now)?.ranks.orEmpty()
        fun name(slug: String) = named[slug]?.name?.takeIf { it.isNotEmpty() } ?: slug.replaceFirstChar { it.uppercase() }
        fun choose(slug: String?) {
            DraftReader.chooseRank(this, slug, "page")
            paint()
        }
        box.addView(
            Ui.card(this, 10).apply {
                addView(Ui.heading(context, R.drawable.fk_podium, getString(R.string.season_page_rank)))
                addView(Ui.text(context, getString(R.string.reader_rank_body), 13f, Ui.MUTED))
                addView(
                    Ui.strip(context, 8) {
                        addView(Ui.chip(context, DraftReader.ownRank(context)?.let { "${getString(R.string.widget_rank_name)}: ${name(it)}" } ?: getString(R.string.widget_rank_name), chosen == null) { choose(null) })
                        for (slug in MapGuide.RANKS) addView(Ui.chip(context, name(slug), slug == chosen) { choose(slug) })
                    },
                )
            }, gap(10),
        )
    }

    private fun gap(dp: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.px(this@ReaderActivity, dp) }

    // ---------------------------------------------------------------- the drafts read

    private fun drafts(box: LinearLayout) {
        val rows = DraftLog.all(this)
        if (rows.isEmpty()) {
            box.addView(flat { addView(plainRow(R.drawable.fk_draft, getString(R.string.reader_drafts), getString(R.string.reader_drafts_none), null)) }, gap(12))
            return
        }
        val battles = Tally.battles(this, Account.tag(this))
        val ended = rows.map { it to DraftLog.won(it, battles) }
        // 2.7: the last time they played, in two lines.
        val all = Brawlers.all(this).associateBy { it.id }
        val guide = MapGuide.last(this, DraftReader.rank(this))
        scores(box, ended, guide)
        val last = DraftLog.recapLines(this, DraftLog.recap(DraftLog.latest(rows), battles))
        if (last.isNotEmpty()) box.addView(
            Ui.card(this, 6).apply {
                addView(Ui.caption(context, getString(R.string.recap_last)))
                for ((i, l) in last.withIndex()) addView(Ui.text(context, l, 15f, if (i == 0) BattleUi.INK else BattleUi.WIN, bold = true))
            }, gap(10),
        )
        // Only with enough games on both sides does this say anything.
        val with = ended.filter { it.first.followed == true && it.second != null }
        val without = ended.filter { it.first.followed == false && it.second != null }
        if (with.size >= ENOUGH && without.size >= ENOUGH) box.addView(
            Ui.row(this, 10).apply {
                fun share(l: List<Pair<DraftLog.Row, Boolean?>>) = BattleUi.percent(this@ReaderActivity, l.count { it.second == true } / l.size.toDouble())
                addView(Ui.tile(this@ReaderActivity, share(with), getString(R.string.reader_with), BattleUi.WIN).grow())
                addView(Ui.tile(this@ReaderActivity, share(without), getString(R.string.reader_without)).grow())
            }, gap(10),
        )
        for ((r, won) in ended.take(SHOWN)) box.addView(
            Ui.card(this, 8).apply {
                // Won or lost at a glance, on the card's edge.
                if (won != null) background = Ui.rounded(context, if (won) 0xFF1C3F4E.toInt() else 0xFF3A2650.toInt(), 18, 2, if (won) BattleUi.WIN else BattleUi.LOSE)
                addView(
                    Ui.row(this@ReaderActivity, 8).apply {
                        addView(Ui.text(this@ReaderActivity, guide?.map(r.map)?.name ?: r.map, 15f, bold = true, lines = 1).grow())
                        if (won != null) addView(Ui.text(this@ReaderActivity, getString(if (won) R.string.reader_won else R.string.reader_lost), 13.5f, if (won) BattleUi.WIN else 0xFFFF8797.toInt(), bold = true))
                        addView(Ui.text(this@ReaderActivity, "${(r.chance * 100).roundToInt()}%", 15f, if (r.chance >= 0.5) BattleUi.WIN else 0xFFFF8797.toInt(), bold = true))
                    },
                )
                addView(
                    Ui.row(this@ReaderActivity, 4).apply {
                        fun side(ids: List<Int>) = ids.forEach { id ->
                            addView(Ui.image(this@ReaderActivity, 34, 8).apply {
                                background = Ui.rounded(this@ReaderActivity, getColor(R.color.surface_3), 8, 2, if (id == r.mine) Ui.GOLD else Ui.OUTLINE)
                                contentDescription = all[id]?.name
                                Ui.load(this@ReaderActivity, this, all[id]?.icon)
                            })
                        }
                        side(r.team)
                        addView(Ui.text(this@ReaderActivity, "vs", 12f, Ui.MUTED).apply { gravity = Gravity.CENTER }.grow())
                        side(r.foes)
                    },
                )
                r.score?.let { addView(Ui.text(this@ReaderActivity, getString(R.string.score_pick, it), 13f, if (it >= GOOD) BattleUi.WIN else Ui.MUTED, bold = true)) }
            }, gap(10),
        )
    }

    /** The draft score: how good the picks were, where the matches are lost, and the maps drafted worst. */
    private fun scores(box: LinearLayout, ended: List<Pair<DraftLog.Row, Boolean?>>, guide: MapGuide.Data?) {
        val scored = ended.filter { it.first.score != null }
        if (scored.size < 3) return
        fun mean(l: List<Pair<DraftLog.Row, Boolean?>>) = l.sumOf { it.first.score!! } / l.size.toDouble()
        val now = mean(scored.take(LATEST)).roundToInt()
        val (frame, column) = Ui.hero(this, if (now >= GOOD) ON else 0xFF7A5A12.toInt())
        column.addView(Ui.text(this, getString(R.string.score_title), 15f, bold = true))
        column.addView(Ui.text(this, now.toString(), 46f, bold = true, lines = 1))
        column.addView(Ui.text(this, getString(R.string.score_body), 13f, 0xFFE4EAFF.toInt()))
        Ui.heroArt(this, frame, SeasonData.last(this, SeasonPages.NOW)?.hero, 150)
        box.addView(frame, gap(12))
        box.addView(
            Ui.card(this, 10).apply {
                // Against the ones before, once there are as many.
                val before = scored.drop(LATEST)
                if (before.size >= ENOUGH) {
                    val d = now - mean(before).roundToInt()
                    if (d != 0) addView(Ui.text(context, getString(R.string.score_change, BattleUi.signed(d)), 13.5f, if (d > 0) BattleUi.WIN else 0xFFFF8797.toInt(), bold = true))
                }
                val lost = ended.filter { it.second == false }
                if (lost.size >= ENOUGH) {
                    val draft = lost.count { it.first.chance < 0.5 }
                    if (childCount > 0) addView(Ui.line(context))
                    addView(Ui.text(context, getString(R.string.score_lost, lost.size, draft, lost.size - draft), 14f))
                }
                val maps = scored.groupBy { it.first.map }.filterValues { it.size >= 2 }.mapValues { mean(it.value).roundToInt() }.entries.sortedBy { it.value }.filter { it.value < GOOD }.take(3)
                if (maps.isNotEmpty()) {
                    if (childCount > 0) addView(Ui.line(context))
                    addView(Ui.caption(context, getString(R.string.score_maps)))
                    for ((map, n) in maps) addView(
                        Ui.row(context, 8).apply {
                            addView(Ui.text(context, guide?.map(map)?.name ?: map, 14.5f, bold = true, lines = 1).grow())
                            addView(Ui.text(context, n.toString(), 15f, Ui.GOLD, bold = true))
                        },
                    )
                }
                if (childCount == 0) visibility = View.GONE
            }, gap(10),
        )
    }
}
