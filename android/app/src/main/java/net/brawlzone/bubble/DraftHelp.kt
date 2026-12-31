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

    /** [why]: what the bar says under it (2.6), [whyName] the brawler that names. */
    class Face(val id: Int, val name: String, val rate: Double, val art: Bitmap?, val why: PickWhy.Why? = null, val whyName: String = "")

    /**
     * The picks left, best first, the site's safest first picks (only while the
     * enemy has shown nothing), and the player's own brawler when it is not
     * among the picks (2.6: below average on the map, which the picks leave out).
     * [low]: everyone else, for the bar's arrow only (2.7.1): of the site's
     * picks a player can often field three or four, all on the bar already.
     */
    private class Left(val options: List<PickWhy.Option>, val safe: List<Int>, val mine: PickWhy.Option? = null, val low: List<PickWhy.Option> = emptyList())

    /** The match plan: who is hard on the player's brawler, who is easy, and its build's pictures. */
    class Plan(val hard: List<Face>, val easy: List<Face>, val build: List<Face>) {
        val empty get() = hard.isEmpty() && easy.isEmpty() && build.isEmpty()
    }

    class Answer(
        val board: DraftReader.Board,
        val picks: List<Face> = emptyList(),
        val bans: List<Face> = emptyList(),
        val chance: Double? = null,
        /** The mode's maps (key, name), while the map on the plate is not known. */
        val maps: List<Pair<String, String>> = emptyList(),
        /** With all six in. */
        val plan: Plan? = null,
        /** Every brawler the player could take here and what it is worth, for the draft's score (DraftLog). */
        val worth: Map<Int, Double> = emptyMap(),
        /** The player's own choice so far, and what it is worth here. */
        val mine: Face? = null,
        /** Whose matches the numbers are from (a rank's slug), and that rank's badge. */
        val rank: String = "",
        val badge: Bitmap? = null,
        /** Every rank there is to choose, by slug, with its name. */
        val ranks: List<Pair<String, String>> = emptyList(),
        /** 2.7.1: the next best after [picks] or [bans], for the bar's arrow; null while their pictures are on the way. */
        val more: List<Face>? = emptyList(),
    ) {
        /** The same with [more] in place of its own. */
        fun with(more: List<Face>?) = Answer(board, picks, bans, chance, maps, plan, worth, mine, rank, badge, ranks, more)
    }

    private val app = context.applicationContext
    private val net = Executors.newSingleThreadExecutor()
    @Volatile private var ticket = 0
    private var asked: DraftReader.Board? = null
    /** Since when a draft with something in it has stood there without its map's name. */
    private var noMapSince = 0L

    /** Ahead of the first draft: the maps, the bans and the player's brawlers. */
    fun warm() = net.execute {
        runCatching { Owned.refresh(app) }
        runCatching { MapGuide.fresh(app, rank()) }
    }

    fun update(board: DraftReader.Board?) {
        if (board == null) {
            ticket++
            asked = null
            noMapSince = 0L
            return
        }
        if (!board.asks(asked)) return
        asked = board
        val mine = ++ticket
        val now = android.os.SystemClock.elapsedRealtime()
        if (board.map != null || !started(board)) noMapSince = 0L else if (noMapSince == 0L) noMapSince = now
        // Loading, or the map's name still on its way: nothing to say yet, and no question.
        val wait = mapWait(board, noMapSince, now) ?: return
        // A burst of slots is one question.
        main.postDelayed({
            if (mine == ticket) net.execute { if (mine == ticket) runCatching { ask(board, mine) } }
        }, wait)
    }

    /** The rank was changed: the same draft, asked again. */
    fun again(board: DraftReader.Board) {
        asked = null
        update(board)
    }

    fun close() {
        ticket++
        net.shutdownNow()
    }

    private fun rank(): String = DraftReader.rank(app)

    private fun ask(board: DraftReader.Board, mine: Int) {
        val rank = rank()
        val guide = MapGuide.last(app, rank) ?: MapGuide.fresh(app, rank)
        val badge = runCatching { Widgets.badge(app, guide?.ranks?.get(rank)?.icon) }.getOrNull()
        val ranks = MapGuide.RANKS.mapNotNull { slug -> guide?.ranks?.get(slug)?.let { slug to it.name } }
        fun send(a: Answer) = main.post { if (mine == ticket) onAnswer(a) }
        fun answer(picks: List<Face> = emptyList(), bans: List<Face> = emptyList(), chance: Double? = null, maps: List<Pair<String, String>> = emptyList(), plan: Plan? = null, worth: Map<Int, Double> = emptyMap(), own: Face? = null, more: List<Face>? = emptyList()) =
            Answer(board, picks, bans, chance, maps, plan, worth, own, rank, badge, ranks, more)
        val key = board.map
        if (key == null) {
            send(answer(maps = guide?.maps?.filter { it.mode == board.mode }?.map { it.key to it.name }.orEmpty()))
            return
        }
        val here = guide?.map(key)
        // Bans or picks is not known yet (the first second or two): better nothing than the wrong one.
        if (board.banning == null) return
        fun bannable(id: Int) = id !in board.taken && id !in board.maybe
        val (withEach, against) = records()
        if (board.banning) {
            // 2.6: the enemy brawler the player loses to most, second among the map's bans ("Beats you 6 of 8").
            val bans = PickWhy.bans(here?.bans.orEmpty().filter { bannable(it.first) && it.second >= MIN_BAN }, against, ::bannable)
            val rows = bans.map { it.first to (it.second ?: UNKNOWN) }
            val why = bans.mapNotNull { (id, _, w) -> w?.let { id to it } }.toMap()
            val first = faces(rows.take(SHOWN), why)
            val rest = rows.drop(SHOWN).take(MORE)
            send(answer(bans = first, more = if (rest.isEmpty()) emptyList() else null))
            if (rest.isNotEmpty() && mine == ticket) send(answer(bans = first, more = faces(rest, why)))
            return
        }
        val team = board.allies + listOfNotNull(board.mine)
        // The game shows the brawler the player is only looking at ("PICK?") as it shows a locked one, so theirs
        // counts as still open, and stays in the list. Six in: nothing left to pick, only how it stands.
        val open = board.allies.size < 3 && team.size + board.enemies.size < 6
        val left = if (open) picks(board, key, board.allies) else Left(emptyList(), emptyList())
        val theirs = mineOf(left.options).filter { it.id != board.mine }
        val shown = if (DraftReader.ownOnly(app)) theirs else left.options.filter { it.id != board.mine }
        // 2.6: a reason under each pick, and a brawler they win with beside the best one (PickWhy).
        val chosen = PickWhy.choose(
            shown.take(SHOWN + MORE), theirs, withEach,
            left.safe.firstOrNull { s -> shown.any { it.id == s } }, SHOWN + MORE,
        )
        val rows = chosen.map { it.first.id to it.first.total }
        val reasons = chosen.mapNotNull { (o, w) -> w?.let { o.id to it } }.toMap()
        val picks = faces(rows.take(SHOWN), reasons)
        val roster = if (DraftReader.ownOnly(app)) Owned.last(app) else null
        val low = left.low.filter { it.id != board.mine && (roster == null || roster.canPick(it.id)) }
        // Good reasons first, as on the bar; without one, what speaks against it.
        val lowWhy = PickWhy.choose(low, emptyList(), withEach, null, low.size).mapNotNull { (o, w) -> (w ?: PickWhy.warn(o))?.let { o.id to it } }.toMap()
        val rest = (rows.drop(SHOWN) + low.map { it.id to it.total }).sortedByDescending { it.second }.take(MORE)
        // Their own choice stands first, with what it is worth and a word on it (2.6: PickWhy.check); the others after it.
        // A brawler too few play here has no number: it is still theirs, shown without one.
        val own = board.mine?.takeIf { open && it !in board.gone }?.let { m ->
            // Owner, 2026-12-25: the number was missing on their own pick. The site scores it even below average.
            val o = left.options.firstOrNull { it.id == m } ?: left.mine?.takeIf { it.id == m }
            // Nothing from the site (away from the network): only a warning, from the numbers the phone keeps.
            val why = if (o != null) PickWhy.check(o, chosen.firstOrNull()?.first?.total, withEach[m])
            else PickWhy.warn(offline(key)?.let { (d, b) -> local(d, b, m, board.enemies).takeIf { m in b.pool } })
            faces(listOf(m to (o?.total ?: UNKNOWN)), why?.let { mapOf(m to it) }.orEmpty()).first()
        }
        val worth = (mineOf(left.options) + listOfNotNull(left.mine)).associate { it.id to it.total }
        send(answer(picks, worth = worth, own = own, more = if (rest.isEmpty()) emptyList() else null))
        if (mine != ticket) return
        // After the bar is up: the first time, their pictures are a download each.
        val more = faces(rest, lowWhy + reasons)
        if (more.isNotEmpty()) send(answer(picks, worth = worth, own = own, more = more))
        if (mine != ticket || team.isEmpty() || board.enemies.isEmpty()) return
        val chance = chance(board, key, team)
        if (chance != null) send(answer(picks, chance = chance, worth = worth, own = own, more = more))
        if (mine != ticket || board.mine == null || team.size < 3 || board.enemies.size < 3) return
        plan(key, board.mine, board.enemies)?.let { send(answer(chance = chance, plan = it)) }
    }

    private fun picks(board: DraftReader.Board, map: String, team: List<Int>): Left {
        val q = query(map) + list("enemies", board.enemies) + list("allies", team) + list("bans", board.bans) + list("mine", listOfNotNull(board.mine)) + "&n=60&rest=1"
        val all = Http.get("${Http.SITE}/api/v1/draft-suggest?$q").takeIf { it.code == 200 }?.body?.let { body ->
            runCatching { read(JSONObject(body)) }.getOrNull()
        }?.takeIf { it.options.isNotEmpty() } ?: offline(map)?.let { (d, b) ->
            // Away from the network: the numbers Outdraft keeps, its map rates and matchups giving the reasons they can.
            Left(
                b.pool.map { local(d, b, it, board.enemies) }.sortedByDescending { it.total }, emptyList(),
            )
        } ?: Left(emptyList(), emptyList())
        return Left(all.options.filter { it.id !in board.gone }, all.safe.filter { it !in board.gone }, all.mine, all.low.filter { it.id !in board.gone })
    }

    /** A pick from the numbers Outdraft keeps on the phone: its map rate, its worth against [enemies], and its best and worst matchups. */
    private fun local(d: Outdraft.Data, b: Outdraft.Board, id: Int, enemies: List<Int>): PickWhy.Option {
        val beats = enemies.maxByOrNull { d.edge(id, it) }?.takeIf { d.edge(id, it) > 0 }
        val loses = enemies.minByOrNull { d.edge(id, it) }?.takeIf { d.edge(id, it) < 0 }
        return PickWhy.Option(
            id, Outdraft.worth(d, b, id, enemies), map = b.rate[id],
            beats = beats ?: 0, beatsBy = beats?.let { d.edge(id, it) } ?: 0.0,
            losesTo = loses ?: 0, losesBy = loses?.let { d.edge(id, it) } ?: 0.0,
        )
    }

    /**
     * The site's answer. `beats`, `fits`, `losesTo` and `mine` only since 2.6, so
     * a site without them gives picks without those reasons.
     */
    private fun read(j: JSONObject): Left {
        fun option(o: JSONObject): PickWhy.Option {
            val beats = o.optJSONObject("beats")
            val fits = o.optJSONObject("fits")
            val loses = o.optJSONObject("losesTo")
            return PickWhy.Option(
                o.getInt("brawlerId"),
                o.getDouble("total"),
                map = if (o.isNull("mapScore")) null else o.optDouble("mapScore").takeIf { !it.isNaN() },
                beats = beats?.optInt("brawlerId") ?: 0,
                beatsBy = beats?.optDouble("edge", 0.0) ?: 0.0,
                fits = fits?.optInt("brawlerId") ?: 0,
                fitsBy = fits?.optDouble("edge", 0.0) ?: 0.0,
                losesTo = loses?.optInt("brawlerId") ?: 0,
                losesBy = loses?.optDouble("edge", 0.0) ?: 0.0,
            )
        }
        val a = j.getJSONArray("picks")
        val options = (0 until a.length()).map { option(a.getJSONObject(it)) }
        val safe = j.optJSONArray("safe")?.let { s -> (0 until s.length()).mapNotNull { s.optJSONObject(it)?.optInt("brawlerId")?.takeIf { id -> id > 0 } } }.orEmpty()
        return Left(options, safe, j.optJSONObject("mine")?.let { runCatching { option(it) }.getOrNull() },
            j.optJSONArray("rest")?.let { r -> (0 until r.length()).mapNotNull { runCatching { option(r.getJSONObject(it)) }.getOrNull() } }.orEmpty())
    }

    /**
     * The player's own Ranked games of the last [RECORD_DAYS], as kept on the
     * phone: with each brawler, and against each (2.6, owner: "trophies mean
     * close to nothing"). Nothing of it leaves the phone.
     */
    private fun records(): Pair<Map<Int, PickWhy.Record>, Map<Int, PickWhy.Record>> {
        val tag = Account.tag(app)
        if (tag.isEmpty()) return emptyMap<Int, PickWhy.Record>() to emptyMap()
        val since = System.currentTimeMillis() - RECORD_DAYS * DAY_MS
        val games = runCatching { Battles.of(app, tag) }.getOrDefault(emptyList()).filter { it.ranked && it.win != null && it.at >= since }
        return PickWhy.records(games.map { g -> PickWhy.Played(g.you?.brawler ?: 0, g.foes.map { it.brawler }, g.won) })
    }

    private fun mineOf(left: List<PickWhy.Option>): List<PickWhy.Option> {
        val roster = Owned.last(app) ?: return left
        // Nothing of theirs in the list: everyone's picks say more than an empty strip.
        return left.filter { roster.canPick(it.id) }.ifEmpty { left }
    }

    private fun chance(board: DraftReader.Board, map: String, team: List<Int>): Double? {
        val reply = Http.get("${Http.SITE}/api/bubble/chance?${query(map)}${list("mine", team)}${list("theirs", board.enemies)}")
        if (reply.code == 200) return runCatching { JSONObject(reply.body!!).let { if (it.isNull("chance")) null else it.getDouble("chance") } }.getOrNull()
        return offline(map)?.let { (d, b) -> Outdraft.chance(d, b, team, board.enemies) }
    }

    private fun plan(map: String, me: Int, foes: List<Int>): Plan? {
        val rows = Http.get("${Http.SITE}/api/bubble/match?me=$me${list("foes", foes)}" + "&rank=${rank()}").takeIf { it.code == 200 }?.body?.let { body ->
            runCatching { JSONObject(body).getJSONArray("foes").let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { it.getInt("id") to it.getDouble("edge") } } } }.getOrNull()
        } ?: offline(map)?.let { (d, b) -> foes.map { it to Outdraft.worth(d, b, me, listOf(it)) - Outdraft.worth(d, b, me, emptyList()) } }.orEmpty()
        val build = Http.get("${Http.SITE}/api/v1/brawler-build/$me").takeIf { it.code == 200 }?.body?.let { runCatching { build(JSONObject(it)) }.getOrNull() }.orEmpty()
        return Plan(
            hard = faces(rows.filter { it.second <= -EDGE }.sortedBy { it.second }.take(2)),
            easy = faces(rows.filter { it.second >= EDGE }.sortedByDescending { it.second }.take(2)),
            build = build,
        ).takeIf { !it.empty }
    }

    private fun build(j: JSONObject): List<Face> {
        val gears = j.optJSONArray("gears")
        val parts = listOfNotNull(j.optJSONObject("gadget"), j.optJSONObject("starPower")) + (0 until (gears?.length() ?: 0)).mapNotNull { gears?.optJSONObject(it) }
        return parts.mapNotNull { p ->
            val url = p.optString("imageUrl").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            // Without its picture there is nothing to show for it.
            runCatching { Widgets.badge(app, url) }.getOrNull()?.let { Face(p.optInt("itemId"), p.optString("name"), 0.0, it) }
        }
    }

    private fun offline(map: String): Pair<Outdraft.Data, Outdraft.Board>? {
        val d = Outdraft.last(app, rank().takeIf { it in Outdraft.RANKS } ?: Outdraft.RANKS.first()) ?: return null
        val b = d.boards.firstOrNull { MapGuide.plain(it.key) == MapGuide.plain(map) } ?: return null
        return d to b
    }

    private fun query(map: String): String =
        "map=" + java.net.URLEncoder.encode(map, "UTF-8") + "&rank=${rank()}"

    private fun list(name: String, ids: List<Int>): String = if (ids.isEmpty()) "" else "&$name=${ids.joinToString(",")}"

    private fun faces(rows: List<Pair<Int, Double>>, why: Map<Int, PickWhy.Why> = emptyMap()): List<Face> {
        // The guide carries names and pictures too, for a phone that has no list of brawlers yet.
        val all = MapGuide.last(app, rank())?.brawlers.orEmpty() + Brawlers.all(app).associateBy { it.id }
        return rows.map { (id, rate) ->
            val w = why[id]
            Face(
                id, all[id]?.name.orEmpty(), rate, runCatching { Widgets.badge(app, all[id]?.icon) }.getOrNull(),
                w, w?.who?.takeIf { it > 0 }?.let { all[it]?.name }.orEmpty(),
            )
        }
    }

    companion object {
        /** More than fits on any phone; the strip shows what it has room for. */
        private const val SHOWN = 6
        /** 2.7.1: how many more the bar's arrow has to show. */
        private const val MORE = 18
        private const val DEBOUNCE_MS = 200L
        /** "Which map?" only once the reader has had this long to read it. */
        const val ASK_MAP_MS = 10_000L

        /** Somebody is banned or picked: a draft, not the game loading. */
        fun started(b: DraftReader.Board) = b.bans.isNotEmpty() || b.enemies.isNotEmpty()

        /**
         * How long before the bar answers, or null for not at all. It asked
         * "Which map?" at once while the game was still loading (owner,
         * 2026-12-28), about a map the reader names a moment later.
         */
        fun mapWait(b: DraftReader.Board, since: Long, now: Long): Long? = when {
            b.map != null -> DEBOUNCE_MS
            !started(b) -> null
            else -> maxOf(DEBOUNCE_MS, ASK_MAP_MS - (now - since))
        }
        /** How far back the player's own games count for the bar: a season and a half. */
        private const val RECORD_DAYS = 90L
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        /** The rate of a brawler nothing is known about here. */
        const val UNKNOWN = -1.0
        private const val MIN_BAN = 0.03
        /** A matchup worth naming: a point and a half of win rate. */
        private const val EDGE = 0.015

        /** The Ranked maps for the reader's own list, as the panel sends them, and each one's other names. */
        fun mapList(data: MapGuide.Data): Pair<String, Map<String, List<String>>> = JSONArray().apply {
            for ((mode, maps) in data.maps.groupBy { it.mode }) put(JSONObject().put("mode", mode).put("maps", JSONArray(maps.map { it.key })))
        }.toString() to data.maps.associate { it.key to (it.written + it.name).distinct().filter { n -> n != it.key } }
    }
}
