package net.brawlzone.bubble

import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * Settings as a short menu (1.45): Account, Notifications, Bubble look,
 * Widgets and App each open on their own, instead of one long page with a
 * dozen switches. The cards are the same views in the same order; a group is
 * what stands between one heading and the next, shown or hidden together.
 */
internal object SettingsPages {
    val CAPTIONS = intArrayOf(
        R.id.settings_account_caption, R.id.settings_alerts_caption, R.id.settings_look_caption,
        R.id.settings_widgets_caption, R.id.settings_app_caption,
    )
    val NAMES = arrayOf("account", "alerts", "look", "widgets", "app")
    val ICONS = intArrayOf(R.drawable.fk_player, R.drawable.fk_megaphone, R.drawable.fk_design, R.drawable.fk_news, R.drawable.fk_settings)
    val COLORS = intArrayOf(0xFF2F4FB8.toInt(), 0xFFB0512A.toInt(), 0xFF7C3FB5.toInt(), 0xFF1F8A78.toInt(), 0xFF3A5A8C.toInt())
    const val ACCOUNT = 0
    const val LOOK = 2

    /** The open group, or -1 for the menu. */
    var open = -1
}

private fun MainActivity.settingsColumn(): LinearLayout = findViewById<TextView>(R.id.settings_title).parent as LinearLayout

/** Each child of the page and the group it belongs to (-1: above the first heading). */
private fun MainActivity.settingsGroups(): List<Pair<View, Int>> {
    val column = settingsColumn()
    var group = -1
    return (0 until column.childCount).map { i ->
        val child = column.getChildAt(i)
        val at = SettingsPages.CAPTIONS.indexOf(child.id)
        if (at >= 0) group = at
        child to group
    }
}

/** What was visible or hidden by its own rules before the groups took over, kept per view. */
private val ownVisibility = java.util.WeakHashMap<View, Int>()

internal fun MainActivity.wireSettingsPages() {
    paintSettingsPages()
    onBackPressedDispatcher.addCallback(
        this,
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    findViewById<ScrollView>(R.id.scroll_settings).visibility == View.VISIBLE && SettingsPages.open >= 0 -> openSettingsGroup(-1)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        },
    )
}

internal fun MainActivity.openSettingsGroup(group: Int) {
    SettingsPages.open = group
    paintSettingsPages()
    findViewById<ScrollView>(R.id.scroll_settings).smoothScrollTo(0, 0)
}

/** Opens the group a view of the Settings page belongs to (Welcome's tips, the tag field). */
internal fun MainActivity.openSettingsGroupOf(target: View) {
    for ((view, group) in settingsGroups()) {
        if (group < 0) continue
        var v: View? = target
        while (v != null && v !== view) v = v.parent as? View
        if (v === view) {
            openSettingsGroup(group)
            return
        }
    }
}

internal fun MainActivity.paintSettingsPages() {
    val open = SettingsPages.open
    for ((view, group) in settingsGroups()) {
        if (group < 0) continue
        // A view its own code hides (the test button) stays hidden when its group opens.
        val hidden = ownVisibility[view] ?: view.visibility.also { ownVisibility[view] = it }
        view.visibility = if (group == open && view.id !in SettingsPages.CAPTIONS) hidden else View.GONE
    }
    paintTopBar()
    val menu = findViewById<LinearLayout>(R.id.settings_menu)
    menu.removeAllViews()
    // The account's own page keeps the card on top: whose tag the button under it changes.
    val mine = open == SettingsPages.ACCOUNT && Account.tag(this).isNotEmpty()
    menu.visibility = if (open < 0 || mine) View.VISIBLE else View.GONE
    if (mine) {
        menu.addView(accountCard(link = false))
        // 2.1: the club ranking can be put away on Squad; this brings it back.
        menu.addView(
            Ui.card(this, 0).apply {
                setPadding(0, 0, 0, 0)
                addView(
                    switchRow(R.drawable.fk_club, getString(R.string.club_title), getString(R.string.club_switch), !Club.hidden(this@paintSettingsPages)) { on ->
                        Club.hide(this@paintSettingsPages, !on)
                        paintClub(Account.tag(this@paintSettingsPages))
                    },
                )
            }.below(12),
        )
        // 2.4: the stream overlay, for players who stream with OBS.
        menu.addView(
            Ui.card(this, 0).apply {
                setPadding(0, 0, 0, 0)
                addView(plainRow(R.drawable.fk_eyes, getString(R.string.overlay_title), getString(R.string.overlay_sub)) { pickOverlay() })
            }.below(12),
        )
        gameType(menu)
    }
    if (open == SettingsPages.LOOK) {
        Skins.paintCard(this, findViewById(R.id.look_skins))
        paintWinterSwitch()
    }
    if (open >= 0) return
    menu.addView(accountCard())
    // The other four as tiles, like Home's: what each is for shows at a glance.
    menu.addView(
        homeGrid(
            (1 until SettingsPages.CAPTIONS.size).map { i ->
                HomeTile(groupTitle(i), summary(i), SettingsPages.ICONS[i], SettingsPages.COLORS[i]) { openSettingsGroup(i) }
            },
        ).below(12),
    )
    menu.addView(
        Ui.card(this, 0).apply {
            setPadding(0, 0, 0, 0)
            addView(plainRow(R.drawable.fk_target, getString(R.string.reader_title), getString(R.string.reader_row)) { ReaderActivity.open(this@paintSettingsPages, "settings") })
            addView(plainRow(R.drawable.fk_podium, getString(R.string.bar_title), getString(R.string.bar_body)) { BarActivity.open(this@paintSettingsPages, "settings") })
        }.below(12),
    )
    if (Ads.SOLD) {
        menu.addView(supporterCard().below(12))
        menu.addView(adsCard())
    }
    gameType(menu)
}

/**
 * Bubble Supporter at the top of Settings (1.53, owner: "settings page should
 * be improved, it's kinda meh"), in gold, where it was a plain row under the
 * tiles. Not one yet: what it gives, a perk to a line, and the price on the
 * button. A Supporter: their ring and the way to everything it opens.
 */
private fun MainActivity.supporterCard(): View {
    val supporter = Ads.removed(this)
    val card = Ui.column(this, 10).apply {
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF5C3B00.toInt(), 0xFF2B1850.toInt()),
        ).apply {
            cornerRadius = Ui.px(this@supporterCard, 22).toFloat()
            setStroke(Ui.px(this@supporterCard, 3), Ui.GOLD)
        }
        val p = Ui.px(this@supporterCard, 16)
        setPadding(p, p, p, p)
        isClickable = true
        isFocusable = true
        setOnClickListener { SupporterActivity.open(this@supporterCard, if (supporter) "settings" else "settings_card") }
    }
    card.addView(
        Ui.row(this, 14).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(Rings.preview(this@supporterCard, if (supporter) Rings.own(this@supporterCard) ?: Rings.SUPPORTER else Rings.SUPPORTER, Ui.px(this@supporterCard, 54), spin = true))
            addView(
                Ui.column(this@supporterCard, 2).apply {
                    addView(Ui.text(this@supporterCard, getString(if (supporter) R.string.ads_removed_title else R.string.ads_remove_title), 19f, Ui.GOLD, bold = true, lines = 2))
                    addView(Ui.text(this@supporterCard, getString(if (supporter) R.string.sup_open else R.string.sup_once), 13f, 0xFFFFE9B8.toInt(), lines = 2))
                }.grow(),
            )
            if (supporter) addView(Ui.icon(this@supporterCard, R.drawable.ic_next, 20))
        },
    )
    if (supporter) {
        // 1.53: what it is doing for them, in their own numbers.
        val kept = Kept.count(this)
        val since = Kept.since(this)
        if (kept > 0 && since != null) {
            val day = java.time.Instant.ofEpochMilli(since).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(AppLang.locale(AppLang.current(this))))
            card.addView(
                Ui.row(this, 12).apply {
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    addView(Ui.icon(this@supporterCard, R.drawable.fk_battles, 26))
                    addView(Ui.text(this@supporterCard, getString(R.string.kept_since, BattleUi.whole(this@supporterCard, kept), day), 13.5f, 0xFFFFE9B8.toInt(), lines = 2).grow())
                },
            )
        }
        return card
    }
    val perks = listOfNotNull(
        (R.drawable.fk_draft to getString(R.string.sup_reader)).takeIf { DraftReader.supported() },
        (R.drawable.fk_podium to getString(R.string.sup_year)).takeIf { YearReview.yearOn(java.time.LocalDate.now()) != null },
        R.drawable.fk_battles to getString(R.string.sup_kept),
        R.drawable.fk_gift to getString(R.string.sup_giveaway),
        Rings.next()?.let { (r, day) ->
            R.drawable.fk_crown to getString(
                R.string.ring_next,
                getString(r.name),
                day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(AppLang.locale(AppLang.current(this)))),
            )
        },
        R.drawable.fk_shield to getString(R.string.sup_no_ads),
    )
    for ((icon, text) in perks) card.addView(
        Ui.row(this, 12).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(Ui.icon(this@supporterCard, icon, 28))
            addView(Ui.text(this@supporterCard, text, 14f, 0xFFFFFFFF.toInt(), lines = 2).grow())
        },
    )
    val price = Ads.price()
    card.addView(
        Ui.button(this, if (price != null) getString(R.string.sup_buy, price) else getString(R.string.ads_offer_buy)) {
            SupporterActivity.open(this, "settings_card")
        }.below(4),
    )
    return card
}

/** The bar's title on this page: the open group, or Settings. */
internal fun MainActivity.settingsTitle(): String =
    if (SettingsPages.open < 0) getString(R.string.tab_settings) else groupTitle(SettingsPages.open)

/** Whose app it is: the player's icon, name, rank and tag, and the way into Account. */
private fun MainActivity.accountCard(link: Boolean = true): View {
    val tag = Account.tag(this)
    val me = Me.last(this)?.takeIf { tag.isNotEmpty() }
    val (frame, body) = Ui.hero(this, if (me?.rank != null) Ui.rankColor(me.rankIndex) else SettingsPages.COLORS[SettingsPages.ACCOUNT])
    if (link) {
        frame.isClickable = true
        frame.isFocusable = true
        frame.setOnClickListener { openSettingsGroup(SettingsPages.ACCOUNT) }
    }
    body.addView(
        Ui.row(this, 13).apply {
            // 1.51: the player's ring, round their own picture.
            if (me?.iconUrl != null) addView(Rings.portrait(this@accountCard, me.iconUrl, Rings.own(this@accountCard), 66, 16))
            else addView(Ui.icon(this@accountCard, R.drawable.fk_player, 58))
            addView(
                Ui.column(this@accountCard, 2).apply {
                    addView(Ui.text(this@accountCard, me?.name ?: getString(R.string.account_caption).let { Ui.sentence(this@accountCard, it) }, 20f, if (me != null && Supporter.badgeShown(this@accountCard)) Supporter.GOLD else 0xFFFFFFFF.toInt(), bold = true, lines = 1))
                    val line = if (tag.isEmpty()) getString(R.string.squad_no_tag) else listOfNotNull(me?.rank, "#$tag").joinToString(" · ")
                    addView(Ui.text(this@accountCard, line, 13f, 0xFFE4EAFF.toInt(), lines = 2))
                }.grow(),
            )
            if (link) addView(Ui.icon(this@accountCard, R.drawable.ic_next, 20))
        },
    )
    return frame
}

/**
 * "Remove ads forever" under the menu (1.46, Play build): the price and a
 * restore, or a thank-you once bought; and the way back to the EU consent
 * message, which Google asks for wherever that message was shown.
 */
private fun MainActivity.adsCard(): View = Ui.card(this, 0).apply {
    setPadding(0, 0, 0, 0)
    (layoutParams as LinearLayout.LayoutParams).topMargin = Ui.px(this@adsCard, 12)
    val rows = mutableListOf<View>()
    if (Ads.removed(this@adsCard)) {
        // 1.47: whether friends see the badge (a gold name) and can get supporter reactions.
        rows += switchRow(
            R.drawable.fk_crown,
            getString(R.string.badge_title),
            getString(R.string.badge_body) + " " + getString(R.string.badge_wall),
            Supporter.showBadge(this@adsCard),
        ) { on ->
            Supporter.setShowBadge(this@adsCard, on)
        }
        // 2026-12-02: the status line on the brawlzone.net profile.
        rows += plainRow(R.drawable.pin_lol, getString(R.string.status_title), Supporter.statusName(this@adsCard) ?: getString(R.string.status_none)) {
            pickStatus()
        }
        // The brawler on the profile's cover, and the short profile link.
        rows += plainRow(R.drawable.fk_skins, getString(R.string.cover_title), Supporter.coverName(this@adsCard) ?: getString(R.string.cover_auto)) {
            Face.pickCover(this@adsCard) { paintSettingsPages() }
        }
        // The profile's colour: gold, diamond, ruby, emerald or galaxy.
        rows += plainRow(R.drawable.pin_paint, getString(R.string.theme_title), Supporter.themeName(this@adsCard)) {
            pickTheme()
        }
        Supporter.link(this@adsCard)?.let { link ->
            rows += plainRow(R.drawable.ic_link, getString(R.string.link_title), link.removePrefix("https://")) {
                Stats.event(this@adsCard, "app_profile_link")
                runCatching {
                    startActivity(
                        android.content.Intent.createChooser(
                            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link),
                            getString(R.string.link_share),
                        ),
                    )
                }
            }
        }
    } else {
        rows += plainRow(R.drawable.fk_reload, getString(R.string.ads_restore), "") { Ads.restore(this@adsCard) }
    }
    rows += plainRow(R.drawable.fk_podium, getString(R.string.wall_title), getString(R.string.wall_sub)) { openSupporterWall() }
    if (Ads.privacyChoicesNeeded(this@adsCard)) {
        rows += plainRow(R.drawable.fk_shield, getString(R.string.ads_privacy), "") { Ads.showPrivacyChoices(this@adsCard) }
    }
    for ((i, row) in rows.withIndex()) {
        if (i > 0) addView(View(this@adsCard).apply {
            setBackgroundColor(getColor(R.color.surface_3))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this@adsCard, 1))
        })
        addView(row)
    }
}

/**
 * The stream overlay (2.4): a theme, then the link for an OBS browser source
 * (brawlzone.net/bubble/overlay). Navy and see-through for everyone, the
 * rest for Bubble Supporters; the page checks that too.
 */
private val OVERLAY_THEMES = listOf(
    "navy" to R.string.overlay_navy,
    "clear" to R.string.overlay_clear,
    "obsidian" to R.string.theme_obsidian,
    "ruby" to R.string.theme_ruby,
    "galaxy" to R.string.theme_galaxy,
    "holo" to R.string.theme_holo,
    "gold" to R.string.theme_gold,
)

private fun MainActivity.pickOverlay() {
    val tag = Account.tag(this)
    if (tag.isEmpty()) return
    val supporter = Supporter.active(this)
    val names = OVERLAY_THEMES.mapIndexed { i, (_, name) ->
        if (i < 2 || supporter) getString(name) else getString(R.string.overlay_locked, getString(name))
    }.toTypedArray()
    var chosen = 0
    val link = { "${Http.SITE}/bubble/overlay?tag=$tag&theme=${OVERLAY_THEMES[chosen].first}&lang=${AppLang.current(this)}" }
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.overlay_title)
        .setSingleChoiceItems(names, 0) { dialog, which ->
            if (which >= 2 && !supporter) {
                dialog.dismiss()
                SupporterActivity.open(this, "overlay", getString(R.string.overlay_sup_lead))
                return@setSingleChoiceItems
            }
            chosen = which
        }
        .setPositiveButton(R.string.overlay_copy) { _, _ ->
            val clip = getSystemService(android.content.ClipboardManager::class.java)
            clip?.setPrimaryClip(android.content.ClipData.newPlainText("BrawlZone overlay", link()))
            // What to do with it, where it can be read in full.
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.overlay_copied)
                .setMessage(R.string.overlay_how)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            Stats.event(this, "app_overlay", mapOf("theme" to OVERLAY_THEMES[chosen].first, "how" to "copy"))
        }
        .setNeutralButton(R.string.roast_share) { _, _ ->
            runCatching {
                startActivity(
                    android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link()),
                        getString(R.string.roast_share),
                    ),
                )
            }
            Stats.event(this, "app_overlay", mapOf("theme" to OVERLAY_THEMES[chosen].first, "how" to "share"))
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/** The status picker (2026-12-02): none or one of Supporter.STATUSES. */
private fun MainActivity.pickStatus() {
    val keys = listOf("") + Supporter.STATUSES.map { it.first }
    val names = (listOf(getString(R.string.status_none)) + Supporter.STATUSES.map { getString(it.second) }).toTypedArray()
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.status_title)
        .setSingleChoiceItems(names, keys.indexOf(Supporter.status(this)).coerceAtLeast(0)) { dialog, which ->
            Supporter.setStatus(this, keys[which])
            Stats.event(this, "app_status", mapOf("status" to keys[which].ifEmpty { "none" }))
            dialog.dismiss()
            paintSettingsPages()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

private fun themeColor(key: String): Int = when (key) {
    "diamond" -> 0xFF4FD8F5
    "ruby" -> 0xFFE0304A
    "emerald" -> 0xFF26C26A
    "galaxy" -> 0xFFA64DF0
    else -> 0xFFFFC53D
}.toInt()

/** The theme picker (2026-12-02): Supporter.THEMES, the profile and share cards in that colour. */
private fun MainActivity.pickTheme() {
    val keys = Supporter.THEMES.map { it.first }
    val names = Supporter.THEMES.map { (key, label) ->
        val dot = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(themeColor(key))
            setStroke(Ui.px(this@pickTheme, 2), Ui.OUTLINE)
            setBounds(0, 0, Ui.px(this@pickTheme, 18), Ui.px(this@pickTheme, 18))
        }
        android.text.SpannableStringBuilder("   ").append(getString(label)).apply {
            setSpan(android.text.style.ImageSpan(dot, android.text.style.ImageSpan.ALIGN_BASELINE), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }.toTypedArray<CharSequence>()
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.theme_title)
        .setSingleChoiceItems(names, keys.indexOf(Supporter.theme(this)).coerceAtLeast(0)) { dialog, which ->
            Supporter.setTheme(this, keys[which])
            Stats.event(this, "app_theme", mapOf("theme" to keys[which].ifEmpty { "gold" }))
            dialog.dismiss()
            paintSettingsPages()
            android.widget.Toast.makeText(this, R.string.theme_done, android.widget.Toast.LENGTH_SHORT).show()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/** A plain row with a switch at its end (1.47). */
internal fun android.app.Activity.switchRow(icon: Int, title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
    val row = plainRow(icon, title, sub, null) as android.view.ViewGroup
    row.addView(
        android.widget.Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, on -> onChange(on) }
        },
    )
    return row
}

/** A row like the menu's own, for things that are not a group. */
internal fun android.app.Activity.plainRow(icon: Int, title: String, sub: String, onTap: (() -> Unit)?): View = Ui.row(this, 14).apply {
    minimumHeight = Ui.px(this@plainRow, 60)
    val p = Ui.px(this@plainRow, 16)
    setPadding(p, Ui.px(this@plainRow, 8), p, Ui.px(this@plainRow, 8))
    if (onTap != null) {
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
    }
    addView(
        Ui.iconTile(this@plainRow, icon, 44),
    )
    addView(
        Ui.column(this@plainRow, 1).apply {
            addView(Ui.text(this@plainRow, title, 15f, bold = true, lines = 2))
            if (sub.isNotEmpty()) addView(Ui.text(this@plainRow, sub, 12.5f, Ui.MUTED, lines = 4))
        }.grow(),
    )
    if (onTap != null) addView(Ui.icon(this@plainRow, R.drawable.ic_next, 18))
}

private fun MainActivity.groupTitle(i: Int): String = getString(
    listOf(R.string.account_caption, R.string.alerts_caption, R.string.look_caption, R.string.widgets_caption, R.string.app_caption)[i],
).lowercase(AppLang.locale(AppLang.current(this))).replaceFirstChar { it.titlecase(AppLang.locale(AppLang.current(this))) }

/** One line of what is set in each group, from the settings themselves. */
private fun MainActivity.summary(i: Int): String = when (i) {
    0 -> Account.tag(this).let { tag -> if (tag.isEmpty()) "" else listOfNotNull(Me.last(this)?.name, "#$tag").joinToString(" · ") }
    1 -> {
        val kinds = NotifyPrefs.Kind.values()
        if (!Alerts.enabled(this)) getString(R.string.settings_off) else getString(R.string.settings_on_count, kinds.count { NotifyPrefs.on(this, it) }, kinds.size)
    }
    2 -> Rings.byId(BubbleLook.ring(this))?.let { getString(it.name) } ?: ""
    4 -> "v${BuildConfig.VERSION_NAME}"
    else -> ""
}

// ------------------------------------------------------------- pull and swipe

/** Pull down on any tab to look again (1.45). */
internal fun MainActivity.wireRefresh() {
    val pull = findViewById<SwipeRefreshLayout>(R.id.refresh)
    pull.setColorSchemeColors(getColor(R.color.brand_ink))
    pull.setProgressBackgroundColorSchemeColor(Ui.GOLD)
    // The pages are scrolling views in one frame: only the open one counts.
    // 1.47: Profile and Builds are web pages, which answer for themselves.
    pull.setOnChildScrollUpCallback { _, _ ->
        if (webTabs.isWeb(tab)) webTabs.canScrollUp(tab)
        else (findViewById<View>(Tabs.PAGES[tab]) as? ScrollView)?.canScrollVertically(-1) ?: false
    }
    pull.setOnRefreshListener {
        when {
            webTabs.isWeb(tab) -> webTabs.reload(tab) { pull.isRefreshing = false }
            tab == Tabs.SETTINGS -> pullRefresh { pull.isRefreshing = false }
            else -> refreshTab(tab, force = true)
        }
    }
    val density = resources.displayMetrics.density
    seasonSwipe = GestureDetector(
        this,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(from: MotionEvent?, to: MotionEvent, vx: Float, vy: Float): Boolean {
                if (from == null || Account.tag(this@wireRefresh).isEmpty()) return false
                val dx = to.x - from.x
                val dy = to.y - from.y
                if (Math.abs(dx) < 70 * density || Math.abs(dx) < Math.abs(dy) * 1.8f || Math.abs(vx) < 260 * density) return false
                openSeasonPage(SeasonPages.page + if (dx < 0) 1 else -1)
                return false
            }
        },
    )
}
