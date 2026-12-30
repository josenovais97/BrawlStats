package net.brawlzone.bubble

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The bar over every page (1.50, owner 2026-12-10: "the settings button is
 * kinda hidden, improve it"). Settings was a small grey gear in Home's
 * corner; now it is one button in the same place on every tab.
 *
 * Home's bar has the player: their icon, name and rank, and whether the
 * bubble is on. The other tabs have their name, and the pages without a
 * button of their own (Settings, the daily challenge, the giveaway) a way
 * back.
 */
internal fun MainActivity.paintTopBar() {
    val home = tab == Tabs.HOME
    val aside = tab in Tabs.ASIDE
    val tag = Account.tag(this)
    val me = Me.last(this)?.takeIf { tag.isNotEmpty() }

    findViewById<View>(R.id.top_back).visibility = if (aside) View.VISIBLE else View.GONE
    findViewById<View>(R.id.home_settings).visibility = if (tab == Tabs.SETTINGS) View.GONE else View.VISIBLE
    findViewById<View>(R.id.status_pill).visibility = if (home) View.VISIBLE else View.GONE
    // 1.53 (owner: "do we show Become a supporter from time to time?"): always one tap away on Home.
    // 1.53: a Supporter keeps the crown too, on blue: their perks at work, one tap from Home.
    val crown = findViewById<View>(R.id.top_supporter)
    val supporter = Supporter.active(this)
    crown.visibility = if (home && Ads.SOLD) View.VISIBLE else View.GONE
    crown.setBackgroundResource(if (supporter) R.drawable.btn_outline else R.drawable.btn_gold)
    crown.contentDescription = getString(if (supporter) R.string.sup_hub else R.string.ads_remove_title)

    // Painted with the bar, which runs whenever the player's details change.
    paintProfileTab(tab == Tabs.PROFILE)

    val face = findViewById<FrameLayout>(R.id.top_face)
    face.visibility = if (home) View.VISIBLE else View.GONE
    val icon = findViewById<ImageView>(R.id.top_icon)
    if (home) {
        if (me?.iconUrl != null) {
            icon.setPadding(0, 0, 0, 0)
            icon.scaleType = ImageView.ScaleType.CENTER_CROP
            Ui.load(this, icon, me.iconUrl)
        } else {
            // No player yet: the app's own icon.
            val p = Ui.px(this, 2)
            icon.setPadding(p, p, p, p)
            icon.tag = null
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            icon.setImageResource(R.mipmap.ic_launcher)
        }
    }
    val title = findViewById<TextView>(R.id.top_title)
    val sub = findViewById<TextView>(R.id.top_sub)
    title.textSize = if (home) 18f else 24f
    title.text = when (tab) {
        Tabs.HOME -> me?.name ?: getString(R.string.app_name)
        Tabs.SEASON -> getString(R.string.tab_season)
        Tabs.PROFILE -> getString(R.string.tab_profile)
        Tabs.BUILDS -> getString(R.string.tab_builds)
        Tabs.SQUAD -> getString(R.string.tab_squad)
        Tabs.FEED -> getString(R.string.battles_title)
        Tabs.DAILY -> getString(R.string.daily_title)
        Tabs.GIVEAWAY -> getString(R.string.giveaway_title)
        else -> settingsTitle()
    }
    title.setTextColor(if (home && me != null && Supporter.badgeShown(this)) Supporter.GOLD else getColor(R.color.foreground))
    val line = if (!home) null else me?.rank ?: getString(R.string.tagline_short)
    sub.visibility = if (line == null) View.GONE else View.VISIBLE
    sub.maxLines = if (me?.rank != null) 1 else 2
    sub.text = line ?: ""
}

internal fun MainActivity.wireTopBar() {
    Ui.framed(findViewById(R.id.top_face))
    findViewById<View>(R.id.home_settings).setOnClickListener { selectTab(Tabs.SETTINGS) }
    findViewById<View>(R.id.top_supporter).setOnClickListener { SupporterActivity.open(this, if (Supporter.active(this)) "top_crown_sup" else "top_crown") }
    findViewById<View>(R.id.top_back).setOnClickListener { onBackPressedDispatcher.onBackPressed() }
    findViewById<View>(R.id.top_who).setOnClickListener {
        if (tab != Tabs.HOME) return@setOnClickListener
        // Nobody yet (2.5): the way to become somebody.
        if (Account.tag(this).isNotEmpty()) selectTab(Tabs.PROFILE) else findViewById<View>(R.id.setup_cta).performClick()
    }
}

/** A tile of Home's grid (HomePage): its colours, its picture, a title and what is going on in it. */
internal class HomeTile(
    val title: CharSequence,
    val sub: CharSequence,
    val art: Int,
    val color: Int,
    /** Lit: there is something to do or to take now. */
    val lit: Boolean = false,
    val url: String? = null,
    /** 0..1 draws a bar at the tile's foot. */
    val share: Double? = null,
    /** A number with a flame in the corner: a streak. */
    val badge: String? = null,
    val onTap: () -> Unit,
)

internal fun android.app.Activity.homeTile(t: HomeTile): View = FrameLayout(this).apply {
    background = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
        intArrayOf(BattleUi.mix(0xFFFFFFFF.toInt(), t.color, 0.16f), t.color, BattleUi.mix(Ui.OUTLINE, t.color, 0.42f)),
    ).apply {
        cornerRadius = Ui.px(this@homeTile, 18).toFloat()
        setStroke(Ui.px(this@homeTile, if (t.lit) 3 else 2), if (t.lit) Ui.GOLD else Ui.OUTLINE)
    }
    clipToOutline = true
    isClickable = true
    isFocusable = true
    foreground = getDrawable(android.util.TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
    setOnClickListener { t.onTap() }
    minimumHeight = Ui.px(this@homeTile, 112)
    val side = if (Ui.room(this@homeTile) < 360) 54 else 70
    val art = if (t.url != null) Ui.image(this@homeTile, side, 0).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        Ui.load(this@homeTile, this, t.url)
    } else Ui.icon(this@homeTile, t.art, side)
    addView(
        art,
        FrameLayout.LayoutParams(Ui.px(this@homeTile, side), Ui.px(this@homeTile, side), Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = Ui.px(this@homeTile, 4)
            bottomMargin = Ui.px(this@homeTile, if (t.share != null) 12 else 2)
        },
    )
    addView(
        Ui.column(this@homeTile, 3).apply {
            setPaddingRelative(Ui.px(this@homeTile, 13), Ui.px(this@homeTile, 12), Ui.px(this@homeTile, 12), Ui.px(this@homeTile, 12))
            addView(Ui.text(this@homeTile, t.title, 15.5f, bold = true, lines = 2))
            addView(
                Ui.text(this@homeTile, t.sub, 12.5f, if (t.lit) Ui.GOLD else 0xFFE4EAFF.toInt(), bold = t.lit, lines = 3).apply {
                    setPaddingRelative(0, 0, Ui.px(this@homeTile, side - 10), Ui.px(this@homeTile, if (t.share != null) 12 else 0))
                },
            )
        },
        FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT),
    )
    if (t.badge != null) addView(
        BattleUi.stat(this@homeTile, R.drawable.fk_fire, t.badge, 14f, Ui.GOLD),
        FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = Ui.px(this@homeTile, 8)
            marginEnd = Ui.px(this@homeTile, 9)
        },
    )
    if (t.share != null) addView(
        Ui.bar(this@homeTile, t.share, Ui.GOLD, 7),
        FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Ui.px(this@homeTile, 7), Gravity.BOTTOM).apply {
            val m = Ui.px(this@homeTile, 12)
            setMargins(m, 0, m, Ui.px(this@homeTile, 10))
        },
    )
}

/** Two tiles to a row, the same height side by side. */
internal fun android.app.Activity.homeGrid(tiles: List<HomeTile>): LinearLayout = Ui.column(this, 10).apply {
    for (pair in tiles.chunked(2)) addView(
        Ui.row(this@homeGrid, 10).apply {
            gravity = Gravity.TOP
            // Alone on its row it is wide enough for less height.
            for (t in pair) addView(homeTile(t).apply { if (pair.size == 1) minimumHeight = Ui.px(this@homeGrid, 80) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        },
    )
}
