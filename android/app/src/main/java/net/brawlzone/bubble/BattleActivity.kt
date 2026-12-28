package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.io.File

/**
 * One match of Battle History (1.50): the result, the scoreboard of both
 * teams, who banned what, what the player did in it, what the coach would have
 * picked (Coach), and how they do with that brawler and on that map. A
 * best-of-three shows its games one by one and added up.
 *
 * All from the phone's own store (Battles), so it opens at once; only a match
 * the coach has not read yet is asked of the site.
 */
class BattleActivity : AppCompatActivity() {

    companion object {
        const val TAG = "tag"
        const val GAMES = "games"
        /** Opens a player's profile in the app (HomeActivity). */
        const val ACTION_PROFILE = "net.brawlzone.bubble.OPEN_PROFILE"
        private const val ALL = -1
    }

    private lateinit var content: LinearLayout
    private lateinit var tag: String
    private var match: Battles.Match? = null
    private var leaving = false

    /** 2.3: leaving a match that was on screen is a pause for a full-screen ad (Ads.between). */
    override fun finish() {
        if (leaving || match == null) return super.finish()
        leaving = true
        Ads.between(this, "match") { super.finish() }
    }
    private var meta = Battles.Meta()
    private var open = ALL
    /** Who in this match was in an earlier one (2.0, Met). */
    private var met: List<Met.Person> = emptyList()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ads.loadBetween(this)
        tag = intent.getStringExtra(TAG) ?: ""
        val wanted = intent.getStringArrayExtra(GAMES).orEmpty().toSet()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = Ui.column(this).apply { setBackgroundResource(R.drawable.bg_screen) }
        val bar = Ui.row(this, 6).apply { setPadding(Ui.px(this@BattleActivity, 8), Ui.px(this@BattleActivity, 4), Ui.px(this@BattleActivity, 12), Ui.px(this@BattleActivity, 4)) }
        root.addView(bar)
        content = Ui.column(this).apply { setPadding(Ui.px(this@BattleActivity, 16), Ui.px(this@BattleActivity, 4), Ui.px(this@BattleActivity, 16), Ui.px(this@BattleActivity, 28)) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        content.addView(Ui.skeleton(this, listOf(170, 220, 220)))
        val app = applicationContext
        Thread {
            val all = Battles.of(app, tag)
            val found = Battles.matches(all.filter { it.t in wanted }).firstOrNull()
            val names = Battles.meta(app)
            val sums = BattleSums.of(all)
            val seen = if (found == null) emptyList() else Met.of(Battles.matches(all.filter { !it.thin }), found, (Friends.tags(app) + Account.tag(app)).toSet())
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (found == null) {
                    finish()
                    return@runOnUiThread
                }
                match = found
                meta = names
                met = seen
                open = if (found.games.size > 1) ALL else 0
                paintBar(bar, found)
                paint(sums)
            }
        }.start()
    }

    private fun paintBar(bar: LinearLayout, m: Battles.Match) {
        bar.removeAllViews()
        bar.addView(round(R.drawable.ic_back, getString(R.string.back)) { finish() })
        bar.addView(
            Ui.column(this).apply {
                val kind = if (m.first.ranked) getString(R.string.battles_ranked) else getString(R.string.menu_trophies)
                addView(Ui.text(this@BattleActivity, kind, 18f, bold = true, lines = 1))
                addView(Ui.text(this@BattleActivity, BattleUi.dayName(this@BattleActivity, BattleUi.day(m.first.at)) + ", " + BattleUi.clock(this@BattleActivity, m.first.at), 12.5f, Ui.MUTED, lines = 1))
            }.grow(),
        )
        bar.addView(round(R.drawable.ic_share, getString(R.string.roast_share)) { share() })
        FeedView.gameType(this, bar)
    }

    private fun round(icon: Int, label: String, onTap: () -> Unit): View = FrameLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@BattleActivity, 48), Ui.px(this@BattleActivity, 48))
        contentDescription = label
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
        addView(Ui.icon(this@BattleActivity, icon, 26), FrameLayout.LayoutParams(Ui.px(this@BattleActivity, 26), Ui.px(this@BattleActivity, 26), Gravity.CENTER))
    }

    private fun paint(sums: BattleSums.Sum) {
        val m = match ?: return
        content.removeAllViews()
        content.addView(hero(m))
        if (m.games.size > 1) content.addView(gamePicker(m, sums).below(12))
        val games = if (open == ALL) m.games else listOf(m.games[open])
        val coach = coach(m, sums)
        if (m.win == false && coach != null) {
            content.addView(coach)
            content.addView(RedraftUi.card(this, tag, m.first, Ui.iconTile(this, R.drawable.fk_draft, 46, 0xFF17457F.toInt()), getString(R.string.rd_open), "match").below(12))
        }
        if (games.all { it.thin }) {
            content.addView(Ui.card(this).apply { addView(Ui.text(this@BattleActivity, getString(R.string.battle_thin), 14f, Ui.MUTED)) }.below(12))
            teamsOnly(games)
        } else {
            board(games)
            bans(m.first)
            if (m.win != false && coach != null) content.addView(coach)
            duels(games)
            yours(games)
        }
        metBefore()
        record(m, sums)
        FeedView.gameType(this, content)
    }

    /** Players of this match from earlier ones: on which side they were, and how it went. */
    private fun metBefore() {
        if (met.isEmpty()) return
        content.addView(
            Ui.card(this, 9).apply {
                addView(Ui.heading(this@BattleActivity, R.drawable.fk_eyes, getString(R.string.met_title)))
                for (p in met.take(5)) {
                    fun line(r: BattleSums.Rate, words: Int) = if (r.games == 0) null else getString(words, r.games) + " (${r.wins}–${r.games - r.wins})"
                    addView(
                        Ui.row(this@BattleActivity, 11).apply {
                            addView(BattleUi.face(this@BattleActivity, meta, p.brawler, 40))
                            addView(
                                Ui.column(this@BattleActivity, 1).apply {
                                    addView(Ui.text(this@BattleActivity, p.name, 15f, bold = true, lines = 1))
                                    addView(Ui.text(this@BattleActivity, listOfNotNull(line(p.with, R.string.met_with), line(p.against, R.string.met_against)).joinToString(" · "), 13f, Ui.MUTED, lines = 2))
                                }.grow(),
                            )
                        },
                    )
                }
            }.below(12),
        )
    }

    // ------------------------------------------------------------------- the top

    private fun hero(m: Battles.Match): View {
        val g = m.first
        val (frame, body) = Ui.hero(this, when (m.win) {
            true -> 0xFF14603F.toInt()
            false -> 0xFF7A1A2C.toInt()
            null -> 0xFF33468F.toInt()
        })
        frame.minimumHeight = Ui.px(this, 176)
        val map = g.map?.let { meta.maps[it]?.icon }
        Ui.heroArt(this, frame, map, 176)
        body.addView(Ui.text(this, if (m.win == null && m.set) getString(R.string.battles_unfinished) else BattleUi.word(this, m.win), 27f, when (m.win) {
            true -> 0xFF8CF5BE.toInt()
            false -> 0xFFFFA3AF.toInt()
            null -> BattleUi.INK
        }, bold = true, lines = 1).apply { includeFontPadding = false })
        val score = if (m.set) "${m.wins}–${m.losses}" else if (g.place > 0) "#${g.place}" else null
        if (score != null) body.addView(Ui.text(this, score, 46f, bold = true, lines = 1).apply { includeFontPadding = false })
        body.addView(Ui.text(this, BattleUi.map(meta, g.map) ?: "", 18f, bold = true, lines = 2))
        // 2.6: a Ranked map opens in the guide.
        val guide = MapGuide.last(this, DraftReader.rank(this))?.map(g.map)
        if (g.ranked && guide != null) {
            body.addView(
                Ui.row(this, 5).apply {
                    addView(Ui.text(this@BattleActivity, getString(R.string.mapguide_picks), 14f, Ui.GOLD, bold = true, lines = 1).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    })
                    addView(Ui.icon(this@BattleActivity, R.drawable.ic_next, 14))
                },
            )
            frame.isClickable = true
            frame.isFocusable = true
            frame.setOnClickListener { MapsActivity.open(this, "match", guide.key) }
        }
        body.addView(
            Ui.row(this, 6).apply {
                BattleUi.modeIcon(this@BattleActivity, meta, g.mode)?.let { url ->
                    val icon = Ui.image(this@BattleActivity, 20, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    addView(icon)
                    Ui.load(this@BattleActivity, icon, url)
                }
                addView(Ui.text(this@BattleActivity, BattleUi.mode(this@BattleActivity, meta, g.mode) ?: "", 14f, 0xFFE4EAFF.toInt(), lines = 1).grow())
            },
        )
        body.addView(
            Ui.row(this, 10).apply {
                if (m.seconds > 0) addView(BattleUi.stat(this@BattleActivity, R.drawable.fk_clock, BattleUi.length(m.seconds), 14f))
                m.games.mapNotNull { it.trophies }.takeIf { it.isNotEmpty() }?.sum()?.let { addView(BattleUi.stat(this@BattleActivity, R.drawable.ic_trophy, BattleUi.signed(it), 14f)) }
                if (m.star) addView(BattleUi.stat(this@BattleActivity, R.drawable.ic_star, getString(R.string.stat_star), 14f, Ui.GOLD))
            },
        )
        return frame
    }

    private fun gamePicker(m: Battles.Match, sums: BattleSums.Sum): View = Ui.row(this, 8).apply {
        fun pick(i: Int, label: CharSequence, win: Boolean?) = addView(
            Ui.chip(this@BattleActivity, label, open == i) {
                if (open != i) {
                    open = i
                    paint(sums)
                }
            }.apply {
                setPadding(Ui.px(this@BattleActivity, 4), 0, Ui.px(this@BattleActivity, 4), 0)
                if (open != i && i != ALL) setTextColor(BattleUi.color(win))
            }.grow(),
        )
        // On a small phone the colour alone says who won, so the name fits.
        val wide = Ui.room(this@BattleActivity) >= 380
        pick(ALL, getString(R.string.battles_all), null)
        for ((i, g) in m.games.withIndex()) pick(i, getString(R.string.battle_game_n, i + 1) + if (!wide) "" else if (g.won) " ✓" else " ✗", g.win)
    }

    // ------------------------------------------------------------ the scoreboard

    /** A player's numbers over the games on screen: one game, or the whole set. */
    private class Line(val p: Battles.Player, val kills: Int, val deaths: Int, val damage: Int, val healing: Int, val taken: Int, val value: Int, val stars: Int, val fought: Boolean)

    private fun lines(games: List<Battles.Game>, mine: Boolean): List<Line> {
        val base = (if (mine) games.first().mine else games.first().foes)
        return base.mapIndexed { i, p ->
            // The same player in the set's other games: by tag, or by brawler when the names were not kept.
            val same = games.map { g ->
                val team = if (mine) g.mine else g.foes
                team.firstOrNull { p.tag != null && it.tag == p.tag } ?: team.firstOrNull { it.brawler == p.brawler } ?: team.getOrNull(i)
            }.filterNotNull()
            fun sum(of: (Battles.Player) -> Int) = same.map(of).filter { it >= 0 }.let { if (it.isEmpty()) -1 else it.sum() }
            Line(p, sum { it.kills }, sum { it.deaths }, sum { it.damage }, sum { it.healing }, sum { it.taken }, sum { it.value }, same.count { it.star }, same.any { it.fought })
        }
    }

    private fun board(games: List<Battles.Game>) {
        val g = games.first()
        val mine = lines(games, true)
        // Solo Showdown: nine strangers are a list of brawlers, not a second team.
        val foes = if (g.foes.size <= 5) lines(games, false) else emptyList()
        val all = mine + foes
        val top = listOf(all.maxOf { it.kills }, all.filter { it.fought }.minOfOrNull { it.deaths } ?: -1, all.maxOf { it.damage }, all.maxOf { it.healing })
        content.addView(team(getString(R.string.battle_yours), BattleUi.BLUE, mine, g, top).below(12))
        if (foes.isNotEmpty()) content.addView(team(getString(R.string.battle_theirs), BattleUi.RED, foes, g, top).below(10))
        else if (g.foes.isNotEmpty()) teamsOnly(games)
    }

    /** Only the brawlers are known: faces, no numbers. */
    private fun teamsOnly(games: List<Battles.Game>) {
        val foes = games.first().foes
        if (foes.isEmpty()) return
        content.addView(
            Ui.card(this, 10).apply {
                addView(Ui.text(this@BattleActivity, getString(R.string.battle_theirs), 16f, bold = true))
                for (row in foes.chunked(6)) addView(Ui.row(this@BattleActivity, 8).apply { for (p in row) addView(BattleUi.face(this@BattleActivity, meta, p.brawler, 42)) })
            }.below(10),
        )
    }

    private fun team(title: String, color: Int, rows: List<Line>, g: Battles.Game, top: List<Int>): View = Ui.column(this).apply {
        background = Ui.rounded(this@BattleActivity, getColor(R.color.surface), 18, 2)
        clipToOutline = true
        val cols = if (Ui.room(this@BattleActivity) < 350) intArrayOf(27, 27, 46, 48) else intArrayOf(34, 34, 50, 50)
        addView(
            Ui.row(this@BattleActivity).apply {
                setBackgroundColor(BattleUi.mix(color, 0xFF101A44.toInt(), 0.62f))
                setPaddingRelative(Ui.px(this@BattleActivity, 14), Ui.px(this@BattleActivity, 7), Ui.px(this@BattleActivity, 12), Ui.px(this@BattleActivity, 7))
                addView(Ui.text(this@BattleActivity, title, 15.5f, bold = true, lines = 1).grow())
                for ((i, icon) in listOf(R.drawable.fk_fist to R.string.squad_kills, R.drawable.fk_dead to R.string.stat_deaths_short, R.drawable.fk_boom to R.string.battle_damage, R.drawable.fk_heal to R.string.battle_healing).withIndex()) addView(
                    FrameLayout(this@BattleActivity).apply {
                        contentDescription = getString(icon.second)
                        addView(Ui.icon(this@BattleActivity, icon.first, 19), FrameLayout.LayoutParams(Ui.px(this@BattleActivity, 19), Ui.px(this@BattleActivity, 19), Gravity.END or Gravity.CENTER_VERTICAL))
                    },
                    LinearLayout.LayoutParams(Ui.px(this@BattleActivity, cols[i]), Ui.px(this@BattleActivity, 22)),
                )
            },
        )
        for ((n, line) in rows.withIndex()) {
            if (n > 0) addView(Ui.line(this@BattleActivity))
            addView(playerRow(line, g, color, cols, top))
        }
    }

    private fun playerRow(l: Line, g: Battles.Game, color: Int, cols: IntArray, top: List<Int>): View = Ui.row(this, 9).apply {
        val p = l.p
        if (p.you) setBackgroundColor(0x2EFFC53D)
        setPaddingRelative(Ui.px(this@BattleActivity, 11), Ui.px(this@BattleActivity, 9), Ui.px(this@BattleActivity, 12), Ui.px(this@BattleActivity, 9))
        clipChildren = false
        clipToPadding = false
        addView(BattleUi.face(this@BattleActivity, meta, p.brawler, 44, l.stars > 0, if (p.you) Ui.GOLD else color))
        addView(
            Ui.column(this@BattleActivity, 2).apply {
                addView(Ui.text(this@BattleActivity, p.name ?: BattleUi.brawler(this@BattleActivity, meta, p.brawler), 14.5f, if (p.you) Ui.GOLD else BattleUi.INK, bold = true, lines = 1))
                addView(
                    Ui.row(this@BattleActivity, 6).apply {
                        val badge = if (g.ranked && p.rank in 1..22) meta.ranks[p.rank] else null
                        if (badge != null) {
                            val view = Ui.image(this@BattleActivity, 18, 0).apply {
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                contentDescription = badge.name
                            }
                            addView(view)
                            Ui.load(this@BattleActivity, view, badge.icon)
                        } else if (!g.ranked && p.rank > 0) addView(BattleUi.stat(this@BattleActivity, R.drawable.ic_trophy, BattleUi.whole(this@BattleActivity, p.rank), 11.5f, Ui.MUTED))
                        if (l.value > 0 && BattleUi.counts(g.counts) != null) addView(
                            Ui.row(this@BattleActivity, 3).apply {
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                contentDescription = getString(BattleUi.counts(g.counts)!!) + " " + l.value
                                val icon = Ui.image(this@BattleActivity, 14, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                                addView(icon)
                                Ui.load(this@BattleActivity, icon, BattleUi.modeIcon(this@BattleActivity, meta, g.mode))
                                addView(Ui.text(this@BattleActivity, if (g.counts == "hotZoneTime") "${l.value}s" else Combat.short(l.value), 12f, BattleUi.INK, bold = true, lines = 1))
                            },
                        )
                        if (l.taken > 0 && Ui.room(this@BattleActivity) >= 385) addView(BattleUi.stat(this@BattleActivity, R.drawable.fk_tank, Combat.short(l.taken), 11.5f, Ui.MUTED))
                    },
                )
            }.grow(),
        )
        fun cell(i: Int, value: Int, show: String, best: Boolean) = addView(
            Ui.text(this@BattleActivity, if (value < 0) "–" else show, if (Ui.room(this@BattleActivity) < 350) 12.5f else 14.5f, if (value < 0) Ui.MUTED else if (best) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(Ui.px(this@BattleActivity, cols[i] - 9), LinearLayout.LayoutParams.WRAP_CONTENT)
            },
        )
        cell(0, l.kills, l.kills.toString(), l.kills > 0 && l.kills == top[0])
        cell(1, l.deaths, l.deaths.toString(), l.fought && l.deaths == top[1])
        cell(2, l.damage, Combat.short(l.damage), l.damage > 0 && l.damage == top[2])
        cell(3, l.healing, if (l.healing == 0) "–" else Combat.short(l.healing), l.healing > 0 && l.healing == top[3])
        if (p.tag != null) {
            isClickable = true
            isFocusable = true
            setOnClickListener { profile(p) }
        }
    }

    /** A player of the match: their profile, in the app. */
    private fun profile(p: Battles.Player) {
        val who = p.tag ?: return
        Stats.event(this, "app_battle_player", mapOf("you" to p.you))
        startActivity(
            Intent(this, HomeActivity::class.java).setAction(ACTION_PROFILE).putExtra(TAG, who)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    // -------------------------------------------------------------------- the bans

    private fun bans(g: Battles.Game) {
        if (g.bans.isEmpty()) return
        content.addView(
            Ui.card(this, 12).apply {
                addView(Ui.heading(this@BattleActivity, R.drawable.ic_banned, getString(R.string.battle_bans)))
                if (g.bansBoth.isNotEmpty()) addView(banRow(null, BattleUi.TIE, g.bansBoth, emptyList()))
                else {
                    if (g.bansMine.isNotEmpty()) addView(banRow(getString(R.string.battle_yours), BattleUi.BLUE, g.bansMine, g.mine))
                    if (g.bansFoes.isNotEmpty()) addView(banRow(getString(R.string.battle_theirs), BattleUi.RED, g.bansFoes, g.foes))
                }
            }.below(12),
        )
    }

    private fun banRow(title: String?, color: Int, ids: List<Int>, team: List<Battles.Player>): View = Ui.column(this, 7).apply {
        if (title != null) addView(Ui.text(this@BattleActivity, title, 12.5f, BattleUi.mix(color, 0xFFFFFFFF.toInt(), 0.7f), bold = true, lines = 1))
        addView(
            Ui.row(this@BattleActivity, 12).apply {
                gravity = Gravity.TOP
                for (id in ids) addView(
                    Ui.column(this@BattleActivity, 3).apply {
                        layoutParams = LinearLayout.LayoutParams(Ui.px(this@BattleActivity, if (ids.size > 4) 48 else 80), LinearLayout.LayoutParams.WRAP_CONTENT)
                        gravity = Gravity.CENTER_HORIZONTAL
                        addView(BattleUi.face(this@BattleActivity, meta, id, 46, rim = color, banned = true))
                        addView(Ui.text(this@BattleActivity, BattleUi.brawler(this@BattleActivity, meta, id), 12f, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                        // Who chose it: two players can ban the same brawler.
                        val by = team.filter { it.ban == id }.mapNotNull { if (it.you) getString(R.string.you) else it.name }
                        if (by.isNotEmpty()) addView(Ui.text(this@BattleActivity, by.joinToString(", "), 10.5f, Ui.MUTED, lines = 1).apply { gravity = Gravity.CENTER })
                    },
                )
            },
        )
    }

    // ------------------------------------------------------------ team against team

    private fun duels(games: List<Battles.Game>) {
        val scored = games.filter { it.scored && it.foes.size <= 5 }
        if (scored.isEmpty()) return
        fun both(of: (Battles.Player) -> Int) = scored.sumOf { g -> g.mine.sumOf { maxOf(0, of(it)) } } to scored.sumOf { g -> g.foes.sumOf { maxOf(0, of(it)) } }
        content.addView(
            Ui.card(this, 13).apply {
                addView(Ui.heading(this@BattleActivity, R.drawable.ic_versus, getString(R.string.battle_duel)))
                fun line(label: Int, n: Pair<Int, Int>, show: (Int) -> String) {
                    if (n.first + n.second > 0) addView(BattleUi.duel(this@BattleActivity, getString(label), n.first, n.second, show))
                }
                line(R.string.squad_kills, both { it.kills }) { it.toString() }
                line(R.string.battle_damage, both { it.damage }) { Combat.short(it) }
                line(R.string.battle_healing, both { it.healing }) { Combat.short(it) }
                BattleUi.counts(scored.first().counts)?.let { label -> line(label, both { it.value }) { if (scored.first().counts == "hotZoneTime") "${it}s" else Combat.short(it) } }
            }.below(12),
        )
    }

    // ------------------------------------------------------------ what the player did

    private fun yours(games: List<Battles.Game>) {
        val mine = lines(games, true)
        val you = mine.firstOrNull { it.p.you } ?: return
        if (!you.fought) return
        val foes = if (games.first().foes.size <= 5) lines(games, false) else emptyList()
        val all = (mine + foes).filter { it.fought }
        val facts = mutableListOf<Pair<Int, String>>()
        if (you.stars > 0) facts += R.drawable.ic_star to getString(R.string.stat_star) + if (you.stars > 1) " ×${you.stars}" else ""
        if (all.size > 2) {
            if (you.kills > 0 && all.none { it !== you && it.kills >= you.kills }) facts += R.drawable.fk_fist to getString(R.string.fact_kills)
            if (you.damage > 0 && all.none { it !== you && it.damage >= you.damage }) facts += R.drawable.fk_boom to getString(R.string.fact_damage)
            if (you.healing > 2000 && all.none { it !== you && it.healing >= you.healing }) facts += R.drawable.fk_heal to getString(R.string.fact_healing)
        }
        if (you.deaths == 0) facts += R.drawable.fk_tank to getString(R.string.fact_deathless)
        val teamDamage = mine.sumOf { maxOf(0, it.damage) }
        if (mine.size > 1 && teamDamage > 0 && you.damage > 0) facts += R.drawable.fk_podium to getString(R.string.fact_share, BattleUi.percent(this, you.damage.toDouble() / teamDamage))
        facts += R.drawable.fk_target to getString(R.string.kd) + " " + Combat.ratio(you.kills.toDouble() / maxOf(1, you.deaths))
        content.addView(
            Ui.card(this, 9).apply {
                val own = this@BattleActivity.tag == Account.tag(this@BattleActivity)
                val title: String = if (own) getString(R.string.battle_your_game) else you.p.name ?: Friends.last(this@BattleActivity, this@BattleActivity.tag)?.name ?: ""
                addView(Ui.heading(this@BattleActivity, R.drawable.pin_gem, title))
                for ((icon, text) in facts) addView(
                    Ui.row(this@BattleActivity, 10).apply {
                        addView(Ui.icon(this@BattleActivity, icon, 24))
                        addView(Ui.text(this@BattleActivity, text, 14.5f).grow())
                    },
                )
            }.below(12),
        )
    }

    // ------------------------------------------------------------------- the coach

    /**
     * What could have been picked instead and why (1.51, Coach): at the top of
     * a lost match, under the bans of a won one. Read once and kept, so an old
     * match opens with it; asked for now when the phone has not got it yet.
     */
    private fun coach(m: Battles.Match, sums: BattleSums.Sum): View? {
        if (!Coach.can(m.first)) return null
        val holder = Ui.column(this)
        fun paint(read: Coach.Read?) {
            if (read == null) return
            holder.addView(CoachUi.card(this, meta, m.games, m.win, read, sums, tag == Account.tag(this)).below(12))
            // 2.6: the coach said who was better; the reader says it in time.
            if (m.win == false && m.first.ranked && tag == Account.tag(this) && LostPick.better(read) != null && Ads.SOLD && DraftReader.supported() && !DraftReader.allowed(this)) {
                holder.addView(LostPick.line(this).below(12))
                Stats.event(this, "app_lost_pick", mapOf("from" to "match"))
            }
        }
        val app = applicationContext
        val known = Coach.of(app, tag)
        if (m.first.t in known) {
            paint(known[m.first.t])
            return holder
        }
        Thread {
            val got = runCatching { Coach.ask(app, tag, listOf(m)) }.getOrDefault(false)
            val names = if (got) Battles.meta(app) else null
            runOnUiThread {
                if (isFinishing || isDestroyed || names == null) return@runOnUiThread
                meta = names
                if (holder.parent == null || holder.childCount > 0) return@runOnUiThread
                paint(Coach.of(app, tag)[m.first.t])
                FeedView.gameType(this, holder)
            }
        }.start()
        return holder
    }

    // ------------------------------------------------------- with that brawler, on that map

    private fun record(m: Battles.Match, sums: BattleSums.Sum) {
        val g = m.first
        val brawler = g.you?.brawler ?: 0
        val rows = listOfNotNull(
            sums.brawlers[brawler]?.let { Triple(BattleUi.faceUrl(meta, brawler), BattleUi.brawler(this, meta, brawler), it) },
            g.map?.let { key -> sums.maps[key]?.let { Triple(BattleUi.modeIcon(this, meta, g.mode), BattleUi.map(meta, key) ?: key, it) } },
            g.mode?.let { key -> sums.modes[key]?.let { Triple(BattleUi.modeIcon(this, meta, key), BattleUi.mode(this, meta, key) ?: key, it) } },
        ).filter { it.third.games > 1 }
        if (rows.isEmpty()) return
        content.addView(
            Ui.card(this, 0).apply {
                addView(Ui.heading(this@BattleActivity, R.drawable.fk_podium, getString(R.string.battle_record)))
                for ((i, row) in rows.withIndex()) {
                    if (i > 0) addView(Ui.line(this@BattleActivity))
                    val (icon, name, r) = row
                    addView(
                        Ui.row(this@BattleActivity, 10).apply {
                            minimumHeight = Ui.px(this@BattleActivity, 50)
                            val view = Ui.image(this@BattleActivity, 30, if (i == 0) 8 else 0).apply { if (i > 0) scaleType = ImageView.ScaleType.FIT_CENTER }
                            addView(view)
                            Ui.load(this@BattleActivity, view, icon)
                            addView(
                                Ui.column(this@BattleActivity, 4).apply {
                                    addView(Ui.text(this@BattleActivity, name, 14.5f, bold = true, lines = 1))
                                    addView(Ui.winBar(this@BattleActivity, r.wins, r.games, 6))
                                }.grow(),
                            )
                            addView(Ui.text(this@BattleActivity, "${r.wins}–${r.games - r.wins}", 13.5f, Ui.MUTED, bold = true, lines = 1))
                            val share = r.wins.toDouble() / r.games
                            addView(
                                Ui.text(this@BattleActivity, BattleUi.percent(this@BattleActivity, share), 15.5f, if (share >= 0.5) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1).apply {
                                    gravity = Gravity.END
                                    layoutParams = LinearLayout.LayoutParams(Ui.px(this@BattleActivity, 50), LinearLayout.LayoutParams.WRAP_CONTENT)
                                },
                            )
                        },
                    )
                }
            }.below(12),
        )
    }

    // -------------------------------------------------------------------- sharing

    /** The page as a picture: what is on it, from the result to the bans. */
    private fun share() {
        if (content.width == 0 || content.height == 0) return
        Stats.event(this, "app_battle_share")
        // To the end of the third card: a picture as long as the page is cut by every app it is sent to.
        val last = (0 until content.childCount).map { content.getChildAt(it) }.filter { it.height > 0 }.take(if ((match?.games?.size ?: 1) > 1) 5 else 4).lastOrNull() ?: return
        val height = last.bottom + Ui.px(this, 16)
        val bitmap = Bitmap.createBitmap(content.width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(getColor(R.color.background))
        content.draw(canvas)
        val app = applicationContext
        Thread {
            val file = runCatching {
                val dir = File(app.cacheDir, "share").apply { mkdirs() }
                File(dir, "battle.png").also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }.getOrNull()
            runOnUiThread {
                if (file == null || isFinishing || isDestroyed) return@runOnUiThread
                Share.sendFile(this, file, "battle", getString(R.string.share_text))
            }
        }.start()
    }
}
