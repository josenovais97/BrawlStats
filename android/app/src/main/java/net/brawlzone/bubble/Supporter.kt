package net.brawlzone.bubble

import android.content.Context
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import org.json.JSONObject

/**
 * Bubble Supporter (1.46): the one-time Play purchase (`remove_ads`) that
 * takes the ads away and unlocks the Supporter ring and two themes. The Play
 * build sells it (Ads); the site build has nothing to sell, so nobody there
 * is a supporter.
 *
 * 1.47 adds what others see: unless "Show my Supporter badge" is off, the app
 * tells the site its tag (`/api/bubble/supporter`, with the purchase token so
 * only this purchase can take it down again), and friends' apps draw the
 * name in gold and take the three supporter reactions. Also win effects on
 * the bubble (BubbleFx) and three app icons (AppIcons).
 */
object Supporter {
    fun active(context: Context): Boolean = Ads.SOLD && Ads.removed(context)

    /** Supporter gold, the Supporter ring's own colour. */
    const val GOLD = 0xFFFFC53D.toInt()

    private const val PREFS = "brawlzone-supporter"
    private const val KEY_SHOW = "show_badge"
    /** What the site was last told: "TAG:1" (badge up) or "TAG:0". */
    private const val KEY_SYNCED = "synced"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The settings switch, on unless turned off. */
    fun showBadge(context: Context): Boolean = prefs(context).getBoolean(KEY_SHOW, true)

    /** Whether friends see this player's badge: a supporter with the switch on. */
    fun badgeShown(context: Context): Boolean = active(context) && showBadge(context)

    fun setShowBadge(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW, on).apply()
        val app = context.applicationContext
        Thread { runCatching { sync(app) } }.start()
    }

    /**
     * Tells the site whether this tag's badge is up, when that changed (a
     * purchase, a refund, the switch, a new tag). Off the main thread. Nothing
     * is sent for a player who never bought it, or before Play has handed the
     * app a purchase token.
     */
    fun sync(context: Context) {
        val token = Ads.token(context) ?: return
        val tag = Account.tag(context)
        val p = prefs(context)
        val last = p.getString(KEY_SYNCED, null)
        val lastTag = last?.substringBefore(':')
        val lastOn = last?.endsWith(":1") == true
        // A tag that had the badge and is no longer the account: down first.
        if (lastTag != null && lastTag != tag && lastOn) {
            if (!post(lastTag, token, false)) return
            p.edit().putString(KEY_SYNCED, "$lastTag:0").apply()
        }
        if (tag.isEmpty()) return
        val want = badgeShown(context)
        val state = "$tag:${if (want) 1 else 0}"
        if (state == p.getString(KEY_SYNCED, null)) return
        // Never put up for this tag: nothing to take down.
        if (!want && p.getString(KEY_SYNCED, null)?.startsWith("$tag:") != true) return
        if (post(tag, token, want)) p.edit().putString(KEY_SYNCED, state).apply()
    }

    private fun post(tag: String, token: String, on: Boolean): Boolean {
        val body = JSONObject().put("tag", tag).put("token", token).put("on", on).toString()
        val answer = runCatching { Http.postJson("${Http.SITE}/api/bubble/supporter", body) }.getOrNull() ?: return false
        // 403: put up by another purchase; nothing this phone can do about it.
        return answer.code in 200..299 || answer.code == 403
    }

    /** A name in supporter gold (bold), or as it is. */
    fun goldName(name: CharSequence, supporter: Boolean): CharSequence {
        if (!supporter || name.isEmpty()) return name
        return SpannableString(name).apply {
            setSpan(ForegroundColorSpan(GOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Names joined with ", ", keeping each one's colour (TextUtils.join flattens them). */
    fun join(names: List<CharSequence>): CharSequence {
        val out = SpannableStringBuilder()
        names.forEachIndexed { i, n ->
            if (i > 0) out.append(", ")
            out.append(n)
        }
        return out
    }

    /**
     * `String.format` for "%1$s"/"%2$d" templates that keeps the arguments'
     * colours: `getString(id, args)` would flatten a gold name to plain text.
     */
    fun format(template: String, vararg args: Any): CharSequence {
        val out = SpannableStringBuilder()
        var at = 0
        val pattern = Regex("%(\\d+)\\$[sd]")
        for (m in pattern.findAll(template)) {
            out.append(template, at, m.range.first)
            val arg = args.getOrNull(m.groupValues[1].toInt() - 1)
            when (arg) {
                is CharSequence -> out.append(arg)
                is Int -> out.append(java.text.NumberFormat.getIntegerInstance().format(arg))
                null -> Unit
                else -> out.append(arg.toString())
            }
            at = m.range.last + 1
        }
        out.append(template, at, template.length)
        return out
    }
}
