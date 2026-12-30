package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The drafts the reader read (2.5), on this phone only: the map, both teams,
 * the chance, and whether the pick was one of the best ones shown. The match
 * comes from the kept games, by map, brawler and time.
 */
internal object DraftLog {
    data class Row(
        val at: Long,
        val map: String,
        val mine: Int?,
        val team: List<Int>,
        val foes: List<Int>,
        val chance: Double,
        /** The strip's best picks before the last brawler came in; empty when it had none. */
        val best: List<Int>,
        /** The player's pick, 0-100 (score); null when it could not be told. */
        val score: Int? = null,
    ) {
        val followed: Boolean? get() = if (mine == null || best.isEmpty()) null else mine in best
    }

    private const val KEY = "log"
    private const val KEEP = 60
    /** A match is on the battle log at most this long after its draft. */
    private const val MATCH_MS = 15 * 60 * 1000L

    /** The draft running: its number in this session, and the picks shown last. */
    private var draft = -1
    private var best: List<Int> = emptyList()
    private var startedAt = 0L
    /** What each brawler was worth when the player's pick was last changed: later enemies do not count against it. */
    private var worth: Map<Int, Double> = emptyMap()
    private var mine: Int? = null
    private var score: Int? = null

    /** A hundred is the best brawler they could take there; each point of win rate left behind takes five off. */
    fun score(pick: Int, worth: Map<Int, Double>): Int? {
        val own = worth[pick] ?: return null
        val best = worth.values.maxOrNull() ?: return null
        return (100 - (best - own) * 100 * PER_POINT).roundToInt().coerceIn(0, 100)
    }
    private const val PER_POINT = 5

    /** On the main thread, for every answer the strip gets. */
    fun note(context: Context, a: DraftHelp.Answer) {
        val b = a.board
        if (b.draft != draft) {
            draft = b.draft
            best = emptyList()
            startedAt = System.currentTimeMillis()
            worth = emptyMap()
            mine = null
            score = null
        }
        if (a.worth.isNotEmpty() && (b.mine == null || b.mine != mine || score == null)) worth = a.worth
        if (b.mine == null || b.mine != mine || score == null) score = b.mine?.let { score(it, worth) }
        mine = b.mine
        if (a.picks.isNotEmpty()) best = a.picks.take(5).map { it.id }
        val chance = a.chance ?: return
        val team = b.allies + listOfNotNull(b.mine)
        if (b.map == null || team.size < 3 || b.enemies.size < 3) return
        val row = Row(startedAt, b.map, b.mine, team, b.enemies, chance, best, score)
        save(context, listOf(row) + all(context).filter { it.at != startedAt })
    }

    /** Newest first. */
    fun all(context: Context): List<Row> = runCatching {
        val a = JSONArray(DraftReader.prefs(context).getString(KEY, "[]"))
        fun ids(j: JSONObject, key: String) = j.getJSONArray(key).let { l -> (0 until l.length()).map { l.getInt(it) } }
        (0 until a.length()).map { i ->
            a.getJSONObject(i).let { Row(it.getLong("at"), it.getString("map"), it.optInt("me").takeIf { id -> id != 0 }, ids(it, "team"), ids(it, "foes"), it.getDouble("c"), ids(it, "best"), if (it.has("s")) it.getInt("s") else null) }
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, rows: List<Row>) {
        val a = JSONArray()
        for (r in rows.take(KEEP)) a.put(
            JSONObject().put("at", r.at).put("map", r.map).put("me", r.mine ?: 0).put("team", JSONArray(r.team))
                .put("foes", JSONArray(r.foes)).put("c", r.chance).put("best", JSONArray(r.best)).putOpt("s", r.score),
        )
        DraftReader.prefs(context).edit().putString(KEY, a.toString()).apply()
    }

    /** Drafts of one stretch of play (2.7): how many ended for sure, and how those with one of the best picks did. */
    data class Recap(val drafts: Int, val decided: Int, val won: Int, val picked: Int, val pickedWon: Int)

    fun recap(rows: List<Row>, battles: List<Tally.Battle>): Recap {
        val ended = rows.mapNotNull { r -> won(r, battles)?.let { r to it } }
        val picked = ended.filter { it.first.followed == true }
        return Recap(rows.size, ended.size, ended.count { it.second }, picked.size, picked.count { it.second })
    }

    /** The newest stretch: drafts with no more than [GAP_MS] between one and the next. [rows] come newest first. */
    fun latest(rows: List<Row>): List<Row> {
        val n = rows.zipWithNext().indexOfFirst { (a, b) -> a.at - b.at > GAP_MS }
        return if (n < 0) rows else rows.take(n + 1)
    }

    private const val GAP_MS = 45 * 60 * 1000L
    /** Fewer drafts than this, or ended ones, and a recap says nothing. */
    const val RECAP_LEAST = 3

    /** Its words, or none when there is too little to tell. */
    fun recapLines(context: Context, r: Recap): List<String> = if (r.decided < RECAP_LEAST) emptyList() else listOfNotNull(
        context.getString(R.string.recap_drafts, r.drafts, r.won, r.decided),
        if (r.picked > 0) context.getString(R.string.recap_picked, r.pickedWon, r.picked) else null,
    )

    /** Won, lost, or null when no kept game is surely this draft's. */
    fun won(r: Row, battles: List<Tally.Battle>): Boolean? = battles
        .filter { it.at in r.at..r.at + MATCH_MS && it.mapKey?.let { k -> MapGuide.plain(k) } == MapGuide.plain(r.map) && (r.mine == null || it.bid == r.mine) }
        .minByOrNull { it.at }?.win
}
