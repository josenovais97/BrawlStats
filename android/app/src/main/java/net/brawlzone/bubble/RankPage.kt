package net.brawlzone.bubble

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Season's Rank page (1.50, owner 2026-12-10: "rank page not so much, you can
 * really improve that"): the rank, the season in three numbers, the elo line
 * (EloChart), the road of ranks (ClimbView, 2.0), wins and losses day by day,
 * the daily goal and the records. Last season, the plan and the archive
 * keep their cards below.
 */
internal object RankPage {
    const val DAY = 86_400_000L
    /** The chart's range: the whole season, or its last seven days. */
    var week = false
    /** The day whose score is spelled out under the bars. */
    var day: LocalDate? = null
    /** The line draws itself in once; after that it is just there. */
    var shown: String? = null
    /** The road's gold walks up once; after that it is just there. */
    var climbed: String? = null
    /** The ad card's place on the page (2.1, paintAdCard): under the elo line. */
    var adAt = -1
    private var asked = 0L

    /** The site's daily readings, asked for straight away when the phone has none yet. */
    fun fetchOnce(activity: MainActivity) {
        if (Versus.last(activity) != null || System.currentTimeMillis() - asked < 60_000L) return
        asked = System.currentTimeMillis()
        val app = activity.applicationContext
        Thread {
            if (runCatching { Versus.fetch(app) }.getOrNull() != null) activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) activity.paintRankPage()
            }
        }.start()
    }
}

internal fun MainActivity.paintRankPage() {
    val box = findViewById<LinearLayout>(R.id.rank_page)
    val foot = findViewById<View>(R.id.season_share_card)
    val me = Me.last(this)
    box.removeAllViews()
    RankPage.adAt = -1
    if (me?.rank == null || Account.tag(this).isEmpty()) {
        box.visibility = View.GONE
        foot.visibility = View.GONE
        paintAdCard()
        return
    }
    box.visibility = View.VISIBLE
    foot.visibility = View.VISIBLE
    box.addView(rankHero(me, 76).below(14))
    val season = Alerts.last(this)?.season?.number ?: Season.current(this, me.tag)?.number
    val points = EloLog.points(this, me.tag, season)
    climbCard(box, me, points)
    seasonTiles(box, me)
    RankPage.fetchOnce(this)
    chartCard(box, me, points)
    RankPage.adAt = box.childCount
    dayBars(box, me.tag)
    goalCard(box, me.tag)
    recordTiles(box, me.tag)
    gameType(box)
    paintAdCard()
}

private fun MainActivity.whole(n: Number): String = NumberFormat.getIntegerInstance(BattleUi.locale(this)).format(n)

/** Games, win rate and record of the season, from whoever counted more of it. */
private fun MainActivity.seasonTiles(box: LinearLayout, me: Me.Data) {
    val mine = Season.current(this, me.tag)
    val site = SeasonData.last(this, SeasonPages.NOW)
    val games = maxOf(mine?.games ?: 0, site?.games ?: 0)
    if (games == 0) return
    val wins = if ((site?.games ?: 0) > (mine?.games ?: 0)) site!!.wins else mine!!.wins
    box.addView(
        BattleUi.tiles(
            this,
            listOf(
                BattleUi.tile(this, R.drawable.fk_battles, whole(games), Ui.sentence(this, getString(R.string.stat_games))),
                BattleUi.tile(this, R.drawable.ic_trophy, BattleUi.percent(this, wins.toDouble() / games), getString(R.string.squad_rate), if (wins * 2 >= games) BattleUi.WIN else BattleUi.LOSE),
                BattleUi.tile(this, R.drawable.ic_versus, "${whole(wins)}–${whole(games - wins)}", getString(R.string.stat_record)),
            ),
        ).below(10),
    )
}

private fun MainActivity.chartCard(box: LinearLayout, me: Me.Data, all: List<Pair<Long, Int>>) {
    val now = System.currentTimeMillis()
    val weekAgo = now - 7 * RankPage.DAY
    // The week starts from the last reading before it, so its line reaches the left edge.
    val inWeek = all.filter { it.first >= weekAgo }
    val before = all.lastOrNull { it.first < weekAgo }
    // Where the line crossed the edge, between the reading before it and the first one after.
    val edge = before?.let { b ->
        val next = inWeek.firstOrNull() ?: return@let weekAgo to b.second
        weekAgo to b.second + ((next.second - b.second) * (weekAgo - b.first).toDouble() / (next.first - b.first).coerceAtLeast(1)).toInt()
    }
    val list = if (RankPage.week) listOfNotNull(edge) + inWeek else all
    box.addView(
        Ui.card(this, 10).apply {
            addView(
                Ui.row(this@chartCard, 8).apply {
                    addView(Ui.text(this@chartCard, getString(R.string.elo), 18f, bold = true, lines = 1).grow())
                    for ((week, label) in listOf(true to R.string.rank_week, false to R.string.squad_season)) addView(
                        Ui.chip(this@chartCard, getString(label), RankPage.week == week) {
                            if (RankPage.week != week) {
                                RankPage.week = week
                                Stats.event(this@chartCard, "app_rank_range", mapOf("week" to week))
                                paintRankPage()
                            }
                        }.apply { minHeight = Ui.px(this@chartCard, 38) },
                    )
                },
            )
            if (list.size < 2) {
                addView(
                    Ui.row(this@chartCard, 12).apply {
                        minimumHeight = Ui.px(this@chartCard, 96)
                        addView(Ui.icon(this@chartCard, R.drawable.fk_up, 48))
                        addView(Ui.text(this@chartCard, getString(R.string.rank_graph_soon), 14f, Ui.MUTED).grow())
                    },
                )
                return@apply
            }
            val start = if (RankPage.week) weekAgo else minOf(Season.startMillis(this@chartCard) ?: list.first().first, list.first().first)
            val key = "${me.tag}${RankPage.week}"
            addView(
                EloChart(this@chartCard).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this@chartCard, 212))
                    show(list, start, now, animate = RankPage.shown != key)
                    RankPage.shown = key
                },
            )
            val moved = list.last().second - list.first().second
            addView(
                Ui.row(this@chartCard, 8).apply {
                    fun fact(icon: Int, value: String, label: Int, color: Int = BattleUi.INK) = addView(
                        Ui.row(this@chartCard, 8).apply {
                            addView(Ui.icon(this@chartCard, icon, 26))
                            addView(
                                Ui.column(this@chartCard).apply {
                                    addView(Ui.text(this@chartCard, value, 17f, color, bold = true, lines = 1))
                                    addView(Ui.text(this@chartCard, getString(label), 11.5f, Ui.MUTED, lines = 1))
                                }.grow(),
                            )
                        }.grow(),
                    )
                    fact(R.drawable.fk_up, if (moved > 0) "+" + whole(moved) else if (moved < 0) "−" + whole(-moved) else "0", if (RankPage.week) R.string.rank_week else R.string.squad_season, if (moved > 0) BattleUi.WIN else if (moved < 0) BattleUi.LOSE else BattleUi.INK)
                    fact(R.drawable.ic_ranked, whole(list.maxOf { it.second }), R.string.record_elo, Ui.GOLD)
                },
            )
        }.below(12),
    )
}

/**
 * The Climb (2.0, ClimbView): the road of ranks with the player and the squad
 * on it, and the day each rank was reached this season.
 */
private fun MainActivity.climbCard(box: LinearLayout, me: Me.Data, points: List<Pair<Long, Int>>) {
    val elo = me.elo ?: return
    val format = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(BattleUi.locale(this), "dMMM"), BattleUi.locale(this))
    val days = HashMap<Int, String>()
    var best = -1
    for ((n, p) in points.withIndex()) {
        val i = Ranks.index(p.second)
        // The season's first reading is where it began, not a rank reached.
        if (i > best && n > 0) days[i] = format.format(Instant.ofEpochMilli(p.first).atZone(ZoneId.systemDefault()))
        best = maxOf(best, i)
    }
    val climbers = Friends.ladder(this).mapNotNull { r ->
        r.data.elo?.let { ClimbView.Climber(r.data.tag, r.data.iconUrl, if (r.you) elo else it, r.you, r.data.supporter) }
    }.ifEmpty { listOf(ClimbView.Climber(me.tag, me.iconUrl, elo, true, false)) }
    val card = Ui.card(this, 10)
    card.addView(Ui.heading(this, R.drawable.fk_map, getString(R.string.climb_title)))
    val line = Ui.text(this, toNextRank(me), 14f, Ui.MUTED, bold = true, lines = 2)
    val view = ClimbView(this).apply {
        show(climbers, days, maxOf(elo, points.maxOfOrNull { it.second } ?: 0), animate = RankPage.climbed != me.tag)
        RankPage.climbed = me.tag
        onRank = { i ->
            val name = Battles.meta(this@climbCard).ranks[i + 1]?.name
            val at = whole(Ranks.FLOORS[i])
            val words = if (elo >= Ranks.FLOORS[i]) getString(R.string.climb_done, at) else getString(R.string.climb_to, at, whole(Ranks.FLOORS[i] - elo))
            line.text = if (name != null) "$name: $words" else words
            line.setTextColor(Ui.GOLD)
        }
        onFriend = { tag -> Friends.ladder(this@climbCard).firstOrNull { it.data.tag == tag }?.let { friendSheet(it) } }
    }
    val strip = android.widget.HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        // A road goes the same way in every language.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = Ui.rounded(this@climbCard, Ui.OUTLINE, 14, 0)
        clipToOutline = true
        addView(view, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Ui.px(this@climbCard, 232)))
    }
    card.addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 232)))
    card.addView(line)
    box.addView(card.below(12))
    strip.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            if (r - l <= 0) return
            v.removeOnLayoutChangeListener(this)
            strip.post { strip.scrollTo((view.hereX() - (r - l) * 0.45f).toInt(), 0) }
        }
    })
}

/** Two weeks of days: wins up, losses down. A tap spells a day out. */
private fun MainActivity.dayBars(box: LinearLayout, tag: String) {
    val today = LocalDate.now(ZoneId.systemDefault())
    val from = today.minusDays(13)
    val by = Tally.battles(this, tag).groupBy { BattleUi.day(it.at) }.filterKeys { !it.isBefore(from) }
    if (by.size < 2) return
    val most = by.values.maxOf { d -> maxOf(d.count { it.win }, d.count { !it.win }) }.coerceAtLeast(1)
    val open = RankPage.day?.takeIf { it in by } ?: by.keys.max()
    val locale = BattleUi.locale(this)
    box.addView(
        Ui.card(this, 10).apply {
            val wins = by.getValue(open).count { it.win }
            val losses = by.getValue(open).size - wins
            addView(
                Ui.row(this@dayBars, 8).apply {
                    minimumHeight = Ui.px(this@dayBars, 36)
                    addView(Ui.icon(this@dayBars, R.drawable.fk_calendar, 24))
                    addView(Ui.text(this@dayBars, BattleUi.dayName(this@dayBars, open), 17f, bold = true, lines = 1).grow())
                    addView(Ui.text(this@dayBars, "$wins–$losses", 19f, if (wins >= losses) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1))
                },
            )
            addView(
                Ui.row(this@dayBars, 2).apply {
                    gravity = Gravity.TOP
                    for (n in 0L..13L) {
                        val day = from.plusDays(n)
                        val games = by[day].orEmpty()
                        val won = games.count { it.win }
                        val lost = games.size - won
                        addView(
                            Ui.column(this@dayBars, 2).apply {
                                if (day == open) background = Ui.rounded(this@dayBars, getColor(R.color.surface_3), 8, 0)
                                setPadding(Ui.px(this@dayBars, 3), Ui.px(this@dayBars, 4), Ui.px(this@dayBars, 3), Ui.px(this@dayBars, 4))
                                fun half(count: Int, color: Int, up: Boolean) = addView(
                                    android.widget.FrameLayout(this@dayBars).apply {
                                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this@dayBars, 44))
                                        if (count > 0) addView(
                                            View(this@dayBars).apply { background = Ui.rounded(this@dayBars, color, 4, 0) },
                                            android.widget.FrameLayout.LayoutParams(
                                                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                                Ui.px(this@dayBars, 5 + 39f * count / most), if (up) Gravity.BOTTOM else Gravity.TOP,
                                            ),
                                        )
                                    },
                                )
                                half(won, BattleUi.WIN, true)
                                half(lost, BattleUi.LOSE, false)
                                addView(Ui.text(this@dayBars, day.dayOfMonth.toString(), 10f, if (day == open) BattleUi.INK else Ui.MUTED, bold = day == open, lines = 1).apply { gravity = Gravity.CENTER })
                                if (games.isNotEmpty()) {
                                    isClickable = true
                                    isFocusable = true
                                    contentDescription = "${day.format(DateTimeFormatter.ofPattern("d MMMM", locale))}: $won–$lost"
                                    setOnClickListener {
                                        RankPage.day = day
                                        paintRankPage()
                                    }
                                }
                            }.grow(),
                        )
                    }
                },
            )
        }.below(12),
    )
}

/** The daily goal: today's wins against it, the days in a row, and the way to change it. */
private fun MainActivity.goalCard(box: LinearLayout, tag: String) {
    val goal = Goal.goal(this)
    val wins = Goal.todayWins(this, tag)
    val streak = Goal.streak(this, tag)
    box.addView(
        Ui.card(this, 9).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { pickGoal() }
            addView(
                Ui.row(this@goalCard, 10).apply {
                    addView(Ui.icon(this@goalCard, R.drawable.fk_aim, 34))
                    addView(
                        Ui.column(this@goalCard).apply {
                            addView(Ui.text(this@goalCard, getString(R.string.goal_title), 16f, bold = true, lines = 1))
                            val line = if (goal == 0) getString(R.string.goal_line_off) else if (Goal.doneToday(this@goalCard, tag)) getString(R.string.goal_line_done) else getString(R.string.goal_line, goal)
                            addView(Ui.text(this@goalCard, line, 12.5f, Ui.MUTED, lines = 2))
                        }.grow(),
                    )
                    if (goal > 0 && streak > 0) addView(BattleUi.stat(this@goalCard, R.drawable.fk_fire, streak.toString(), 17f, Ui.GOLD))
                    if (goal > 0) addView(Ui.text(this@goalCard, "${wins.coerceAtMost(goal)}/$goal", 20f, Ui.GOLD, bold = true, lines = 1))
                    addView(Ui.icon(this@goalCard, R.drawable.ic_next, 18))
                },
            )
            if (goal > 0) addView(Ui.bar(this@goalCard, wins.toDouble() / goal, Ui.GOLD, 9))
        }.below(12),
    )
}

/** 2, 3 or 5 Ranked wins a day, or none. */
internal fun MainActivity.pickGoal() {
    val choices = Goal.CHOICES
    val labels = choices.map { if (it == 0) getString(R.string.goal_off) else it.toString() }.toTypedArray()
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.goal_pick_title)
        .setSingleChoiceItems(labels, choices.indexOf(Goal.goal(this))) { dialog, which ->
            Goal.setGoal(this, choices[which])
            dialog.dismiss()
            paintRankPage()
            Thread { Widgets.updateAll(applicationContext) }.start()
        }
        .show()
}

private fun MainActivity.recordTiles(box: LinearLayout, tag: String) {
    val r = Records.get(this, tag)
    val tiles = listOfNotNull(
        Triple(R.drawable.fk_fire, r.streak, R.string.record_streak),
        Triple(R.drawable.fk_calendar, r.day, R.string.record_day),
        Triple(R.drawable.ic_ranked, r.elo, R.string.record_elo),
        Triple(R.drawable.fk_fist, r.kills, R.string.record_kills),
        Triple(R.drawable.fk_boom, r.damage, R.string.record_damage),
    ).filter { it.second > 0 }
    if (tiles.isEmpty()) return
    box.addView(Ui.heading(this, R.drawable.fk_podium, Ui.sentence(this, getString(R.string.records_caption))).below(16))
    // Five do not fill two rows of three: the first three, then the two one-game records side by side.
    val views = tiles.map { (icon, n, label) -> BattleUi.tile(this, icon, if (label == R.string.record_damage) Combat.short(n) else whole(n), getString(label), Ui.GOLD) }
    box.addView(BattleUi.tiles(this, views.take(3), minOf(3, views.size)).below(6))
    if (views.size > 3) box.addView(BattleUi.tiles(this, views.drop(3), views.size - 3).below(8))
}
