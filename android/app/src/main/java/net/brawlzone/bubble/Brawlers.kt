package net.brawlzone.bubble

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Every brawler there is, with its name in the app's language and its pictures
 * (2.1): Brawler levels shows the ones never played too, which no game on the
 * phone can name. `/api/bubble/brawlers`, kept on the phone and asked for
 * again every few days, when there may be a new one.
 */
internal object Brawlers {
    data class One(val id: Int, val name: String, val icon: String?, val body: String?)

    private const val FRESH_MS = 3 * 24 * 60 * 60 * 1000L
    @Volatile private var kept: Pair<String, List<One>>? = null

    private fun file(context: Context) = File(context.filesDir, "brawlers-${AppLang.current(context)}.json")

    /** By name, or empty until the first answer. */
    fun all(context: Context): List<One> {
        val lang = AppLang.current(context)
        kept?.let { if (it.first == lang) return it.second }
        val list = runCatching { parse(file(context).readText()) }.getOrDefault(emptyList())
        if (list.isNotEmpty()) kept = lang to list
        return list
    }

    fun stale(context: Context): Boolean =
        all(context).isEmpty() || System.currentTimeMillis() - file(context).lastModified() > FRESH_MS

    /** Off the main thread. True when a list came. */
    fun fetch(context: Context): Boolean {
        val lang = AppLang.current(context)
        val body = runCatching { Http.text("${Http.SITE}/api/bubble/brawlers?lang=$lang") }.getOrNull() ?: return false
        val list = runCatching { parse(body) }.getOrDefault(emptyList())
        if (list.isEmpty()) return false
        runCatching { file(context).writeText(body) }
        kept = lang to list
        return true
    }

    fun parse(body: String): List<One> {
        val a = JSONObject(body).optJSONArray("brawlers") ?: return emptyList()
        fun https(o: JSONObject, key: String) = o.optString(key).takeIf { it.startsWith("https://") }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            One(o.optInt("id"), o.optString("name"), https(o, "icon"), https(o, "body")).takeIf { it.id > 0 && it.name.isNotEmpty() }
        }
    }
}
