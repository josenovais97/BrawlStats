package net.brawlzone.bubble

import android.content.Context
import org.json.JSONObject

/**
 * The squad's whole Ranked season as the site counted it (1.49, owner
 * 2026-12-09: "on squad, i want to see whole season not just this week"):
 * `/api/bubble/squad?tags=` answers, for each tag its sampler follows, the
 * season's Ranked games, wins, kills and deaths. The phone only has what it
 * saw itself from the day a friend was added; SquadTable shows the larger.
 * Kept for twenty minutes, fetched off the main thread.
 */
object SquadSeason {

    data class Row(
        val games: Int, val wins: Int, val fought: Int, val kills: Int, val deaths: Int,
        /** 1.50, over the fought games: Star Player, games without dying, damage and healing in all. */
        val stars: Int = 0, val deathless: Int = 0, val damage: Long = 0, val healing: Long = 0,
    )

    private const val PREFS = "brawlzone-squad-season"
    private const val KEY = "data"
    private const val KEY_AT = "at"
    private const val STALE_MS = 20 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val KEY_TAGS = "tags"

    /** Twenty minutes old, or asked for another squad (a friend added or removed). */
    fun stale(context: Context, tags: List<String>): Boolean {
        val p = prefs(context)
        return p.getString(KEY_TAGS, "") != tags.sorted().joinToString(",") ||
            System.currentTimeMillis() - p.getLong(KEY_AT, 0L) > STALE_MS
    }

    fun last(context: Context): Map<String, Row> {
        val players = runCatching { JSONObject(prefs(context).getString(KEY, null) ?: return emptyMap()).optJSONObject("players") }.getOrNull() ?: return emptyMap()
        return players.keys().asSequence().mapNotNull { tag ->
            val o = players.optJSONObject(tag) ?: return@mapNotNull null
            tag to Row(o.optInt("games"), o.optInt("wins"), o.optInt("fought"), o.optInt("kills"), o.optInt("deaths"), o.optInt("stars"), o.optInt("deathless"), o.optLong("damage"), o.optLong("healing"))
        }.toMap()
    }

    /** Off the main thread. True when the answer changed. */
    fun fetch(context: Context, tags: List<String>): Boolean {
        if (tags.isEmpty()) return false
        val p = prefs(context)
        // Stamped first, so a failing site is asked again in twenty minutes, not on every paint.
        p.edit().putLong(KEY_AT, System.currentTimeMillis()).putString(KEY_TAGS, tags.sorted().joinToString(",")).apply()
        val reply = Http.get("${Http.SITE}/api/bubble/squad?tags=${tags.joinToString(",")}")
        val body = reply.body ?: return false
        if (reply.code != 200 || runCatching { JSONObject(body) }.isFailure) return false
        val changed = p.getString(KEY, null) != body
        p.edit().putString(KEY, body).apply()
        return changed
    }
}
