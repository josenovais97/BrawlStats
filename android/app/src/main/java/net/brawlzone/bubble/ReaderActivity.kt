package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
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

    private fun paint() {
        val box = page.content
        box.removeAllViews()
        val allowed = DraftReader.allowed(this)
        box.addView(stage, gap(8))
        box.addView(Ui.text(this, getString(R.string.reader_page_body), 15f), gap(14))
        if (!DraftReader.supported()) {
            box.addView(Ui.text(this, getString(R.string.reader_old_android), 14f, Ui.MUTED), gap(10))
        } else if (!allowed) {
            box.addView(Ui.button(this, getString(R.string.reader_get)) { SupporterActivity.open(this, "reader_page") }, gap(14))
        } else {
            box.addView(
                Ui.button(this, getString(if (DraftReader.live) R.string.play_button else R.string.reader_turn_on)) { DraftReader.turnOn(this, "page") }, gap(14),
            )
            box.addView(Ui.text(this, getString(R.string.reader_how), 13f, Ui.MUTED), gap(8))
            box.addView(
                Ui.card(this, 14).apply {
                    addView(switch(R.string.reader_strip, R.string.reader_strip_body, DraftReader.strip(this@ReaderActivity)) { DraftReader.setStrip(this@ReaderActivity, it) })
                    addView(Ui.line(this@ReaderActivity))
                    addView(switch(R.string.reader_own, R.string.reader_own_body, DraftReader.ownOnly(this@ReaderActivity)) { DraftReader.setOwnOnly(this@ReaderActivity, it) })
                }, gap(14),
            )
            ranks(box)
        }
        if (allowed) drafts(box)
        FeedView.gameType(this, box)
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
                addView(Ui.text(context, getString(R.string.season_page_rank), 15.5f, bold = true))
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

    private fun switch(title: Int, body: Int, on: Boolean, change: (Boolean) -> Unit): View = Ui.row(this, 12).apply {
        val s = SwitchCompat(this@ReaderActivity).apply {
            isChecked = on
            contentDescription = getString(title)
            setOnCheckedChangeListener { _, v -> change(v) }
        }
        addView(
            Ui.column(this@ReaderActivity, 2).apply {
                addView(Ui.text(this@ReaderActivity, getString(title), 15.5f, bold = true))
                addView(Ui.text(this@ReaderActivity, getString(body), 13f, Ui.MUTED))
            }.grow(),
        )
        addView(s)
        isClickable = true
        setOnClickListener { s.toggle() }
    }

    // ---------------------------------------------------------------- the drafts read

    private fun drafts(box: LinearLayout) {
        val rows = DraftLog.all(this)
        box.addView(Ui.heading(this, R.drawable.fk_draft, getString(R.string.reader_drafts)), gap(20))
        if (rows.isEmpty()) {
            box.addView(Ui.text(this, getString(R.string.reader_drafts_none), 14f, Ui.MUTED), gap(6))
            return
        }
        val battles = Tally.battles(this, Account.tag(this))
        val ended = rows.map { it to DraftLog.won(it, battles) }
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
        val all = Brawlers.all(this).associateBy { it.id }
        val guide = MapGuide.last(this, DraftReader.rank(this))
        scores(box, ended, guide)
        for ((r, won) in ended.take(SHOWN)) box.addView(
            Ui.card(this, 8).apply {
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
        box.addView(
            Ui.card(this, 10).apply {
                addView(
                    Ui.row(context, 12).apply {
                        addView(Ui.text(context, now.toString(), 40f, if (now >= GOOD) BattleUi.WIN else Ui.GOLD, bold = true, lines = 1))
                        addView(
                            Ui.column(context, 2).apply {
                                addView(Ui.text(context, getString(R.string.score_title), 17f, bold = true))
                                addView(Ui.text(context, getString(R.string.score_body), 13f, Ui.MUTED))
                            }.grow(),
                        )
                    },
                )
                // Against the ones before, once there are as many.
                val before = scored.drop(LATEST)
                if (before.size >= ENOUGH) {
                    val d = now - mean(before).roundToInt()
                    if (d != 0) addView(Ui.text(context, getString(R.string.score_change, BattleUi.signed(d)), 13.5f, if (d > 0) BattleUi.WIN else 0xFFFF8797.toInt(), bold = true))
                }
                val lost = ended.filter { it.second == false }
                if (lost.size >= ENOUGH) {
                    val draft = lost.count { it.first.chance < 0.5 }
                    addView(Ui.line(context))
                    addView(Ui.text(context, getString(R.string.score_lost, lost.size, draft, lost.size - draft), 14f))
                }
                val maps = scored.groupBy { it.first.map }.filterValues { it.size >= 2 }.mapValues { mean(it.value).roundToInt() }.entries.sortedBy { it.value }.filter { it.value < GOOD }.take(3)
                if (maps.isNotEmpty()) {
                    addView(Ui.line(context))
                    addView(Ui.caption(context, getString(R.string.score_maps)))
                    for ((map, n) in maps) addView(
                        Ui.row(context, 8).apply {
                            addView(Ui.text(context, guide?.map(map)?.name ?: map, 14.5f, bold = true, lines = 1).grow())
                            addView(Ui.text(context, n.toString(), 15f, Ui.GOLD, bold = true))
                        },
                    )
                }
            }, gap(10),
        )
    }
}
