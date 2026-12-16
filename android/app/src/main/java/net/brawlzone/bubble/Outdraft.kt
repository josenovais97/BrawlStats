package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * "Outdraft the Bubble" (2.1): a Ranked draft against the app. Three bans a
 * side, then the picks in Ranked's order (one, two, two, one), and the draft
 * is scored the way the bubble's own board scores one: each side's win rates
 * on the map plus its matchups against the other three.
 *
 * Everything comes in one answer a rank (`/api/bubble/outdraft`), kept for a
 * day, so a draft is played without the network. The opponent plays with the
 * numbers of the rank chosen: Mythic picks something good, Legendary one of
 * the best, Masters one of the two best after thinking of the answer to them.
 */
internal object Outdraft {

    val RANKS = listOf("mythic", "legendary", "masters")

    data class Named(val name: String, val icon: String?, val color: Int? = null)
    data class Board(val mode: String, val key: String, val name: String, val picture: String?, val pool: List<Int>, val rate: Map<Int, Double>)

    class Data(
        val rank: String,
        /** Slug to name and badge, for every opponent. */
        val ranks: Map<String, Named>,
        val modes: Map<String, Named>,
        val boards: List<Board>,
        val brawlers: Map<Int, Brawlers.One>,
        private val index: Map<Int, Int>,
        private val vs: Array<IntArray>,
    ) {
        /** What meeting [other] does to [id]'s win rate. */
        fun edge(id: Int, other: Int): Double {
            val a = index[id] ?: return 0.0
            val b = index[other] ?: return 0.0
            return vs[a][b] / 1000.0
        }
    }

    // ---------------------------------------------------------------- the score

    /** One brawler here against that line-up: its rate on the map moved by its matchups. */
    fun worth(d: Data, b: Board, id: Int, against: List<Int>): Double =
        (b.rate[id] ?: 0.5) + if (against.isEmpty()) 0.0 else against.sumOf { d.edge(id, it) } / against.size

    private fun side(d: Data, b: Board, team: List<Int>, against: List<Int>): Double =
        if (team.isEmpty()) 0.5 else team.sumOf { worth(d, b, it, against) } / team.size

    /** The same spread as the site's draft chance (lib/draft-autopsy SPREAD). */
    private const val SPREAD = 2.5

    /** The chance of [mine] against [theirs] on this map, 0..1. */
    fun chance(d: Data, b: Board, mine: List<Int>, theirs: List<Int>): Double {
        fun logit(p: Double) = p.coerceIn(0.05, 0.95).let { ln(it / (1 - it)) }
        return 1 / (1 + exp(-SPREAD * (logit(side(d, b, mine, theirs)) - logit(side(d, b, theirs, mine)))))
    }

    data class Better(val out: Int, val into: Int, val chance: Double)

    /** The one swap that would have helped most, or null when nothing left was worth half a point more. */
    fun better(d: Data, b: Board, mine: List<Int>, theirs: List<Int>, open: Collection<Int>): Better? {
        val now = chance(d, b, mine, theirs)
        return mine.flatMap { out -> open.map { into -> Better(out, into, chance(d, b, mine.map { if (it == out) into else it }, theirs)) } }
            .maxByOrNull { it.chance }?.takeIf { it.chance >= now + 0.005 }
    }

    // ------------------------------------------------------------- the opponent

    /** Ranked's order: one pick, then two and two, then the last one. True where it is the player's turn. */
    fun order(youFirst: Boolean): List<Boolean> = listOf(true, false, false, true, true, false).map { it == youFirst }

    fun ban(b: Board, rank: String, random: Random): List<Int> {
        val from = when (rank) { "masters" -> 5; "legendary" -> 7; else -> 12 }
        return b.pool.sortedByDescending { b.rate[it] ?: 0.0 }.take(from).shuffled(random).take(BANS)
    }

    /** The Bubble's next pick, with [left] picks of the player's still to come. */
    fun pick(d: Data, b: Board, rank: String, mine: List<Int>, theirs: List<Int>, open: Collection<Int>, left: Int, random: Random): Int {
        val ranked = open.map { it to chance(d, b, mine + it, theirs) }.sortedByDescending { it.second }
        return when (rank) {
            // One of the two best, after thinking of the player's best answer to each. Always the very best could
            // hardly be beaten (played out 2026-12-16: 24% won with perfect picks; this way 45%, a good player 25%).
            "masters" -> (
                if (left == 0) ranked
                else ranked.take(9).sortedByDescending { (id, _) -> open.filter { it != id }.minOfOrNull { r -> chance(d, b, mine + id, theirs + r) } ?: 0.0 }
            ).take(2).random(random).first
            "legendary" -> ranked.take(3).random(random).first
            else -> ranked.take(8).random(random).first
        }
    }

    const val BANS = 3
    const val PICKS = 3

    // ------------------------------------------------------------ data and record

    private const val PREFS = "brawlzone-outdraft"
    private const val FRESH_MS = 24 * 60 * 60 * 1000L
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun file(context: Context, rank: String) = File(context.filesDir, "outdraft-$rank-${AppLang.current(context)}.json")
    private val kept = HashMap<String, Data>()

    fun last(context: Context, rank: String): Data? {
        val key = "$rank-${AppLang.current(context)}"
        synchronized(kept) { kept[key] }?.let { return it }
        return runCatching { parse(file(context, rank).readText()) }.getOrNull()?.also { synchronized(kept) { kept[key] = it } }
    }

    fun stale(context: Context, rank: String): Boolean = System.currentTimeMillis() - file(context, rank).lastModified() > FRESH_MS

    /** Off the main thread. The kept answer when the site gives none. */
    fun fetch(context: Context, rank: String): Data? {
        val key = "$rank-${AppLang.current(context)}"
        val body = Http.get("${Http.SITE}/api/bubble/outdraft?rank=$rank&lang=${AppLang.current(context)}").takeIf { it.code == 200 }?.body
        val data = body?.let { runCatching { parse(it) }.getOrNull() } ?: return last(context, rank)
        runCatching { file(context, rank).writeText(body) }
        synchronized(kept) { kept[key] = data }
        return data
    }

    fun parse(body: String): Data {
        val j = JSONObject(body)
        fun https(o: JSONObject, key: String) = o.optString(key).takeIf { it.startsWith("https://") }
        fun ints(a: JSONArray) = IntArray(a.length()) { a.optInt(it) }
        val list = j.getJSONArray("brawlers")
        val brawlers = (0 until list.length()).map { i -> list.getJSONObject(i).let { Brawlers.One(it.getInt("id"), it.optString("n"), https(it, "i"), null) } }
        val vs = j.getJSONArray("vs")
        val modes = j.getJSONObject("modes")
        val ranks = j.getJSONArray("ranks")
        val maps = j.getJSONArray("maps")
        val boards = (0 until maps.length()).map { i ->
            val m = maps.getJSONObject(i)
            val pool = ints(m.getJSONArray("pool"))
            val rate = ints(m.getJSONArray("rate"))
            Board(m.getString("m"), m.getString("k"), m.optString("n").ifEmpty { m.getString("k") }, https(m, "i"), pool.toList(), pool.indices.associate { pool[it] to rate[it] / 1000.0 })
        }
        require(boards.isNotEmpty() && vs.length() == brawlers.size)
        return Data(
            rank = j.getString("rank"),
            ranks = (0 until ranks.length()).associate { i -> ranks.getJSONObject(i).let { it.getString("slug") to Named(it.optString("n"), https(it, "i")) } },
            modes = modes.keys().asSequence().associateWith { k ->
                val m = modes.getJSONObject(k)
                Named(m.optString("n"), https(m, "i"), m.optString("c").takeIf { it.startsWith("#") }?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() })
            },
            boards = boards,
            brawlers = brawlers.associateBy { it.id },
            index = brawlers.withIndex().associate { (i, b) -> b.id to i },
            vs = Array(vs.length()) { ints(vs.getJSONArray(it)) },
        )
    }

    data class Record(val won: Int, val lost: Int, val run: Int, val best: Int, val top: Int)

    fun record(context: Context, rank: String): Record = prefs(context).let { p ->
        Record(p.getInt("w_$rank", 0), p.getInt("l_$rank", 0), p.getInt("run_$rank", 0), p.getInt("best_$rank", 0), p.getInt("top_$rank", 0))
    }

    /** The longest run of drafts won, against any opponent. */
    fun best(context: Context): Int = RANKS.maxOf { record(context, it).best }
    fun played(context: Context): Int = RANKS.sumOf { record(context, it).let { r -> r.won + r.lost } }

    /** Keeps a finished draft. [chance] in tenths of a percent. */
    fun keep(context: Context, rank: String, won: Boolean, chance: Int): Record {
        val r = record(context, rank)
        val run = if (won) r.run + 1 else 0
        prefs(context).edit()
            .putInt("w_$rank", r.won + if (won) 1 else 0).putInt("l_$rank", r.lost + if (won) 0 else 1)
            .putInt("run_$rank", run).putInt("best_$rank", maxOf(r.best, run)).putInt("top_$rank", maxOf(r.top, chance)).apply()
        return record(context, rank)
    }

    /** The opponent chosen last. */
    fun rank(context: Context): String = prefs(context).getString("rank", null)?.takeIf { it in RANKS } ?: RANKS.first()
    fun choose(context: Context, rank: String) = prefs(context).edit().putString("rank", rank).apply()

    /** A map at random, none of the last few again. */
    fun board(context: Context, d: Data, random: Random = Random.Default): Board {
        val recent = prefs(context).getString("recent", "").orEmpty().split('|').filter { it.isNotEmpty() }
        val board = d.boards.filter { it.key !in recent }.ifEmpty { d.boards }.random(random)
        prefs(context).edit().putString("recent", (recent + board.key).takeLast(6).joinToString("|")).apply()
        return board
    }
}
