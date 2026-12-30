package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow
import kotlin.math.roundToInt

/**
 * What the draft reader is for, on the player's own loss (2.6, owner
 * 2026-12-28): who they took, who was better there from the brawlers they own,
 * and the draft's chance with each (Coach). Only for players without the
 * reader, and only when a pick would have made the draft clearly better: a
 * match lost in the fight says nothing about the reader.
 */
internal object LostPick {
    private const val KEY_UNTIL = "lost_pick_until"
    private const val AWAY_MS = 3L * 24 * 60 * 60 * 1000
    /** A loss older than this is no longer on anybody's mind. */
    const val FRESH_MS = 2L * 24 * 60 * 60 * 1000
    /** Points of chance a pick must add. */
    const val MIN_GAIN = 3.0

    fun wanted(context: Context): Boolean =
        offered(context) && System.currentTimeMillis() >= prefs(context).getLong(KEY_UNTIL, 0L)

    /** Not a Supporter, on a phone that can read a draft. */
    fun offered(context: Context): Boolean = Ads.SOLD && DraftReader.supported() && !Supporter.active(context)

    private fun prefs(context: Context) = context.getSharedPreferences(Tabs.PREFS, Context.MODE_PRIVATE)

    /** The better pick, when it was clearly better. */
    fun better(read: Coach.Read?): Coach.Pick? = read?.better?.maxByOrNull { it.chance }?.takeIf { it.chance - read.chance >= MIN_GAIN }

    /** The newest Ranked loss, if it is fresh and the match after it did not already change the subject. */
    fun last(matches: List<Battles.Match>, now: Long): Battles.Match? =
        matches.maxByOrNull { it.first.at }?.takeIf { it.win == false && it.first.ranked && Coach.can(it.first) && now - it.first.at in 0..FRESH_MS }

    fun card(a: Activity, meta: Battles.Meta, g: Battles.Game, read: Coach.Read, from: String, onAway: (() -> Unit)? = null): View? {
        val best = better(read) ?: return null
        val own = g.you?.brawler ?: return null
        val card = Ui.card(a, 10)
        card.addView(Ui.heading(a, R.drawable.fk_draft, listOfNotNull(a.getString(R.string.coach_could), BattleUi.map(meta, g.map)).joinToString(" · ")))
        fun side(id: Int, chance: Double, good: Boolean): View = Ui.row(a, 9).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(BattleUi.face(a, meta, id, 50, rim = if (good) BattleUi.WIN else BattleUi.LOSE))
            addView(
                Ui.column(a).apply {
                    addView(Ui.text(a, BattleUi.percent(a, chance.roundToInt() / 100.0), 19f, if (good) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1))
                    addView(Ui.text(a, BattleUi.brawler(a, meta, id), 13f, bold = true, lines = 1))
                }.grow(),
            )
        }
        card.addView(
            Ui.row(a, 8).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(side(own, read.chance, false).grow())
                addView(Ui.icon(a, R.drawable.ic_next, 20))
                addView(side(best.id, best.chance, true).grow())
            },
        )
        card.addView(Ui.text(a, a.getString(R.string.lost_reader), 13.5f, 0xFFDCE6FF.toInt()))
        card.addView(
            Ui.button(a, a.getString(R.string.reader_get)) {
                SupporterActivity.open(a, "lost_$from", a.getString(R.string.reader_sup_lead))
            },
        )
        if (onAway != null) card.addView(
            Ui.text(a, a.getString(R.string.reader_not_now), 13f, Ui.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                minimumHeight = Ui.px(a, 40)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    prefs(a).edit().putLong(KEY_UNTIL, System.currentTimeMillis() + AWAY_MS).apply()
                    onAway()
                }
            },
        )
        Stats.event(a, "app_lost_pick", mapOf("from" to from))
        return card
    }

    /** Under the coach on a lost match, which already names the better picks: where to see them in time. */
    fun line(a: Activity): View = Ui.card(a, 10).apply {
        addView(Ui.heading(a, R.drawable.fk_draft, a.getString(R.string.reader_title)))
        addView(Ui.text(a, a.getString(R.string.lost_reader), 14f))
        addView(Ui.button(a, a.getString(R.string.reader_get)) { SupporterActivity.open(a, "lost_match", a.getString(R.string.reader_sup_lead)) })
    }

    /** Home: after a loss, in place of the Supporter card. The coach's answer is asked for off the main thread, once a match. */
    fun home(a: MainActivity, tag: String) {
        val box = a.findViewById<LinearLayout>(R.id.home_lost) ?: return
        fun clear() {
            box.removeAllViews()
            box.setTag(R.id.home_lost, null)
            box.visibility = View.GONE
        }
        if (tag.isEmpty() || !wanted(a)) return clear()
        val app = a.applicationContext
        Thread {
            val m = runCatching { last(Battles.matches(Battles.of(app, tag)), System.currentTimeMillis()) }.getOrNull()
            if (m != null && m.first.t !in Coach.of(app, tag)) runCatching { Coach.ask(app, tag, listOf(m), most = 1) }
            val read = m?.let { Coach.of(app, tag)[it.first.t] }
            val meta = Battles.meta(app)
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed || Account.tag(a) != tag) return@runOnUiThread
                if (m == null || read == null || better(read) == null) return@runOnUiThread clear()
                // The same loss as before stays as it is.
                if (box.getTag(R.id.home_lost) != m.first.t) {
                    box.removeAllViews()
                    val card = card(a, meta, m.first, read, "home") {
                        clear()
                        a.paintAdsOffer()
                    } ?: return@runOnUiThread clear()
                    box.addView(card)
                    box.setTag(R.id.home_lost, m.first.t)
                    a.gameType(box)
                }
                box.visibility = View.VISIBLE
                a.findViewById<View>(R.id.ads_offer)?.visibility = View.GONE
                a.findViewById<View>(R.id.home_reader)?.visibility = View.GONE
            }
        }.start()
    }
}
