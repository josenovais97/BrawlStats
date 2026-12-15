package net.brawlzone.bubble

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The app's colours (2.0): the blue it has always been, a near-black one for
 * everyone, and four for Bubble Supporters.
 *
 * Every surface takes its colour from res/values/colors.xml, in code and in
 * the drawables alike, so a skin is that file again with other values. Android
 * picks a resource folder by the phone's configuration, and the one part of it
 * nothing here uses is the mobile country code: a skin is a folder for a code
 * no network has (values-mcc991 to 995), and [wrap] gives an activity a context
 * with that code. The app's screens and the panel over the game (PanelBar) are
 * wrapped; widgets, notifications and the bubble keep their own looks.
 */
internal object Skins {
    class Skin(val id: String, val label: Int, val code: Int, val supporter: Boolean, /** Top, card and accent, for its swatch. */ val swatch: IntArray)

    val ALL = listOf(
        Skin("", R.string.skin_blue, 0, false, intArrayOf(0xFF2A3F9E.toInt(), 0xFF0A1233.toInt(), 0xFF22337A.toInt())),
        Skin("obsidian", R.string.theme_obsidian, 991, false, intArrayOf(0xFF2A2A36.toInt(), 0xFF08080C.toInt(), 0xFF22222D.toInt())),
        Skin("galaxy", R.string.theme_galaxy, 992, true, intArrayOf(0xFF5A2FB0.toInt(), 0xFF0F0826.toInt(), 0xFF342070.toInt())),
        Skin("ruby", R.string.theme_ruby, 993, true, intArrayOf(0xFF8E1F47.toInt(), 0xFF1C0610.toInt(), 0xFF5C1B3A.toInt())),
        Skin("emerald", R.string.theme_emerald, 994, true, intArrayOf(0xFF157552.toInt(), 0xFF04170F.toInt(), 0xFF14503A.toInt())),
        Skin("gold", R.string.theme_gold, 995, true, intArrayOf(0xFF8A5A14.toInt(), 0xFF170E04.toInt(), 0xFF553A14.toInt())),
    )

    private const val PREFS = "brawlzone-skin"
    private const val KEY = "skin"

    /** One being looked at on the Supporter page by someone who has not bought it. */
    var trying: String? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun canUse(context: Context, skin: Skin): Boolean = !skin.supporter || Supporter.active(context)

    /** The skin on now: the one picked while it may be worn, else the blue. */
    fun current(context: Context): Skin {
        val id = trying ?: prefs(context).getString(KEY, "").orEmpty()
        val skin = ALL.firstOrNull { it.id == id } ?: ALL[0]
        return if (trying != null || canUse(context, skin)) skin else ALL[0]
    }

    fun set(context: Context, id: String) = prefs(context).edit().putString(KEY, id).apply()

    /** An activity's context in the app's language and the skin's colours. */
    fun wrap(base: Context): Context {
        val local = AppLang.wrap(base)
        val code = current(base).code
        if (code == 0) return local
        val config = Configuration(local.resources.configuration)
        config.mcc = code
        return local.createConfigurationContext(config)
    }

    /** A skin as a small screen: its top, a card on it and a gold button, with its name. */
    fun swatch(activity: android.app.Activity, skin: Skin, on: Boolean, locked: Boolean, onTap: () -> Unit): View = Ui.column(activity, 6).apply {
        layoutParams = LinearLayout.LayoutParams(Ui.px(activity, 78), LinearLayout.LayoutParams.WRAP_CONTENT)
        gravity = Gravity.CENTER_HORIZONTAL
        contentDescription = activity.getString(skin.label)
        isClickable = true
        isFocusable = true
        isSelected = on
        setOnClickListener { onTap() }
        val screen = FrameLayout(activity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(skin.swatch[0], skin.swatch[1])).apply {
                cornerRadius = Ui.px(activity, 13).toFloat()
                setStroke(Ui.px(activity, 3), if (on) Ui.GOLD else Ui.OUTLINE)
            }
            fun bar(color: Int, h: Int, top: Int, side: Int) = addView(
                View(activity).apply { background = Ui.rounded(activity, color, 5, 0) },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Ui.px(activity, h)).apply { setMargins(Ui.px(activity, side), Ui.px(activity, top), Ui.px(activity, side), 0) },
            )
            bar(skin.swatch[2], 26, 13, 10)
            bar(Ui.GOLD, 10, 45, 10)
            bar(skin.swatch[2], 18, 61, 10)
            if (locked) addView(Ui.icon(activity, R.drawable.ic_star, 20), FrameLayout.LayoutParams(Ui.px(activity, 20), Ui.px(activity, 20), Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.px(activity, 3), Ui.px(activity, 3), 0) })
        }
        addView(screen, LinearLayout.LayoutParams(Ui.px(activity, 70), Ui.px(activity, 92)))
        addView(Ui.text(activity, activity.getString(skin.label), 12f, if (on) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
    }

    /** Settings' card of app colours: a tap puts one on, or opens the Supporter page wearing it. */
    fun paintCard(activity: MainActivity, box: LinearLayout) {
        box.removeAllViews()
        val on = current(activity)
        val card = Ui.card(activity, 10)
        card.addView(Ui.heading(activity, R.drawable.fk_design, activity.getString(R.string.skin_title)))
        card.addView(
            Ui.strip(activity, 8) {
                for (skin in ALL) {
                    if (skin.supporter && !Ads.SOLD) continue
                    val locked = !canUse(activity, skin)
                    addView(
                        swatch(activity, skin, skin.id == on.id, locked) {
                            if (skin.id == on.id) return@swatch
                            Stats.event(activity, "app_skin", mapOf("skin" to skin.id.ifEmpty { "blue" }, "locked" to locked))
                            if (locked) {
                                trying = skin.id
                                SupporterActivity.open(activity, "skin", activity.getString(R.string.sup_skins))
                            } else {
                                set(activity, skin.id)
                                activity.recreate()
                            }
                        },
                    )
                }
            },
        )
        box.addView(card)
        activity.gameType(box)
    }

    private fun mix(a: Int, b: Int, k: Float): Int {
        fun c(shift: Int) = (((a shr shift) and 0xFF) * (1 - k) + ((b shr shift) and 0xFF) * k).toInt()
        return (0xFF shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }

    /** Halfway down the panel's light, between its top and its ground (the page's own blue has #15215C there). */
    fun middle(context: Context): Int = mix(context.getColor(R.color.background), context.getColor(R.color.screen_top), 0.36f)

    /** The site's own pages in the app (Builds, Profile, the daily challenge) in the same colours. */
    fun script(context: Context): String {
        if (current(context).code == 0) return ""
        fun hexOf(color: Int) = String.format(java.util.Locale.ROOT, "#%06x", color and 0xFFFFFF)
        fun hex(res: Int) = hexOf(context.getColor(res))
        val vars = listOf(
            "--background" to R.color.background, "--surface" to R.color.surface, "--surface-2" to R.color.surface_2,
            "--surface-3" to R.color.surface_3, "--border" to R.color.border,
            // The bubble's panel and the cards and chips it shares with the site's app pages.
            "--bz-s-top" to R.color.screen_top, "--bz-s-ground" to R.color.background, "--bz-s-panel-a" to R.color.surface_2,
            "--bz-s-panel-b" to R.color.surface, "--bz-s-chip-b" to R.color.surface_3,
        ).joinToString("") { (name, res) -> "s.setProperty('$name','${hex(res)}');" } +
            "s.setProperty('--bz-s-mid','${hexOf(middle(context))}');s.setProperty('--bz-s-chip-a','${hexOf(mix(context.getColor(R.color.surface_3), -1, 0.16f))}');"
        val body = "body{background:radial-gradient(70rem 34rem at 50% -10%,${hex(R.color.screen_top)} 0%,transparent 70%),${hex(R.color.background)}!important;background-attachment:fixed!important}"
        // The variables at once; the page's own gradient as soon as there is a head to put a style in.
        return "(function(){try{var s=document.documentElement.style;$vars" +
            "if(document.head&&!document.getElementById('bz-skin')){var e=document.createElement('style');e.id='bz-skin';e.textContent='$body';document.head.appendChild(e);}}catch(e){}})();"
    }
}
