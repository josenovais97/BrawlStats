package net.brawlzone.bubble

import android.content.Context
import org.json.JSONObject

/**
 * Every game kept (1.53, owner 2026-12-14: "every game kept"), a Bubble
 * Supporter perk.
 *
 * The game's log holds the last 25 battles and the phone keeps a hundred days
 * of them (Battles), so a long session, a week away or a new phone loses
 * games. For a Supporter the site reads the log every twenty minutes and keeps
 * every Ranked and trophy game for good (src/lib/kept-games.ts). This side:
 *
 * - [register] tells the site, about once a day, to keep this player's games,
 *   with the purchase token, badge or no badge, and learns how many it has.
 * - [restore] brings the archive onto the phone, newest first, a few pages a
 *   look, until the phone has all of it; after that only the newest page, now
 *   and then, for games played while the phone was off.
 *
 * Battles then keeps a Supporter's games without the hundred-day limit, up to
 * [Battles.MAX_KEPT] on the phone; the site holds the rest.
 */
internal object Kept {
    private const val PREFS = "brawlzone-kept"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val HEAD_MS = 60 * 60 * 1000L
    /** Pages of up to 300 games read in one look. */
    private const val PAGES = 6

    fun on(context: Context): Boolean = Supporter.active(context)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Asks the site to keep this player's games, at most once a day unless [force]. Off the main thread. */
    fun register(context: Context, force: Boolean = false) {
        if (!on(context)) return
        val token = Ads.token(context) ?: return
        val tag = Account.tag(context).takeIf { it.isNotEmpty() } ?: return
        val p = prefs(context)
        if (!force && p.getString("tag", null) == tag && System.currentTimeMillis() - p.getLong("at", 0L) < DAY_MS) return
        val json = JSONObject().put("tag", tag).put("token", token)
        Me.last(context)?.takeIf { it.tag == tag }?.name?.takeIf { it.isNotBlank() }?.let { json.put("name", it) }
        val answer = runCatching { Http.postJson("${Http.SITE}/api/bubble/keep", json.toString()) }.getOrNull() ?: return
        if (answer.code !in 200..299) return
        val j = runCatching { JSONObject(answer.body ?: "") }.getOrNull() ?: return
        p.edit()
            .putString("tag", tag)
            .putLong("at", System.currentTimeMillis())
            .putInt("count", j.optInt("count", 0))
            .putString("since", if (j.isNull("since")) null else j.optString("since"))
            .apply()
    }

    /** How many games the site keeps for this player, as it last said. */
    fun count(context: Context): Int =
        prefs(context).takeIf { it.getString("tag", null) == Account.tag(context) }?.getInt("count", 0) ?: 0

    /** The oldest kept game's time, in ms, or null before the site has any. */
    fun since(context: Context): Long? {
        val p = prefs(context)
        if (p.getString("tag", null) != Account.tag(context)) return null
        return p.getString("since", null)?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
    }

    /**
     * The archive onto the phone. Off the main thread; true when it brought
     * games. The newest page at most once an hour; the older ones until the
     * site says there are no more, [PAGES] at a time.
     */
    @Synchronized
    fun restore(context: Context): Boolean {
        if (!on(context)) return false
        val token = Ads.token(context) ?: return false
        val tag = Account.tag(context).takeIf { it.isNotEmpty() } ?: return false
        register(context)
        val p = prefs(context)
        val done = p.getBoolean("done:$tag", false)
        val now = System.currentTimeMillis()
        var cursor = if (done) null else p.getString("before:$tag", null)
        if (done && now - p.getLong("head:$tag", 0L) < HEAD_MS) return false
        var got = false
        for (page in 0 until (if (done) 1 else PAGES)) {
            val json = JSONObject().put("tag", tag).put("token", token).put("lang", AppLang.current(context))
            if (cursor != null) json.put("before", cursor)
            val answer = runCatching { Http.postJson("${Http.SITE}/api/bubble/kept", json.toString()) }.getOrNull() ?: break
            if (answer.code !in 200..299) break
            val j = runCatching { JSONObject(answer.body ?: "") }.getOrNull() ?: break
            val games = j.optJSONArray("games") ?: break
            if (games.length() > 0) {
                Battles.keepNames(context, j)
                Battles.add(context, tag, games)
                got = true
            }
            p.edit().putInt("count", j.optInt("count", count(context))).putString("since", if (j.isNull("since")) null else j.optString("since")).apply()
            if (done) {
                p.edit().putLong("head:$tag", now).apply()
                break
            }
            val oldest = (0 until games.length()).mapNotNull { games.optJSONObject(it)?.optString("t") }.minOrNull()
            if (!j.optBoolean("more") || oldest == null) {
                p.edit().putBoolean("done:$tag", true).putLong("head:$tag", now).remove("before:$tag").apply()
                break
            }
            cursor = oldest
            p.edit().putString("before:$tag", cursor).apply()
        }
        return got
    }
}
