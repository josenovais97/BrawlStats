package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Brawler levels (2.1, owner 2026-12-16: "best idea on this bunch"): every
 * brawler played in Ranked levels up with the player's wins, and its frame
 * goes from bronze to silver, gold and diamond.
 *
 * The phone forgets games after a hundred days (Battles), and the site knows
 * games from before the app was installed, so wins are counted season by
 * season: for each season and brawler the most either of them has ever said,
 * kept for good. A season's count only grows, so a level never drops.
 */
internal object Levels {

    data class Count(val games: Int = 0, val wins: Int = 0, val stars: Int = 0) {
        operator fun plus(o: Count) = Count(games + o.games, wins + o.wins, stars + o.stars)
        fun most(o: Count) = Count(maxOf(games, o.games), maxOf(wins, o.wins), maxOf(stars, o.stars))
    }

    /** One Ranked game as the count needs it. */
    data class Played(val at: Long, val brawler: Int, val win: Boolean, val star: Boolean)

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

    /**
     * Wins for each level from 1. Read off four thousand Ranked players on
     * 2026-12-16: in six weeks half of them win 13 games or more with their
     * best brawler, one in ten 50. Silver is a brawler someone plays, gold a
     * main, diamond a season or two of one.
     */
    private val STEPS = intArrayOf(1, 2, 3, 5, 8, 11, 15, 20, 25, 30, 38, 47, 57, 68, 80, 95, 112, 132, 155, 180)
    /** Past the last of them every level takes this many more. */
    private const val BEYOND = 30

    fun winsFor(level: Int): Int = when {
        level <= 0 -> 0
        level <= STEPS.size -> STEPS[level - 1]
        else -> STEPS.last() + (level - STEPS.size) * BEYOND
    }

    fun level(wins: Int): Int {
        if (wins >= STEPS.last()) return STEPS.size + (wins - STEPS.last()) / BEYOND
        return STEPS.indexOfLast { wins >= it } + 1
    }

    /** A brawler's level and how far the next one is. */
    data class Standing(val id: Int, val count: Count) {
        val level = level(count.wins)
        val tier get() = Tier.of(level)
        private val from get() = winsFor(level)
        private val to get() = winsFor(level + 1)
        val left get() = to - count.wins
        val share get() = (count.wins - from).toDouble() / (to - from)
    }

    /** Season's first day ("" before the first one known) to brawler to count. */
    private fun day(key: String): Long = LocalDate.parse(key).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /**
     * What is kept, with what the phone ([played]) and the site ([site], by
     * season) say now. [starts] are the first days of the seasons known.
     */
    fun count(
        kept: Map<String, Map<Int, Count>>,
        starts: Collection<String>,
        played: List<Played>,
        site: Map<String, Map<Int, Count>>,
    ): Map<String, Map<Int, Count>> {
        val keys = (kept.keys + starts + site.keys).filter { it.isNotEmpty() }.distinct().sorted()
        // A season learned of that is older than any before: its games were counted as "before", so that part starts again.
        val known = kept.keys.filter { it.isNotEmpty() }.minOrNull()
        val base = if (keys.isNotEmpty() && (known == null || keys.first() < known)) kept - "" else kept
        val days = keys.map { it to day(it) }
        val phone = played.groupBy { g -> days.lastOrNull { it.second <= g.at }?.first ?: "" }.mapValues { (_, games) ->
            games.groupBy { it.brawler }.mapValues { (_, l) -> Count(l.size, l.count { it.win }, l.count { it.star }) }
        }
        val out = HashMap<String, Map<Int, Count>>()
        for (key in base.keys + phone.keys + site.keys) {
            val parts = listOfNotNull(base[key], phone[key], site[key])
            val all = HashMap<Int, Count>()
            for (part in parts) for ((id, c) in part) all[id] = all[id]?.most(c) ?: c
            out[key] = all
        }
        return out
    }

    fun totals(kept: Map<String, Map<Int, Count>>): Map<Int, Count> {
        val out = HashMap<Int, Count>()
        for (season in kept.values) for ((id, c) in season) out[id] = out[id]?.plus(c) ?: c
        return out
    }

    // ------------------------------------------------------------ on the phone

    private const val PREFS = "brawlzone-levels"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun write(all: Map<String, Map<Int, Count>>) = JSONObject().apply {
        for ((season, list) in all) put(season, JSONObject().apply { for ((id, c) in list) put(id.toString(), JSONArray().put(c.games).put(c.wins).put(c.stars)) })
    }.toString()

    private fun read(raw: String?): Map<String, Map<Int, Count>> {
        val o = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return o.keys().asSequence().associateWith { season ->
            val s = o.optJSONObject(season) ?: JSONObject()
            s.keys().asSequence().mapNotNull { id ->
                val a = s.optJSONArray(id) ?: return@mapNotNull null
                (id.toIntOrNull() ?: return@mapNotNull null) to Count(a.optInt(0), a.optInt(1), a.optInt(2))
            }.toMap()
        }
    }

    /** Every brawler won or lost with, the highest level first. */
    fun of(context: Context, tag: String): List<Standing> =
        totals(read(prefs(context).getString("l_$tag", null))).map { Standing(it.key, it.value) }
            .sortedWith(compareByDescending<Standing> { it.count.wins }.thenByDescending { it.count.games }.thenBy { it.id })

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
        val played = Battles.of(context, tag).filter { it.ranked }.mapNotNull { g ->
            val you = g.you?.takeIf { it.brawler > 0 } ?: return@mapNotNull null
            Played(g.at, you.brawler, g.win == true, you.star)
        }
        val raw = prefs(context).getString("l_$tag", null)
        val text = write(count(read(raw), starts, played, site))
        val full = now != null && last != null
        if (full && !ready(context, tag)) prefs(context).edit().putBoolean("full_$tag", true).apply()
        if (totals(read(raw)) == totals(read(text)) && raw != null) return false
        prefs(context).edit().putString("l_$tag", text).apply()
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

    /** Whether the collection has been opened once: before that nothing in it is a level-up. */
    fun opened(context: Context, tag: String): Boolean = prefs(context).contains("seen_$tag")

    /** Levels gained since the collection was last looked at, new frames first. */
    fun ups(context: Context, tag: String, list: List<Standing> = of(context, tag)): List<Up> {
        val raw = prefs(context).getString("seen_$tag", null) ?: return emptyList()
        val seen = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        return list.mapNotNull { s -> seen.optInt(s.id.toString(), 0).let { from -> if (s.level > from) Up(s, from) else null } }
            .sortedWith(compareByDescending<Up> { it.framed }.thenByDescending { it.standing.level })
    }

    fun markSeen(context: Context, tag: String, list: List<Standing>) {
        if (!ready(context, tag)) return
        val o = JSONObject()
        for (s in list) if (s.level > 0) o.put(s.id.toString(), s.level)
        prefs(context).edit().putString("seen_$tag", o.toString()).apply()
    }

    fun forget(context: Context, tag: String) =
        prefs(context).edit().remove("l_$tag").remove("seen_$tag").remove("full_$tag").apply()
}
