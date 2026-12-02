package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * The daily challenge in the app (2026-12-02, owner: "daily Brawldle in the
 * app, with a streak and friends' scores in Feed"). The puzzles are the
 * site's (/daily-challenge, shown as the app's Daily page by WebTabs); each
 * finished one comes back through the page's bridge and is kept here for the
 * streak, and sent with the player's tag (/api/bubble/daily) so friends see
 * it in the squad feed. Puzzles change at midnight UTC, like the site's.
 */
object Daily {

    val MODES = listOf("classic", "shadow", "zoom")

    data class Result(val solved: Boolean, val guesses: Int)

    private const val PREFS = "brawlzone-daily"
    private const val KEY_UNSENT = "unsent"
    private const val KEY_FRIENDS = "friends"
    private const val KEY_NUDGED = "nudged"
    private const val URL = "${Http.SITE}/api/bubble/daily"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun today(): String = LocalDate.now(ZoneOffset.UTC).toString()

    private fun key(day: String, mode: String) = "d_${day}_$mode"

    /** A finished puzzle from the page. True when it is new to the phone. */
    fun record(context: Context, day: String, mode: String, solved: Boolean, guesses: Int): Boolean {
        if (mode !in MODES || guesses < 1 || !Regex("\\d{4}-\\d{2}-\\d{2}").matches(day)) return false
        val p = prefs(context)
        if (p.contains(key(day, mode))) return false
        val unsent = HashSet(p.getStringSet(KEY_UNSENT, null) ?: emptySet()) + "$day|$mode"
        p.edit().putString(key(day, mode), "${if (solved) 1 else 0}:$guesses").putStringSet(KEY_UNSENT, unsent).apply()
        Stats.event(context, "app_daily_done", mapOf("mode" to mode, "solved" to solved))
        // The player's own post in the squad feed straight away; friends' come with the hourly check.
        Me.last(context)?.let { me -> post(day, me.tag, me.name, me.iconUrl, results(context, day))?.let { Feed.put(context, listOf(it)) } }
        Thread { runCatching { send(context) } }.start()
        return true
    }

    fun result(context: Context, day: String, mode: String): Result? {
        val raw = prefs(context).getString(key(day, mode), null) ?: return null
        val (s, g) = raw.split(':').let { (it.getOrNull(0) == "1") to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
        return Result(s, g)
    }

    fun results(context: Context, day: String = today()): Map<String, Result> =
        MODES.mapNotNull { m -> result(context, day, m)?.let { m to it } }.toMap()

    /** Days in a row with at least one puzzle finished, up to today (or yesterday, while today is open). */
    fun streak(context: Context): Int {
        var day = LocalDate.now(ZoneOffset.UTC)
        if (results(context, day.toString()).isEmpty()) day = day.minusDays(1)
        var n = 0
        while (results(context, day.toString()).isNotEmpty() && n < 3650) {
            n++
            day = day.minusDays(1)
        }
        return n
    }

    /** Off the main thread: what has not reached the site yet (tag set; today or yesterday only). */
    fun send(context: Context) {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return
        val p = prefs(context)
        val unsent = HashSet(p.getStringSet(KEY_UNSENT, null) ?: emptySet())
        val recent = setOf(today(), LocalDate.now(ZoneOffset.UTC).minusDays(1).toString())
        for (item in unsent.toList()) {
            val (day, mode) = item.split('|').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
            val r = result(context, day, mode)
            if (day !in recent || r == null) {
                unsent -= item
                continue
            }
            val reply = Http.postJson(URL, JSONObject().put("tag", tag).put("day", day).put("mode", mode).put("solved", r.solved).put("guesses", r.guesses).toString())
            if (reply.code in 200..499) unsent -= item
        }
        p.edit().putStringSet(KEY_UNSENT, unsent).apply()
    }

    /** Friends' results today, as last fetched: tag -> mode -> result. */
    fun friends(context: Context): Map<String, Map<String, Result>> {
        val o = runCatching { JSONObject(prefs(context).getString(KEY_FRIENDS, "{}")!!) }.getOrNull() ?: return emptyMap()
        if (o.optString("day") != today()) return emptyMap()
        val r = o.optJSONObject("results") ?: return emptyMap()
        return r.keys().asSequence().associateWith { tag ->
            val modes = r.optJSONObject(tag) ?: JSONObject()
            modes.keys().asSequence().filter { it in MODES }.associateWith { m ->
                val x = modes.optJSONObject(m) ?: JSONObject()
                Result(x.optBoolean("s"), x.optInt("g"))
            }
        }.filterValues { it.isNotEmpty() }
    }

    /**
     * From the hourly check: sends what is waiting, reads the friends'
     * results into the squad feed, and once a day, from 17:00, reminds a
     * player who played yesterday that today's are waiting.
     */
    fun check(context: Context, post: Boolean) {
        send(context)
        val tags = Friends.tags(context)
        val day = today()
        if (tags.isNotEmpty()) {
            val reply = Http.get("$URL?day=$day&tags=${tags.joinToString(",")}")
            if (reply.code == 200 && reply.body != null) prefs(context).edit().putString(KEY_FRIENDS, reply.body).apply()
        }
        val posts = mutableListOf<Feed.Post>()
        Me.last(context)?.let { me -> post(day, me.tag, me.name, me.iconUrl, results(context, day))?.let { posts += it } }
        for ((tag, r) in friends(context)) {
            val friend = Friends.last(context, tag) ?: continue
            post(day, tag, friend.name, friend.iconUrl, r)?.let { posts += it }
        }
        if (posts.isNotEmpty()) Feed.put(context, posts)

        val p = prefs(context)
        val yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1).toString()
        if (post && LocalTime.now().hour >= 17 && p.getString(KEY_NUDGED, null) != day && !inFront() &&
            results(context, yesterday).isNotEmpty() && results(context, day).isEmpty()
        ) {
            p.edit().putString(KEY_NUDGED, day).apply()
            val local = AppLang.wrap(context)
            Notify.postDaily(context, local.getString(R.string.daily_nudge_title, streak(context)), local.getString(R.string.daily_nudge_text))
        }
    }

    /** The app is on screen (a pull-to-refresh runs this check too): no reminder then; the next hourly check sends it. */
    private fun inFront(): Boolean {
        val info = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(info)
        return info.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    /** One feed post per player and day, updated as they finish more. */
    private fun post(day: String, tag: String, name: String, icon: String?, r: Map<String, Result>): Feed.Post? {
        if (r.isEmpty()) return null
        val args = JSONObject().put("day", day)
        for ((m, x) in r) args.put(m, if (x.solved) x.guesses else 0)
        return Feed.Post("daily.$tag.$day", System.currentTimeMillis(), "daily", tag, name, icon, args)
    }

    /** "Classic 3 · Shadow ✕" in the app's language, for the card and the feed. */
    fun line(context: Context, r: Map<String, Int>): String = MODES.filter { it in r }.joinToString(" · ") { m ->
        val g = r[m] ?: 0
        context.getString(label(m)) + " " + (if (g > 0) g.toString() else "✕")
    }

    fun label(mode: String): Int = when (mode) {
        "shadow" -> R.string.daily_shadow
        "zoom" -> R.string.daily_zoom
        else -> R.string.daily_classic
    }
}

/** The daily challenge's Home card (Daily): today's three, the streak, who else played. */
internal fun MainActivity.paintDaily() {
    val box = findViewById<LinearLayout>(R.id.home_daily) ?: return
    box.removeAllViews()
    box.visibility = View.VISIBLE
    val mine = Daily.results(this)
    val streak = Daily.streak(this)
    val played = Daily.friends(this).keys.mapNotNull { Friends.last(this, it)?.name }
    val card = Ui.card(this, 8)
    card.addView(
        Ui.row(this, 12).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@paintDaily, "🧩", 26f))
            addView(
                Ui.column(this@paintDaily).apply {
                    addView(Ui.text(this@paintDaily, getString(R.string.daily_title), 16f, bold = true, lines = 1))
                    addView(
                        Ui.text(
                            this@paintDaily,
                            if (mine.size == Daily.MODES.size) getString(R.string.daily_all_done) else getString(R.string.daily_sub, Daily.MODES.size - mine.size),
                            12.5f,
                            Ui.MUTED,
                            lines = 2,
                        ),
                    )
                }.grow(),
            )
            if (streak > 0) addView(Ui.text(this@paintDaily, "🔥 $streak", 16f, Ui.GOLD, bold = true))
        },
    )
    if (mine.isNotEmpty()) {
        card.addView(Ui.text(this, Daily.line(this, mine.mapValues { if (it.value.solved) it.value.guesses else 0 }), 14f, Ui.GOLD, bold = true))
    }
    if (played.isNotEmpty()) {
        val names = if (played.size <= 2) played.joinToString(", ") else getString(R.string.daily_and_more, played.take(2).joinToString(", "), played.size - 2)
        card.addView(Ui.text(this, getString(R.string.daily_friends, names), 12.5f, Ui.MUTED, lines = 2))
    }
    card.addView(Ui.button(this, getString(if (mine.size == Daily.MODES.size) R.string.daily_open_done else R.string.daily_play)) { selectTab(Tabs.DAILY) })
    box.addView(card)
}
