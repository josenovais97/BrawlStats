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
        private const val STEP_MS = 850L
        /** Games on each side before "with a best pick" says anything. */
        private const val ENOUGH = 5

        fun open(context: Context, from: String) = context.startActivity(Intent(context, ReaderActivity::class.java).putExtra(FROM, from))
    }

    private lateinit var page: Page
    private var demo: LinearLayout? = null
    private var step = 0
    private var game: Demo? = null

    /** A draft on a real map with the day's real numbers: best picks and most banned. */
    private class Demo(val d: MapGuide.Data, val m: MapGuide.Entry) {
        val bans = m.bans.take(3).map { it.first }
        val left = m.picks.map { it.id }.filter { it !in bans }
        val foes = left.drop(5).take(3)
        val allies = left.drop(8).take(2)
        val best get() = m.picks.filter { it.id !in bans && it.id !in foes && it.id !in allies }.take(4)
        val whole get() = bans.size == 3 && foes.size == 3 && allies.size == 2 && best.size == 4
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Skins.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, getString(R.string.reader_title))
        if (savedInstanceState == null) Stats.event(this, "app_reader_page", mapOf("from" to (intent.getStringExtra(FROM) ?: ""), "allowed" to DraftReader.allowed(this)))
        val app = applicationContext
        val rank = DraftReader.rank(this) ?: "mythic"
        Thread {
            val d = runCatching { MapGuide.fresh(app, rank) }.getOrNull()
            val found = d?.maps?.map { Demo(d, it) }?.firstOrNull { it.whole }
            runOnUiThread {
                if (isFinishing || isDestroyed || found == null) return@runOnUiThread
                game = found
                paint()
                play()
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        paint()
        play()
    }

    override fun onPause() {
        page.root.removeCallbacks(next)
        super.onPause()
    }

    private val next = Runnable {
        step = (step + 1) % 12
        stage()
        play()
    }

    private fun play() {
        page.root.removeCallbacks(next)
        if (game != null) page.root.postDelayed(next, if (step >= 9) STEP_MS * 2 else STEP_MS)
    }

    private fun paint() {
        val box = page.content
        box.removeAllViews()
        val allowed = DraftReader.allowed(this)
        if (game != null) {
            box.addView(Ui.card(this, 12).also { demo = it }, gap(8))
            stage()
        }
        box.addView(Ui.text(this, getString(R.string.reader_page_body), 15f), gap(14))
        if (!DraftReader.supported()) {
            box.addView(Ui.text(this, getString(R.string.reader_old_android), 14f, Ui.MUTED), gap(10))
        } else if (!allowed) {
            box.addView(Ui.button(this, getString(R.string.reader_get)) { SupporterActivity.open(this, "reader_page") }, gap(14))
        } else {
            box.addView(
                Ui.card(this, 14).apply {
                    addView(switch(R.string.reader_strip, R.string.reader_strip_body, DraftReader.strip(this@ReaderActivity)) { DraftReader.setStrip(this@ReaderActivity, it) })
                    addView(Ui.line(this@ReaderActivity))
                    addView(switch(R.string.reader_own, R.string.reader_own_body, DraftReader.ownOnly(this@ReaderActivity)) { DraftReader.setOwnOnly(this@ReaderActivity, it) })
                }, gap(14),
            )
            box.addView(Ui.text(this, getString(R.string.reader_how), 14f, Ui.MUTED), gap(10))
        }
        if (allowed) drafts(box)
        FeedView.gameType(this, box)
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

    // ---------------------------------------------------------------- the sample

    private fun stage() {
        val box = demo ?: return
        val g = game ?: return
        box.removeAllViews()
        box.addView(
            Ui.row(this, 8).apply {
                addView(Ui.text(this@ReaderActivity, g.m.name, 16f, bold = true, lines = 1).grow())
                addView(Ui.text(this@ReaderActivity, getString(R.string.reader_sample), 12f, Ui.MUTED))
            },
        )
        fun row(label: Int, ids: List<Int>, from: Int) = Ui.row(this, 8).apply {
            addView(Ui.text(this@ReaderActivity, getString(label), 13f, Ui.MUTED, bold = true, lines = 1).grow())
            for ((i, id) in ids.withIndex()) addView(face(g.d, if (step > from + i) id else 0, 40))
        }
        box.addView(row(R.string.reader_bans, g.bans, 0))
        box.addView(row(R.string.reader_foes, g.foes, 3))
        box.addView(row(R.string.reader_team, g.allies, 6))
        val on = step >= 9
        box.addView(
            Ui.row(this, 10).apply {
                background = Ui.rounded(this@ReaderActivity, 0xFF101426.toInt(), 10)
                setPadding(Ui.px(context, 10), Ui.px(context, 7), Ui.px(context, 10), Ui.px(context, 7))
                alpha = if (on) 1f else 0.25f
                addView(Ui.text(context, getString(R.string.strip_pick), 13f, Ui.GOLD, bold = true))
                for (p in g.best) addView(
                    Ui.column(context, 1).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        addView(face(g.d, if (on) p.id else 0, 34))
                        addView(Ui.text(context, if (on) "${(p.rate * 100).roundToInt()}%" else "", 12f, BattleUi.WIN, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                    }.grow(),
                )
            },
        )
        FeedView.gameType(this, box)
    }

    private fun face(d: MapGuide.Data, id: Int, size: Int) = Ui.image(this, size, 9).apply {
        background = Ui.rounded(this@ReaderActivity, getColor(R.color.surface_3), 9)
        if (id != 0) {
            contentDescription = d.brawlers[id]?.name
            Ui.load(this@ReaderActivity, this, d.brawlers[id]?.icon)
        }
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
        val guide = MapGuide.last(this, DraftReader.rank(this) ?: "mythic")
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
            }, gap(10),
        )
    }
}
