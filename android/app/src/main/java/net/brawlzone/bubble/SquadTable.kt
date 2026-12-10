package net.brawlzone.bubble

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.io.File

/**
 * The squad side by side (1.45 as a small table, 1.50 as a leaderboard; owner
 * 2026-12-10: "improve it even more if possible add more stats if there's
 * more stats to show (e.g star player)").
 *
 * Who leads each stat, as six small cards; a tap on one ranks the whole squad
 * by it, each with a bar against the leader; then the player against one
 * friend, number by number. This week comes from the games the phone keeps;
 * the season is the larger of that and what the site counted for players its
 * sampler follows (SquadSeason, 1.49).
 */
internal object SquadTable {
    const val WEEK = 0
    const val SEASON = 1
    var period = SEASON
    var sort = Stat.WINS
    var against: String? = null

    /** What the squad is ranked by: its name, its picture, how it reads and who has too few games for it. */
    enum class Stat(val label: Int, val icon: Int) {
        ELO(R.string.elo, R.drawable.ic_ranked),
        WINS(R.string.squad_wins, R.drawable.ic_trophy),
        RATE(R.string.squad_rate, R.drawable.fk_podium),
        KD(R.string.kd, R.drawable.fk_target),
        STARS(R.string.stat_star, R.drawable.ic_star),
        KILLS(R.string.stat_kills, R.drawable.fk_fist),
        DAMAGE(R.string.stat_damage_game, R.drawable.fk_boom),
        HEALING(R.string.stat_healing_game, R.drawable.fk_heal),
        DEATHLESS(R.string.stat_deathless, R.drawable.fk_tank),
        GAMES(R.string.battles_list, R.drawable.fk_battles),
    }

    data class Row(
        val data: Me.Data, val you: Boolean, val wins: Int, val games: Int,
        val fought: Int, val kills: Int, val deaths: Int, val stars: Int, val deathless: Int, val damage: Long, val healing: Long, val healed: Int,
    ) {
        val kd get() = kills.toDouble() / maxOf(1, deaths)

        /** The number behind a stat, or null with too few games to say. */
        fun value(stat: Stat): Double? = when (stat) {
            Stat.ELO -> data.elo?.toDouble()
            Stat.WINS -> wins.toDouble()
            Stat.GAMES -> games.toDouble()
            Stat.RATE -> if (games >= Combat.MIN_GAMES) wins.toDouble() / games else null
            Stat.STARS -> if (fought > 0) stars.toDouble() else null
            Stat.KD -> if (fought >= Combat.MIN_GAMES) kd else null
            Stat.KILLS -> if (fought >= Combat.MIN_GAMES) kills.toDouble() / fought else null
            Stat.DAMAGE -> if (fought >= Combat.MIN_GAMES && damage > 0) damage.toDouble() / fought else null
            Stat.HEALING -> if (healed >= Combat.MIN_GAMES) healing.toDouble() / healed else null
            Stat.DEATHLESS -> if (fought >= Combat.MIN_GAMES) deathless.toDouble() / fought else null
        }
    }

    fun show(context: android.content.Context, stat: Stat, n: Double): String = when (stat) {
        Stat.ELO, Stat.WINS, Stat.GAMES, Stat.STARS -> BattleUi.whole(context, n.toInt())
        Stat.RATE, Stat.DEATHLESS -> BattleUi.percent(context, n)
        Stat.KD -> Combat.ratio(n)
        Stat.KILLS -> Combat.one(n)
        Stat.DAMAGE, Stat.HEALING -> Combat.short(n.toInt())
    }

    /** The player and every friend with an answer, unsorted. */
    fun rows(activity: MainActivity): List<Row> {
        val season = period == SEASON
        val week = Duel.weekStart().toInstant().toEpochMilli()
        val from = if (season) Season.startMillis(activity) ?: week else week
        val site = if (season) SquadSeason.last(activity) else emptyMap()
        fun row(d: Me.Data, you: Boolean): Row {
            val games = Tally.battles(activity, d.tag).filter { it.at >= from }
            val fought = games.filter { it.fought }
            // Healing is only on the games Battle History keeps whole.
            val full = Battles.of(activity, d.tag).filter { it.ranked && it.at >= from && (it.you?.healing ?: -1) >= 0 }
            val far = site[d.tag]
            val farther = far != null && far.fought > fought.size
            return Row(
                d, you,
                wins = if (far != null && far.games > games.size) far.wins else games.count { it.win },
                games = maxOf(far?.games ?: 0, games.size),
                fought = if (farther) far!!.fought else fought.size,
                kills = if (farther) far!!.kills else fought.sumOf { it.kills },
                deaths = if (farther) far!!.deaths else fought.sumOf { it.deaths },
                stars = if (farther) far!!.stars else fought.count { it.star },
                deathless = if (farther) far!!.deathless else fought.count { it.deaths == 0 },
                damage = if (farther) far!!.damage else fought.sumOf { maxOf(0, it.damage).toLong() },
                healing = if (farther) far!!.healing else full.sumOf { it.you!!.healing.toLong() },
                healed = if (farther) far!!.fought else full.size,
            )
        }
        val list = mutableListOf<Row>()
        Me.last(activity)?.let { list += row(it, true) }
        for (tag in Friends.tags(activity)) Friends.last(activity, tag)?.let { list += row(it, false) }
        return list
    }

    fun ranked(rows: List<Row>, stat: Stat): List<Row> =
        rows.sortedWith(compareByDescending<Row> { it.value(stat) ?: -1.0 }.thenByDescending { it.wins })
}

internal fun MainActivity.paintSquadTable() {
    val box = findViewById<LinearLayout>(R.id.squad_table)
    val versus = findViewById<LinearLayout>(R.id.squad_versus)
    box.removeAllViews()
    versus.removeAllViews()
    val rows = if (Account.tag(this).isEmpty() || Friends.tags(this).isEmpty()) emptyList() else SquadTable.rows(this)
    if (rows.none { !it.you } || rows.none { it.you }) {
        box.visibility = View.GONE
        versus.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val season = SquadTable.period == SquadTable.SEASON
    val tags = rows.map { it.data.tag }
    if (season && SquadSeason.stale(this, tags)) {
        val app = applicationContext
        Thread {
            if (runCatching { SquadSeason.fetch(app, tags) }.getOrDefault(false)) runOnUiThread {
                if (!isFinishing && !isDestroyed) paintSquadTable()
            }
        }.start()
    }
    box.addView(
        Ui.row(this, 8).apply {
            for ((p, label) in listOf(SquadTable.SEASON to R.string.squad_season, SquadTable.WEEK to R.string.squad_week)) {
                addView(
                    Ui.chip(this@paintSquadTable, getString(label), SquadTable.period == p) {
                        if (SquadTable.period != p) {
                            SquadTable.period = p
                            Stats.event(this@paintSquadTable, "app_squad_period", mapOf("period" to if (p == SquadTable.SEASON) "season" else "week"))
                            paintSquadTable()
                        }
                    }.grow(),
                )
            }
        },
    )

    // Who leads what. Stats nobody has numbers for are left out.
    val crowned = listOf(SquadTable.Stat.WINS, SquadTable.Stat.RATE, SquadTable.Stat.KD, SquadTable.Stat.STARS, SquadTable.Stat.DAMAGE, SquadTable.Stat.HEALING)
        .mapNotNull { stat -> SquadTable.ranked(rows, stat).first().takeIf { (it.value(stat) ?: 0.0) > 0 }?.let { stat to it } }
    if (crowned.isNotEmpty()) box.addView(BattleUi.tiles(this, crowned.map { (stat, r) -> leaderTile(stat, r) }).below(12))

    val stats = SquadTable.Stat.values().filter { stat -> rows.any { (it.value(stat) ?: 0.0) > 0 } }
    if (SquadTable.sort !in stats) SquadTable.sort = stats.firstOrNull() ?: SquadTable.Stat.WINS
    val stat = SquadTable.sort
    val ranked = SquadTable.ranked(rows, stat)
    val best = ranked.first().value(stat)?.takeIf { it > 0 } ?: 1.0
    box.addView(
        Ui.card(this, 0).apply {
            setPadding(Ui.px(this@paintSquadTable, 12), Ui.px(this@paintSquadTable, 12), Ui.px(this@paintSquadTable, 12), Ui.px(this@paintSquadTable, 8))
            val strip = Ui.strip(this@paintSquadTable, 6) {
                for (s in stats) addView(
                    Ui.chip(this@paintSquadTable, Icons.line(this@paintSquadTable, s.icon, " " + getString(s.label), Ui.px(this@paintSquadTable, 14).toFloat()), s == stat) {
                        pickStat(s)
                    }.apply {
                        minHeight = Ui.px(this@paintSquadTable, 40)
                        tag = s
                    },
                )
            }
            addView(strip)
            // The open stat stays in sight after the list is drawn again.
            strip.post { strip.findViewWithTag<View>(stat)?.let { strip.scrollTo((it.left - Ui.px(this@paintSquadTable, 60)).coerceAtLeast(0), 0) } }
            for ((i, r) in ranked.withIndex()) addView(boardRow(i, r, stat, best).below(if (i == 0) 10 else 4))
        }.below(12),
    )
    gameType(box)

    val me = rows.first { it.you }
    val friends = ranked.filter { !it.you }
    val friend = friends.firstOrNull { it.data.tag == SquadTable.against } ?: friends.first()
    versus.visibility = View.VISIBLE
    if (friends.size > 1) versus.addView(
        Ui.strip(this, 8) {
            for (f in friends) addView(
                Ui.image(this@paintSquadTable, 46, 13).apply {
                    val on = f.data.tag == friend.data.tag
                    background = Ui.rounded(this@paintSquadTable, getColor(R.color.surface_3), 13, if (on) 3 else 2, if (on) Ui.GOLD else Ui.OUTLINE)
                    val p = Ui.px(this@paintSquadTable, if (on) 3 else 2)
                    setPadding(p, p, p, p)
                    alpha = if (on) 1f else 0.7f
                    contentDescription = f.data.name
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        SquadTable.against = f.data.tag
                        paintSquadTable()
                    }
                    Ui.load(this@paintSquadTable, this, f.data.iconUrl)
                },
            )
        }.below(10),
    )
    val card = versusCard(me, friend)
    versus.addView(card.below(10))
    versus.addView(Ui.button(this, getString(R.string.squad_share), gold = false) { shareVersus(card) }.below(10))
    gameType(versus)
}

private fun MainActivity.pickStat(stat: SquadTable.Stat) {
    if (SquadTable.sort == stat) return
    SquadTable.sort = stat
    Stats.event(this, "app_squad_stat", mapOf("stat" to stat.name.lowercase()))
    paintSquadTable()
}

/** One stat's leader: their face, the number, the stat. */
private fun MainActivity.leaderTile(stat: SquadTable.Stat, r: SquadTable.Row): View = Ui.column(this, 2).apply {
    gravity = Gravity.CENTER_HORIZONTAL
    val on = SquadTable.sort == stat
    background = Ui.rounded(this@leaderTile, getColor(R.color.surface_2), 14, if (on) 3 else 2, if (on) Ui.GOLD else Ui.OUTLINE)
    setPadding(Ui.px(this@leaderTile, 5), Ui.px(this@leaderTile, 9), Ui.px(this@leaderTile, 5), Ui.px(this@leaderTile, 9))
    isClickable = true
    isFocusable = true
    setOnClickListener { pickStat(stat) }
    addView(
        android.widget.FrameLayout(this@leaderTile).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.px(this@leaderTile, 50), Ui.px(this@leaderTile, 46))
            val face = Ui.image(this@leaderTile, 42, 12)
            addView(face, android.widget.FrameLayout.LayoutParams(Ui.px(this@leaderTile, 42), Ui.px(this@leaderTile, 42), Gravity.START or Gravity.TOP))
            Ui.load(this@leaderTile, face, r.data.iconUrl)
            addView(Ui.icon(this@leaderTile, stat.icon, 22), android.widget.FrameLayout.LayoutParams(Ui.px(this@leaderTile, 22), Ui.px(this@leaderTile, 22), Gravity.END or Gravity.BOTTOM))
        },
    )
    addView(Ui.text(this@leaderTile, SquadTable.show(this@leaderTile, stat, r.value(stat) ?: 0.0), 18f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
    addView(Ui.text(this@leaderTile, if (r.you) getString(R.string.you) else r.data.name, 12.5f, if (r.you) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
    addView(Ui.text(this@leaderTile, getString(stat.label), 10.5f, Ui.MUTED, lines = 2).apply { gravity = Gravity.CENTER })
}

/** One player on the board: place, face, name, a bar against the leader, the number. */
private fun MainActivity.boardRow(i: Int, r: SquadTable.Row, stat: SquadTable.Stat, best: Double): View = Ui.row(this, 10).apply {
    minimumHeight = Ui.px(this@boardRow, 56)
    setPaddingRelative(Ui.px(this@boardRow, 6), Ui.px(this@boardRow, 4), Ui.px(this@boardRow, 10), Ui.px(this@boardRow, 4))
    if (r.you) background = Ui.rounded(this@boardRow, 0x33FFC53D, 12, 0)
    val n = r.value(stat)
    if (i == 0 && (n ?: 0.0) > 0) addView(Ui.icon(this@boardRow, R.drawable.fk_crown, 24))
    else addView(
        Ui.text(this@boardRow, (i + 1).toString(), 15f, Ui.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(Ui.px(this@boardRow, 24), LinearLayout.LayoutParams.WRAP_CONTENT)
        },
    )
    addView(Rings.portrait(this@boardRow, r.data.iconUrl, if (r.you) Rings.own(this@boardRow) else Rings.shown(r.data.supporter, r.data.ring), 40, 12))
    addView(
        Ui.column(this@boardRow, 5).apply {
            // 1.48: the squad's streaks (FriendMarks); 1.47: a Bubble Supporter's name in gold.
            val mark = FriendMarks.mark(this@boardRow, r.data.tag)
            addView(
                Ui.text(
                    this@boardRow, (if (r.you) getString(R.string.you) else r.data.name) + if (mark.isEmpty()) "" else "  $mark", 15f,
                    if (r.you || r.data.supporter) Ui.GOLD else BattleUi.INK, bold = true, lines = 1,
                ),
            )
            addView(Ui.bar(this@boardRow, (n ?: 0.0) / best, if (i == 0) Ui.GOLD else Ui.OTHER, 8))
        }.grow(),
    )
    addView(
        Ui.column(this@boardRow).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.px(this@boardRow, 66), LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(Ui.text(this@boardRow, n?.let { SquadTable.show(this@boardRow, stat, it) } ?: "–", 17f, if (n == null) Ui.MUTED else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.END })
            if (stat != SquadTable.Stat.GAMES) addView(Ui.text(this@boardRow, getString(R.string.games_n, if (stat == SquadTable.Stat.ELO || stat == SquadTable.Stat.WINS || stat == SquadTable.Stat.RATE) r.games else r.fought), 10.5f, Ui.MUTED, lines = 1).apply { gravity = Gravity.END })
        },
    )
    if (!r.you) {
        isClickable = true
        isFocusable = true
        setOnClickListener { Friends.ladder(this@boardRow).firstOrNull { it.data.tag == r.data.tag }?.let { friendSheet(it) } }
    }
}

/** You and a friend, number by number. */
private fun MainActivity.versusCard(me: SquadTable.Row, friend: SquadTable.Row): LinearLayout = Ui.card(this, 12).apply {
    addView(
        Ui.row(this@versusCard, 8).apply {
            val a = Ui.image(this@versusCard, 46, 13)
            addView(a)
            Ui.load(this@versusCard, a, me.data.iconUrl)
            addView(Ui.text(this@versusCard, getString(R.string.you), 16f, Ui.GOLD, bold = true, lines = 1).grow())
            addView(Ui.icon(this@versusCard, R.drawable.ic_versus, 30))
            addView(Ui.text(this@versusCard, friend.data.name, 16f, bold = true, lines = 1).apply { gravity = Gravity.END }.grow())
            val b = Ui.image(this@versusCard, 46, 13)
            addView(b)
            Ui.load(this@versusCard, b, friend.data.iconUrl)
        },
    )
    // How many of the lines each side takes, then the lines.
    val lines = SquadTable.Stat.values().mapNotNull { stat ->
        val a = me.value(stat)
        val b = friend.value(stat)
        if (a == null || b == null || a + b <= 0) null else Triple(stat, a, b)
    }
    val judged = lines.filter { it.first != SquadTable.Stat.GAMES }
    val mine = judged.count { it.second > it.third }
    val theirs = judged.count { it.third > it.second }
    addView(
        Ui.row(this@versusCard, 10).apply {
            gravity = Gravity.CENTER
            addView(Ui.text(this@versusCard, "$mine", 30f, if (mine >= theirs) BattleUi.WIN else BattleUi.INK, bold = true).apply { includeFontPadding = false })
            addView(Ui.text(this@versusCard, "–", 24f, Ui.MUTED, bold = true).apply { includeFontPadding = false })
            addView(Ui.text(this@versusCard, "$theirs", 30f, if (theirs >= mine) BattleUi.WIN else BattleUi.INK, bold = true).apply { includeFontPadding = false })
        },
    )
    for ((stat, a, b) in lines) addView(
        Ui.column(this@versusCard, 5).apply {
            addView(
                Ui.row(this@versusCard, 5).apply {
                    addView(Ui.text(this@versusCard, SquadTable.show(this@versusCard, stat, a), 15.5f, if (a > b) BattleUi.WIN else BattleUi.INK, bold = true, lines = 1).grow())
                    addView(Ui.icon(this@versusCard, stat.icon, 17))
                    addView(Ui.text(this@versusCard, getString(stat.label), 12.5f, Ui.MUTED, lines = 1))
                    addView(Ui.text(this@versusCard, SquadTable.show(this@versusCard, stat, b), 15.5f, if (b > a) BattleUi.WIN else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.END }.grow())
                },
            )
            addView(
                Ui.row(this@versusCard, 3).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this@versusCard, 8))
                    fun part(n: Double, color: Int) = addView(
                        View(this@versusCard).apply { background = Ui.rounded(this@versusCard, color, 4, 0) },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (n / (a + b)).toFloat().coerceAtLeast(0.02f)),
                    )
                    part(a, Ui.GOLD)
                    part(b, Ui.OTHER)
                },
            )
        },
    )
    addView(Ui.text(this@versusCard, getString(if (SquadTable.period == SquadTable.SEASON) R.string.squad_season else R.string.squad_since_monday), 11.5f, Ui.MUTED))
}

/** What happened in the squad (the Feed tab of 1.47): rank-ups, streaks, challenges, awards, with reactions. */
internal fun MainActivity.paintSquadNews() {
    val box = findViewById<LinearLayout>(R.id.squad_news)
    box.removeAllViews()
    val posts = if (Account.tag(this).isEmpty() || Friends.tags(this).isEmpty()) emptyList() else Feed.posts(this)
    if (posts.isEmpty()) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    box.addView(
        Ui.heading(this, R.drawable.fk_megaphone, getString(R.string.feed_title), if (posts.size > 4) getString(R.string.widget_rewards_link) else null) {
            startActivity(android.content.Intent(this, FeedActivity::class.java))
        },
    )
    for (p in posts.take(4)) box.addView(FeedView.inflate(this, box, p).apply { below(8) })
    gameType(box)
}

/** The card as a picture, through the same share sheet as the others. */
private fun MainActivity.shareVersus(card: View) {
    if (card.width == 0 || card.height == 0) return
    val pad = Ui.px(this, 18)
    val bitmap = Bitmap.createBitmap(card.width + pad * 2, card.height + pad * 2, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(getColor(R.color.background))
    canvas.translate(pad.toFloat(), pad.toFloat())
    card.draw(canvas)
    val app = applicationContext
    Thread {
        val file = runCatching {
            val dir = File(app.cacheDir, "share").apply { mkdirs() }
            File(dir, "duel.png").also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }.getOrNull()
        runOnUiThread {
            if (file == null || isFinishing || isDestroyed) return@runOnUiThread
            Share.sendFile(this, file, "duel", getString(R.string.share_text))
        }
    }.start()
}
