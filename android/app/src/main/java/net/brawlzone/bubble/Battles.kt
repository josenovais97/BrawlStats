package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Battle History's games (1.50, owner 2026-12-10: "see your games, as well
 * your friends and also the details and stats on those games, who was banned,
 * damage, star players, everything possible and detailed").
 *
 * `/api/bubble/battles` answers the last games of the player and their
 * friends with everything known about each: both teams, names, bans, kills,
 * damage, the Star Player. The game's own log holds 25 battles, so every
 * answer is added to what the phone already has and the history grows from
 * there, up to [MAX] games a player. Games only the older, smaller list knows
 * (Tally: the result, the brawler, kills and deaths) fill in before that.
 * A Bubble Supporter's own games (1.53, Kept) also come from the site's
 * archive and stay with no time limit, up to [MAX_KEPT].
 *
 * One file per player under files/battles, and one with the names and
 * pictures (brawlers, modes, maps, ranks) in the app's language.
 */
internal object Battles {

    data class Player(
        val brawler: Int,
        val name: String?,
        val tag: String?,
        /** Rank tier (1-22) in Ranked, trophies on the ladder, 0 unknown. */
        val rank: Int,
        /** The brawler this player banned, or 0. */
        val ban: Int,
        val kills: Int,
        val deaths: Int,
        val damage: Int,
        val healing: Int,
        val taken: Int,
        /** The mode's own number (goals, gems, seconds in the zone). */
        val value: Int,
        val you: Boolean,
        val star: Boolean,
    ) {
        val fought get() = kills >= 0 && deaths >= 0
    }

    data class Game(
        val t: String,
        val at: Long,
        val ranked: Boolean,
        /** Null is a draw. */
        val win: Boolean?,
        val place: Int,
        val mode: String?,
        val map: String?,
        val seconds: Int,
        val trophies: Int?,
        /** What [Player.value] counts: goals, gemsHeld, bountyStars, hotZoneTime, safeDamage. */
        val counts: String?,
        val mine: List<Player>,
        val foes: List<Player>,
        val bansMine: List<Int>,
        val bansFoes: List<Int>,
        /** Bans whose side is not known. */
        val bansBoth: List<Int>,
        /** From the phone's older list: the result and the player's own numbers only. */
        val thin: Boolean = false,
    ) {
        val you: Player? get() = mine.firstOrNull { it.you } ?: mine.firstOrNull()
        val all get() = mine + foes
        /** Both teams' numbers are in. */
        val scored get() = all.size >= 2 && all.all { it.fought }
        val bans get() = bansMine + bansFoes + bansBoth
        val won get() = win == true
    }

    data class Named(val name: String, val icon: String?, val color: Int? = null)

    data class Meta(
        val brawlers: Map<Int, Named> = emptyMap(),
        val modes: Map<String, Named> = emptyMap(),
        val maps: Map<String, Named> = emptyMap(),
        val ranks: Map<Int, Named> = emptyMap(),
    )

    private const val MAX = 400
    private const val KEEP_MS = 100L * 24 * 60 * 60 * 1000
    /** A Bubble Supporter's games on the phone (1.53, Kept): no time limit, and the site keeps the rest. */
    const val MAX_KEPT = 5000
    /** The most players one request answers for (the site's own limit). */
    private const val BATCH = 6
    private const val FRESH_MS = 60 * 1000L
    private const val BACKGROUND_MS = 3 * 60 * 60 * 1000L
    private const val PREFS = "brawlzone-battles"

    private val games = ConcurrentHashMap<String, List<Game>>()

    /** Goes up each time games are saved, so a count made from them knows it is out of date (YearReview's Home card). */
    @Volatile var saved = 0
        private set
    @Volatile private var meta: Pair<String, Meta>? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun dir(context: Context) = File(context.filesDir, "battles").apply { mkdirs() }
    private fun file(context: Context, tag: String) = File(dir(context), "$tag.json")
    private fun metaFile(context: Context) = File(dir(context), "names-${AppLang.current(context)}.json")

    // ---------------------------------------------------------------- reading

    /** Every game known of this player, newest first. Reads the disk the first time. */
    fun of(context: Context, tag: String): List<Game> {
        val full = games[tag] ?: read(context, tag).also { games[tag] = it }
        val seen = full.mapTo(HashSet()) { it.at }
        val thin = Tally.battles(context, tag).filter { it.at !in seen }.map { thin(it) }
        return if (thin.isEmpty()) full else (full + thin).sortedByDescending { it.at }
    }

    /** One game by its time, for the details page. */
    fun one(context: Context, tag: String, t: String): Game? = of(context, tag).firstOrNull { it.t == t }

    private fun read(context: Context, tag: String): List<Game> {
        val a = runCatching { JSONArray(file(context, tag).readText()) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { parse(it) } }.sortedByDescending { it.at }
    }

    fun meta(context: Context): Meta {
        val lang = AppLang.current(context)
        meta?.let { if (it.first == lang) return it.second }
        val m = runCatching { names(JSONObject(metaFile(context).readText())) }.getOrDefault(Meta())
        meta = lang to m
        return m
    }

    /** A game of the older list: who won, the player's brawler and numbers, the other team's brawlers. */
    private fun thin(b: Tally.Battle) = Game(
        t = Tally.raw(b.at), at = b.at, ranked = true, win = b.win, place = 0, mode = b.mode, map = b.mapKey ?: b.map,
        seconds = 0, trophies = null, counts = null,
        mine = listOf(Player(b.bid, null, null, b.rk, 0, b.kills, b.deaths, b.damage, -1, -1, -1, you = true, star = b.star)),
        foes = b.foes.map { Player(it, null, null, 0, 0, -1, -1, -1, -1, -1, -1, you = false, star = false) },
        bansMine = emptyList(), bansFoes = emptyList(), bansBoth = emptyList(), thin = true,
    )

    fun parse(o: JSONObject): Game? {
        val t = o.optString("t")
        val at = Tally.time(t) ?: return null
        fun ids(b: JSONObject?, key: String) = b?.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 } }.orEmpty()
        fun text(key: String) = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
        val bans = o.optJSONObject("bans")
        val mine = players(o.optJSONArray("mine"))
        if (mine.isEmpty()) return null
        return Game(
            t = t, at = at,
            ranked = o.optString("kind") == "R",
            win = if (o.isNull("win")) null else o.optBoolean("win"),
            place = o.optInt("place", 0),
            mode = text("m"), map = text("mk"),
            seconds = if (o.isNull("s")) 0 else o.optInt("s"),
            trophies = if (o.isNull("tr") || !o.has("tr")) null else o.optInt("tr"),
            counts = text("vt"),
            mine = mine, foes = players(o.optJSONArray("foes")),
            bansMine = ids(bans, "mine"), bansFoes = ids(bans, "foes"), bansBoth = ids(bans, "both"),
        )
    }

    private fun players(a: JSONArray?): List<Player> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        val p = a.optJSONObject(i) ?: return@mapNotNull null
        Player(
            brawler = p.optInt("b"),
            name = p.optString("n").takeIf { it.isNotEmpty() },
            tag = p.optString("t").takeIf { it.isNotEmpty() },
            rank = p.optInt("r", 0), ban = p.optInt("x", 0),
            kills = p.optInt("k", -1), deaths = p.optInt("d", -1), damage = p.optInt("dm", -1),
            healing = p.optInt("h", -1), taken = p.optInt("tk", -1), value = p.optInt("v", -1),
            you = p.optInt("you") == 1, star = p.optInt("star") == 1,
        )
    }

    private fun names(j: JSONObject): Meta {
        fun <K> map(key: String, id: (String) -> K?): Map<K, Named> {
            val o = j.optJSONObject(key) ?: return emptyMap()
            val out = HashMap<K, Named>()
            for (k in o.keys()) {
                val v = o.optJSONObject(k) ?: continue
                val color = v.optString("c").takeIf { it.startsWith("#") }?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
                out[id(k) ?: continue] = Named(v.optString("n"), v.optString("i").takeIf { it.startsWith("https://") }, color)
            }
            return out
        }
        return Meta(map("brawlers") { it.toIntOrNull() }, map("modes") { it }, map("maps") { it }, map("ranks") { it.toIntOrNull() })
    }

    // --------------------------------------------------------------- fetching

    private fun squad(context: Context): List<String> =
        (listOf(Account.tag(context)) + Friends.tags(context)).filter { it.isNotEmpty() && Account.isValid(it) }.distinct()

    fun stale(context: Context): Boolean {
        val p = prefs(context)
        return p.getString("for", "") != squad(context).joinToString(",") || System.currentTimeMillis() - p.getLong("at", 0L) > FRESH_MS
    }

    /** From the hourly check: every few hours, so a history grows without the app being opened. */
    fun background(context: Context) {
        if (System.currentTimeMillis() - prefs(context).getLong("at", 0L) > BACKGROUND_MS) fetch(context)
    }

    /** The player and their friends, now. Off the main thread. True when the site answered. */
    @Synchronized
    fun fetch(context: Context): Boolean {
        val tags = squad(context)
        if (tags.isEmpty()) return false
        var answered = false
        for (batch in tags.chunked(BATCH)) {
            val body = Http.get("${Http.SITE}/api/bubble/battles?tags=${batch.joinToString(",")}&lang=${AppLang.current(context)}")
                .takeIf { it.code == 200 }?.body ?: continue
            val j = runCatching { JSONObject(body) }.getOrNull() ?: continue
            answered = true
            keepNames(context, j)
            val players = j.optJSONObject("players") ?: continue
            for (tag in batch) players.optJSONArray(tag)?.let { merge(context, tag, it) }
        }
        if (answered) prefs(context).edit().putLong("at", System.currentTimeMillis()).putString("for", tags.joinToString(",")).apply()
        return answered
    }

    /** Games from the Supporters' archive (1.53, Kept), added like any answer's. */
    fun add(context: Context, tag: String, games: JSONArray) = merge(context, tag, games)

    /** Adds an answer's games to the file. Of two copies of one game, the one with the players' names stays. */
    @Synchronized
    private fun merge(context: Context, tag: String, fresh: JSONArray) {
        val known = runCatching { JSONArray(file(context, tag).readText()) }.getOrDefault(JSONArray())
        val by = HashMap<String, JSONObject>()
        for (i in 0 until known.length()) known.optJSONObject(i)?.let { by[it.optString("t")] = it }
        for (i in 0 until fresh.length()) {
            val g = fresh.optJSONObject(i) ?: continue
            val old = by[g.optString("t")]
            if (old == null || named(g) || !named(old)) by[g.optString("t")] = g
        }
        // 1.53: a Supporter's own games stay for good (Kept); a friend's, and everyone else's, a hundred days.
        val kept = tag == Account.tag(context) && Kept.on(context)
        val since = if (kept) 0L else System.currentTimeMillis() - KEEP_MS
        val keep = by.entries.filter { (Tally.time(it.key) ?: 0L) >= since }.sortedByDescending { it.key }.take(if (kept) MAX_KEPT else MAX).map { it.value }
        val text = JSONArray(keep).toString()
        val part = File(dir(context), "$tag.part")
        runCatching {
            part.writeText(text)
            part.renameTo(file(context, tag))
        }
        games[tag] = keep.mapNotNull { parse(it) }
        saved++
    }

    private fun named(g: JSONObject): Boolean {
        val a = g.optJSONArray("mine") ?: return false
        return (0 until a.length()).any { a.optJSONObject(it)?.has("n") == true }
    }

    /** Names and pictures pile up too: a game from last month still needs its map's name. */
    fun keepNames(context: Context, j: JSONObject) {
        val all = runCatching { JSONObject(metaFile(context).readText()) }.getOrDefault(JSONObject())
        for (key in listOf("brawlers", "modes", "maps", "ranks")) {
            val add = j.optJSONObject(key) ?: continue
            val into = all.optJSONObject(key) ?: JSONObject().also { all.put(key, it) }
            for (k in add.keys()) into.put(k, add.opt(k))
        }
        runCatching { metaFile(context).writeText(all.toString()) }
        meta = AppLang.current(context) to names(all)
    }

    fun forget(context: Context, tag: String) {
        file(context, tag).delete()
        games.remove(tag)
        Coach.forget(context, tag)
    }

    // ---------------------------------------------------------------- matches

    /** A match as it was played: one game, or the games of a best-of-three (Sets), oldest first. */
    data class Match(val games: List<Game>) {
        val first get() = games.first()
        val last get() = games.last()
        val wins get() = games.count { it.win == true }
        val losses get() = games.count { it.win == false }
        val set get() = games.size > 1 || (first.ranked && (first.you?.rank ?: 0) >= Sets.MYTHIC)
        val decided get() = !set || wins >= 2 || losses >= 2
        /** Won, lost, or null: a draw, or a set with a game still to come. */
        val win: Boolean? get() = if (!set) first.win else if (wins >= 2) true else if (losses >= 2) false else null
        val star get() = games.any { it.you?.star == true }
        val fought get() = games.filter { it.you?.fought == true }
        val kills get() = fought.sumOf { it.you!!.kills }
        val deaths get() = fought.sumOf { it.you!!.deaths }
        val damage get() = fought.sumOf { maxOf(0, it.you!!.damage) }
        val seconds get() = games.sumOf { it.seconds }
    }

    /** Newest first. */
    fun matches(list: List<Game>): List<Match> = Sets.runs(
        list.map { g -> g to Sets.Row(g.at, g.win == true, if (g.ranked) g.you?.rank ?: 0 else 1, g.map) },
    ).map { Match(it) }.asReversed()
}
