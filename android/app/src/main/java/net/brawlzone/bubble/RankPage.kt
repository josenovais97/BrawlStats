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
    RankUp.sample(this, me, season)
    rankUpCard(box, me)
    val points = EloLog.points(this, me.tag, season)
    climbCard(box, me, points)
    seasonTiles(box, me)
    RankPage.fetchOnce(this)
    chartCard(box, me, points)
    RankPage.adAt = box.childCount
    dayBars(box, me.tag)
    goalCard(box, me.tag)
    seasonGoalCard(box, me, season)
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
    // 2.5: nothing to draw in either range is one short line, not an empty card with two buttons.
    if (all.size < 2) {
        box.addView(
            Ui.card(this, 0).apply {
                addView(
                    Ui.row(this@chartCard, 12).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(Ui.icon(this@chartCard, R.drawable.fk_up, 34))
                        addView(Ui.text(this@chartCard, getString(R.string.rank_graph_soon), 14f, Ui.MUTED, lines = 3).grow())
                    },
                )
            }.below(12),
        )
        return
    }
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
        addView(view, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Ui.px(this@climbCard, 204)))
    }
    card.addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 204)))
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

/**
 * The rank-up card (2.3, RankUp): the rank just reached, the day, the season
 * so far and a Share button for the story picture. A Supporter's card is gold,
 * as their picture is; everyone else is told it can be.
 */
private fun MainActivity.rankUpCard(box: LinearLayout, me: Me.Data) {
    val m = RankUp.current(this, me.tag) ?: return
    val gold = Supporter.active(this)
    // The rank's colours are made to stand behind white words: as a frame on dark blue they need light.
    val accent = if (gold) Supporter.GOLD else BattleUi.mix(0xFFFFFFFF.toInt(), Ui.rankColor(m.index), 0.45f)
    val season = Season.current(this, me.tag)?.takeIf { it.games > 0 && (m.season == null || it.number == m.season) }
    val day = Instant.ofEpochMilli(m.at).atZone(ZoneId.systemDefault()).toLocalDate()
    box.addView(
        Ui.card(this, 12).apply {
            background = Ui.rounded(this@rankUpCard, getColor(if (gold) R.color.panel_top else R.color.surface), 18, if (gold) 3 else 2, accent)
            addView(
                Ui.row(this@rankUpCard, 12).apply {
                    addView(
                        Ui.image(this@rankUpCard, 78, 0).also {
                            it.scaleType = ImageView.ScaleType.FIT_CENTER
                            Ui.load(this@rankUpCard, it, Ranks.badge(m.index))
                        },
                    )
                    addView(
                        Ui.column(this@rankUpCard, 3).apply {
                            addView(Ui.text(this@rankUpCard, getString(R.string.rankup_title), 22f, if (gold) Supporter.GOLD else BattleUi.INK, bold = true, lines = 1))
                            addView(Ui.text(this@rankUpCard, getString(R.string.rankup_line, m.rank), 15f, bold = true, lines = 2))
                            addView(Ui.text(this@rankUpCard, BattleUi.dayName(this@rankUpCard, day), 12.5f, Ui.MUTED, lines = 1))
                        }.grow(),
                    )
                    addView(
                        Ui.icon(this@rankUpCard, R.drawable.ic_close, 22, Ui.MUTED).apply {
                            contentDescription = getString(R.string.rankup_hide)
                            isClickable = true
                            setOnClickListener {
                                RankUp.close(this@rankUpCard)
                                paintRankPage()
                            }
                        },
                    )
                },
            )
            if (season != null) addView(
                Ui.row(this@rankUpCard, 16).apply {
                    // 2.7: the same count as the season tiles under it: whoever counted more of the season (the site, for a phone that came mid-season).
                    val site = SeasonData.last(this@rankUpCard, SeasonPages.NOW)?.takeIf { it.number == null || it.number == season.number }?.games ?: 0
                    addView(BattleUi.stat(this@rankUpCard, R.drawable.fk_battles, getString(R.string.rankup_games, maxOf(season.games, site)), 13.5f))
                    season.best?.let { addView(BattleUi.stat(this@rankUpCard, R.drawable.fk_crown, it, 13.5f, if (gold) Supporter.GOLD else BattleUi.INK)) }
                },
            )
            addView(
                Ui.button(this@rankUpCard, getString(R.string.rankup_share)) {
                    Stats.event(this@rankUpCard, "app_rankup_share", mapOf("rank" to m.index))
                    Share.rankUp(this@rankUpCard, m)
                },
            )
            if (!gold && Ads.SOLD) addView(
                Ui.row(this@rankUpCard, 8).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(Ui.icon(this@rankUpCard, R.drawable.fk_supporter, 22))
                    addView(Ui.text(this@rankUpCard, getString(R.string.rankup_gold), 12.5f, Supporter.GOLD, lines = 2).grow())
                    isClickable = true
                    setOnClickListener { SupporterActivity.open(this@rankUpCard, "rankup") }
                },
            )
        }.below(12),
    )
}

/**
 * The season goal (2.3, SeasonGoal): the rank wanted by the end of the
 * season, the wins it still takes (the site's straight-win count at each
 * rank's own rate), what that is a day, and whether the elo the season has
 * gained so far a day keeps up.
 */
private fun MainActivity.seasonGoalCard(box: LinearLayout, me: Me.Data, season: Int?) {
    if (season == null || me.rankNames.size < Ranks.FLOORS.size) return
    val elo = me.elo ?: return
    val goal = SeasonGoal.get(this, me.tag, season)
    if (goal == null && me.rankIndex >= Ranks.FLOORS.lastIndex) return
    val daysLeft = SeasonData.last(this, SeasonPages.NOW)?.daysLeft
    val card = Ui.card(this, 9).apply {
        isClickable = true
        isFocusable = true
        setOnClickListener { pickSeasonGoal(me, season) }
    }
    val title: String
    val line: String
    var right: View? = null
    var bar: Pair<Double, Int>? = null
    var pace: String? = null
    if (goal == null) {
        title = getString(R.string.sgoal_title)
        line = getString(R.string.sgoal_pick, season)
    } else {
        val name = me.rankNames.getOrNull(goal) ?: ""
        title = getString(R.string.sgoal_target, name)
        val target = Ranks.FLOORS[goal]
        val points = EloLog.points(this, me.tag, season)
        val start = (points.firstOrNull()?.second ?: Ranks.FLOORS[me.rankIndex.coerceAtLeast(0)]).coerceAtMost(elo)
        if (elo >= target) {
            line = getString(R.string.sgoal_done)
            right = Ui.icon(this, R.drawable.fk_crown, 30)
            bar = 1.0 to Supporter.GOLD
        } else {
            val wins = me.winsTo.getOrNull(goal)
            val perDay = SeasonGoal.perDay(wins, daysLeft)
            line = when {
                wins == null -> getString(R.string.sgoal_unknown)
                perDay != null && daysLeft != null -> getString(R.string.sgoal_to_go_daily, wins, perDay, daysLeft)
                else -> getString(R.string.sgoal_to_go, wins)
            }
            // The elo a day since the season's first reading, against the elo a day still needed.
            val first = points.firstOrNull()
            val days = first?.let { (System.currentTimeMillis() - it.first) / 86_400_000.0 } ?: 0.0
            if (first != null && days >= 1.0 && daysLeft != null && daysLeft > 0) {
                val gained = ((elo - first.second) / days).toInt()
                val needed = ((target - elo).toDouble() / daysLeft).toInt().coerceAtLeast(1)
                val ok = gained >= needed
                right = Ui.text(this, getString(if (ok) R.string.sgoal_on_pace else R.string.sgoal_behind), 13f, if (ok) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1)
                pace = getString(R.string.sgoal_pace, gained, needed)
            }
            bar = ((elo - start).toDouble() / (target - start).coerceAtLeast(1)).coerceIn(0.0, 1.0) to Ui.rankColor(goal)
        }
    }
    card.addView(
        Ui.row(this, 10).apply {
            addView(Ui.icon(this@seasonGoalCard, R.drawable.fk_target, 34))
            addView(
                Ui.column(this@seasonGoalCard).apply {
                    addView(Ui.text(this@seasonGoalCard, title, 16f, bold = true, lines = 1))
                    addView(Ui.text(this@seasonGoalCard, line, 12.5f, Ui.MUTED, lines = 2))
                    pace?.let { addView(Ui.text(this@seasonGoalCard, it, 12f, Ui.MUTED, lines = 1)) }
                }.grow(),
            )
            right?.let { addView(it) }
            addView(Ui.icon(this@seasonGoalCard, R.drawable.ic_next, 18))
        },
    )
    bar?.let { (share, color) -> card.addView(Ui.bar(this, share, color, 9)) }
    box.addView(card.below(12))
}

/** A rank above the player's, or none; each with the wins it takes. */
private fun MainActivity.pickSeasonGoal(me: Me.Data, season: Int) {
    val ranks = ((me.rankIndex + 1).coerceAtLeast(0)..Ranks.FLOORS.lastIndex).filter { me.rankNames.getOrNull(it) != null }
    val current = SeasonGoal.get(this, me.tag, season)
    val labels = (listOf(getString(R.string.sgoal_none)) + ranks.map { i ->
        val name = me.rankNames[i]!!
        me.winsTo.getOrNull(i)?.let { getString(R.string.sgoal_item, name, it) } ?: name
    }).toTypedArray()
    val checked = if (current == null) 0 else ranks.indexOf(current).let { if (it < 0) -1 else it + 1 }
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.sgoal_pick_title)
        .setSingleChoiceItems(labels, checked) { dialog, which ->
            val pick = if (which == 0) null else ranks[which - 1]
            SeasonGoal.set(this, me.tag, season, pick)
            if (pick != null) Stats.event(this, "app_season_goal", mapOf("rank" to pick))
            dialog.dismiss()
            paintRankPage()
        }
        .show()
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
