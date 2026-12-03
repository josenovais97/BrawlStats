package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Friend challenges (2026-12-02, owner: "add them all"): "first to 5 Ranked
 * wins" against one friend, within 24 hours. The site keeps only who, the
 * target and the window (/api/bubble/challenge); each app counts the wins
 * from the games it already follows (Tally: the player's own and each
 * friend's), so both see the same race without anything new being sent.
 *
 * Whoever reaches the target first wins; if nobody does in 24 hours, the most
 * wins, else a draw. The challenged friend gets one notification (only from
 * someone in their friends list); the result is a notification for both and
 * a post in the squad feed.
 */
object Challenges {

    val TARGETS = listOf(3, 5, 10)

    data class Challenge(
        val id: String,
        val from: String,
        val to: String,
        val fromName: String,
        val toName: String,
        val target: Int,
        val startsAt: Long,
        val endsAt: Long,
        val declined: Boolean,
    )

    /** A challenge from one side: [mine] and [theirs] are wins so far; [winner] a tag, "" for a draw, null while it runs. */
    data class Race(
        val c: Challenge,
        val other: String,
        val otherName: String,
        val incoming: Boolean,
        val mine: Int,
        val theirs: Int,
        val winner: String?,
        val endedAt: Long,
    ) {
        val over get() = winner != null
    }

    enum class Sent { OK, OPEN, BUSY, FAILED }

    private const val PREFS = "brawlzone-challenges"
    private const val KEY_LIST = "list"
    private const val KEY_TOLD = "told"
    private const val KEY_DONE = "done"
    private const val KEY_AT = "at"
    private const val URL = "${Http.SITE}/api/bubble/challenge"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(context: Context): List<Challenge> {
        val a = runCatching { JSONArray(prefs(context).getString(KEY_LIST, "[]")) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::parse) }
    }

    private fun parse(o: JSONObject): Challenge? {
        val starts = runCatching { Instant.parse(o.optString("startsAt")).toEpochMilli() }.getOrNull() ?: return null
        val ends = runCatching { Instant.parse(o.optString("endsAt")).toEpochMilli() }.getOrNull() ?: return null
        return Challenge(
            o.optString("id"), o.optString("from"), o.optString("to"), o.optString("fromName"), o.optString("toName"),
            o.optInt("target"), starts, ends, o.optBoolean("declined"),
        )
    }

    /** Off the main thread: this player's challenges from the site. */
    fun fetch(context: Context): Boolean {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return false
        val reply = Http.get("$URL?tag=$tag")
        val a = reply.body?.takeIf { reply.code == 200 }?.let { runCatching { JSONObject(it).optJSONArray("challenges") }.getOrNull() } ?: return false
        prefs(context).edit().putString(KEY_LIST, a.toString()).putLong(KEY_AT, System.currentTimeMillis()).apply()
        return true
    }

    /** Off the main thread. */
    fun send(context: Context, friend: String, target: Int): Sent {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return Sent.FAILED
        val reply = Http.postJson(URL, JSONObject().put("from", tag).put("to", friend).put("target", target).toString())
        val result = when {
            reply.code == 429 -> Sent.BUSY
            reply.code != 200 -> Sent.FAILED
            runCatching { JSONObject(reply.body ?: "").optBoolean("open") }.getOrDefault(false) -> Sent.OPEN
            else -> Sent.OK
        }
        if (result == Sent.OK) Stats.event(context, "app_challenge_sent", mapOf("target" to target))
        fetch(context)
        return result
    }

    /** Off the main thread: the challenged player says no. */
    fun decline(context: Context, id: String) {
        val tag = Account.tag(context)
        Http.postJson(URL, JSONObject().put("id", id).put("tag", tag).put("decline", true).toString())
        fetch(context)
    }

    /** Where a challenge stands, seen from this phone's player. */
    fun race(context: Context, c: Challenge, now: Long = System.currentTimeMillis()): Race {
        val me = Account.tag(context)
        val incoming = c.to == me
        val other = if (incoming) c.from else c.to
        val otherName = if (incoming) c.fromName else c.toName
        fun wins(tag: String) = Tally.battles(context, tag).filter { it.win && it.at >= c.startsAt && it.at < c.endsAt }.map { it.at }.sorted()
        val a = wins(me)
        val b = wins(other)
        // Who got to the target first, if anyone did.
        val aHit = a.getOrNull(c.target - 1)
        val bHit = b.getOrNull(c.target - 1)
        val (winner, endedAt) = when {
            aHit != null && (bHit == null || aHit <= bHit) -> me to aHit
            bHit != null -> other to bHit
            now >= c.endsAt -> (if (a.size > b.size) me else if (b.size > a.size) other else "") to c.endsAt
            else -> null to 0L
        }
        val cut = if (winner != null && endedAt > 0) endedAt else Long.MAX_VALUE
        return Race(c, other, otherName, incoming, a.count { it <= cut }, b.count { it <= cut }, winner, endedAt)
    }

    /** What the Squad card shows: running races first, then those ended in the last day, declined ones left out. */
    fun races(context: Context, now: Long = System.currentTimeMillis()): List<Race> =
        list(context)
            .filter { !it.declined }
            .map { race(context, it, now) }
            .filter { !it.over || now - it.endedAt < 24 * 3_600_000L }
            .sortedWith(compareBy<Race> { it.over }.thenByDescending { it.c.startsAt })

    /**
     * From the hourly check, after the friends' games are in: tells the
     * player about a new challenge from a friend, and about each result once.
     */
    fun check(context: Context, post: Boolean) {
        if (!fetch(context)) return
        val p = prefs(context)
        val told = HashSet(p.getStringSet(KEY_TOLD, null) ?: emptySet())
        val done = HashSet(p.getStringSet(KEY_DONE, null) ?: emptySet())
        val friends = Friends.tags(context).toSet()
        val local = AppLang.wrap(context)
        val posts = mutableListOf<Feed.Post>()
        for (c in list(context)) {
            if (c.declined) continue
            val r = race(context, c)
            if (r.incoming && c.id !in told && !r.over) {
                told += c.id
                if (post && r.other in friends) {
                    Notify.postFriend(context, 7700 + (c.id.hashCode() and 0xFF), local.getString(R.string.challenge_in_title, r.otherName), local.getString(R.string.challenge_in_text, c.target))
                }
            }
            if (r.over && c.id !in done) {
                done += c.id
                val me = Account.tag(context)
                if (post) {
                    val title = when (r.winner) {
                        me -> local.getString(R.string.challenge_won, r.otherName)
                        "" -> local.getString(R.string.challenge_draw, r.otherName)
                        else -> local.getString(R.string.challenge_lost, r.otherName)
                    }
                    Notify.postFriend(context, 7710 + (c.id.hashCode() and 0xFF), title, "${r.mine}–${r.theirs}")
                }
                feedPost(context, r)?.let { posts += it }
            }
        }
        p.edit().putStringSet(KEY_TOLD, told).putStringSet(KEY_DONE, done).apply()
        if (posts.isNotEmpty()) Feed.put(context, posts)
    }

    /** The feed's post for a finished race, the same id on both phones. */
    private fun feedPost(context: Context, r: Race): Feed.Post? {
        val me = Me.last(context) ?: return null
        val c = r.c
        val winnerTag = when (r.winner) {
            "" -> c.from
            else -> r.winner ?: return null
        }
        val winnerIsMe = winnerTag == me.tag
        val winnerName = if (winnerIsMe) me.name else r.otherName
        val loserName = if (winnerIsMe) r.otherName else me.name
        val icon = if (winnerIsMe) me.iconUrl else Friends.last(context, winnerTag)?.iconUrl
        val w = if (winnerIsMe) r.mine else r.theirs
        val l = if (winnerIsMe) r.theirs else r.mine
        val args = JSONObject().put("other", loserName).put("w", w).put("l", l).put("n", c.target).put("draw", r.winner == "")
        return Feed.Post("challenge.${c.id}", r.endedAt.coerceAtMost(System.currentTimeMillis()), "challenge", winnerTag, winnerName, icon, args)
    }

    /** "14 h left" / "40 min left". */
    fun left(context: Context, c: Challenge, now: Long = System.currentTimeMillis()): String {
        val ms = (c.endsAt - now).coerceAtLeast(0)
        val hours = ms / 3_600_000L
        return if (hours >= 1) context.getString(R.string.challenge_hours_left, hours) else context.getString(R.string.challenge_min_left, (ms / 60_000L).coerceAtLeast(1))
    }
}

/** The challenges card at the top of Squad (Challenges): each race, and the way to start one. */
internal fun MainActivity.paintChallenges() {
    val box = findViewById<LinearLayout>(R.id.squad_challenges) ?: return
    box.removeAllViews()
    val me = Me.last(this)
    val friends = Friends.tags(this)
    if (Account.tag(this).isEmpty() || me == null || friends.isEmpty()) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val card = Ui.card(this, 10)
    card.addView(
        Ui.row(this, 10).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@paintChallenges, "⚔️", 22f))
            addView(Ui.text(this@paintChallenges, getString(R.string.challenge_title), 16f, bold = true, lines = 1).grow())
        },
    )
    val races = Challenges.races(this)
    if (races.isEmpty()) card.addView(Ui.text(this, getString(R.string.challenge_empty), 13f, Ui.MUTED, lines = 3))
    for (r in races) card.addView(raceRow(r, me.name, r.other in friends))
    card.addView(Ui.button(this, getString(R.string.challenge_new)) { pickChallenge() })
    box.addView(card)
}

private fun MainActivity.raceRow(r: Challenges.Race, myName: String, friend: Boolean): View = Ui.column(this, 4).apply {
    val me = Account.tag(this@raceRow)
    val head = when {
        r.winner == me -> getString(R.string.challenge_won, r.otherName)
        r.winner == "" -> getString(R.string.challenge_draw, r.otherName)
        r.winner != null -> getString(R.string.challenge_lost, r.otherName)
        else -> getString(R.string.challenge_vs, r.otherName, r.c.target)
    }
    addView(
        Ui.row(this@raceRow, 8).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@raceRow, head, 14f, bold = true, lines = 2).grow())
            addView(Ui.text(this@raceRow, if (r.over) "${r.mine}–${r.theirs}" else Challenges.left(this@raceRow, r.c), 12.5f, Ui.MUTED, lines = 1))
        },
    )
    if (!r.over) {
        val target = r.c.target.toDouble()
        addView(Ui.text(this@raceRow, "$myName  ${r.mine}/${r.c.target}", 12f, Ui.MUTED, lines = 1))
        addView(Ui.bar(this@raceRow, r.mine / target, Ui.GOLD, 6))
        addView(Ui.text(this@raceRow, "${r.otherName}  ${r.theirs}/${r.c.target}", 12f, Ui.MUTED, lines = 1))
        addView(Ui.bar(this@raceRow, r.theirs / target, 0xFFFF5C7A.toInt(), 6))
        if (r.incoming && !friend) {
            // A challenge from someone not in the friends list: their wins are not followed until they are.
            addView(
                Ui.text(this@raceRow, getString(R.string.challenge_add, r.otherName), 13f, Ui.GOLD, bold = true).apply {
                    setOnClickListener {
                        addChallenger(r.other)
                    }
                },
            )
        }
        if (r.incoming) {
            addView(
                Ui.text(this@raceRow, getString(R.string.challenge_decline), 12.5f, Ui.MUTED).apply {
                    gravity = Gravity.END
                    setOnClickListener {
                        val app = applicationContext
                        Thread {
                            Challenges.decline(app, r.c.id)
                            runOnUiThread { if (!isFinishing && !isDestroyed) paintChallenges() }
                        }.start()
                    }
                },
            )
        }
    }
}

/** Which friend, then how many wins (Challenges.TARGETS), then sent. */
private fun MainActivity.pickChallenge() {
    val tags = Friends.tags(this)
    val names = tags.map { Friends.last(this, it)?.name ?: "#$it" }
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.challenge_pick_friend)
        .setItems(names.toTypedArray()) { _, i ->
            val friend = tags[i]
            val labels = Challenges.TARGETS.map { getString(R.string.challenge_target, it) }.toTypedArray()
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.challenge_pick_target, names[i]))
                .setItems(labels) { _, j ->
                    val target = Challenges.TARGETS[j]
                    val app = applicationContext
                    Thread {
                        val sent = Challenges.send(app, friend, target)
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            val msg = when (sent) {
                                Challenges.Sent.OK -> getString(R.string.challenge_sent, names[i], target)
                                Challenges.Sent.OPEN -> getString(R.string.challenge_open, names[i])
                                Challenges.Sent.BUSY -> getString(R.string.challenge_busy)
                                Challenges.Sent.FAILED -> getString(R.string.challenge_failed)
                            }
                            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
                            paintChallenges()
                        }
                    }.start()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/** "Add {name}" on a challenge from someone not yet a friend; a full list offers a place (friendsFull). */
private fun MainActivity.addChallenger(tag: String) {
    val app = applicationContext
    Thread {
        val result = Friends.add(app, tag)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (result == Friends.AddResult.FULL) friendsFull { addChallenger(tag) } else paintSquad()
        }
    }.start()
}
