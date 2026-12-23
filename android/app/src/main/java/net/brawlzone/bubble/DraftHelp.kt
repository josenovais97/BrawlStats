package net.brawlzone.bubble

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * What the strip on the draft screen says (2.5): who to ban, the best picks
 * left that the player can field, and the draft's chance. The same numbers as
 * the panel's Draft tab, from the same addresses at the same rank; with no
 * network, the ones Outdraft keeps on the phone.
 *
 * [update] and [close] on the main thread; answers come back on it.
 */
internal class DraftHelp(context: Context, private val main: Handler, private val onAnswer: (Answer) -> Unit) {

    class Face(val id: Int, val name: String, val rate: Double, val art: Bitmap?)

    class Answer(
        val board: DraftReader.Board,
        val picks: List<Face> = emptyList(),
        val bans: List<Face> = emptyList(),
        val chance: Double? = null,
        /** The mode's maps (key, name), while the map on the plate is not known. */
        val maps: List<Pair<String, String>> = emptyList(),
    )

    private val app = context.applicationContext
    private val net = Executors.newSingleThreadExecutor()
    @Volatile private var ticket = 0
    private var asked: DraftReader.Board? = null

    /** Ahead of the first draft: the maps, the bans and the player's brawlers. */
    fun warm() = net.execute {
        runCatching { Owned.refresh(app) }
        runCatching { MapGuide.fresh(app, rank()) }
    }

    fun update(board: DraftReader.Board?) {
        if (board == null) {
            ticket++
            asked = null
            return
        }
        if (!board.asks(asked)) return
        asked = board
        val mine = ++ticket
        // A burst of slots is one question.
        main.postDelayed({
            if (mine == ticket) net.execute { if (mine == ticket) runCatching { ask(board, mine) } }
        }, DEBOUNCE_MS)
    }

    fun close() {
        ticket++
        net.shutdownNow()
    }

    private fun rank(): String = DraftReader.rank(app) ?: "mythic"

    private fun ask(board: DraftReader.Board, mine: Int) {
        fun send(a: Answer) = main.post { if (mine == ticket) onAnswer(a) }
        val guide = MapGuide.last(app, rank())
        val key = board.map
        if (key == null) {
            send(Answer(board, maps = guide?.maps?.filter { it.mode == board.mode }?.map { it.key to it.name }.orEmpty()))
            return
        }
        val here = guide?.map(key)
        if (board.banning == true) {
            send(Answer(board, bans = faces(here?.bans.orEmpty().filter { it.first !in board.taken && it.second >= MIN_BAN })))
            return
        }
        val team = board.allies + listOfNotNull(board.mine)
        // The game shows the brawler the player is only looking at ("PICK?") as it shows a locked one, so theirs
        // counts as still open, and stays in the list. Six in: nothing left to pick, only how it stands.
        val open = board.allies.size < 3 && team.size + board.enemies.size < 6
        val picks = if (open) faces(picks(board, key, board.allies)) else emptyList()
        send(Answer(board, picks = picks))
        if (mine != ticket || team.isEmpty() || board.enemies.isEmpty()) return
        chance(board, key, team)?.let { send(Answer(board, picks = picks, chance = it)) }
    }

    private fun picks(board: DraftReader.Board, map: String, team: List<Int>): List<Pair<Int, Double>> {
        val q = query(map) + list("enemies", board.enemies) + list("allies", team) + list("bans", board.bans) + "&n=60"
        val all = Http.get("${Http.SITE}/api/v1/draft-suggest?$q").takeIf { it.code == 200 }?.body?.let { body ->
            runCatching {
                val a = JSONObject(body).getJSONArray("picks")
                (0 until a.length()).map { i -> a.getJSONObject(i).let { it.getInt("brawlerId") to it.getDouble("total") } }
            }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: offline(map)?.let { (d, b) ->
            b.pool.map { it to Outdraft.worth(d, b, it, board.enemies) }.sortedByDescending { it.second }
        }.orEmpty()
        val left = all.filter { it.first !in board.taken - setOfNotNull(board.mine) }
        val roster = Owned.last(app)?.takeIf { DraftReader.ownOnly(app) } ?: return left
        // Nothing of theirs in the list: everyone's picks say more than an empty strip.
        return left.filter { roster.canPick(it.first) }.ifEmpty { left }
    }

    private fun chance(board: DraftReader.Board, map: String, team: List<Int>): Double? {
        val reply = Http.get("${Http.SITE}/api/bubble/chance?${query(map)}${list("mine", team)}${list("theirs", board.enemies)}")
        if (reply.code == 200) return runCatching { JSONObject(reply.body!!).let { if (it.isNull("chance")) null else it.getDouble("chance") } }.getOrNull()
        return offline(map)?.let { (d, b) -> Outdraft.chance(d, b, team, board.enemies) }
    }

    private fun offline(map: String): Pair<Outdraft.Data, Outdraft.Board>? {
        val d = Outdraft.last(app, rank().takeIf { it in Outdraft.RANKS } ?: Outdraft.RANKS.first()) ?: return null
        val b = d.boards.firstOrNull { MapGuide.plain(it.key) == MapGuide.plain(map) } ?: return null
        return d to b
    }

    private fun query(map: String): String =
        "map=" + java.net.URLEncoder.encode(map, "UTF-8") + (DraftReader.rank(app)?.let { "&rank=$it" } ?: "")

    private fun list(name: String, ids: List<Int>): String = if (ids.isEmpty()) "" else "&$name=${ids.joinToString(",")}"

    private fun faces(rows: List<Pair<Int, Double>>): List<Face> {
        // The guide carries names and pictures too, for a phone that has no list of brawlers yet.
        val all = MapGuide.last(app, rank())?.brawlers.orEmpty() + Brawlers.all(app).associateBy { it.id }
        return rows.take(SHOWN).map { (id, rate) -> Face(id, all[id]?.name.orEmpty(), rate, runCatching { Widgets.badge(app, all[id]?.icon) }.getOrNull()) }
    }

    companion object {
        /** More than fits on any phone; the strip shows what it has room for. */
        private const val SHOWN = 6
        private const val DEBOUNCE_MS = 200L
        private const val MIN_BAN = 0.03

        /** The Ranked maps for the reader's own list, as the panel sends them, and each one's other names. */
        fun mapList(data: MapGuide.Data): Pair<String, Map<String, List<String>>> = JSONArray().apply {
            for ((mode, maps) in data.maps.groupBy { it.mode }) put(JSONObject().put("mode", mode).put("maps", JSONArray(maps.map { it.key })))
        }.toString() to data.maps.associate { it.key to (it.written + it.name).distinct().filter { n -> n != it.key } }
    }
}
