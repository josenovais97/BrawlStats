package net.brawlzone.bubble

import android.content.Context

/**
 * The rank-up card (2.3, owner 2026-12-17: "all ideas seems nice, please
 * build them"): the moment the player passes the best rank they have held
 * this season (Progress.rankUp), kept for a week at the top of the Season
 * tab's Rank page with a Share button for the site's story picture of it
 * (`/api/bubble/card?kind=rankup`; a Supporter's comes in their gold frame,
 * as every card does). Closing it hides it until the next rank-up.
 */
internal object RankUp {

    private const val PREFS = "brawlzone-rankup"
    private const val KEEP_MS = 7 * 24 * 3600_000L

    data class Moment(val tag: String, val index: Int, val rank: String, val at: Long, val season: Int?)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun keep(context: Context, tag: String, index: Int, rank: String, season: Int?) {
        prefs(context).edit()
            .putString("tag", tag).putInt("index", index).putString("rank", rank)
            .putLong("at", System.currentTimeMillis()).putInt("season", season ?: -1)
            .putBoolean("closed", false).apply()
    }

    /** The last rank-up of this tag, for a week after it, unless closed. */
    fun current(context: Context, tag: String): Moment? {
        val p = prefs(context)
        if (p.getString("tag", null) != tag || p.getBoolean("closed", false)) return null
        val at = p.getLong("at", 0L)
        if (System.currentTimeMillis() - at > KEEP_MS) return null
        val rank = p.getString("rank", null) ?: return null
        return Moment(tag, p.getInt("index", -1).takeIf { it >= 0 } ?: return null, rank, at, p.getInt("season", -1).takeIf { it > 0 })
    }

    fun close(context: Context) = prefs(context).edit().putBoolean("closed", true).apply()

    /** Test builds only: the current rank as a rank-up, once, so the card can be seen without climbing. */
    fun sample(context: Context, me: Me.Data, season: Int?) {
        if (BuildConfig.BUILD_TYPE != "qa" || prefs(context).contains("tag") || me.rankIndex < 0) return
        keep(context, me.tag, me.rankIndex, me.rank ?: return, season)
    }
}

/**
 * The season goal (2.3, same day): the rank the player wants to reach by the
 * end of this Ranked season, one per tag and season. The Rank page shows the
 * wins it still takes (the site's `winsTo`, straight wins at each rank's own
 * rate) and what that is a day for the days left.
 */
internal object SeasonGoal {

    private const val PREFS = "brawlzone-season-goal"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(tag: String, season: Int) = "g_${tag}_$season"

    /** The goal's rank index (0-21), or null when none is set. */
    fun get(context: Context, tag: String, season: Int): Int? = prefs(context).getInt(key(tag, season), -1).takeIf { it >= 0 }

    fun set(context: Context, tag: String, season: Int, index: Int?) {
        prefs(context).edit().apply { if (index == null) remove(key(tag, season)) else putInt(key(tag, season), index) }.apply()
    }

    /** Wins a day to get there in the days left, rounded up; null when there is nothing to divide. */
    fun perDay(wins: Int?, daysLeft: Int?): Int? {
        if (wins == null || wins <= 0 || daysLeft == null || daysLeft <= 0) return null
        return (wins + daysLeft - 1) / daysLeft
    }
}
