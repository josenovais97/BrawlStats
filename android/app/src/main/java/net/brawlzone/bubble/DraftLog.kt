package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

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
        /** The strip's best picks just before the player's own; empty when it had none. */
        val best: List<Int>,
    ) {
        val followed: Boolean? get() = if (mine == null || best.isEmpty()) null else mine in best
    }

    private const val KEY = "log"
    private const val KEEP = 60
    /** A match is on the battle log at most this long after its draft. */
    private const val MATCH_MS = 15 * 60 * 1000L

    /** The draft running: its number in this session, and the picks shown last while the player had none. */
    private var draft = -1
    private var best: List<Int> = emptyList()
    private var startedAt = 0L

    /** On the main thread, for every answer the strip gets. */
    fun note(context: Context, a: DraftHelp.Answer) {
        val b = a.board
        if (b.draft != draft) {
            draft = b.draft
            best = emptyList()
            startedAt = System.currentTimeMillis()
        }
        if (b.mine == null && a.picks.isNotEmpty()) best = a.picks.take(5).map { it.id }
        val chance = a.chance ?: return
        val team = b.allies + listOfNotNull(b.mine)
        if (b.map == null || team.size < 3 || b.enemies.size < 3) return
        val row = Row(startedAt, b.map, b.mine, team, b.enemies, chance, best)
        save(context, listOf(row) + all(context).filter { it.at != startedAt })
    }

    /** Newest first. */
    fun all(context: Context): List<Row> = runCatching {
        val a = JSONArray(DraftReader.prefs(context).getString(KEY, "[]"))
        fun ids(j: JSONObject, key: String) = j.getJSONArray(key).let { l -> (0 until l.length()).map { l.getInt(it) } }
        (0 until a.length()).map { i ->
            a.getJSONObject(i).let { Row(it.getLong("at"), it.getString("map"), it.optInt("me").takeIf { id -> id != 0 }, ids(it, "team"), ids(it, "foes"), it.getDouble("c"), ids(it, "best")) }
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, rows: List<Row>) {
        val a = JSONArray()
        for (r in rows.take(KEEP)) a.put(
            JSONObject().put("at", r.at).put("map", r.map).put("me", r.mine ?: 0).put("team", JSONArray(r.team))
                .put("foes", JSONArray(r.foes)).put("c", r.chance).put("best", JSONArray(r.best)),
        )
        DraftReader.prefs(context).edit().putString(KEY, a.toString()).apply()
    }

    /** Won, lost, or null when no kept game is surely this draft's. */
    fun won(r: Row, battles: List<Tally.Battle>): Boolean? = battles
        .filter { it.at in r.at..r.at + MATCH_MS && it.mapKey?.let { k -> MapGuide.plain(k) } == MapGuide.plain(r.map) && (r.mine == null || it.bid == r.mine) }
        .minByOrNull { it.at }?.win
}
