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
    /** What the site was last told: "TAG:1:status" (badge up) or "TAG:0". */
    private const val KEY_SYNCED = "synced"
    private const val KEY_STATUS = "status"
    private const val KEY_COVER = "cover"
    private const val KEY_COVER_NAME = "cover_name"
    private const val KEY_LINK = "link"
    private const val KEY_THEME = "theme"

    /**
     * The status line on the player's brawlzone.net profile (2026-12-02):
     * the site's keys (lib/supporter-status) and their names here. "" is none.
     * It goes up with the badge, so it shows only while the badge does.
     */
    val STATUSES = listOf(
        "duo" to R.string.status_duo,
        "club" to R.string.status_club,
        "trophies" to R.string.status_trophies,
        "ranked" to R.string.status_ranked,
        "masters" to R.string.status_masters,
        "fun" to R.string.status_fun,
        "main" to R.string.status_main,
    )

    fun status(context: Context): String = prefs(context).getString(KEY_STATUS, "").orEmpty()

    /** The chosen status's name, or null for none. */
    fun statusName(context: Context): String? =
        STATUSES.firstOrNull { it.first == status(context) }?.let { context.getString(it.second) }

    fun setStatus(context: Context, key: String) {
        prefs(context).edit().putString(KEY_STATUS, key).apply()
        val app = context.applicationContext
        Thread { runCatching { sync(app) } }.start()
    }

    /**
     * The brawler on the profile cover (2026-12-02): its id, or 0 for the
     * trophy main. Goes up with the badge, like the status.
     */
    fun cover(context: Context): Int = prefs(context).getInt(KEY_COVER, 0)

    fun coverName(context: Context): String? = prefs(context).getString(KEY_COVER_NAME, null)?.takeIf { cover(context) != 0 }

    fun setCover(context: Context, id: Int, name: String?) {
        prefs(context).edit().putInt(KEY_COVER, id).putString(KEY_COVER_NAME, name).apply()
        val app = context.applicationContext
        Thread { runCatching { sync(app) } }.start()
    }

    /**
     * The profile theme (2026-12-02): the colour of the gold profile and share
     * cards, the site's keys (lib/supporter-theme). "" is gold. Goes up with
     * the badge, like the status.
     */
    val THEMES = listOf(
        "" to R.string.theme_gold,
        "diamond" to R.string.theme_diamond,
        "ruby" to R.string.theme_ruby,
        "emerald" to R.string.theme_emerald,
        "galaxy" to R.string.theme_galaxy,
    )

    fun theme(context: Context): String = prefs(context).getString(KEY_THEME, "").orEmpty()

    fun themeName(context: Context): String =
        context.getString((THEMES.firstOrNull { it.first == theme(context) } ?: THEMES[0]).second)

    fun setTheme(context: Context, key: String) {
        prefs(context).edit().putString(KEY_THEME, key).apply()
        val app = context.applicationContext
        Thread { runCatching { sync(app) } }.start()
    }

    /** The short profile link (brawlzone.net/u/name), once the site has made it. */
    fun link(context: Context): String? =
        prefs(context).getString(KEY_LINK, null) ?: Me.last(context)?.link

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Something friends see changed (1.51, the ring): told to the site, for a Supporter. */
    fun changed(context: Context) {
        if (!badgeShown(context)) return
        val app = context.applicationContext
        Thread { runCatching { sync(app) } }.start()
    }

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
        val lastOn = last?.split(':')?.getOrNull(1) == "1"
        // A tag that had the badge and is no longer the account: down first.
        if (lastTag != null && lastTag != tag && lastOn) {
            if (!post(context, lastTag, token, false)) return
            p.edit().putString(KEY_SYNCED, "$lastTag:0").apply()
        }
        if (tag.isEmpty()) return
        val want = badgeShown(context)
        val status = status(context)
        val cover = cover(context)
        val theme = theme(context)
        // 1.51: the ring on the bubble, so friends see it round the player's picture.
        val ring = BubbleLook.ring(context).orEmpty()
        val state = if (want) "$tag:1:$status:$cover:$theme:$ring" else "$tag:0"
        if (state == p.getString(KEY_SYNCED, null)) return
        // Never put up for this tag: nothing to take down.
        if (!want && p.getString(KEY_SYNCED, null)?.startsWith("$tag:") != true) return
        if (post(context, tag, token, want, status, cover, theme, ring)) p.edit().putString(KEY_SYNCED, state).apply()
    }

    private fun post(context: Context, tag: String, token: String, on: Boolean, status: String = "", cover: Int = 0, theme: String = "", ring: String = ""): Boolean {
        val json = JSONObject().put("tag", tag).put("token", token).put("on", on)
        if (on) {
            json.put("status", if (status.isEmpty()) JSONObject.NULL else status)
            json.put("cover", if (cover == 0) JSONObject.NULL else cover)
            json.put("theme", if (theme.isEmpty()) JSONObject.NULL else theme)
            json.put("ring", if (ring.isEmpty()) JSONObject.NULL else ring)
        }
        val body = json.toString()
        val answer = runCatching { Http.postJson("${Http.SITE}/api/bubble/supporter", body) }.getOrNull() ?: return false
        // The short profile link comes back with a badge going up (2026-12-02).
        if (answer.code in 200..299) {
            val link = runCatching { JSONObject(answer.body ?: "").optString("link") }.getOrNull()
            prefs(context).edit().apply { if (on && !link.isNullOrEmpty() && link.startsWith("https://")) putString(KEY_LINK, link) else remove(KEY_LINK) }.apply()
        }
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
