package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What the player can field in Ranked (2.5): their Power 11 brawlers and the
 * season's free ones. Kept on the phone and asked for again once a day.
 */
internal object Owned {
    class Roster(val tag: String, private val eleven: Set<Int>, private val free: Set<Int>) {
        fun canPick(id: Int): Boolean = id in eleven || id in free
        val size: Int get() = (eleven + free).size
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
        if (last(context) != null && System.currentTimeMillis() - file(context).lastModified() < FRESH_MS) return
        val body = Http.get("${Http.SITE}/api/bubble/roster?tag=$tag").takeIf { it.code == 200 }?.body ?: return
        runCatching {
            val j = JSONObject(body)
            val list = j.getJSONArray("brawlers")
            val eleven = JSONArray()
            for (i in 0 until list.length()) list.getJSONObject(i).let { if (it.optInt("power") >= POWER) eleven.put(it.getInt("id")) }
            val small = JSONObject().put("tag", tag).put("p", eleven).put("f", j.optJSONArray("free") ?: JSONArray())
            file(context).writeText(small.toString())
            kept = read(small)
        }
    }

    private fun read(j: JSONObject): Roster {
        fun ids(key: String) = j.getJSONArray(key).let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
        return Roster(j.getString("tag"), ids("p"), ids("f"))
    }
}
