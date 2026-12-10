package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.ZonedDateTime

/**
 * The weekly recap (1.47, owner 2026-12-02): last Monday-to-Sunday in Ranked,
 * from the games kept on the phone (Tally) and the elo log (EloLog). Games,
 * wins and win rate, elo gained or lost, the best brawler and Star Player
 * count; a Supporter also gets their profile views and kudos, which anyone
 * else sees locked. On Home all week until hidden, and one notification on
 * Monday morning (the hourly job, AlertJob).
 */
object WeekRecap {
    private const val PREFS = "brawlzone-week"
    private const val KEY_POSTED = "posted"
    private const val KEY_HIDDEN = "hidden"

    data class Summary(
        val games: Int,
        val wins: Int,
        val stars: Int,
        val elo: Int?,
        val best: String?,
        val bestWins: Int,
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun weekId(start: ZonedDateTime) = start.toLocalDate().toString()

    /** Last week's numbers for this tag, or null without a game. */
    fun summary(context: Context, tag: String, now: ZonedDateTime = ZonedDateTime.now()): Summary? {
        if (tag.isEmpty()) return null
        val end = Duel.weekStart(now)
        val start = end.minusWeeks(1)
        val from = start.toInstant().toEpochMilli()
        val to = end.toInstant().toEpochMilli()
        val games = Tally.battles(context, tag).filter { it.at in from until to }
        if (games.isEmpty()) return null
        val byBrawler = games.filter { it.brawler != null }.groupBy { it.brawler!! }
        val best = byBrawler.entries
            .filter { it.value.size >= 3 }
            .maxWithOrNull(compareBy({ it.value.count { g -> g.win } }, { it.value.count { g -> g.win }.toDouble() / it.value.size }))
        val points = EloLog.points(context, tag, Alerts.last(context)?.season?.number)
        val before = points.lastOrNull { it.first < from }?.second ?: points.firstOrNull { it.first in from until to }?.second
        val after = points.lastOrNull { it.first < to }?.second
        return Summary(
            games = games.size,
            wins = games.count { it.win },
            stars = games.count { it.star },
            elo = if (before != null && after != null) after - before else null,
            best = best?.key,
            bestWins = best?.value?.count { it.win } ?: 0,
        )
    }

    /** Hidden for this week (a new week shows the card again). */
    fun hidden(context: Context): Boolean = prefs(context).getString(KEY_HIDDEN, null) == weekId(Duel.weekStart())

    fun hide(context: Context) = prefs(context).edit().putString(KEY_HIDDEN, weekId(Duel.weekStart())).apply()

    /** Monday from 9:00, once a week, when last week had games. */
    fun check(context: Context, tag: String, post: Boolean) {
        val now = ZonedDateTime.now()
        if (!post || now.dayOfWeek != DayOfWeek.MONDAY || now.hour < 9) return
        val id = weekId(Duel.weekStart(now))
        val p = prefs(context)
        if (p.getString(KEY_POSTED, null) == id) return
        val s = summary(context, tag, now) ?: return
        p.edit().putString(KEY_POSTED, id).apply()
        val local = AppLang.wrap(context)
        Notify.postWeekly(context, local.getString(R.string.week_notif_title), line(local, s))
    }

    /** "12 games · 7 wins · 58%" and the elo, for the card and the notification. */
    fun line(context: Context, s: Summary): String {
        val locale = AppLang.locale(AppLang.current(context))
        val rate = NumberFormat.getPercentInstance(locale).format(s.wins.toDouble() / s.games)
        val parts = mutableListOf(context.getString(R.string.week_summary, s.games, s.wins, rate))
        if (s.elo != null) parts += context.getString(R.string.widget_elo, (if (s.elo > 0) "+" else if (s.elo < 0) "−" else "") + Math.abs(s.elo))
        return parts.joinToString(" · ")
    }
}

/** The recap card on Home (WeekRecap). */
internal fun MainActivity.paintWeekRecap(me: Me.Data?, tag: String) {
    val box = findViewById<LinearLayout>(R.id.home_week) ?: return
    box.removeAllViews()
    val s = if (WeekRecap.hidden(this)) null else WeekRecap.summary(this, tag)
    if (s == null) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val card = Ui.card(this, 6)
    card.addView(
        Ui.row(this, 10).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.icon(this@paintWeekRecap, R.drawable.fk_calendar, 26))
            addView(Ui.text(this@paintWeekRecap, getString(R.string.week_title), 16f, bold = true, lines = 1).grow())
            addView(
                Ui.text(this@paintWeekRecap, "✕", 16f, Ui.MUTED).apply {
                    setPadding(Ui.px(this@paintWeekRecap, 8), 0, 0, 0)
                    setOnClickListener {
                        WeekRecap.hide(this@paintWeekRecap)
                        paintHome()
                    }
                },
            )
        },
    )
    card.addView(Ui.text(this, WeekRecap.line(this, s), 15f, Ui.GOLD, bold = true))
    val extras = listOfNotNull(
        s.best?.let { name ->
            val pretty = name.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }
            getString(R.string.week_best, pretty)
        },
        s.stars.takeIf { it > 0 }?.let { "⭐ " + getString(R.string.recap_stars, it) },
    )
    if (extras.isNotEmpty()) card.addView(Ui.text(this, extras.joinToString(" · "), 13f, Ui.MUTED))
    val views = me?.views
    if (Ads.SOLD && views != null) {
        val fmt = NumberFormat.getIntegerInstance(AppLang.locale(AppLang.current(this)))
        if (Supporter.active(this)) {
            card.addView(Ui.text(this, getString(R.string.week_social, fmt.format(views.week), fmt.format(me?.kudos?.week ?: 0)), 13f, Ui.MUTED))
        } else {
            card.addView(
                Ui.text(this, getString(R.string.week_social_locked), 13f, Ui.MUTED).apply {
                    setOnClickListener { supporterOffer("week_recap", R.string.week_title, getString(R.string.views_locked)) }
                },
            )
        }
    }
    box.addView(card)
}
