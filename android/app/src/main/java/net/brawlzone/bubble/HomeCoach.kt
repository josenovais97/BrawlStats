package net.brawlzone.bubble

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject

/** What stands out: the site's reading against others first, then the phone's own. */
internal fun MainActivity.paintHomeCoach(season: SeasonData.Data?, tag: String) {
    val box = findViewById<LinearLayout>(R.id.home_coach)
    // 2.5: the report leads, with its biggest line, once there are matches enough. Counted off the main thread.
    if (tag.isNotEmpty()) {
        val app = applicationContext
        Thread {
            val read = runCatching { Stuck.read(Battles.matches(Battles.of(app, tag).filter { it.ranked }), Coach.of(app, tag)) }.getOrNull()
            val meta = Battles.meta(app)
            runOnUiThread {
                if (isFinishing || isDestroyed || Account.tag(this) != tag || read == null || read.all.games < Stuck.MIN) return@runOnUiThread
                // 2.6: one card. The report says what the coach's lines say, with more games behind it.
                box.removeAllViews()
                val first = read.problems.firstOrNull()
                val card = Ui.card(this, 10).apply {
                    this.tag = "stuck"
                    addView(Ui.heading(this@paintHomeCoach, R.drawable.pin_angry, getString(R.string.stuck_title)))
                    addView(
                        Ui.row(this@paintHomeCoach, 12).apply {
                            if (first != null) addView(StuckUi.picture(this@paintHomeCoach, meta, first, 48))
                            addView(
                                Ui.column(this@paintHomeCoach, 2).apply {
                                    addView(Ui.text(this@paintHomeCoach, first?.let { StuckUi.title(this@paintHomeCoach, meta, it) } ?: getString(R.string.stuck_none), 15.5f, bold = first != null))
                                    if (first != null) addView(Ui.text(this@paintHomeCoach, StuckUi.numbers(this@paintHomeCoach, first), 13f, Ui.MUTED))
                                }.grow(),
                            )
                            addView(Ui.icon(this@paintHomeCoach, R.drawable.ic_next, 20))
                        },
                    )
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { StuckActivity.open(this@paintHomeCoach, "home") }
                }
                box.addView(card, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                box.visibility = View.VISIBLE
                gameType(card)
            }
        }.start()
    }
    // The report already up stays while it is read again: the page used to jump on every refresh.
    val report = box.findViewWithTag<View>("stuck")?.takeIf { box.getTag(R.id.home_coach) == tag }
    box.setTag(R.id.home_coach, tag)
    box.removeAllViews()
    if (report != null) {
        box.addView(report)
        box.visibility = View.VISIBLE
        return
    }
    val lines = coachLines(season).toMutableList()
    // 2026-12-02: the brawler that beats the player most leads (Rivals; the bubble offers it as a ban).
    Rivals.nemesis(this, tag)?.let { n ->
        val name = Rivals.name(this, n.id)
        if (name != null) lines.add(0, Triple(Me.last(this)?.icons?.get(n.id), getString(R.string.nemesis_line, name, n.lost, n.faced), false))
    }
    val read = Insights.read(this, tag)
    for (line in read.lines) {
        if (lines.size >= 2) break
        if (line is Insights.Line.Brawler) {
            val icon = season?.brawlers?.firstOrNull { it.name.equals(line.name, ignoreCase = true) }?.icon
            lines += Triple(icon, getString(if (line.up) R.string.ins_brawler_up else R.string.ins_brawler_down, line.name, line.pct, line.games), line.up)
        }
    }
    if (lines.isEmpty()) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    box.addView(
        Ui.card(this, 12).apply {
            addView(Ui.heading(this@paintHomeCoach, R.drawable.pin_brain, getString(R.string.coach_title)))
            for (line in lines) addView(coachRow(line.first, line.second, line.third))
            setOnClickListener {
                // 1.51: the whole coach is in Battle History.
                BattleHistory.view = BattleHistory.COACH
                BattleHistory.who = null
                selectTab(Tabs.FEED)
                refreshTab(Tabs.FEED)
            }
        },
    )
    gameType(box)
}

/** A quest in words and its picture, for the pass screen. */
internal object PassText {
    fun title(activity: android.content.Context, q: Pass.Quest): String = with(activity) {
        when (q.kind) {
            Pass.Kind.PLAY -> getString(R.string.q_play)
            Pass.Kind.WIN, Pass.Kind.WIN_BIG -> getString(R.string.q_win)
            Pass.Kind.STREAK -> getString(R.string.q_streak)
            Pass.Kind.STAR -> getString(R.string.q_star)
            Pass.Kind.BRAWLERS -> getString(R.string.q_brawlers)
            Pass.Kind.MODES -> getString(R.string.q_modes)
            Pass.Kind.GOAL -> getString(R.string.q_goal)
            Pass.Kind.MODE_WIN -> getString(R.string.q_mode_win, Me.last(this)?.modes?.get(q.mode ?: "") ?: q.mode?.let { Feed.modeName(this, it) } ?: "")
            Pass.Kind.MAIN -> getString(R.string.q_main)
            Pass.Kind.CLEAN_WIN -> getString(R.string.q_clean_win)
            Pass.Kind.KILLS -> getString(R.string.q_kills)
            Pass.Kind.KD_DAY -> getString(R.string.q_kd_day)
            Pass.Kind.DRAFT -> getString(R.string.q_draft)
            Pass.Kind.ASK -> getString(R.string.q_ask)
            Pass.Kind.COUNTERS -> getString(R.string.q_counters)
            Pass.Kind.REVIEW -> getString(R.string.q_review)
            Pass.Kind.REACT -> getString(R.string.q_react)
        }
    }

    fun icon(k: Pass.Kind): Int = when (k) {
        Pass.Kind.PLAY, Pass.Kind.MODE_WIN -> R.drawable.fk_battles
        Pass.Kind.WIN, Pass.Kind.WIN_BIG -> R.drawable.ic_trophy
        Pass.Kind.STREAK -> R.drawable.fk_fire
        Pass.Kind.STAR -> R.drawable.ic_star
        Pass.Kind.BRAWLERS -> R.drawable.ic_brawlers
        Pass.Kind.MODES -> R.drawable.fk_map
        Pass.Kind.GOAL -> R.drawable.fk_aim
        Pass.Kind.MAIN -> R.drawable.ic_power_11
        Pass.Kind.CLEAN_WIN -> R.drawable.fk_tank
        Pass.Kind.KILLS -> R.drawable.fk_fist
        Pass.Kind.KD_DAY -> R.drawable.fk_target
        Pass.Kind.DRAFT -> R.drawable.fk_draft
        Pass.Kind.ASK -> R.drawable.pin_question
        Pass.Kind.COUNTERS -> R.drawable.fk_shield
        Pass.Kind.REVIEW -> R.drawable.fk_eyes
        Pass.Kind.REACT -> R.drawable.pin_clap
    }
}
