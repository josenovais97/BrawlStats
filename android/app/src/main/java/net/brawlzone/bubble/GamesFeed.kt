package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The Games tab (1.49; the Feed tab before, owner 2026-12-09: "Feed is kinda
 * meh, i don't mind if we remove it or redo it to make it useful").
 *
 * The feed was mostly the same streak card for each friend with nine emoji
 * buttons under it. What a player opens it for is the games: how they and
 * their friends did today. So it is now every Ranked session of the last
 * week, the player's and each friend's, newest first under a day heading,
 * each one a card with the record and its matches (Sets: a best-of-three
 * from Mythic up reads "✓ 2–1"), the brawler, the map, a Star Player and the
 * kills. All from the games the phone keeps (Tally); nothing new is sent.
 *
 * The feed's own posts that say something a game list cannot (rank-ups,
 * passing a friend, challenges, the daily puzzle, the weekly awards, and the
 * player's own streak cards with the cheers on them) stay, between the
 * sessions at their time. Friends' streak and session posts are left out:
 * their session card says the same. A tap on a friend's session opens their
 * card (FriendSheet), where the cheers are.
 */
internal object GamesFeed {
    const val ALL = 0
    const val ME = 1
    const val FRIENDS = 2
    var filter = ALL

    private const val DAYS = 7L
    private const val MAX_ITEMS = 40
    private const val MAX_SETS = 8

    data class Session(val data: Me.Data, val you: Boolean, val games: List<Tally.Battle>) {
        val start get() = games.first().at
        val end get() = games.last().at
        val sets by lazy { Sets.group(games) }
    }

    /** Kinds of feed post the session cards already say for a friend. */
    private val SAID_BY_SESSIONS = setOf("streak", "tilt", "session")

    fun sessions(context: Context): List<Session> {
        val since = System.currentTimeMillis() - DAYS * 24 * 60 * 60 * 1000
        val out = mutableListOf<Session>()
        val me = Me.last(context)
        if (me != null && filter != FRIENDS) {
            Sets.sessions(Tally.battles(context, me.tag).filter { it.at >= since }).forEach { out += Session(me, true, it) }
        }
        if (filter != ME) for (tag in Friends.tags(context)) {
            val d = Friends.last(context, tag) ?: continue
            Sets.sessions(Tally.battles(context, tag).filter { it.at >= since }).forEach { out += Session(d, false, it) }
        }
        return out.sortedByDescending { it.end }
    }

    fun posts(context: Context): List<Feed.Post> {
        val mine = Account.tag(context)
        return Feed.posts(context).filter { p ->
            val you = p.tag == mine
            when {
                filter == ME && !you -> false
                filter == FRIENDS && you -> false
                !you && p.kind in SAID_BY_SESSIONS -> false
                you && p.kind == "session" -> false
                else -> true
            }
        }
    }

    /** Brawler faces by id: the battle log's answers only cover its 25 games, so every one seen is kept. */
    fun faces(context: Context): Map<Int, String> {
        val p = context.getSharedPreferences("brawlzone-faces", Context.MODE_PRIVATE)
        val kept = runCatching { JSONObject(p.getString("faces", "{}")!!) }.getOrDefault(JSONObject())
        val all = HashMap<Int, String>()
        kept.keys().forEach { k -> k.toIntOrNull()?.let { id -> all[id] = kept.optString(k) } }
        val seen = HashMap<Int, String>()
        Me.last(context)?.icons?.let { seen.putAll(it) }
        for (tag in Friends.tags(context)) Friends.last(context, tag)?.icons?.let { seen.putAll(it) }
        if (seen.any { (id, url) -> all[id] != url }) {
            all.putAll(seen)
            val o = JSONObject()
            for ((id, url) in all) o.put(id.toString(), url)
            p.edit().putString("faces", o.toString()).apply()
        }
        return all
    }
}

/** The Games tab: filter chips, then sessions and posts by day (GamesFeed). */
internal fun MainActivity.paintGames(list: LinearLayout) {
    list.removeAllViews()
    val tag = Account.tag(this)
    if (tag.isEmpty()) return
    val hasFriends = Friends.tags(this).isNotEmpty()
    if (!hasFriends) GamesFeed.filter = GamesFeed.ALL
    if (hasFriends) {
        list.addView(
            Ui.row(this, 8).apply {
                for ((f, label) in listOf(GamesFeed.ALL to R.string.feed_all, GamesFeed.ME to R.string.feed_me, GamesFeed.FRIENDS to R.string.feed_friends)) {
                    addView(Ui.chip(this@paintGames, getString(label), GamesFeed.filter == f) {
                        if (GamesFeed.filter != f) {
                            GamesFeed.filter = f
                            Stats.event(this@paintGames, "app_games_filter", mapOf("filter" to f))
                            paintGames(list)
                        }
                    })
                }
            },
        )
    }

    val sessions = GamesFeed.sessions(this)
    val posts = GamesFeed.posts(this)
    // Newest first, sessions by their last game and posts by their time.
    val items: List<Pair<Long, Any>> = (sessions.map { it.end to it } + posts.map { it.at to it })
        .sortedByDescending { it.first }
        .take(40)
    if (items.isEmpty()) {
        list.addView(Ui.card(this, 8).apply {
            below(14)
            addView(Ui.text(this@paintGames, getString(R.string.games_empty), 14f, lines = 0))
        })
        return
    }
    val faces = GamesFeed.faces(this)
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", AppLang.locale(AppLang.current(this)))
    var lastDay: LocalDate? = null
    for ((at, item) in items) {
        val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        if (day != lastDay) {
            lastDay = day
            val label = when (day) {
                today -> getString(R.string.day_today)
                today.minusDays(1) -> getString(R.string.day_yesterday)
                else -> day.format(dayFormat).replaceFirstChar { it.titlecase(AppLang.locale(AppLang.current(this))) }
            }
            list.addView(Ui.text(this, label.uppercase(AppLang.locale(AppLang.current(this))), 12f, Ui.MUTED, bold = true).apply {
                setPadding(Ui.px(this@paintGames, 4), Ui.px(this@paintGames, 18), 0, Ui.px(this@paintGames, 2))
                letterSpacing = 0.08f
            })
        }
        when (item) {
            is GamesFeed.Session -> list.addView(sessionCard(item, faces).apply { below(8) })
            is Feed.Post -> list.addView(FeedView.inflate(this, list, item).apply { below(8) })
        }
    }
    gameType(list)
}

private fun MainActivity.sessionCard(s: GamesFeed.Session, faces: Map<Int, String>): View = Ui.card(this, 6).apply {
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(AppLang.locale(AppLang.current(this@sessionCard)))
    fun clock(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime().format(time)
    val wins = s.games.count { it.win }
    val losses = s.games.size - wins
    val bo3 = s.sets.filter { it.bo3 && it.decided }
    if (s.you) background = Ui.rounded(this@sessionCard, 0xFF2B2A55.toInt(), 18, 2, 0x99FFC53D.toInt())

    addView(
        Ui.row(this@sessionCard, 10).apply {
            gravity = Gravity.CENTER_VERTICAL
            val face = Ui.image(this@sessionCard, 38, 12)
            addView(face)
            Ui.load(this@sessionCard, face, s.data.iconUrl)
            addView(
                Ui.column(this@sessionCard, 1).apply {
                    val mark = FriendMarks.mark(this@sessionCard, s.data.tag)
                    addView(
                        Ui.text(this@sessionCard, (if (s.you) getString(R.string.you) else s.data.name) + (if (mark.isEmpty()) "" else "  $mark"), 15.5f,
                            if (s.you) Ui.GOLD else if (s.data.supporter) Supporter.GOLD else 0xFFEEF1FA.toInt(), bold = true, lines = 1),
                    )
                    val span = if (s.games.size == 1) clock(s.start) else "${clock(s.start)} – ${clock(s.end)}"
                    val extra = if (bo3.size >= 2) " · " + getString(R.string.games_sets, bo3.count { it.won }, bo3.count { !it.won }) else ""
                    addView(Ui.text(this@sessionCard, span + extra, 12.5f, Ui.MUTED, lines = 1))
                }.grow(),
            )
            addView(
                Ui.text(this@sessionCard, "$wins–$losses", 22f, if (wins >= losses) Ui.VICTORY else Ui.LOSS, bold = true, lines = 1).apply { includeFontPadding = false },
            )
        },
    )
    addView(Ui.winBar(this@sessionCard, wins, s.games.size, 6))

    val sets = s.sets.reversed()
    val modes = (if (s.you) Me.last(this@sessionCard) else s.data)?.modes.orEmpty()
    for (set in sets.take(8)) addView(setRow(set, faces, modes))
    if (sets.size > 8) addView(Ui.caption(this@sessionCard, getString(R.string.games_more, sets.size - 8)))

    if (!s.you) {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            val row = Friends.ladder(this@sessionCard).firstOrNull { it.data.tag == s.data.tag } ?: return@setOnClickListener
            friendSheet(row)
        }
    }
}

private fun MainActivity.setRow(set: Sets.GameSet, faces: Map<Int, String>, modes: Map<String, String>): View = Ui.row(this, 10).apply {
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = Ui.px(this@setRow, 40)
    val won = set.won
    val score = if (set.bo3 && set.games.size > 1) "${set.wins}–${set.losses}" else ""
    addView(
        TextView(this@setRow).apply {
            text = if (won) "✓ $score".trim() else "✗ $score".trim()
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(if (won) 0xFF06281A.toInt() else 0xFF3A0711.toInt())
            gravity = Gravity.CENTER
            background = Ui.rounded(this@setRow, if (!set.decided) Ui.MUTED else if (won) Ui.VICTORY else Ui.LOSS, 9, 0)
            layoutParams = LinearLayout.LayoutParams(Ui.px(this@setRow, 54), Ui.px(this@setRow, 28))
        },
    )
    val first = set.first
    val face = Ui.image(this@setRow, 30, 8)
    addView(face)
    Ui.load(this@setRow, face, faces[first.bid])
    addView(
        Ui.column(this@setRow).apply {
            addView(Ui.text(this@setRow, (first.brawler ?: "?") + if (set.star) "  ⭐" else "", 14f, bold = true, lines = 1))
            val where = listOfNotNull(first.map ?: first.mapKey, first.mode?.let { modes[it] }).joinToString(" · ")
            if (where.isNotEmpty()) addView(Ui.text(this@setRow, where, 12f, Ui.MUTED, lines = 1))
        }.grow(),
    )
    val fought = set.games.filter { it.fought }
    if (fought.isNotEmpty()) {
        val k = fought.sumOf { it.kills }
        val d = fought.sumOf { it.deaths }
        addView(Ui.text(this@setRow, "$k/$d", 13f, if (k >= d) 0xFFEEF1FA.toInt() else Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.END })
    }
}
