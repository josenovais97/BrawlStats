package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

/**
 * Brawler levels (2.1, owner 2026-12-16: "best idea on this bunch"): every
 * brawler played in Ranked levels up with the player's wins, and its frame
 * goes from bronze to silver, gold and diamond.
 *
 * The phone forgets games after a hundred days (Battles), and the site knows
 * games from before the app was installed, so wins are counted season by
 * season: for each season and brawler the most either of them has ever said,
 * kept for good. A season's count only grows, so a level never drops.
 *
 * Maps level up the same way since 2.2 (owner 2026-12-16: "this is all fun, do
 * that"), with steps of their own and counted by week: the site has no wins
 * per map, and no week has more games than the phone keeps.
 */
internal object Levels {

    data class Count(val games: Int = 0, val wins: Int = 0, val stars: Int = 0) {
        operator fun plus(o: Count) = Count(games + o.games, wins + o.wins, stars + o.stars)
        fun most(o: Count) = Count(maxOf(games, o.games), maxOf(wins, o.wins), maxOf(stars, o.stars))
    }

    /** One Ranked game as the count needs it: played with, or on, [of]. */
    data class Played<K>(val at: Long, val of: K, val win: Boolean, val star: Boolean)

    /** The frames: the level each starts at, and its metal from light to dark. */
    enum class Tier(val from: Int, val label: Int, val light: Int, val mid: Int, val dark: Int) {
        NONE(0, 0, 0xFF5A6A9E.toInt(), 0xFF2E3C74.toInt(), 0xFF141D45.toInt()),
        BRONZE(1, R.string.tier_bronze, 0xFFF7C592.toInt(), 0xFFC7773A.toInt(), 0xFF6B3413.toInt()),
        SILVER(5, R.string.tier_silver, 0xFFFFFFFF.toInt(), 0xFFB4C2DA.toInt(), 0xFF55648A.toInt()),
        GOLD(10, R.string.theme_gold, 0xFFFFF6C8.toInt(), 0xFFFFC22E.toInt(), 0xFFA35C00.toInt()),
        DIAMOND(15, R.string.theme_diamond, 0xFFF2FDFF.toInt(), 0xFF6FDDFF.toInt(), 0xFF2467D8.toInt()),
        ;

        companion object {
            fun of(level: Int): Tier = values().last { level >= it.from }
        }
    }

    /** The wins each level from 1 takes, and how many more every level past the last of them. */
    class Steps(private val beyond: Int, private vararg val steps: Int) {
        fun winsFor(level: Int): Int = when {
            level <= 0 -> 0
            level <= steps.size -> steps[level - 1]
            else -> steps.last() + (level - steps.size) * beyond
        }

        fun level(wins: Int): Int {
            if (wins >= steps.last()) return steps.size + (wins - steps.last()) / beyond
            return steps.indexOfLast { wins >= it } + 1
        }
    }

    /**
     * Read off four thousand Ranked players on 2026-12-16: in six weeks half
     * of them win 13 games or more with their best brawler, one in ten 50.
     * Silver is a brawler someone plays, gold a main, diamond a season or two
     * of one. The website has the same steps (lib/brawler-levels).
     */
    val BRAWLERS = Steps(30, 1, 2, 3, 5, 8, 11, 15, 20, 25, 30, 38, 47, 57, 68, 80, 95, 112, 132, 155, 180)

    /**
     * Nobody chooses the map, so its wins come slower and spread out. Read off
     * the players with the most games on 2026-12-16: 24 maps in two weeks, 35
     * wins on the best one and 20 on the third. Diamond is a map played for a
     * season or two by everyone else.
     */
    val MAPS = Steps(15, 1, 2, 3, 4, 6, 8, 10, 12, 15, 18, 21, 25, 30, 35, 40, 46, 53, 61, 70, 80)

    fun winsFor(level: Int): Int = BRAWLERS.winsFor(level)
    fun level(wins: Int): Int = BRAWLERS.level(wins)

    /** A brawler's level, or a [map]'s (then [id] is 0), and how far the next one is. */
    data class Standing(val id: Int, val count: Count, val map: String? = null) {
        private val steps get() = if (map != null) MAPS else BRAWLERS
        val key get() = map ?: id.toString()
        val level = steps.level(count.wins)
        val tier get() = Tier.of(level)
        private val from get() = steps.winsFor(level)
        /** The wins the next level starts at. */
        val next get() = steps.winsFor(level + 1)
        val left get() = next - count.wins
        val share get() = (count.wins - from).toDouble() / (next - from)
    }

    private fun day(key: String): Long = LocalDate.parse(key).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /**
     * What is kept, with what the phone ([played]) and the site ([site], by
     * season) say now: a season's first day ("" before the first one known)
     * to brawler to count. [starts] are the first days of the seasons known.
     */
    fun <K> count(
        kept: Map<String, Map<K, Count>>,
        starts: Collection<String>,
        played: List<Played<K>>,
        site: Map<String, Map<K, Count>>,
    ): Map<String, Map<K, Count>> {
        val keys = (kept.keys + starts + site.keys).filter { it.isNotEmpty() }.distinct().sorted()
        // A season learned of that is older than any before: its games were counted as "before", so that part starts again.
        val known = kept.keys.filter { it.isNotEmpty() }.minOrNull()
        val base = if (keys.isNotEmpty() && (known == null || keys.first() < known)) kept - "" else kept
        val days = keys.map { it to day(it) }
        val phone = played.groupBy { g -> days.lastOrNull { it.second <= g.at }?.first ?: "" }.mapValues { (_, games) ->
            games.groupBy { it.of }.mapValues { (_, l) -> Count(l.size, l.count { it.win }, l.count { it.star }) }
        }
        val out = HashMap<String, Map<K, Count>>()
        for (key in base.keys + phone.keys + site.keys) {
            val parts = listOfNotNull(base[key], phone[key], site[key])
            val all = HashMap<K, Count>()
            for (part in parts) for ((id, c) in part) all[id] = all[id]?.most(c) ?: c
            out[key] = all
        }
        return out
    }

    fun <K> totals(kept: Map<String, Map<K, Count>>): Map<K, Count> {
        val out = HashMap<K, Count>()
        for (season in kept.values) for ((id, c) in season) out[id] = out[id]?.plus(c) ?: c
        return out
    }

    // ------------------------------------------------------------ on the phone

    private const val PREFS = "brawlzone-levels"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun <K> write(all: Map<String, Map<K, Count>>) = JSONObject().apply {
        for ((season, list) in all) put(season, JSONObject().apply { for ((id, c) in list) put(id.toString(), JSONArray().put(c.games).put(c.wins).put(c.stars)) })
    }.toString()

    private fun <K : Any> read(raw: String?, key: (String) -> K?): Map<String, Map<K, Count>> {
        val o = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return o.keys().asSequence().associateWith { season ->
            val s = o.optJSONObject(season) ?: JSONObject()
            s.keys().asSequence().mapNotNull { id ->
                val a = s.optJSONArray(id) ?: return@mapNotNull null
                (key(id) ?: return@mapNotNull null) to Count(a.optInt(0), a.optInt(1), a.optInt(2))
            }.toMap()
        }
    }

    private val best = compareByDescending<Standing> { it.count.wins }.thenByDescending { it.count.games }.thenBy { it.key }

    /** Every brawler won or lost with, the highest level first. */
    fun of(context: Context, tag: String): List<Standing> =
        totals(read(prefs(context).getString("l_$tag", null), String::toIntOrNull)).map { Standing(it.key, it.value) }.sortedWith(best)

    /** The same for the maps. */
    fun maps(context: Context, tag: String): List<Standing> =
        totals(read(prefs(context).getString("m_$tag", null)) { it }).map { Standing(0, it.value, it.key) }.sortedWith(best)

    /** Counts again from the games on the phone and the seasons the site sent. Off the main thread. True when something moved. */
    @Synchronized
    fun update(context: Context, tag: String): Boolean {
        if (tag.isEmpty()) return false
        val now = if (tag == Account.tag(context)) SeasonData.last(context, SeasonPages.NOW) else null
        val last = if (tag == Account.tag(context)) SeasonData.last(context, SeasonPages.LAST) else null
        val today = LocalDate.now(ZoneOffset.UTC).toString()
        val site = listOfNotNull(now, last).filter { it.from != null }.associate { s ->
            s.from!! to s.brawlers.associate { it.id to Count(it.games, it.wins) }
        }
        // A season that has ended with no word of the next yet: what is played since is the next one's.
        val starts = site.keys + listOfNotNull(now?.to?.takeIf { it <= today })
        val games = Battles.of(context, tag).filter { it.ranked }
        val maps = maps(context, tag, games)
        val played = games.mapNotNull { g ->
            val you = g.you?.takeIf { it.brawler > 0 } ?: return@mapNotNull null
            Played(g.at, you.brawler, g.win == true, you.star)
        }
        val raw = prefs(context).getString("l_$tag", null)
        val before = read(raw, String::toIntOrNull)
        val text = write(count(before, starts, played, site))
        val full = now != null && last != null
        if (full && !ready(context, tag)) prefs(context).edit().putBoolean("full_$tag", true).apply()
        if (totals(before) == totals(read(text, String::toIntOrNull)) && raw != null) return maps
        prefs(context).edit().putString("l_$tag", text).apply()
        return true
    }

    /** The Mondays (UTC) games were played after: the weeks the maps are counted in. */
    fun weeks(times: Collection<Long>): Set<String> = times.mapTo(HashSet()) { at ->
        Instant.ofEpochMilli(at).atZone(ZoneOffset.UTC).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    }

    private fun maps(context: Context, tag: String, games: List<Battles.Game>): Boolean {
        val played = games.mapNotNull { g -> Played(g.at, g.map ?: return@mapNotNull null, g.win == true, g.you?.star == true) }
        val raw = prefs(context).getString("m_$tag", null)
        val before = read(raw) { it }
        val now = count(before, weeks(played.map { it.at }), played, emptyMap())
        if (raw != null && totals(before) == totals(now)) return false
        prefs(context).edit().putString("m_$tag", write(now)).apply()
        return true
    }

    /** Both seasons the site sends are in: until then a level may still jump, and that is no level-up. */
    fun ready(context: Context, tag: String): Boolean = prefs(context).getBoolean("full_$tag", false)

    /** Asks for both seasons where they are missing or old, then counts. Off the main thread. */
    fun refresh(context: Context, tag: String): Boolean {
        if (tag == Account.tag(context)) for (which in listOf(SeasonPages.NOW, SeasonPages.LAST)) {
            // The last season does not change any more: one answer is enough.
            val need = SeasonData.last(context, which) == null || (which == SeasonPages.NOW && SeasonData.isStale(context, which))
            if (need) runCatching { SeasonData.fetch(context, which) }
        }
        return update(context, tag)
    }

    data class Up(val standing: Standing, val from: Int) {
        val framed get() = Tier.of(from) != standing.tier
    }

    private fun seenKey(tag: String, maps: Boolean) = if (maps) "mseen_$tag" else "seen_$tag"

    /** Levels gained since the collection was last looked at, new frames first. None before it was opened once. */
    fun ups(context: Context, tag: String, list: List<Standing>, maps: Boolean = false): List<Up> {
        val raw = prefs(context).getString(seenKey(tag, maps), null) ?: return emptyList()
        val seen = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        return list.mapNotNull { s -> seen.optInt(s.key, 0).let { from -> if (s.level > from) Up(s, from) else null } }
            .sortedWith(compareByDescending<Up> { it.framed }.thenByDescending { it.standing.level })
    }

    fun markSeen(context: Context, tag: String, list: List<Standing>, maps: Boolean = false) {
        if (!maps && !ready(context, tag)) return
        val o = JSONObject()
        for (s in list) if (s.level > 0) o.put(s.key, s.level)
        prefs(context).edit().putString(seenKey(tag, maps), o.toString()).apply()
    }

    fun forget(context: Context, tag: String) =
        prefs(context).edit().remove("l_$tag").remove("seen_$tag").remove("full_$tag").remove("m_$tag").remove("mseen_$tag").apply()
}
