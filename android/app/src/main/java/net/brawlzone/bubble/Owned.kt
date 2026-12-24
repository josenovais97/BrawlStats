package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What the player can field in Ranked (2.5): their Power 11 brawlers and the
 * season's free ones. Kept on the phone and asked for again once a day.
 *
 * 2.6: and each brawler's trophies, for the bar's "you're good with it" pick.
 */
internal object Owned {
    class Roster(
        val tag: String,
        private val eleven: Set<Int>,
        private val free: Set<Int>,
        /** Trophies by brawler id; empty from a roster kept before 2.6. */
        val trophies: Map<Int, Int> = emptyMap(),
        /** The kept file has trophies (2.6), even when there are none. */
        val withTrophies: Boolean = false,
    ) {
        fun canPick(id: Int): Boolean = id in eleven || id in free
        val size: Int get() = (eleven + free).size

        /** The brawlers they can field that they have the most trophies with, most first. */
        fun best(count: Int): List<Int> =
            trophies.entries.filter { canPick(it.key) && it.value > 0 }.sortedByDescending { it.value }.take(count).map { it.key }
    }

    private const val FRESH_MS = 24 * 60 * 60 * 1000L
    private const val POWER = 11
    @Volatile private var kept: Roster? = null

    private fun file(context: Context) = File(context.filesDir, "roster.json")

    /** For the tag set now, or null when it is not known yet. */
    fun last(context: Context): Roster? {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return null
        kept?.takeIf { it.tag == tag }?.let { return it }
        return runCatching { read(JSONObject(file(context).readText())) }.getOrNull()?.takeIf { it.tag == tag }?.also { kept = it }
    }

    /** Off the main thread. */
    fun refresh(context: Context) {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return
        // A roster kept before 2.6 has no trophies: asked for again at once, not a day later.
        val had = last(context)
        if (had != null && had.withTrophies && System.currentTimeMillis() - file(context).lastModified() < FRESH_MS) return
        val body = Http.get("${Http.SITE}/api/bubble/roster?tag=$tag").takeIf { it.code == 200 }?.body ?: return
        runCatching {
            val j = JSONObject(body)
            val list = j.getJSONArray("brawlers")
            val eleven = JSONArray()
            val trophies = JSONObject()
            for (i in 0 until list.length()) list.getJSONObject(i).let {
                if (it.optInt("power") >= POWER) eleven.put(it.getInt("id"))
                if (it.has("trophies")) trophies.put(it.getInt("id").toString(), it.optInt("trophies"))
            }
            val small = JSONObject().put("tag", tag).put("p", eleven).put("f", j.optJSONArray("free") ?: JSONArray()).put("t", trophies)
            file(context).writeText(small.toString())
            kept = read(small)
        }
    }

    private fun read(j: JSONObject): Roster {
        fun ids(key: String) = j.getJSONArray(key).let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
        val t = j.optJSONObject("t")
        val trophies = t?.keys()?.asSequence()?.mapNotNull { k -> k.toIntOrNull()?.let { it to t.optInt(k) } }?.toMap().orEmpty()
        return Roster(j.getString("tag"), ids("p"), ids("f"), trophies, withTrophies = t != null)
    }
}
