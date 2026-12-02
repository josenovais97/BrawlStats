package net.brawlzone.bubble

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * The account the panel filters for, and how much of it it will show.
 *
 * Stored here and injected into the panel's WebView storage on load, rather
 * than appended to the panel URL. That is not a style preference: a query
 * parameter opts the panel page out of caching on the server, and the panel is
 * the one page on the site that gets opened over and over in a hurry.
 *
 * Nothing here is required. With no tag the panel behaves exactly as it always
 * has, showing the global list.
 */
object Account {

    private const val PREFS = "brawlzone-account"
    private const val KEY_TAG = "tag"
    private const val KEY_FILTER = "filter"
    private const val KEY_HIDE = "hide"

    /** Matches `OwnedFilter` in src/lib/bubble-account.ts. */
    const val FILTER_ALL = "all"
    const val FILTER_POWER_11 = "power11"
    const val FILTER_HYPERCHARGE = "hypercharge"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /*
     * The resolved player's in-game icon, kept on the phone for the bubble.
     *
     * Saved when the app's account card loads it, read by the bubble when it
     * starts. A file rather than a fetch: the bubble appears the moment it is
     * started, offline included, and wearing the player's own icon is the
     * point -- a generic mark that swaps to a face a second later would be
     * worse than either.
     */
    private fun iconFile(context: Context) = File(context.filesDir, "player_icon.png")

    fun saveIcon(context: Context, bitmap: Bitmap) {
        runCatching {
            iconFile(context).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    fun clearIcon(context: Context) {
        runCatching { iconFile(context).delete() }
    }

    /** The saved icon, or null with no account or a damaged file. */
    fun savedIcon(context: Context): Bitmap? = runCatching {
        val file = iconFile(context)
        if (file.exists()) BitmapFactory.decodeFile(file.path) else null
    }.getOrNull()

    fun tag(context: Context): String = prefs(context).getString(KEY_TAG, "").orEmpty()

    fun filter(context: Context): String =
        prefs(context).getString(KEY_FILTER, FILTER_ALL) ?: FILTER_ALL

    fun hide(context: Context): Boolean = prefs(context).getBoolean(KEY_HIDE, false)

    fun save(context: Context, tag: String, filter: String, hide: Boolean) {
        // 1.43: whether a tag was ever set on this install (never the tag itself).
        if (normalise(tag).isNotEmpty()) Stats.once(context, "app_tag_set")
        prefs(context).edit()
            .putString(KEY_TAG, normalise(tag))
            .putString(KEY_FILTER, filter)
            .putBoolean(KEY_HIDE, hide)
            .apply()
    }

    /**
     * What the site's `normalizeTag` accepts.
     *
     * People paste the tag with the hash, with a lowercase letter, or with a
     * stray space from the clipboard. Rejecting any of those would be a
     * pointless argument with the reader — and the game shows the tag with a
     * `#`, so typing it is the expected behaviour rather than a mistake.
     *
     * The letter O is not in the game's alphabet; a zero is what is meant
     * every time, so it is corrected rather than refused.
     */
    // ------------------------------------------------------- saved accounts

    /** An account that resolved once, kept so it can be switched back to. */
    data class Saved(val tag: String, val name: String)

    private const val KEY_SAVED = "saved_accounts"
    private const val MAX_SAVED = 5

    /**
     * Accounts this phone has used, most recent first (1.29).
     *
     * For players with more than one account: switching used to mean finding
     * the other tag, copying it and pasting it into the field every time. Every
     * tag that resolves to a real account is remembered with its name; the app
     * screen offers the others as one-tap chips.
     */
    fun savedAccounts(context: Context): List<Saved> = runCatching {
        val raw = prefs(context).getString(KEY_SAVED, "[]") ?: "[]"
        val array = org.json.JSONArray(raw)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Saved(o.getString("tag"), o.optString("name"))
        }
    }.getOrDefault(emptyList())

    private fun writeSaved(context: Context, list: List<Saved>) {
        val array = org.json.JSONArray()
        for (s in list.take(MAX_SAVED)) array.put(org.json.JSONObject().put("tag", s.tag).put("name", s.name))
        prefs(context).edit().putString(KEY_SAVED, array.toString()).apply()
    }

    /** Remember a resolved account, moving it to the front. */
    fun rememberAccount(context: Context, tag: String, name: String) {
        val clean = normalise(tag)
        writeSaved(context, listOf(Saved(clean, name)) + savedAccounts(context).filter { it.tag != clean })
    }

    /** Forget a saved account (long-press on its chip). */
    fun forgetAccount(context: Context, tag: String) {
        val clean = normalise(tag)
        writeSaved(context, savedAccounts(context).filter { it.tag != clean })
    }

    fun normalise(raw: String): String =
        raw.trim()
            .removePrefix("#")
            .uppercase()
            .replace(" ", "")
            .replace('O', '0')

    /** The game's tag alphabet. Anything else cannot be a real account. */
    private val VALID = Regex("^[0289PYLQGRJCUV]{3,15}$")

    fun isValid(tag: String): Boolean = VALID.matches(normalise(tag))

    /**
     * The JavaScript that seeds the panel's own storage.
     *
     * Written before the page's scripts run, so the panel reads settled values
     * on its first render rather than flashing the unfiltered list and then
     * correcting itself.
     *
     * The tag is quoted through `JSONObject.quote` rather than string
     * concatenation: it is user input on its way into an `evaluateJavascript`
     * call, and building that by hand is how an injection bug gets written.
     */
    fun bootstrapScript(context: Context): String {
        val tag = org.json.JSONObject.quote(tag(context))
        val filter = org.json.JSONObject.quote(filter(context))
        val hide = if (hide(context)) "'1'" else "'0'"
        /*
         * The language only when one was chosen. Writing the detected one
         * would overwrite a choice made in the panel before the app had a
         * picker, and the panel already detects the phone's the same way.
         */
        val lang = AppLang.chosen(context)
            ?.let { "localStorage.setItem('brawlzone.bubble.lang', ${org.json.JSONObject.quote(it)});" }
            .orEmpty()
        // 2026-12-02: the player's map records and nemesis, for the panel's Draft tab (Rivals).
        val mine = org.json.JSONObject.quote(runCatching { Rivals.panelJson(context) }.getOrDefault("{}"))
        return """
            (function () {
              try {
                localStorage.setItem('brawlzone-bubble-mine', $mine);
                localStorage.setItem('brawlzone-bubble-tag', $tag);
                localStorage.setItem('brawlzone-bubble-filter', $filter);
                localStorage.setItem('brawlzone-bubble-hide', $hide);
                $lang
              } catch (e) {}
            })();
        """.trimIndent()
    }
}
