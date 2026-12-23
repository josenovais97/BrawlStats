package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Every Ranked map at one rank (2.5): its best picks, who gets banned there
 * and the trios that win, from `/api/bubble/maps`, kept on the phone for a
 * day. The draft reader takes the map names from it too, in every language
 * the game writes in the letters it can draw.
 */
internal object MapGuide {
    data class Pick(val id: Int, val rate: Double, val games: Int)
    data class Trio(val ids: List<Int>, val rate: Double, val games: Int)
    data class Entry(
        val mode: String,
        /** The site's English name, the key everywhere. */
        val key: String,
        val name: String,
        val picture: String?,
        val picks: List<Pick>,
        /** Brawler and the share of games it is banned in, most banned first. */
        val bans: List<Pair<Int, Double>>,
        val trios: List<Trio>,
        /** The map's name in the game's other languages. */
        val written: List<String>,
    )

    class Data(
        val rank: String,
        val ranks: Map<String, Outdraft.Named>,
        val modes: Map<String, Outdraft.Named>,
        val maps: List<Entry>,
        val brawlers: Map<Int, Brawlers.One>,
    ) {
        fun map(key: String?): Entry? = key?.let { k -> maps.firstOrNull { it.key == k } ?: maps.firstOrNull { plain(it.key) == plain(k) } }
    }

    val RANKS = listOf("diamond", "mythic", "legendary", "masters")
    private const val FRESH_MS = 24 * 60 * 60 * 1000L
    private val kept = HashMap<String, Data>()

    /** Two sources write "Belle's Rock" with different apostrophes. */
    fun plain(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    private fun key(context: Context, rank: String) = "$rank-${AppLang.current(context)}"
    private fun file(context: Context, rank: String) = File(context.filesDir, "maps-${key(context, rank)}.json")

    fun last(context: Context, rank: String): Data? {
        val key = key(context, rank)
        synchronized(kept) { kept[key] }?.let { return it }
        return runCatching { parse(file(context, rank).readText()) }.getOrNull()?.also { synchronized(kept) { kept[key] = it } }
    }

    fun stale(context: Context, rank: String): Boolean = System.currentTimeMillis() - file(context, rank).lastModified() > FRESH_MS

    /** Off the main thread. The kept answer when the site gives none. */
    fun fetch(context: Context, rank: String): Data? {
        val key = key(context, rank)
        val body = Http.get("${Http.SITE}/api/bubble/maps?rank=$rank&lang=${AppLang.current(context)}").takeIf { it.code == 200 }?.body
        val data = body?.let { runCatching { parse(it) }.getOrNull() } ?: return last(context, rank)
        runCatching { file(context, rank).writeText(body) }
        synchronized(kept) { kept[key] = data }
        return data
    }

    /** Off the main thread: today's answer, asked for when the kept one is a day old. */
    fun fresh(context: Context, rank: String): Data? = last(context, rank)?.takeIf { !stale(context, rank) } ?: fetch(context, rank)

    fun parse(body: String): Data {
        val j = JSONObject(body)
        fun https(o: JSONObject, key: String) = o.optString(key).takeIf { it.startsWith("https://") }
        fun rows(a: JSONArray?): List<JSONArray> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONArray(it) }
        val list = j.getJSONArray("brawlers")
        val ranks = j.getJSONArray("ranks")
        val modes = j.getJSONObject("modes")
        val maps = j.getJSONArray("maps")
        require(maps.length() > 0)
        return Data(
            rank = j.getString("rank"),
            ranks = (0 until ranks.length()).associate { i -> ranks.getJSONObject(i).let { it.getString("slug") to Outdraft.Named(it.optString("n"), https(it, "i")) } },
            modes = modes.keys().asSequence().associateWith { k ->
                val m = modes.getJSONObject(k)
                Outdraft.Named(m.optString("n"), https(m, "i"), m.optString("c").takeIf { it.startsWith("#") }?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() })
            },
            maps = (0 until maps.length()).map { i ->
                val m = maps.getJSONObject(i)
                Entry(
                    mode = m.getString("m"),
                    key = m.getString("k"),
                    name = m.optString("n").ifEmpty { m.getString("k") },
                    picture = https(m, "i"),
                    picks = rows(m.optJSONArray("p")).map { Pick(it.getInt(0), it.getInt(1) / 1000.0, it.optInt(2)) },
                    bans = rows(m.optJSONArray("b")).map { it.getInt(0) to it.getInt(1) / 1000.0 },
                    trios = rows(m.optJSONArray("t")).map { Trio(listOf(it.getInt(0), it.getInt(1), it.getInt(2)), it.getInt(3) / 1000.0, it.optInt(4)) },
                    written = m.optJSONArray("x")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().filter { it.isNotBlank() },
                )
            },
            brawlers = (0 until list.length()).associate { i -> list.getJSONObject(i).let { it.getInt("id") to Brawlers.One(it.getInt("id"), it.optString("n"), https(it, "i"), null) } },
        )
    }
}
