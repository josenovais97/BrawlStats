package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject
import java.time.Duration
import java.time.Instant

/**
 * The giveaway on Home (1.49, owner 2026-12-09: "include giveaways if no
 * giveaways at the moment, just show last giveaway and previous winners").
 *
 * One card from `/api/bubble/giveaway`: while a giveaway runs, the prize, how
 * many and when the next draw is, and the last draw's winners; when none
 * runs, the last winners. A tap opens the site's giveaway page inside the
 * app (Tabs.GIVEAWAY, `/giveaway/app`), where entering and the full list of
 * winners live. Kept for half an hour, fetched off the main thread.
 */
object Giveaway {

    data class Data(
        val live: Boolean,
        val prize: String,
        val count: Int,
        val art: String?,
        val next: Long?,
        val winners: List<String>,
        val past: List<Pair<String, List<String>>>,
    )

    private const val PREFS = "brawlzone-giveaway"
    private const val KEY = "data"
    private const val KEY_AT = "at"
    private const val STALE_MS = 30 * 60 * 1000L
    private const val URL = "${Http.SITE}/api/bubble/giveaway"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun last(context: Context): Data? = prefs(context).getString(KEY, null)?.let { parse(it) }

    fun stale(context: Context): Boolean = System.currentTimeMillis() - prefs(context).getLong(KEY_AT, 0L) > STALE_MS

    /** Off the main thread. True when something new arrived. */
    fun fetch(context: Context): Boolean {
        val reply = Http.get(URL)
        val body = reply.body ?: return false
        if (reply.code != 200 || parse(body) == null) return false
        val p = prefs(context)
        val changed = p.getString(KEY, null) != body
        p.edit().putString(KEY, body).putLong(KEY_AT, System.currentTimeMillis()).apply()
        return changed
    }

    private fun parse(body: String): Data? = runCatching {
        val j = JSONObject(body)
        fun names(a: org.json.JSONArray?) = a?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        val past = j.optJSONArray("past")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { it.optString("prize") to names(it.optJSONArray("winners")) } }
        }.orEmpty()
        Data(
            live = j.optBoolean("live"),
            prize = j.optString("prize"),
            count = j.optInt("count"),
            art = j.optString("art").takeIf { it.startsWith("https://") },
            next = if (j.isNull("next")) null else runCatching { Instant.parse(j.optString("next")).toEpochMilli() }.getOrNull(),
            winners = names(j.optJSONArray("winners")),
            past = past,
        )
    }.getOrNull()

    /** "2 d 4 h", "5 h 10 min", "12 min". */
    fun until(context: Context, at: Long): String {
        val left = Duration.ofMillis((at - System.currentTimeMillis()).coerceAtLeast(0))
        val d = left.toDays()
        val h = left.toHours() % 24
        val m = left.toMinutes() % 60
        return when {
            d > 0 -> context.getString(R.string.giveaway_days_hours, d, h)
            h > 0 -> context.getString(R.string.giveaway_hours_minutes, h, m)
            else -> context.getString(R.string.giveaway_minutes, m.coerceAtLeast(1))
        }.replace(' ', '\u00A0') // 1.53: "3 d 6 h" never breaks across two lines
    }
}
