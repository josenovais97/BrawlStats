package net.brawlzone.bubble

import android.app.Activity
import android.view.Gravity
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The draft reader at work on an example (2.5): bans and picks come in, the
 * best picks light up, one is taken, and the plan for the match follows. A
 * real map and the day's real numbers. On the reader's own page and on the
 * Supporter page.
 */
internal class ReaderDemo(private val a: Activity, private val box: LinearLayout) {

    private class Sample(val d: MapGuide.Data, val m: MapGuide.Entry) {
        val bans = m.bans.take(3).map { it.first }
        val left = m.picks.map { it.id }.filter { it !in bans }
        val foes = left.drop(5).take(3)
        val allies = left.drop(8).take(2)
        val best get() = m.picks.filter { it.id !in bans && it.id !in foes && it.id !in allies }.take(4)
        val whole get() = bans.size == 3 && foes.size == 3 && allies.size == 2 && best.size == 4
        /** The best pick against these three: who to watch, who to go for. */
        var hard: List<Int> = emptyList()
        var easy: List<Int> = emptyList()
    }

    private var game: Sample? = null
    private var step = 0

    fun load() {
        box.visibility = android.view.View.GONE
        val app = a.applicationContext
        val rank = DraftReader.rank(a) ?: "mythic"
        Thread {
            val d = runCatching { MapGuide.fresh(app, rank) }.getOrNull()
            val found = d?.maps?.map { Sample(d, it) }?.firstOrNull { it.whole }
            if (found != null) runCatching {
                val j = JSONObject(Http.text("${Http.SITE}/api/bubble/match?me=${found.best.first().id}&foes=${found.foes.joinToString(",")}&rank=$rank")).getJSONArray("foes")
                val rows = (0 until j.length()).map { i -> j.getJSONObject(i).let { it.getInt("id") to it.getDouble("edge") } }
                found.hard = rows.filter { it.second < 0 }.sortedBy { it.second }.take(1).map { it.first }
                found.easy = rows.filter { it.second > 0 }.sortedByDescending { it.second }.take(2).map { it.first }
            }
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed || found == null) return@runOnUiThread
                game = found
                box.visibility = android.view.View.VISIBLE
                stage()
                play()
            }
        }.start()
    }

    private val next = Runnable {
        step = (step + 1) % (LAST + 1)
        stage()
        play()
    }

    fun play() {
        box.removeCallbacks(next)
        if (game != null) box.postDelayed(next, if (step == PICKS || step == PLAN || step == LAST) STEP_MS * 3 else STEP_MS)
    }

    fun stop() {
        box.removeCallbacks(next)
    }

    private fun stage() {
        val g = game ?: return
        box.removeAllViews()
        box.addView(
            Ui.row(a, 8).apply {
                addView(Ui.text(a, g.m.name, 16f, bold = true, lines = 1).grow())
                addView(Ui.text(a, a.getString(R.string.reader_sample), 12f, Ui.MUTED))
            },
        )
        fun row(label: Int, ids: List<Int>, from: Int) = Ui.row(a, 8).apply {
            addView(Ui.text(a, a.getString(label), 13f, Ui.MUTED, bold = true, lines = 1).grow())
            for ((i, id) in ids.withIndex()) addView(face(g.d, if (step > from + i) id else 0, 40, if (id == g.best.first().id) Ui.GOLD else Ui.OUTLINE))
        }
        box.addView(row(R.string.reader_bans, g.bans, 0))
        box.addView(row(R.string.reader_foes, g.foes, 3))
        // The player's own comes in last, and only once the best picks were shown.
        box.addView(row(R.string.reader_team, g.allies, 6).apply { addView(face(g.d, if (step >= PLAN) g.best.first().id else 0, 40, Ui.GOLD)) })
        val planned = step >= PLAN && (g.hard.isNotEmpty() || g.easy.isNotEmpty())
        box.addView(
            Ui.row(a, 10).apply {
                background = Ui.rounded(a, 0xFF101426.toInt(), 10)
                setPadding(Ui.px(a, 10), Ui.px(a, 7), Ui.px(a, 10), Ui.px(a, 7))
                minimumHeight = Ui.px(a, 66)
                alpha = if (step >= PICKS) 1f else 0.25f
                if (planned) {
                    fun part(word: Int, color: Int, ids: List<Int>) {
                        if (ids.isEmpty()) return
                        addView(Ui.text(a, a.getString(word), 13f, color, bold = true, lines = 1))
                        for (id in ids) addView(face(g.d, id, 36, Ui.OUTLINE))
                    }
                    part(R.string.strip_watch, BattleUi.LOSE, g.hard)
                    part(R.string.strip_go, BattleUi.WIN, g.easy)
                } else {
                    addView(Ui.text(a, a.getString(R.string.strip_pick), 13f, Ui.GOLD, bold = true))
                    for (p in g.best) addView(
                        Ui.column(a, 1).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            addView(face(g.d, if (step >= PICKS) p.id else 0, 34, Ui.OUTLINE))
                            addView(Ui.text(a, if (step >= PICKS) "${(p.rate * 100).roundToInt()}%" else "", 12f, BattleUi.WIN, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                        }.grow(),
                    )
                }
            },
        )
        FeedView.gameType(a, box)
    }

    private fun face(d: MapGuide.Data, id: Int, size: Int, rim: Int) = Ui.image(a, size, 9).apply {
        background = Ui.rounded(a, a.getColor(R.color.surface_3), 9, 2, rim.takeIf { id != 0 } ?: Ui.OUTLINE)
        if (id != 0) {
            contentDescription = d.brawlers[id]?.name
            Ui.load(a, this, d.brawlers[id]?.icon)
        }
    }

    companion object {
        private const val STEP_MS = 850L
        /** The steps: three bans, three enemies, two teammates, then the best picks, then the plan. */
        private const val PICKS = 9
        private const val PLAN = 10
        private const val LAST = 11
    }
}
