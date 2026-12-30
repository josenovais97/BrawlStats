package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * The Player Card's numbers (2.0, owner 2026-12-15: "I want this version to be
 * real good! 2.0!"): `/api/bubble/rating` answers with an overall (0-99), six
 * stats each placed among every Ranked player with the same brawlers, what
 * kind of player that makes, and the brawler the card is drawn with.
 *
 * Works for any tag, so friends have cards too. The last answer stays on the
 * phone, with the overall of each day it was asked for: "84, up 2 this week"
 * and the line on the card's page come from there.
 */
internal object Rating {

    /** A stat on the card: its score (40-99) and where that is ("Top 12%"). */
    data class Stat(val key: String, val score: Int, val top: Int)

    /** The overalls a rank's cards have (2.1: no card of a lower rank beats one of a higher rank), and the rank after it. */
    data class Band(val rank: String, val from: Int, val to: Int, val next: String?, val nextFrom: Int, val nextIcon: String?)

    data class Data(
        val tag: String,
        val name: String,
        val rank: String?,
        val rankIndex: Int,
        val rankIcon: String?,
        val brawler: Int,
        val brawlerName: String?,
        val art: String?,
        val supporter: Boolean,
        /** A Supporter's finish: the colour of their profile (Supporter.THEMES), "" for gold. Null without one. */
        val theme: String?,
        val players: Int,
        val days: Int,
        /** 0 when there are too few Ranked games for a card. */
        val overall: Int,
        val type: String,
        val games: Int,
        val stats: List<Stat>,
        /** Null in an answer from before the rank set the range. */
        val band: Band? = null,
        /** The first day with a game in the card (YYYY-MM-DD, 2.7.1); null from an older site. */
        val from: String? = null,
    ) {
        val ready get() = overall > 0 && stats.size == STATS.size
        fun stat(key: String) = stats.firstOrNull { it.key == key }
    }

    /** What a stat is called, its picture, and how to raise it. */
    class Kind(val key: String, val label: Int, val icon: Int, val tip: Int)

    val STATS = listOf(
        Kind("wins", R.string.card_stat_wins, R.drawable.ic_trophy, R.string.card_tip_wins),
        Kind("damage", R.string.battle_damage, R.drawable.fk_boom, R.string.card_tip_damage),
        Kind("kills", R.string.squad_kills, R.drawable.fk_fist, R.string.card_tip_kills),
        Kind("survival", R.string.card_stat_survival, R.drawable.fk_shield, R.string.card_tip_survival),
        Kind("star", R.string.stat_star, R.drawable.ic_star, R.string.card_tip_star),
        Kind("pool", R.string.card_stat_pool, R.drawable.ic_brawlers, R.string.card_tip_pool),
    )

    fun kind(key: String) = STATS.first { it.key == key }

    /** The card's title: what the player is. */
    fun type(key: String): Int = when (key) {
        "wins" -> R.string.card_type_wins
        "damage" -> R.string.card_type_damage
        "kills" -> R.string.card_type_kills
        "survival" -> R.string.card_type_survival
        "star" -> R.string.card_type_star
        "pool" -> R.string.card_type_pool
        else -> R.string.card_type_complete
    }

    private const val PREFS = "brawlzone-card"
    private const val FRESH_MS = 30 * 60 * 1000L
    /** Days of overalls kept: two years. */
    private const val HISTORY = 730

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun url(context: Context, tag: String, since: String? = null): String {
        // A Supporter's own pick of brawler, also while their badge is hidden and the site does not know it.
        val pick = if (tag == Account.tag(context) && Supporter.active(context)) Supporter.cover(context) else 0
        return "${Http.SITE}/api/bubble/rating?tag=$tag&lang=${AppLang.current(context)}" + (if (pick > 0) "&b=$pick" else "") + (if (since != null) "&since=$since" else "")
    }

    /** How a card is finished here: the player's own from this phone, a friend's as the site says. */
    fun finish(context: Context, d: Data): CardFinish = when {
        d.tag != Account.tag(context) -> CardFinish.of(d)
        Supporter.active(context) -> CardFinish.foil(Supporter.theme(context))
        else -> CardFinish.rank(d.rankIndex)
    }

    fun parse(body: String): Data? {
        val j = JSONObject(body)
        fun text(o: JSONObject, key: String) = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
        val tag = text(j, "tag") ?: return null
        val b = j.optJSONObject("brawler")
        // Ranked only (2.7): an answer kept from before can be from normal battles, and is no card.
        val c = j.optJSONObject("card")?.takeIf { it.optString("basis") != "log" }
        val stats = c?.optJSONArray("stats")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val s = a.optJSONObject(i) ?: return@mapNotNull null
                Stat(s.optString("k"), s.optInt("s").coerceIn(0, 99), s.optInt("t", 100).coerceIn(1, 100))
            }
        }.orEmpty()
        // In the app's own order, and only the ones it knows.
        val known = STATS.mapNotNull { k -> stats.firstOrNull { it.key == k.key } }
        return Data(
            tag = tag,
            name = j.optString("name"),
            rank = text(j, "rank"),
            rankIndex = j.optInt("rankIndex", -1),
            rankIcon = text(j, "rankIcon"),
            brawler = b?.optInt("id", 0) ?: 0,
            brawlerName = b?.let { text(it, "name") },
            art = b?.let { text(it, "art") }?.takeIf { it.startsWith("https://") },
            supporter = j.optBoolean("supporter"),
            theme = if (j.optBoolean("supporter")) text(j, "theme")?.takeIf { it != "gold" } ?: "" else null,
            players = j.optInt("players"),
            days = j.optInt("days"),
            overall = c?.optInt("overall", 0)?.coerceIn(0, 99) ?: 0,
            type = c?.optString("type") ?: "complete",
            games = c?.optInt("games", 0) ?: 0,
            stats = known,
            band = c?.optJSONObject("band")?.let { r ->
                val next = r.optJSONObject("next")
                Band(text(r, "rank") ?: "", r.optInt("from"), r.optInt("to"), next?.let { text(it, "rank") }, next?.optInt("from", 0) ?: 0, next?.let { text(it, "icon") }?.takeIf { it.startsWith("https://") })
            }?.takeIf { it.rank.isNotEmpty() && it.to > it.from },
            from = c?.let { text(it, "from") }?.takeIf { DAY.matches(it) },
        )
    }

    private val DAY = Regex("""\d{4}-\d{2}-\d{2}""")

    /** The last answer for a tag, the player's or a friend's. */
    fun last(context: Context, tag: String): Data? =
        prefs(context).getString("card_$tag", null)?.let { runCatching { parse(it) }.getOrNull() }

    fun stale(context: Context, tag: String): Boolean {
        val p = prefs(context)
        return p.getString("lang_$tag", null) != AppLang.current(context) || System.currentTimeMillis() - p.getLong("at_$tag", 0L) > FRESH_MS
    }

    /** Off the main thread. Null when the site did not answer. */
    fun fetch(context: Context, tag: String): Data? {
        if (!Account.isValid(tag)) return null
        val body = Http.get(url(context, tag)).takeIf { it.code == 200 }?.body ?: return null
        val data = runCatching { parse(body) }.getOrNull() ?: return null
        prefs(context).edit()
            .putString("card_$tag", body).putString("lang_$tag", AppLang.current(context)).putLong("at_$tag", System.currentTimeMillis())
            .apply()
        if (data.ready && tag == Account.tag(context)) {
            // 2.1: overalls from before the rank set the range do not compare with today's: the line starts again.
            if (data.band != null && !prefs(context).getBoolean("v2_$tag", false)) prefs(context).edit().remove("days_$tag").putBoolean("v2_$tag", true).apply()
            note(context, tag, LocalDate.now().toEpochDay(), data.overall)
        }
        return data
    }

    /**
     * A card from `since` on (YYYY-MM-DD), for a comparison on the same days
     * (2.7.1). Off the main thread, and never kept: the saved card and its line
     * stay the four weeks'.
     */
    fun fetchSince(context: Context, tag: String, since: String): Data? {
        if (!Account.isValid(tag) || !DAY.matches(since)) return null
        val body = Http.get(url(context, tag, since)).takeIf { it.code == 200 }?.body ?: return null
        return runCatching { parse(body) }.getOrNull()
    }

    /** From the hourly check: the player's own card once or twice a day, so its line has a point a day. */
    fun background(context: Context) {
        val tag = Account.tag(context).ifEmpty { return }
        if (System.currentTimeMillis() - prefs(context).getLong("at_$tag", 0L) > 10 * 60 * 60 * 1000L) fetch(context, tag)
    }

    // ---------------------------------------------------------------- day by day

    /** The overall of each day, oldest first: epoch day to overall. */
    fun history(context: Context, tag: String): List<Pair<Long, Int>> = readHistory(prefs(context).getString("days_$tag", null))

    internal fun readHistory(raw: String?): List<Pair<Long, Int>> {
        val a = runCatching { JSONArray(raw ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return (0 until a.length() / 2).map { a.optLong(it * 2) to a.optInt(it * 2 + 1) }
    }

    /** The day's overall: the last one asked for that day is the one that counts. */
    internal fun withDay(days: List<Pair<Long, Int>>, day: Long, overall: Int): List<Pair<Long, Int>> =
        (days.filter { it.first < day } + (day to overall)).takeLast(HISTORY)

    private fun note(context: Context, tag: String, day: Long, overall: Int) {
        val a = JSONArray()
        for ((d, o) in withDay(history(context, tag), day, overall)) a.put(d).put(o)
        prefs(context).edit().putString("days_$tag", a.toString()).apply()
    }

    /** How the overall moved against about a week ago, or null with less than two days to compare. */
    fun change(context: Context, tag: String): Int? = change(history(context, tag))

    internal fun change(days: List<Pair<Long, Int>>): Int? {
        val now = days.lastOrNull() ?: return null
        val before = days.lastOrNull { it.first <= now.first - 7 } ?: days.first()
        return if (before.first == now.first) null else now.second - before.second
    }

    // ------------------------------------------------------------- the first look

    /** Whether the player has opened their card: until then it lies face down on Home. */
    fun opened(context: Context, tag: String): Boolean = prefs(context).getBoolean("open_$tag", false)

    fun markOpened(context: Context, tag: String) = prefs(context).edit().putBoolean("open_$tag", true).apply()

    /** The stat worth working on: the lowest one. */
    fun weakest(data: Data): Stat? = data.stats.minByOrNull { it.score }

    fun forget(context: Context, tag: String) =
        prefs(context).edit().remove("card_$tag").remove("at_$tag").remove("lang_$tag").apply()
}
