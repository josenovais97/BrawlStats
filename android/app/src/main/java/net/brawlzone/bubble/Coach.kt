package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * The coach (1.51, owner 2026-12-10: "on battle history i would add like a
 * coach, if you picked this you could have won since its stronger or
 * counters").
 *
 * `/api/bubble/coach` reads a finished 3v3 and answers what the player could
 * have picked instead from the brawlers they own, with the draft's chance and
 * the reasons. A match never changes, so an answer is asked for once and kept
 * beside the history (files/battles/coach-TAG.json); [sum] adds the answers up
 * into what to pick, ban and stop picking.
 */
internal object Coach {

    /** [edge] in points of win rate. */
    data class Edge(val id: Int, val edge: Double)

    data class Pick(val id: Int, val chance: Double, val map: Double?, val beats: List<Edge>, val mate: Edge?)

    data class Read(
        /** The draft as it was, 0-100. */
        val chance: Double,
        val pick: Pick,
        val hard: Edge?,
        val better: List<Pick>,
        val ban: Edge?,
    )

    /** The most games one request reads (the site's own limit). */
    private const val BATCH = 12
    private const val MAX = 400
    private const val RETRY_MS = 2 * 60 * 1000L
    /** The first brawler's id, Shelly's own: until 2.2 this asked for more than it, so no game with Shelly had a coach. */
    private const val ID = 16_000_000

    private val kept = ConcurrentHashMap<String, Map<String, Read?>>()
    private val failed = ConcurrentHashMap<String, Long>()

    private fun file(context: Context, tag: String) = File(File(context.filesDir, "battles").apply { mkdirs() }, "coach-$tag.json")

    /** Two teams of three on a known map, with every pick known. */
    fun can(g: Battles.Game): Boolean =
        !g.thin && g.win != null && g.map != null && '~' !in g.map && g.mine.size == 3 && g.foes.size == 3 && g.all.all { it.brawler >= ID } && g.mine.any { it.you }

    /** Everything kept for this player, by a match's first game. Null: asked, and there was nothing to say. Reads the disk the first time. */
    fun of(context: Context, tag: String): Map<String, Read?> = kept[tag] ?: load(context, tag).also { kept[tag] = it }

    private fun load(context: Context, tag: String): Map<String, Read?> {
        val o = runCatching { JSONObject(file(context, tag).readText()) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.optJSONObject(it)?.let(::parse) }
    }

    /** Asks about the matches not read yet, newest first. Off the main thread. True when anything new came back. */
    @Synchronized
    fun ask(context: Context, tag: String, matches: List<Battles.Match>, most: Int = BATCH): Boolean {
        if (!Account.isValid(tag) || System.currentTimeMillis() - (failed[tag] ?: 0L) < RETRY_MS) return false
        val have = of(context, tag)
        val missing = matches.map { it.first }.filter { can(it) && it.t !in have }.sortedByDescending { it.at }.take(most)
        var any = false
        for (batch in missing.chunked(BATCH)) {
            val query = batch.joinToString("") { "&g=" + URLEncoder.encode(line(it), "UTF-8") }
            val body = Http.get("${Http.SITE}/api/bubble/coach?tag=$tag&lang=${AppLang.current(context)}$query").takeIf { it.code == 200 }?.body
            val j = body?.let { runCatching { JSONObject(it) }.getOrNull() }
            val answers = j?.optJSONArray("games")
            if (j == null || answers == null || answers.length() != batch.size) {
                failed[tag] = System.currentTimeMillis()
                break
            }
            Battles.keepNames(context, j)
            keep(context, tag, batch.map { it.t }, answers)
            any = true
        }
        return any
    }

    private fun keep(context: Context, tag: String, times: List<String>, answers: JSONArray) {
        val all = runCatching { JSONObject(file(context, tag).readText()) }.getOrDefault(JSONObject())
        for ((i, t) in times.withIndex()) all.put(t, answers.optJSONObject(i) ?: JSONObject())
        // Battle times sort as text, so the oldest go first.
        for (old in all.keys().asSequence().toList().sortedDescending().drop(MAX)) all.remove(old)
        val part = File(file(context, tag).path + ".part")
        runCatching {
            part.writeText(all.toString())
            part.renameTo(file(context, tag))
        }
        kept[tag] = all.keys().asSequence().associateWith { all.optJSONObject(it)?.let(::parse) }
    }

    fun forget(context: Context, tag: String) {
        file(context, tag).delete()
        kept.remove(tag)
    }

    /** `map~tier~mine~theirs~bans`, the player first, as lib/coach reads it. */
    fun line(g: Battles.Game): String {
        fun ids(list: List<Int>) = list.filter { it >= ID }.joinToString(",") { (it - ID).toString() }
        val mine = g.mine.sortedByDescending { it.you }
        return listOf(g.map, tier(g), ids(mine.map { it.brawler }), ids(g.foes.map { it.brawler }), ids(g.bans.distinct())).joinToString("~")
    }

    /** The lobby's rank, the middle one of the six, or 0 for a trophy game. */
    private fun tier(g: Battles.Game): Int {
        if (!g.ranked) return 0
        val tiers = g.all.map { it.rank }.filter { it in 1..22 }.sorted()
        return if (tiers.isEmpty()) 0 else tiers[tiers.size / 2]
    }

    private fun parse(o: JSONObject): Read? {
        val pick = o.optJSONObject("pick")?.let(::pick) ?: return null
        return Read(
            chance = o.optDouble("chance", 50.0),
            pick = pick,
            hard = edge(o.optJSONObject("hard")),
            better = list(o.optJSONArray("better")).mapNotNull(::pick),
            ban = edge(o.optJSONObject("ban")),
        )
    }

    private fun pick(o: JSONObject): Pick? {
        val id = o.optInt("id").takeIf { it > 0 } ?: return null
        return Pick(
            id, o.optDouble("chance", 50.0), if (o.isNull("map")) null else o.optDouble("map"),
            list(o.optJSONArray("beats")).mapNotNull(::edge), edge(o.optJSONObject("with")),
        )
    }

    private fun edge(o: JSONObject?): Edge? = o?.optInt("id")?.takeIf { it > 0 }?.let { Edge(it, o.optDouble("edge", 0.0)) }

    private fun list(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    // --------------------------------------------------------------- adding up

    class Row(val match: Battles.Match, val read: Read)

    /** A brawler the coach keeps coming back to: in how many matches, and the maps it was for. */
    class Often(val id: Int, val times: Int, val maps: List<String>, val instead: List<Int>)

    /** With [most] deaths or fewer against more than that: games and wins of each. */
    class Deaths(val most: Int, val few: BattleSums.Rate, val many: BattleSums.Rate)

    class Sum(
        val rows: List<Row>,
        val ahead: BattleSums.Rate,
        val behind: BattleSums.Rate,
        val picks: List<Often>,
        val bans: List<Often>,
        /** The player's own brawlers that keep losing, worst first, with what would have been better. */
        val drop: List<Triple<Int, BattleSums.Rate, Int?>>,
        val deaths: Deaths?,
        /** Lost matches a pick would have changed the most. */
        val worst: List<Row>,
    ) {
        val lost get() = rows.count { it.match.win == false }
    }

    private const val OFTEN = 2
    private const val MIN_DROP = 4

    /** [matches] newest first. Plain arithmetic, so it can be tested. */
    fun sum(matches: List<Battles.Match>, reads: Map<String, Read?>): Sum {
        val rows = matches.mapNotNull { m -> reads[m.first.t]?.let { Row(m, it) } }
        val lost = rows.filter { it.match.win == false }
        fun rate(list: List<Row>) = BattleSums.Rate().apply { for (r in list) if (r.match.win != null) { games++; if (r.match.win == true) wins++ } }

        fun often(of: (Row) -> List<Int>): List<Often> = lost.flatMap { r -> of(r).map { it to r } }.groupBy({ it.first }, { it.second })
            .filterValues { it.size >= OFTEN }
            .map { (id, list) ->
                Often(
                    id, list.size,
                    list.mapNotNull { it.match.first.map }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(2),
                    list.map { it.read.pick.id }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(2),
                )
            }
            .sortedByDescending { it.times }

        val own = rows.groupBy { it.read.pick.id }
        val drop = own.mapNotNull { (id, list) ->
            val r = rate(list)
            if (r.games < MIN_DROP || r.wins * 5 > r.games * 2) return@mapNotNull null
            val instead = list.flatMap { it.read.better.map { p -> p.id } }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            Triple(id, r, instead)
        }.sortedBy { it.second.wins.toDouble() / it.second.games }

        return Sum(
            rows = rows,
            ahead = rate(rows.filter { it.read.chance >= EVEN_TO }),
            behind = rate(rows.filter { it.read.chance <= EVEN_FROM }),
            picks = often { r -> r.read.better.map { it.id } }.take(4),
            bans = often { r -> listOfNotNull(r.read.ban?.id?.takeIf { r.match.first.ranked }) }.take(4),
            drop = drop.take(2),
            deaths = deaths(matches.flatMap { it.games }),
            worst = lost.filter { it.read.better.isNotEmpty() }.sortedByDescending { it.read.better.first().chance - it.read.chance }.take(4),
        )
    }

    /** Between these a draft is even, as in the review's verdict. */
    const val EVEN_FROM = 45.0
    const val EVEN_TO = 55.0

    /** The number of deaths that splits the player's games most clearly into won and lost. */
    fun deaths(games: List<Battles.Game>): Deaths? {
        val known = games.filter { it.win != null && it.foes.size == 3 && it.you?.fought == true }
        if (known.size < 16) return null
        var best: Deaths? = null
        var gap = 0.2
        for (most in 1..6) {
            val few = BattleSums.Rate()
            val many = BattleSums.Rate()
            for (g in known) (if (g.you!!.deaths <= most) few else many).add(g)
            if (few.games < 6 || many.games < 6) continue
            val now = few.wins.toDouble() / few.games - many.wins.toDouble() / many.games
            if (now > gap) {
                gap = now
                best = Deaths(most, few, many)
            }
        }
        return best
    }
}
