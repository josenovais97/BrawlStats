package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

/**
 * Weekly Outdraft (2.2, owner 2026-12-16: "this is all fun, do that"):
 * everyone drafts against the Bubble on the same five maps from Monday to
 * Sunday (UTC), and friends compare their points. The first draft on a map is
 * the one that counts.
 *
 * The Bubble has no luck in it: its bans and picks follow from the week, the
 * map and what it faces, so the same picks meet the same answers on every
 * phone. The site plays each finished draft again from the player's bans and
 * picks and counts the points itself. The rules here are its own, line by
 * line (lib/weekly-draft.ts); WeeklyTest holds five drafts both must agree on.
 *
 * What leaves the phone is the player's tag with the six brawlers of a
 * finished draft, the way the daily challenge sends its results (Daily).
 */
internal object Weekly {

    const val MAPS = 5
    private const val BAN_FROM = 7
    private const val PICK_FROM = 7

    /** A week's five maps. [next]: when the next week starts. */
    class Board(val week: String, val next: Long, val data: Outdraft.Data)

    /** One map's draft. [points] in tenths of a percent of the chance to win, 0-1000. */
    data class Draft(val points: Int, val picks: List<Int>)

    // ------------------------------------------------------------------ the rules

    /** FNV-1a over the characters, mixed once more, as the site's. */
    fun hash(text: String): Long {
        var h = 0x811c9dc5.toInt()
        for (c in text) h = (h xor c.code) * 0x01000193
        h = h xor (h ushr 16)
        h *= 0x85ebca6b.toInt()
        h = h xor (h ushr 13)
        return h.toLong() and 0xFFFFFFFFL
    }

    /** The player starts on the first map, the Bubble on the second, and so on. */
    fun youFirst(map: Int): Boolean = map % 2 == 0

    fun bans(week: String, b: Outdraft.Board, map: Int): List<Int> =
        b.pool.sortedWith(compareByDescending<Int> { b.rate[it] ?: 0.0 }.thenBy { it }).take(BAN_FROM)
            .sortedWith(compareBy<Int> { hash("$week|$map|ban|$it") }.thenBy { it }).take(Outdraft.BANS)

    /** The Bubble's next pick, with its [own] so far against the player's [foes]. */
    fun pick(week: String, d: Outdraft.Data, b: Outdraft.Board, map: Int, own: List<Int>, foes: List<Int>, open: Collection<Int>): Int {
        // Whole millionths, so a last digit rounded another way than the site's cannot change the order.
        val best = open.map { it to Math.round(Outdraft.chance(d, b, own + it, foes) * 1e6) }
            .sortedWith(compareByDescending<Pair<Int, Long>> { it.second }.thenBy { it.first })
        return best[(hash("$week|$map|pick|${own.size}") % minOf(PICK_FROM, best.size)).toInt()].first
    }

    fun points(d: Outdraft.Data, b: Outdraft.Board, mine: List<Int>, theirs: List<Int>): Int =
        Math.round(Outdraft.chance(d, b, mine, theirs) * 1000).toInt()

    /** The draft as far as [mine] goes: the Bubble's picks up to the player's next turn, or to the end. */
    fun play(week: String, d: Outdraft.Data, b: Outdraft.Board, map: Int, bans: List<Int>, mine: List<Int>): List<Int> {
        val gone = (bans + bans(week, b, map)).toMutableSet()
        val own = ArrayList<Int>()
        var n = 0
        for (yours in Outdraft.order(youFirst(map))) {
            if (yours) gone += mine.getOrNull(n++) ?: return own
            else own += pick(week, d, b, map, own, mine.take(n), b.pool.filter { it !in gone }).also { gone += it }
        }
        return own
    }

    // -------------------------------------------------------------------- the week

    private const val PREFS = "brawlzone-weekly"
    private const val URL = "${Http.SITE}/api/bubble/weekly"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun file(context: Context) = File(context.filesDir, "weekly-${AppLang.current(context)}.json")
    @Volatile private var kept: Pair<String, Board>? = null

    fun monday(now: LocalDate = LocalDate.now(ZoneOffset.UTC)): String = now.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()

    /** This week's maps if the phone has them. */
    fun board(context: Context): Board? {
        val lang = AppLang.current(context)
        val b = kept?.takeIf { it.first == lang }?.second
            ?: runCatching { parse(file(context).readText()) }.getOrNull()?.also { kept = lang to it }
            ?: return null
        return b.takeIf { System.currentTimeMillis() < it.next }
    }

    /** Off the main thread. */
    fun fetch(context: Context): Board? {
        val lang = AppLang.current(context)
        val body = Http.get("$URL?week=${monday()}&lang=$lang").takeIf { it.code == 200 }?.body
        val got = body?.let { runCatching { parse(it) }.getOrNull() } ?: return board(context)
        runCatching { file(context).writeText(body) }
        kept = lang to got
        return got
    }

    private fun parse(body: String): Board {
        val j = JSONObject(body)
        val data = Outdraft.parse(body)
        require(data.boards.size == MAPS)
        return Board(j.getString("week"), LocalDate.parse(j.getString("next")).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), data)
    }

    // ------------------------------------------------------------ the player's drafts

    private fun ints(a: JSONArray?): List<Int> = if (a == null) emptyList() else (0 until a.length()).map { a.optInt(it) }

    /** What the phone keeps of a week: {week, done: {map: {p, b, x, sent}}, open: {m, x, b}}. Another week starts empty. */
    private fun state(context: Context, tag: String, week: String): JSONObject =
        prefs(context).getString("s_$tag", null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.optString("week") == week }
            ?: JSONObject().put("week", week).put("done", JSONObject())

    private fun write(context: Context, tag: String, state: JSONObject) = prefs(context).edit().putString("s_$tag", state.toString()).apply()

    fun drafts(context: Context, week: String, tag: String = Account.tag(context)): Map<Int, Draft> {
        val done = state(context, tag, week).optJSONObject("done") ?: return emptyMap()
        return done.keys().asSequence().mapNotNull { k ->
            val o = done.optJSONObject(k) ?: return@mapNotNull null
            (k.toIntOrNull() ?: return@mapNotNull null) to Draft(o.optInt("p"), ints(o.optJSONArray("b")))
        }.toMap()
    }

    /** A draft that was left in the middle: the player's bans, and their picks so far. */
    fun open(context: Context, week: String, map: Int): Pair<List<Int>, List<Int>>? =
        state(context, Account.tag(context), week).optJSONObject("open")?.takeIf { it.optInt("m", -1) == map }?.let { ints(it.optJSONArray("x")) to ints(it.optJSONArray("b")) }

    fun openMap(context: Context, week: String): Int? = state(context, Account.tag(context), week).optJSONObject("open")?.optInt("m", -1)?.takeIf { it >= 0 }

    /** For the kept state only: [sync] waits for the network, and a draft on the screen must not wait for it. */
    private val lock = Any()

    /** After every move, so closing the app is no way to a second try. */
    fun keepOpen(context: Context, week: String, map: Int, bans: List<Int>, picks: List<Int>) = synchronized(lock) {
        val tag = Account.tag(context)
        write(context, tag, state(context, tag, week).put("open", JSONObject().put("m", map).put("x", JSONArray(bans)).put("b", JSONArray(picks))))
    }

    /** A finished draft: kept, and on its way to the site. */
    fun finish(context: Context, week: String, map: Int, bans: List<Int>, picks: List<Int>, points: Int) {
        val tag = Account.tag(context)
        synchronized(lock) {
            val s = state(context, tag, week)
            s.remove("open")
            val done = s.optJSONObject("done") ?: JSONObject()
            if (!done.has(map.toString())) done.put(map.toString(), JSONObject().put("p", points).put("b", JSONArray(picks)).put("x", JSONArray(bans)))
            write(context, tag, s.put("done", done))
        }
        val total = drafts(context, week).values.sumOf { it.points }
        if (total > best(context)) prefs(context).edit().putInt("top_$tag", total).apply()
        val app = context.applicationContext
        Thread { runCatching { sync(app) } }.start()
    }

    /** The most points in a week so far. */
    fun best(context: Context): Int = prefs(context).getInt("top_${Account.tag(context)}", 0)

    // ------------------------------------------------------------- everyone's points

    class Score(val drafts: List<Draft?>) {
        val total = drafts.sumOf { it?.points ?: 0 }
        val done = drafts.count { it != null }
    }

    class Scores(val by: Map<String, Score>, val place: Int, val of: Int)

    /** Off the main thread: sends what the site does not have, then asks how everyone did. True when an answer came. */
    @Synchronized
    fun sync(context: Context): Boolean {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return false
        // The week the drafts belong to, which may have ended since.
        val raw = prefs(context).getString("s_$tag", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val done = raw?.optJSONObject("done")
        if (done != null) {
            val week = raw.optString("week")
            for (k in done.keys().asSequence().toList()) {
                val o = done.optJSONObject(k) ?: continue
                if (o.optBoolean("sent")) continue
                val reply = Http.postJson("$URL/scores", JSONObject().put("tag", tag).put("week", week).put("map", k.toInt()).put("bans", o.optJSONArray("x")).put("picks", o.optJSONArray("b")).toString())
                // Refused is for good (a week long over); no answer is tried again.
                if (reply.code !in 200..499 || reply.code == 429) continue
                synchronized(lock) {
                    val now = state(context, tag, week)
                    now.optJSONObject("done")?.optJSONObject(k)?.let { mine ->
                        mine.put("sent", true)
                        reply.body?.takeIf { reply.code == 200 }?.let { runCatching { JSONObject(it).getInt("points") }.getOrNull() }?.let { mine.put("p", it) }
                        write(context, tag, now)
                    }
                }
            }
        }
        val week = board(context)?.week ?: return false
        val friends = Friends.tags(context)
        val reply = Http.get("$URL/scores?week=$week&tag=$tag" + if (friends.isEmpty()) "" else "&tags=${friends.joinToString(",")}")
        val body = reply.body?.takeIf { reply.code == 200 } ?: return false
        if (runCatching { scores(body) }.getOrNull() == null) return false
        prefs(context).edit().putString("scores_$tag", body).apply()
        adopt(context, tag, week, scores(body).by[tag])
        return true
    }

    /** Drafted before on another phone, or before the app was installed again: those count, so they are done here too. */
    private fun adopt(context: Context, tag: String, week: String, own: Score?) = synchronized(lock) {
        if (own == null) return@synchronized
        val s = state(context, tag, week)
        val done = s.optJSONObject("done") ?: JSONObject()
        var moved = false
        for ((map, d) in own.drafts.withIndex()) {
            if (d == null || done.optJSONObject(map.toString())?.optInt("p") == d.points) continue
            done.put(map.toString(), JSONObject().put("p", d.points).put("b", JSONArray(d.picks)).put("sent", true))
            if (s.optJSONObject("open")?.optInt("m", -1) == map) s.remove("open")
            moved = true
        }
        if (moved) write(context, tag, s.put("done", done))
    }

    fun scores(body: String): Scores {
        val j = JSONObject(body)
        val r = j.optJSONObject("results") ?: JSONObject()
        val place = j.optJSONObject("place")
        return Scores(
            r.keys().asSequence().associateWith { tag ->
                val a = r.optJSONArray(tag) ?: JSONArray()
                Score((0 until MAPS).map { i -> a.optJSONObject(i)?.let { Draft(it.optInt("p"), ints(it.optJSONArray("b"))) } })
            },
            place?.optInt("n") ?: 0, place?.optInt("of") ?: 0,
        )
    }

    /** As last heard, for this week. */
    fun last(context: Context, week: String): Scores? {
        val body = prefs(context).getString("scores_${Account.tag(context)}", null) ?: return null
        return runCatching { if (JSONObject(body).optString("week") == week) scores(body) else null }.getOrNull()
    }

    /** From the hourly check: only what is still waiting to be sent. */
    fun background(context: Context) {
        val tag = Account.tag(context)
        val done = prefs(context).getString("s_$tag", null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.optJSONObject("done") ?: return
        if (done.keys().asSequence().any { done.optJSONObject(it)?.optBoolean("sent") == false }) sync(context)
    }
}
