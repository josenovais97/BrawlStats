package net.brawlzone.bubble

import android.content.Context
import android.graphics.drawable.GradientDrawable

/**
 * How the bubble looks over the game: its size, how far it fades when left
 * alone, and whether it tucks half off the edge.
 *
 * The bubble sits over a match for its whole length, and a full-strength 52dp
 * badge is a lot of screen to give up on a small phone -- over the joystick on
 * one side or the gadget on the other, whichever edge it rests on. These are
 * the three ways to make it take less.
 *
 * Only the resting state changes. A touch brings the bubble back to full size
 * and strength at once, and a faded bubble still owns its own taps: a
 * see-through button that let presses through to the game would be a gadget
 * fired by accident.
 *
 * The service listens to these preferences, so a change in the app shows on a
 * bubble that is already up.
 */
object BubbleLook {

    private const val PREFS = "brawlzone-bubble-look"
    const val KEY_SIZE = "size"
    const val KEY_IDLE = "idle"
    const val KEY_TUCK = "tuck"
    /**
     * The break card after a losing streak (1.42). Off by default since 1.48
     * (owner: it bothers players mid-game), so it moved to a new key: the
     * old "tilt" was on for everyone who never touched it.
     */
    const val KEY_TILT = "tilt_148"
    /** 1.48: the "Game report ready" note by the bubble (BubbleFx); off unless turned on. */
    const val KEY_NOTE = "report_note"
    /** 1.48: the bubble on fire after 3 wins in a row, frozen after 2 losses (StreakAura); on unless turned off. */
    const val KEY_STREAK = "streak_fx"
    /** Bubble Supporter's win effects (1.47, BubbleFx): on unless turned off. */
    const val KEY_FX = "win_fx"
    /** Which win effect (1.51, BubbleFx.STYLES); confetti unless picked. */
    const val KEY_FX_STYLE = "win_fx_style"
    /** The bubble's colours (1.42), which the panel's accent follows. */
    const val KEY_THEME = "theme"
    /** A brawler portrait as the bubble's face (1.42, Face): its URL, or unset for the player's icon. */
    const val KEY_FACE = "face_url"
    /** A Bubble Pass ring around the bubble (1.43, Rings), or unset for none. */
    const val KEY_RING = "ring"

    /**
     * A theme: the ring's gradient (top to bottom) and its outline, and the
     * swatch's name. Gold is the bubble every earlier version wore. The panel
     * side lives in the site's components/bubble/panel-theme.ts; keep the two
     * lists in step.
     */
    data class Theme(
        val id: String,
        val top: Int,
        val bottom: Int,
        val edge: Int,
        val label: Int,
        /** More than two colours, top to bottom (Holo). */
        val stops: IntArray? = null,
        /** Bubble Supporter only (1.46). */
        val supporter: Boolean = false,
    )

    val THEMES = listOf(
        Theme("gold", 0xFFFFD96B.toInt(), 0xFFF2A81C.toInt(), 0xFF6B4A00.toInt(), R.string.theme_gold),
        Theme("diamond", 0xFFA6F4FF.toInt(), 0xFF1FB4E6.toInt(), 0xFF0B4F6B.toInt(), R.string.theme_diamond),
        Theme("mythic", 0xFFECC2FF.toInt(), 0xFFA64DF0.toInt(), 0xFF4B1680.toInt(), R.string.theme_mythic),
        Theme("legendary", 0xFFFFC0A8.toInt(), 0xFFF0523C.toInt(), 0xFF6E1A0E.toInt(), R.string.theme_legendary),
        Theme("masters", 0xFFFFD0E8.toInt(), 0xFFFF4FA3.toInt(), 0xFF6B0F3D.toInt(), R.string.theme_masters),
        Theme("emerald", 0xFFB4F7CC.toInt(), 0xFF26C26A.toInt(), 0xFF0D5A2C.toInt(), R.string.theme_emerald),
        Theme("frost", 0xFFFFFFFF.toInt(), 0xFFB7C3E6.toInt(), 0xFF3C4766.toInt(), R.string.theme_frost),
        Theme("midnight", 0xFF6F86F0.toInt(), 0xFF1A2350.toInt(), 0xFF9FB0FF.toInt(), R.string.theme_midnight),
        // 1.46, Bubble Supporter: dark stone with a gold rim, and a holographic shimmer.
        Theme("obsidian", 0xFF9A90AD.toInt(), 0xFF2E2938.toInt(), 0xFFFFC53D.toInt(), R.string.theme_obsidian, supporter = true),
        Theme(
            "holo", 0xFFFFB3E6.toInt(), 0xFFB8FFD9.toInt(), 0xFF4B3A78.toInt(), R.string.theme_holo,
            stops = intArrayOf(0xFFFFB3E6.toInt(), 0xFFC7A8FF.toInt(), 0xFF8FE3FF.toInt(), 0xFFB8FFD9.toInt()),
            supporter = true,
        ),
        // 1.51.
        Theme("ruby", 0xFFFF9AAE.toInt(), 0xFFC4123A.toInt(), 0xFF4A0012.toInt(), R.string.theme_ruby, supporter = true),
        Theme(
            "galaxy", 0xFFFF9AE8.toInt(), 0xFF1E0B6B.toInt(), 0xFF0E0533.toInt(), R.string.theme_galaxy,
            stops = intArrayOf(0xFFFF9AE8.toInt(), 0xFF9A5CFF.toInt(), 0xFF4330C9.toInt(), 0xFF1E0B6B.toInt()),
            supporter = true,
        ),
    )

    const val SIZE_SMALL = "s"
    const val SIZE_NORMAL = "m"
    const val SIZE_LARGE = "l"

    val SIZES = listOf(SIZE_SMALL, SIZE_NORMAL, SIZE_LARGE)

    /** Opacity while idle, in percent. 100 is "never fades". */
    val IDLE_LEVELS = listOf(100, 70, 50, 30)

    /** How long after the last touch the bubble rests. */
    const val IDLE_AFTER_MS = 3000L

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun size(context: Context): String =
        prefs(context).getString(KEY_SIZE, SIZE_NORMAL).takeIf { it in SIZES } ?: SIZE_NORMAL

    /** The badge's side in dp. Normal is the size every earlier version used. */
    fun badgeDp(size: String): Int = when (size) {
        SIZE_SMALL -> 40
        SIZE_LARGE -> 64
        else -> 52
    }

    fun idle(context: Context): Int =
        prefs(context).getInt(KEY_IDLE, 100).takeIf { it in IDLE_LEVELS } ?: 100

    fun tuck(context: Context): Boolean = prefs(context).getBoolean(KEY_TUCK, false)

    fun tilt(context: Context): Boolean = prefs(context).getBoolean(KEY_TILT, false)

    fun reportNote(context: Context): Boolean = prefs(context).getBoolean(KEY_NOTE, false)

    fun streakFx(context: Context): Boolean = prefs(context).getBoolean(KEY_STREAK, true)

    fun setStreakFx(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_STREAK, on).apply()
    }

    fun setReportNote(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTE, on).apply()
    }

    /** A theme the player may wear: free ones, Supporter ones while bought, a daily gift's for its 24 hours (1.48). */
    fun canUse(context: Context, theme: Theme): Boolean =
        !theme.supporter || Supporter.active(context) || Gifts.wearsTheme(context, theme.id)

    fun theme(context: Context): Theme {
        val id = prefs(context).getString(KEY_THEME, null)
        THEMES.firstOrNull { it.id == id && canUse(context, it) }?.let { return it }
        // A gift's theme whose day is over: back to the one worn before it.
        if (id != null && id == Gifts.giftTheme(context)) {
            val before = Gifts.themeBefore(context)
            THEMES.firstOrNull { it.id == before && canUse(context, it) }?.let { return it }
        }
        // A supporter theme only while the purchase stands (a refund puts gold back).
        return THEMES[0]
    }

    /** The ring behind the bubble's face, in the chosen theme (was drawable/bubble_badge). */
    fun badge(context: Context, theme: Theme = theme(context)): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, theme.stops ?: intArrayOf(theme.top, theme.bottom)).apply {
            shape = GradientDrawable.OVAL
            setStroke((2 * context.resources.displayMetrics.density).toInt(), theme.edge)
        }

    fun setSize(context: Context, size: String) {
        prefs(context).edit().putString(KEY_SIZE, size).apply()
    }

    fun setIdle(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_IDLE, percent).apply()
    }

    fun setTuck(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_TUCK, on).apply()
    }

    fun setTilt(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_TILT, on).apply()
    }

    /** Win effects (1.47): a supporter's, with the switch on. */
    fun winFx(context: Context): Boolean = Supporter.active(context) && prefs(context).getBoolean(KEY_FX, true)

    fun fxStyle(context: Context): String =
        prefs(context).getString(KEY_FX_STYLE, null)?.takeIf { id -> BubbleFx.STYLES.any { it.first == id } } ?: BubbleFx.STYLES[0].first

    fun setFxStyle(context: Context, id: String) {
        prefs(context).edit().putString(KEY_FX_STYLE, id).apply()
    }

    fun winFxSwitch(context: Context): Boolean = prefs(context).getBoolean(KEY_FX, true)

    fun setWinFx(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_FX, on).apply()
    }

    /**
     * The ring the bubble wears (1.43): only one the player owns. The Prism
     * ring (VideoRing) while its 24 hours last, then the ring worn before it.
     */
    fun ring(context: Context): String? {
        var id: String? = prefs(context).getString(KEY_RING, null) ?: return null
        // A ring worn for 24 hours (the Prism ring, a daily gift's) hands back
        // to the ring worn before it; that one may have been a 24-hour ring too.
        for (step in 0 until 3) {
            val now = id ?: break
            if (canWear(context, now)) return now
            id = when (now) {
                Rings.PRISM.id -> VideoRing.before(context)
                Gifts.giftRing(context) -> Gifts.ringBefore(context)
                else -> null
            }
        }
        // A Supporter's ring of the week that is over (1.51): their gold one, not none.
        return Rings.SUPPORTER.id.takeIf { Supporter.active(context) }
    }

    /** The ring chosen, worn or not (VideoRing keeps it to go back to). */
    fun chosenRing(context: Context): String? = prefs(context).getString(KEY_RING, null)

    /** Owned, or lent for now: a video's 24 hours, a gift's, or what Bubble Supporter comes with. */
    fun canWear(context: Context, id: String): Boolean =
        id in Pass.owned(context) ||
            (Supporter.active(context) && supporters(id)) ||
            (id == Rings.PRISM.id && VideoRing.active(context)) ||
            Gifts.wearsRing(context, id)

    /** A Supporter's rings: their own four, Prism, Sunrise, and the week's legendary from Monday (1.51). */
    private fun supporters(id: String): Boolean =
        Rings.SUPPORTERS.any { it.id == id } || id == Rings.PRISM.id || id == Rings.SUNRISE.id || id == Pass.weekRing().id

    fun setRing(context: Context, id: String?) {
        prefs(context).edit().apply { if (id == null) remove(KEY_RING) else putString(KEY_RING, id) }.apply()
        Supporter.changed(context)
    }

    fun setTheme(context: Context, id: String) {
        prefs(context).edit().putString(KEY_THEME, id).apply()
    }
}
