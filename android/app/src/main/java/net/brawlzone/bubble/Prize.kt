package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A giveaway skin a Bubble Supporter won (1.53, owner 2026-12-14: Supporters
 * are in every draw automatically, with one ticket).
 *
 * A Supporter entered that way left no email, so the site keeps their link
 * for this app (`/api/bubble/prize`, only for the purchase that entered them,
 * until the claim window ends). The hourly check asks; a new one is announced
 * once, and Home shows a card with the Claim button until it is tapped or the
 * window ends.
 */
internal object Prize {
    data class Won(val key: String, val prize: String, val url: String, val until: Long)

    private const val PREFS = "brawlzone-prize"
    private const val KEY = "list"
    private const val KEY_AT = "at"
    private const val KEY_TOLD = "told"
    private const val KEY_CLAIMED = "claimed"
    private const val EVERY_MS = 60 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** From the hourly check, off the main thread: asks the site, announces what is new. */
    fun check(context: Context, post: Boolean) {
        if (!Supporter.active(context)) return
        val token = Ads.token(context) ?: return
        val tag = Account.tag(context).takeIf { it.isNotEmpty() } ?: return
        val p = prefs(context)
        if (System.currentTimeMillis() - p.getLong(KEY_AT, 0L) < EVERY_MS) return
        val json = JSONObject().put("tag", tag).put("token", token).toString()
        val answer = runCatching { Http.postJson("${Http.SITE}/api/bubble/prize", json) }.getOrNull() ?: return
        if (answer.code !in 200..299) return
        val list = runCatching { JSONObject(answer.body ?: "").optJSONArray("prizes") }.getOrNull() ?: return
        p.edit().putString(KEY, list.toString()).putLong(KEY_AT, System.currentTimeMillis()).apply()
        val told = p.getStringSet(KEY_TOLD, emptySet()).orEmpty()
        val fresh = parse(list).filter { it.key !in told }
        if (fresh.isEmpty()) return
        p.edit().putStringSet(KEY_TOLD, told + fresh.map { it.key }).apply()
        if (post) for ((i, w) in fresh.withIndex()) Notify.prize(context, w.prize, i)
    }

    private fun parse(a: JSONArray): List<Won> = (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        val url = o.optString("url")
        if (!url.startsWith("https://")) return@mapNotNull null
        val until = runCatching { java.time.Instant.parse(o.optString("until")).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
        Won("${o.optString("giveaway")}:${o.optInt("draw")}", o.optString("prize"), url, until)
    }

    /** Skins won and not yet claimed here, while they can be. */
    fun open(context: Context): List<Won> {
        if (!Supporter.active(context)) return emptyList()
        val p = prefs(context)
        val claimed = p.getStringSet(KEY_CLAIMED, emptySet()).orEmpty()
        val list = p.getString(KEY, null)?.let { runCatching { parse(JSONArray(it)) }.getOrNull() }.orEmpty()
        return list.filter { it.key !in claimed && it.until > System.currentTimeMillis() }
    }

    @Volatile private var tried = 0L

    /**
     * The hourly job runs only for phones with the bubble or the widget on,
     * so Home asks too (at most once a minute; [check] keeps to once an
     * hour), and signs the phone up for every game kept on the way. Repaints
     * when a skin came in.
     */
    fun refresh(activity: MainActivity) {
        if (!Supporter.active(activity)) return
        val now = System.currentTimeMillis()
        if (now - tried < 60_000L) return
        tried = now
        val app = activity.applicationContext
        Thread {
            runCatching { Kept.register(app) }
            val before = open(app).map { it.key }
            runCatching { check(app, post = false) }
            if (open(app).map { it.key } != before) activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) activity.paintHomePrize()
            }
        }.start()
    }

    fun claimed(context: Context, w: Won) {
        val p = prefs(context)
        p.edit().putStringSet(KEY_CLAIMED, p.getStringSet(KEY_CLAIMED, emptySet()).orEmpty() + w.key).apply()
    }
}

/** Home's card for a won skin: what, until when, and Claim, which opens the game's own link. */
internal fun MainActivity.paintHomePrize() {
    val box = findViewById<LinearLayout>(R.id.home_prize) ?: return
    Prize.refresh(this)
    val won = Prize.open(this).firstOrNull()
    box.removeAllViews()
    if (won == null) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val card = Ui.row(this, 12).apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x55FFC53D, 0x14FFC53D)).apply {
            cornerRadius = Ui.px(this@paintHomePrize, 18).toFloat()
            setStroke(Ui.px(this@paintHomePrize, 2), 0xAAFFC53D.toInt())
        }
        val p = Ui.px(this@paintHomePrize, 14)
        setPadding(p, Ui.px(this@paintHomePrize, 12), Ui.px(this@paintHomePrize, 12), Ui.px(this@paintHomePrize, 12))
    }
    card.addView(Ui.icon(this, R.drawable.fk_gift, 46))
    val words = Ui.column(this, 2)
    val day = java.time.Instant.ofEpochMilli(won.until).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(AppLang.locale(AppLang.current(this))))
    words.addView(Ui.text(this, getString(R.string.prize_title, won.prize), 17f, Ui.GOLD, bold = true, lines = 2))
    words.addView(Ui.text(this, getString(R.string.prize_body, day), 13f, Ui.MUTED, lines = 3))
    card.addView(words.grow())
    card.addView(
        Ui.button(this, getString(R.string.prize_claim)) {
            Stats.event(this, "app_prize_claim")
            Prize.claimed(this, won)
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(won.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            paintHomePrize()
        }.apply {
            minHeight = Ui.px(this@paintHomePrize, 42)
            textSize = 14f
        },
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
    )
    box.addView(card)
    gameType(box)
}
