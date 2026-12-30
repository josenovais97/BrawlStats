package net.brawlzone.bubble

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The post-game review (1.40): while the bubble is on screen, a look at the
 * battle log every two minutes (`/api/bubble/review`). A Ranked game that
 * ended since the last look makes the bubble pulse; tapping it opens the
 * panel on the review.
 *
 * The first look only learns where things stand, and a game older than a
 * quarter of an hour is never announced, so starting the bubble after a
 * session does not replay it. Each look also hands the battle log's Ranked
 * games to the daily goal, so "Daily goal done" arrives the minute the
 * winning game ends rather than at the next hourly check.
 */
object Review {

    const val POLL_MS = 2 * 60 * 1000L

    /**
     * 1.47: every minute while the player is in a session (a Ranked game in
     * the last 20 minutes), so the next game's report arrives sooner. The
     * battle log's own delay stays; this halves the wait on top of it.
     */
    const val POLL_FAST_MS = 60 * 1000L
    private const val SESSION_MS = 20 * 60 * 1000L
    private const val KEY_PLAYED = "last_played"

    fun nextPoll(context: Context): Long {
        val played = prefs(context).getLong(KEY_PLAYED, 0L)
        return if (System.currentTimeMillis() - played < SESSION_MS) POLL_FAST_MS else POLL_MS
    }

    private const val PREFS = "brawlzone-review"
    private const val KEY_TAG = "tag"
    private const val KEY_SINCE = "since"
    private const val KEY_ELO = "elo"
    private const val KEY_DAY = "session_day"
    private const val KEY_DAY_ELO = "session_day_elo"
    private const val FRESH_MS = 15 * 60 * 1000L
    /** 1.43: the newest reviewed game, for the Home tab's "Last game" card. */
    private const val KEY_LAST_GAME = "last_game"

    /** 1.47: `star` (the player was Star Player) and `rankUp` set off a supporter's win effects. */
    data class Found(val json: JSONObject, val win: Boolean, val star: Boolean = false, val rankUp: Boolean = false)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun fetch(context: Context, tag: String, since: String, elo: Int): JSONObject? {
        val url = Uri.parse("${Http.SITE}/api/bubble/review").buildUpon()
            .appendQueryParameter("tag", tag)
            .appendQueryParameter("lang", AppLang.current(context))
            .apply {
                if (since.isNotEmpty()) appendQueryParameter("since", since)
                if (elo > 0) appendQueryParameter("elo", elo.toString())
            }
            .build().toString()
        val body = runCatching { Http.text(url) }.getOrNull() ?: return null
        return runCatching { JSONObject(body) }.getOrNull()
    }

    /** One look, on the calling thread (never the main one). A review to show, or null. */
    fun poll(context: Context): Found? {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return null
        val p = prefs(context)
        val sameTag = p.getString(KEY_TAG, null) == tag
        val since = if (sameTag) p.getString(KEY_SINCE, "").orEmpty() else ""
        val elo = if (sameTag) p.getInt(KEY_ELO, 0) else 0
        val j = fetch(context, tag, since, elo) ?: return null

        val latest = j.optString("latest").takeIf { it.isNotEmpty() && it != "null" }
        val edit = p.edit().putString(KEY_TAG, tag)
        // A new day: the elo last seen is where today started (1.41 session
        // score). Read before this answer's elo replaces it.
        val today = LocalDate.now(ZoneId.systemDefault()).toString()
        if (!sameTag || p.getString(KEY_DAY, null) != today) {
            edit.putString(KEY_DAY, today)
            val start = if (sameTag && elo > 0) elo else j.optInt("elo")
            if (start > 0) edit.putInt(KEY_DAY_ELO, start) else edit.remove(KEY_DAY_ELO)
        } else if (!p.contains(KEY_DAY_ELO) && j.optInt("elo") > 0) {
            edit.putInt(KEY_DAY_ELO, j.optInt("elo"))
        }
        if (latest != null) edit.putString(KEY_SINCE, latest)
        if (!j.isNull("elo") && j.optInt("elo") > 0) edit.putInt(KEY_ELO, j.optInt("elo"))
        edit.apply()

        // The daily goal and the season, straight away.
        val games = j.optJSONArray("games")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val g = a.optJSONObject(i) ?: return@mapNotNull null
                Me.game(g)
            }
        }.orEmpty()
        if (games.isNotEmpty()) {
            games.mapNotNull { Tally.time(it.time) }.maxOrNull()?.let { newest ->
                if (newest > p.getLong(KEY_PLAYED, 0L)) p.edit().putLong(KEY_PLAYED, newest).apply()
            }
            val firstLook = !Tally.known(context, tag)
            val fresh = Tally.merge(context, tag, games)
            // 1.44: the elo from the poll before these games, for the session recap, and its alarm.
            val last = Me.last(context)?.takeIf { it.tag == tag }
            SessionRecap.noteGames(context, tag, fresh, if (sameTag && elo > 0) elo else last?.elo, last?.rank)
            val post = Alerts.enabled(context)
            Goal.record(context, tag, fresh, firstLook, post)
            Me.last(context)?.let { me -> Season.update(context, me, Alerts.last(context), fresh, post) }
            // 1.43: a game just played may finish a Bubble Pass quest.
            if (fresh.isNotEmpty()) runCatching { Pass.update(context, post) }
        }

        val game = j.optJSONObject("game") ?: return null
        if (since.isEmpty()) return null
        val at = Tally.time(game.optString("battleTime")) ?: return null
        if (System.currentTimeMillis() - at > FRESH_MS) return null
        return decorate(context, tag, game, j.optInt("newGames", 1))
    }

    /**
     * The Ranked losses in a row up to the newest game, and that game's time
     * (1.41 tilt guard). Null when the newest game was a win.
     */
    fun lossStreak(context: Context): Pair<Int, Long>? {
        val tag = Account.tag(context).ifEmpty { return null }
        val games = Tally.battles(context, tag).sortedByDescending { it.at }
        val streak = games.takeWhile { !it.win }.size
        return if (streak == 0) null else streak to games.first().at
    }

    /**
     * The run the newest Ranked games make (1.48, the bubble's streak look):
     * all wins or all losses. [since] is the run's first game (the squad
     * feed's post id for it), [bids] the brawlers it was played with, oldest
     * first (the streak share card).
     */
    data class Streak(val win: Boolean, val count: Int, val at: Long, val since: Long = at, val bids: List<Int> = emptyList())

    /** A streak cools off this long after its last game. */
    private const val STREAK_FRESH_MS = 90 * 60 * 1000L

    /**
     * A friend's streak (the squad's 🔥 and 🧊) stays up longer: their games
     * reach the phone with the hourly check, not as they finish.
     */
    const val FRIEND_FRESH_MS = 3 * 60 * 60 * 1000L

    /** Null with no game in the last [fresh] ms. Reads only what the polls stored. */
    fun streak(context: Context, tag: String = Account.tag(context), fresh: Long = STREAK_FRESH_MS): Streak? {
        if (tag.isEmpty()) return null
        val games = Tally.battles(context, tag).sortedByDescending { it.at }
        val first = games.firstOrNull() ?: return null
        if (System.currentTimeMillis() - first.at > fresh) return null
        val run = games.takeWhile { it.win == first.win }
        return Streak(first.win, run.size, first.at, run.last().at, run.reversed().map { it.bid }.filter { it > 0 })
    }

    /** The elo the last look at the battle log came with (2.7, GameBar), or null. */
    fun elo(context: Context): Int? {
        val p = prefs(context)
        return p.getInt(KEY_ELO, 0).takeIf { it > 0 && p.getString(KEY_TAG, null) == Account.tag(context) }
    }

    /** Today's Ranked record on this phone and the elo moved since the day began (1.41). */
    data class Session(val wins: Int, val losses: Int, val elo: Int?)

    /** Null with no Ranked game today. Reads only what the polls stored. */
    fun session(context: Context): Session? {
        val tag = Account.tag(context).ifEmpty { return null }
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todays = Tally.battles(context, tag).filter { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }
        if (todays.isEmpty()) return null
        val p = prefs(context)
        val sameDay = p.getString(KEY_TAG, null) == tag && p.getString(KEY_DAY, null) == today.toString()
        val now = p.getInt(KEY_ELO, 0)
        val start = p.getInt(KEY_DAY_ELO, 0)
        val moved = if (sameDay && now > 0 && start > 0) (now - start).takeIf { kotlin.math.abs(it) < 1500 } else null
        return Session(todays.count { it.win }, todays.count { !it.win }, moved)
    }

    /**
     * The test build's button: the newest Ranked game, reviewed as if it had
     * just ended, whenever it was played. The elo shown is a stand-in.
     */
    fun test(context: Context): Found? {
        val tag = Account.tag(context).ifEmpty { return null }
        val base = fetch(context, tag, "", 0) ?: return null
        val games = base.optJSONArray("games") ?: return null
        if (games.length() == 0) return null
        val since = games.optJSONObject(1)?.optString("t")?.takeIf { it.isNotEmpty() } ?: "20200101T000000.000Z"
        val won = games.optJSONObject(0)?.optBoolean("win") == true
        val elo = base.optInt("elo")
        val j = fetch(context, tag, since, if (elo > 0) (if (won) elo - 38 else elo + 38) else 0) ?: return null
        val game = j.optJSONObject("game") ?: return null
        // 1.47: the test button shows the note and every win effect at once, whatever the game was.
        return decorate(context, tag, game, 1).copy(win = true, star = true, rankUp = true)
    }

    /** What the panel cannot know: how many games, today's record, the goal. */
    private fun decorate(context: Context, tag: String, game: JSONObject, newGames: Int): Found {
        game.put("newGames", newGames)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todays = Tally.battles(context, tag).filter { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }
        if (todays.isNotEmpty()) {
            game.put("today", JSONObject().put("wins", todays.count { it.win }).put("losses", todays.count { !it.win }))
        }
        val goal = Goal.goal(context)
        if (goal > 0) {
            game.put(
                "goal",
                JSONObject()
                    .put("wins", Goal.todayWins(context, tag).coerceAtMost(goal))
                    .put("target", goal)
                    .put("streak", Goal.streak(context, tag)),
            )
        }
        prefs(context).edit().putString(KEY_LAST_GAME, game.toString()).apply()
        val mine = game.optJSONArray("mine")
        val star = mine != null && (0 until mine.length()).any { i ->
            mine.optJSONObject(i)?.let { it.optBoolean("you") && it.optBoolean("star") } == true
        }
        return Found(game, game.optString("result") == "victory", star, game.optBoolean("rankUp"))
    }

    /** The newest game the bubble reviewed for this tag (1.43), or null. */
    fun lastGame(context: Context): JSONObject? {
        val p = prefs(context)
        if (p.getString(KEY_TAG, null) != Account.tag(context)) return null
        return p.getString(KEY_LAST_GAME, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    }
}
