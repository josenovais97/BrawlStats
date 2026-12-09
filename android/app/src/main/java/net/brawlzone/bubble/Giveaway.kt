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
        }
    }
}

/** The giveaway's Home card (Giveaway). Hidden until the first answer arrives. */
internal fun MainActivity.paintGiveaway() {
    val box = findViewById<LinearLayout>(R.id.home_giveaway) ?: return
    if (Giveaway.stale(this)) {
        val app = applicationContext
        Thread {
            if (runCatching { Giveaway.fetch(app) }.getOrDefault(false)) runOnUiThread {
                if (!isFinishing && !isDestroyed) paintGiveaway()
            }
        }.start()
    }
    val g = Giveaway.last(this)
    box.removeAllViews()
    if (g == null || (!g.live && g.winners.isEmpty() && g.past.none { it.second.isNotEmpty() })) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val card = Ui.card(this, 8)
    card.background = Ui.rounded(this, 0xFF2A1D5C.toInt(), 18, 2, 0xFF050A1F.toInt())
    card.addView(
        Ui.row(this, 12).apply {
            gravity = Gravity.CENTER_VERTICAL
            val art = Ui.image(this@paintGiveaway, 56, 12)
            art.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            art.background = null
            addView(art)
            Ui.load(this@paintGiveaway, art, g.art)
            addView(
                Ui.column(this@paintGiveaway, 2).apply {
                    addView(Ui.text(this@paintGiveaway, "🎁 " + getString(R.string.giveaway_title), 12f, Ui.GOLD, bold = true, lines = 1))
                    if (g.live) {
                        addView(Ui.text(this@paintGiveaway, getString(R.string.giveaway_prize, g.count, g.prize), 16f, bold = true, lines = 2))
                        g.next?.let { addView(Ui.text(this@paintGiveaway, getString(R.string.giveaway_next, Giveaway.until(this@paintGiveaway, it)), 12.5f, Ui.MUTED, lines = 1)) }
                    } else {
                        addView(Ui.text(this@paintGiveaway, getString(R.string.giveaway_over), 16f, bold = true, lines = 2))
                    }
                }.grow(),
            )
        },
    )
    /*
     * While one runs: only its own winners so far (an earlier giveaway's name
     * here would read as this one's). When none runs: the last giveaway's
     * prize and winners (owner: "just show last giveaway and previous winners").
     */
    val last = when {
        g.winners.isNotEmpty() -> g.prize to g.winners
        g.live -> null
        else -> g.past.firstOrNull { it.second.isNotEmpty() }
    }
    if (last != null) {
        val line = getString(R.string.giveaway_winners, last.second.take(4).joinToString(", "))
        card.addView(Ui.text(this, "🏆 " + (if (g.live) line else "${last.first} · $line"), 13f, 0xFFEEF1FA.toInt(), lines = 2))
    }
    card.addView(Ui.button(this, getString(if (g.live) R.string.giveaway_enter else R.string.giveaway_see)) {
        Stats.event(this, "app_giveaway_open", mapOf("live" to g.live))
        selectTab(Tabs.GIVEAWAY)
    })
    box.addView(card)
    gameType(box)
}
