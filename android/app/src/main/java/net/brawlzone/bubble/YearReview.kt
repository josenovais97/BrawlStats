package net.brawlzone.bubble

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The year in review (1.53, owner 2026-12-14: "make their money real
 * worth"): what the player's year adds up to, from every game on the phone.
 * A Supporter's phone holds every game kept; anyone else's the last hundred
 * days, so the review says from which day it counts.
 *
 * Shown from December 10 to the end of January (the year just gone, once
 * January comes). Everyone sees the first page; the rest and the card to
 * share are a Supporter's (YearActivity).
 */
internal object YearReview {
    const val MIN_GAMES = 20

    /** The month's story (1.53): fewer games make one. */
    const val MIN_MONTH_GAMES = 10

    data class Top(val brawler: Int, val games: Int, val wins: Int)

    data class Data(
        val year: Int,
        /** The first game counted, in ms. */
        val from: Long,
        val games: Int,
        val wins: Int,
        val losses: Int,
        val days: Int,
        val top: List<Top>,
        val bestMap: Pair<String, BattleSums.Rate>?,
        val streak: Int,
        val bestDay: Pair<LocalDate, BattleSums.Rate>?,
        val stars: Int,
        val kills: Int,
        /** The team-mate played with most: name and games. */
        val mate: Pair<String, Int>?,
        /** The enemy brawler beaten least often (six games or more). */
        val nemesis: Pair<Int, BattleSums.Rate>?,
        /** The year's highest elo: what the app saw and the site's readings of the year (1.53); 0 unknown. */
        val peakElo: Int,
        /** 1-12: a month's story (1.53) rather than the year's; 0 the year. */
        val month: Int = 0,
        /** The game's all-time best (1.53), under the rank name it had then; 0 unknown. */
        val allTimeElo: Int = 0,
        val allTimeRank: String? = null,
        /** Seconds in battles: each game's own length, its mode's usual one where the log has none. */
        val seconds: Long = 0,
        /** The longest run of games under half an hour apart: how long it lasted and its games. */
        val session: Pair<Long, Int>? = null,
        /** The hour of the day (0-23) most games were played in. */
        val hour: Int? = null,
        /** Damage dealt, all games together. */
        val damage: Long = 0,
        /** The mode played most (five games or more) and how it went. */
        val mode: Pair<String, BattleSums.Rate>? = null,
        /** The player beside everyone else in the same team games (ten games or more). */
        val lobby: Lobby? = null,
    )

    /**
     * A game's numbers against the other five players in it (1.53, owner:
     * "average damage compared to other players"): every number is a game's
     * average over [games] team games with both teams' numbers in.
     */
    data class Lobby(
        val games: Int,
        val damage: Double,
        val othersDamage: Double,
        val kills: Double,
        val othersKills: Double,
        val deaths: Double,
        val othersDeaths: Double,
        /** Games with the most damage of the player's team. */
        val topDamage: Int,
    )

    private const val SESSION_GAP_MS = 30 * 60 * 1000L

    /** A game's length the log gave, when it is a plausible one. */
    private fun timed(g: Battles.Game) = g.seconds in 20..600

    private fun lobby(list: List<Battles.Game>): Lobby? {
        var games = 0
        var damage = 0.0
        var othersDamage = 0.0
        var kills = 0.0
        var othersKills = 0.0
        var deaths = 0.0
        var othersDeaths = 0.0
        var top = 0
        for (g in list) {
            if (g.thin || !g.scored || g.all.size !in 4..6) continue
            val you = g.mine.firstOrNull { it.you } ?: continue
            val others = g.all.filter { !it.you }
            // A game whose damage the log left out says nothing about damage.
            if (you.damage <= 0 || others.none { it.damage > 0 }) continue
            games++
            damage += you.damage
            othersDamage += others.sumOf { it.damage }.toDouble() / others.size
            kills += you.kills
            othersKills += others.sumOf { it.kills }.toDouble() / others.size
            deaths += you.deaths
            othersDeaths += others.sumOf { it.deaths }.toDouble() / others.size
            if (g.mine.all { it.you || it.damage <= you.damage }) top++
        }
        if (games < 10) return null
        return Lobby(games, damage / games, othersDamage / games, kills / games, othersKills / games, deaths / games, othersDeaths / games, top)
    }

    /** Which year's review is out on [today], or null outside December 10 to January 31. */
    fun yearOn(today: LocalDate): Int? = when {
        today.monthValue == 12 && today.dayOfMonth >= 10 -> today.year
        today.monthValue == 1 -> today.year - 1
        else -> null
    }

    /**
     * The month whose story is out on [today] (1.53, owner: "more ways to make
     * people become a supporter"): the month just gone, on the first fourteen
     * days of the next, except while the year's review is out.
     */
    fun monthOn(today: LocalDate): java.time.YearMonth? =
        if (today.dayOfMonth <= 14 && yearOn(today) == null) java.time.YearMonth.from(today).minusMonths(1) else null

    fun monthOf(context: Context, tag: String = Account.tag(context)): Data? {
        if (tag.isEmpty()) return null
        val zone = ZoneId.systemDefault()
        val month = monthOn(LocalDate.now(zone)) ?: return null
        return build(Battles.of(context, tag), month.year, zone, month = month.monthValue)
    }

    /** The month's name on its own ("November"), in the app's language. */
    fun monthName(context: Context, month: Int): String =
        java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, AppLang.locale(AppLang.current(context)))

    @Volatile
    private var versusAsked = false

    fun of(context: Context, tag: String = Account.tag(context)): Data? {
        if (tag.isEmpty()) return null
        val zone = ZoneId.systemDefault()
        val year = yearOn(LocalDate.now(zone)) ?: return null
        // 1.53 (owner: "my top elo was Mythic III, it shows Mythic I"): the phone
        // only knows the elo it saw since the app came; the site's readings of
        // the year come in too. Asked for once a run (Home's thread, never the
        // main one), so an answer kept from before this came is not used.
        if (!versusAsked && android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            versusAsked = true
            runCatching { Versus.fetch(context) }
        }
        val best = Versus.allTime(context)
        return build(Battles.of(context, tag), year, zone, maxOf(Records.get(context, tag).elo, Versus.yearPeak(context)))
            ?.copy(allTimeElo = best?.first ?: 0, allTimeRank = best?.second)
    }

    /** The review from a list of games. Pure, so it is tested. */
    fun build(all: List<Battles.Game>, year: Int, zone: ZoneId, peakElo: Int = 0, month: Int = 0): Data? {
        val day = { at: Long -> Instant.ofEpochMilli(at).atZone(zone).toLocalDate() }
        val list = all.filter { day(it.at).let { d -> d.year == year && (month == 0 || d.monthValue == month) } }
        if (list.size < (if (month == 0) MIN_GAMES else MIN_MONTH_GAMES)) return null
        val sum = BattleSums.of(list)
        val records = BattleSums.records(list, zone)
        val rate = { r: BattleSums.Rate -> r.wins.toDouble() / maxOf(1, r.games) }
        val top = sum.brawlers.entries.sortedWith(compareByDescending<Map.Entry<Int, BattleSums.Rate>> { it.value.games }.thenByDescending { it.value.wins })
            .take(3).map { Top(it.key, it.value.games, it.value.wins) }
        val mate = sum.mates.values.filter { it.first.games >= 3 }.maxByOrNull { it.first.games }?.let { it.second to it.first.games }
        val nemesis = sum.foes.entries.filter { it.value.games >= 6 }
            .minWithOrNull(compareBy<Map.Entry<Int, BattleSums.Rate>> { rate(it.value) }.thenByDescending { it.value.games })?.toPair()
        // Time: the log's length of each game, or the usual length of its mode.
        val known = list.filter(::timed)
        val usual = if (known.isEmpty()) 150.0 else known.sumOf { it.seconds }.toDouble() / known.size
        val byMode = known.groupBy { it.mode }.mapValues { (_, l) -> l.sumOf { it.seconds }.toDouble() / l.size }
        val length = { g: Battles.Game -> if (timed(g)) g.seconds.toLong() else (byMode[g.mode] ?: usual).toLong() }
        var session: Pair<Long, Int>? = null
        var from = 0L
        var last = 0L
        var count = 0
        for (g in list.sortedBy { it.at }) {
            val began = g.at - length(g) * 1000
            if (count == 0 || began - last > SESSION_GAP_MS) {
                from = began
                count = 0
            }
            count++
            last = g.at
            if (count >= 3 && (session == null || last - from > session.first)) session = (last - from) to count
        }
        val hour = list.groupingBy { Instant.ofEpochMilli(it.at).atZone(zone).hour }.eachCount().maxByOrNull { it.value }?.key
        val mode = sum.modes.entries.filter { it.value.games >= 5 }.maxWithOrNull(compareBy({ it.value.games }, { it.value.wins }))?.toPair()
        return Data(
            year = year,
            from = list.minOf { it.at },
            games = list.size,
            wins = sum.wins,
            losses = sum.losses,
            days = list.mapTo(HashSet()) { day(it.at) }.size,
            top = top,
            bestMap = records.bestMap,
            streak = records.streak,
            bestDay = records.bestDay,
            stars = sum.stars,
            kills = sum.kills,
            mate = mate,
            nemesis = nemesis,
            peakElo = peakElo,
            month = month,
            seconds = list.sumOf(length),
            session = session,
            hour = hour,
            damage = sum.damage,
            mode = mode,
            lobby = lobby(list),
        )
    }
}

/**
 * Home's card for the year in review: counted off the main thread (the games
 * file can be long), kept for ten minutes, painted when ready.
 */
internal fun MainActivity.paintHomeYear() {
    val box = findViewById<android.widget.LinearLayout>(R.id.home_year) ?: return
    val ready = HomeYear.data
    // Counted again when games were saved since (a new phone has none at first), or after ten minutes.
    if (ready == null || System.currentTimeMillis() - HomeYear.at > 10 * 60 * 1000L || ready.second != Account.tag(this) || HomeYear.saved != Battles.saved) {
        if (HomeYear.busy) return
        HomeYear.busy = true
        val app = applicationContext
        val tag = Account.tag(this)
        Thread {
            val saved = Battles.saved
            val y = runCatching { YearReview.of(app, tag) ?: YearReview.monthOf(app, tag) }.getOrNull()
            HomeYear.data = y to tag
            HomeYear.saved = saved
            HomeYear.at = System.currentTimeMillis()
            HomeYear.busy = false
            runOnUiThread { if (!isFinishing && !isDestroyed) paintHomeYear() }
        }.start()
        if (ready == null || ready.second != Account.tag(this)) return
    }
    val y = ready.first
    box.removeAllViews()
    if (y == null) {
        box.visibility = android.view.View.GONE
        return
    }
    box.visibility = android.view.View.VISIBLE
    val card = Ui.row(this, 12).apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0x557A4CFF, 0x30FFC53D),
        ).apply {
            cornerRadius = Ui.px(this@paintHomeYear, 18).toFloat()
            setStroke(Ui.px(this@paintHomeYear, 2), 0x99B38AFF.toInt())
        }
        val p = Ui.px(this@paintHomeYear, 14)
        setPadding(p, Ui.px(this@paintHomeYear, 12), Ui.px(this@paintHomeYear, 12), Ui.px(this@paintHomeYear, 12))
        isClickable = true
        isFocusable = true
        setOnClickListener { YearActivity.open(this@paintHomeYear, month = y.month != 0) }
    }
    card.addView(Ui.icon(this, R.drawable.fk_podium, 46))
    val words = Ui.column(this, 2)
    val games = java.text.NumberFormat.getIntegerInstance(AppLang.locale(AppLang.current(this))).format(y.games)
    words.addView(Ui.text(this, YearActivity.title(this, y), 17f, bold = true, lines = 2))
    words.addView(Ui.text(this, getString(if (y.month != 0) R.string.month_home_body else R.string.year_home_body, games), 13f, Ui.MUTED, lines = 3))
    card.addView(words, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    card.addView(Ui.button(this, getString(R.string.year_open)) { YearActivity.open(this, month = y.month != 0) }.apply {
        minHeight = Ui.px(this@paintHomeYear, 42)
        textSize = 14f
    })
    box.addView(card)
    gameType(box)
}

internal object HomeYear {
    @Volatile var data: Pair<YearReview.Data?, String>? = null
    @Volatile var at = 0L
    @Volatile var saved = -1
    @Volatile var busy = false
}

