package net.brawlzone.bubble

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject

/**
 * The app screen's tabs: Home, Season, Squad, Settings (1.43), and Profile
 * and Builds between them (1.47, WebTabs).
 *
 * Before 1.43 the screen was one 17-section scroll, with the squad feed and
 * the friends ladder in the middle of it for everyone, though almost nobody
 * had a friend in the app. Every card kept its id when it moved to a tab, so
 * the code that fills them (MainActivity) is unchanged; this file holds the
 * tab switching and the cards that are new: Play, Today, Last game, the rank
 * row, the Play shortcut offer, insights, teammates, notification switches
 * and the widget list.
 */
internal object Tabs {
    const val HOME = 0
    const val SEASON = 1
    // 1.47: the site's profile and every brawler's build, as web pages (WebTabs).
    const val PROFILE = 2
    const val BUILDS = 3
    const val SQUAD = 4
    const val SETTINGS = 5
    // The second tab of the bar's right side: the squad feed in 1.47, Battle History since 1.50
    // (BattleHistory; the squad's news are back on Squad). The key keeps its name in the usage counts.
    const val FEED = 6
    // 2026-12-02: the daily challenge, a web page opened from its Home card (no bar button).
    const val DAILY = 7
    // 1.49: the giveaway, a web page opened from its Home card (no bar button).
    const val GIVEAWAY = 8
    /** Pages without a button in the bar: the top bar has a way back to the tab they were opened from. */
    val ASIDE = setOf(SETTINGS, DAILY, GIVEAWAY)
    val PAGES = intArrayOf(
        R.id.scroll, R.id.scroll_season, R.id.page_profile, R.id.page_builds, R.id.scroll_squad, R.id.scroll_settings, R.id.scroll_feed,
        R.id.page_daily, R.id.page_giveaway,
    )
    val NAMES = arrayOf("home", "season", "profile", "builds", "squad", "settings", "feed", "daily", "giveaway")

    /** A bottom bar button: the page it opens, the button, its icon and its label. */
    class Bar(val page: Int, val button: Int, val icon: Int, val label: Int)

    /**
     * The bottom bar, left to right (1.47): Home, Season, Builds, Feed, Squad,
     * Profile. Settings left the bar for the gear on Home; its page is still
     * a tab, with no button lit while it is open.
     */
    val BAR = listOf(
        Bar(HOME, R.id.nav_home, R.id.nav_home_icon, R.id.nav_home_label),
        Bar(SEASON, R.id.nav_season, R.id.nav_season_icon, R.id.nav_season_label),
        Bar(BUILDS, R.id.nav_builds, R.id.nav_builds_icon, R.id.nav_builds_label),
        Bar(FEED, R.id.nav_feed, R.id.nav_feed_icon, R.id.nav_feed_label),
        Bar(SQUAD, R.id.nav_squad, R.id.nav_squad_icon, R.id.nav_squad_label),
        Bar(PROFILE, R.id.nav_profile, R.id.nav_profile_icon, R.id.nav_profile_label),
    )

    /** A tab not open: its picture with most of the colour taken out. */
    val DIM = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0.3f) })

    const val PREFS = "brawlzone-home"

    /*
     * Where a notification lands (1.44). Until 1.43 the rank-up, goal, record,
     * season, recap and friend-playing notifications all used the Play
     * shortcut, so a tap started the bubble and opened Brawl Stars instead of
     * the thing the notification was about.
     */
    const val ACTION_OPEN_HOME = "net.brawlzone.bubble.OPEN_HOME"
    const val ACTION_OPEN_SEASON = "net.brawlzone.bubble.OPEN_SEASON"
    const val ACTION_OPEN_SQUAD = "net.brawlzone.bubble.OPEN_SQUAD"
    /** 1.50: the recap after a session opens the games it is about. */
    const val ACTION_OPEN_BATTLES = "net.brawlzone.bubble.OPEN_BATTLES"
    /** 1.53: the Supporter page's perks open what they are about. */
    const val ACTION_OPEN_BESTS = "net.brawlzone.bubble.OPEN_BESTS"
    const val ACTION_OPEN_PROFILE = "net.brawlzone.bubble.OPEN_PROFILE"
    const val ACTION_OPEN_GIVEAWAY = "net.brawlzone.bubble.OPEN_GIVEAWAY"

    /** The tab an OPEN_* action asks for, or null for any other intent. */
    fun forAction(action: String?): Int? = when (action) {
        ACTION_OPEN_HOME -> HOME
        ACTION_OPEN_SEASON -> SEASON
        ACTION_OPEN_SQUAD -> SQUAD
        ACTION_OPEN_BATTLES -> FEED
        ACTION_OPEN_BESTS -> FEED.also {
            BattleHistory.view = BattleHistory.STATS
            BattleHistory.part = BattleHistory.OVER
            BattleHistory.days = 0
        }
        ACTION_OPEN_PROFILE -> PROFILE
        ACTION_OPEN_GIVEAWAY -> GIVEAWAY
        else -> null
    }
    const val KEY_PIN_DONE = "pin_done"
    const val KEY_ADS_OFFER_UNTIL = "ads_offer_until"
}

/** Shows one page and lights its tab. */
internal fun MainActivity.paintTabs(selected: Int) {
    for (i in Tabs.PAGES.indices) {
        findViewById<View>(Tabs.PAGES[i]).visibility = if (i == selected) View.VISIBLE else View.GONE
    }
    for (b in Tabs.BAR) {
        val on = b.page == selected
        val color = getColor(if (on) R.color.brand else R.color.muted)
        // 1.53 (owner: "switch those for fan art"): Fan Kit pictures, in full colour on the open tab, dimmed on the rest.
        findViewById<ImageView>(b.icon).apply {
            imageTintList = null
            colorFilter = if (on) null else Tabs.DIM
            imageAlpha = if (on) 255 else 190
            animate().scaleX(if (on) 1.12f else 1f).scaleY(if (on) 1.12f else 1f).setDuration(160).start()
        }
        findViewById<TextView>(b.label).setTextColor(color)
        findViewById<View>(b.button).isSelected = on
    }
    paintTopBar()
    paintSnow()
}

/**
 * The Profile tab wears the player's own icon, round (1.53, owner: "the home
 * and profile icons on the bottom menu are square"), with a gold rim while it
 * is open; a round Fan Kit skull until the app knows whose phone it is.
 */
internal fun MainActivity.paintProfileTab(on: Boolean) {
    val view = findViewById<ImageView>(R.id.nav_profile_icon) ?: return
    val url = Me.last(this)?.iconUrl?.takeIf { Account.tag(this).isNotEmpty() }
    if (url == null) {
        view.clipToOutline = false
        view.foreground = null
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        if (view.tag != null) {
            view.tag = null
            view.setImageResource(R.drawable.fk_nav_profile)
        }
        return
    }
    view.scaleType = ImageView.ScaleType.CENTER_CROP
    view.outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(v: View, outline: android.graphics.Outline) = outline.setOval(0, 0, v.width, v.height)
    }
    view.clipToOutline = true
    view.foreground = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setStroke(Ui.px(this@paintProfileTab, 2), if (on) Ui.GOLD else 0xFF5A6A9E.toInt())
    }
    if (view.tag != url) Ui.load(this, view, url)
}

// ------------------------------------------------------------------ Home

internal fun MainActivity.paintHome() {
    val me = Me.last(this)
    val tag = Account.tag(this)
    findViewById<View>(R.id.first_run).visibility = if (Welcome.wasBubbleUsed(this)) View.GONE else View.VISIBLE
    paintTopBar()
    paintHomeHero(me, tag)
    paintHomeWinter()
    paintHomePrize()
    paintHomeYear()
    paintStart()
    paintHomeStreak()
    paintHomeTiles()
    paintHomeLevels(tag)
    // 1.48: the daily gift.
    if (Pass.week(this) == null) findViewById<View>(R.id.gift_card).visibility = View.GONE
    else Gifts.paintCard(this, findViewById(R.id.gift_card)) { paintHome() }
    paintHomePicks()
    paintHomeSquad(tag)
    paintHomeCoach(SeasonData.last(this, SeasonPages.NOW), tag)
    paintWeekRecap(me, tag)
    paintHomeViews(me, tag)
    paintPin()
    paintAdsOffer()
    LostPick.home(this, tag)
}

/** The ring row under the bubble look (1.43): what the bubble wears; the pass picks it. */
internal fun MainActivity.paintRingRow() {
    val row = findViewById<TextView>(R.id.look_ring)
    val ring = Rings.byId(BubbleLook.ring(this))
    row.text = getString(R.string.look_ring, ring?.let { getString(it.name) } ?: getString(R.string.ring_none))
    row.setOnClickListener { startActivity(Intent(this, PassActivity::class.java)) }
}

/**
 * After the bubble has been used once: offer "Play with Bubble" as a home
 * screen icon, which starts the bubble and opens the game in one tap. Asked
 * once; "Not now" or a pin both end it.
 */
private fun MainActivity.paintPin() {
    val card = findViewById<View>(R.id.pin_card)
    val prefs = getSharedPreferences(Tabs.PREFS, android.content.Context.MODE_PRIVATE)
    val show = Welcome.wasBubbleUsed(this) &&
        !prefs.getBoolean(Tabs.KEY_PIN_DONE, false) &&
        ShortcutManagerCompat.isRequestPinShortcutSupported(this)
    card.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) return
    findViewById<View>(R.id.pin_later).setOnClickListener {
        prefs.edit().putBoolean(Tabs.KEY_PIN_DONE, true).apply()
        card.visibility = View.GONE
        Stats.event(this, "app_pin", mapOf("ok" to false))
    }
    findViewById<View>(R.id.pin_add).setOnClickListener {
        val info = ShortcutInfoCompat.Builder(this, "play_pinned")
            .setShortLabel(getString(R.string.pin_label))
            .setIcon(IconCompat.createWithResource(this, R.drawable.shortcut_bubble))
            .setIntent(Intent(this, MainActivity::class.java).setAction(Shortcuts.ACTION_PLAY))
            .build()
        runCatching { ShortcutManagerCompat.requestPinShortcut(this, info, null) }
        prefs.edit().putBoolean(Tabs.KEY_PIN_DONE, true).apply()
        card.visibility = View.GONE
        Stats.event(this, "app_pin", mapOf("ok" to true))
    }
}

/**
 * "Remove ads forever" on Home (1.46, Play build): once the banner has shown
 * on two different days (three until 1.47), so a first visit is not greeted
 * by a sales card.
 * "Not now" puts it away for two weeks; buying puts it away for good.
 */
/**
 * Profile views on Home (1.47, owner 2026-12-02): how many people opened the
 * player's brawlzone.net profile this week (lib/profile-views on the site),
 * and last week's. Supporters only; 2.6 took the locked card off everyone
 * else's Home (twelve taps and no sale in two weeks).
 */
private fun MainActivity.paintHomeViews(me: Me.Data?, tag: String) {
    val box = findViewById<LinearLayout>(R.id.home_views) ?: return
    box.removeAllViews()
    val views = me?.views
    if (!Ads.SOLD || tag.isEmpty() || views == null || !Supporter.active(this)) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val fmt = java.text.NumberFormat.getIntegerInstance(AppLang.locale(AppLang.current(this)))
    val card = Ui.card(this, 4)
    card.addView(
        Ui.row(this, 14).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(Ui.icon(this@paintHomeViews, R.drawable.fk_eyes, 38))
            addView(
                Ui.column(this@paintHomeViews).apply {
                    addView(Ui.text(this@paintHomeViews, getString(R.string.views_title), 13f, Ui.MUTED, bold = true, lines = 1))
                    addView(Ui.text(this@paintHomeViews, fmt.format(views.week), 26f, Ui.GOLD, bold = true, lines = 1))
                }.grow(),
            )
            addView(Ui.text(this@paintHomeViews, getString(R.string.views_last, fmt.format(views.previous)), 12.5f, Ui.MUTED, lines = 1))
        },
    )
    // 2026-12-02: the kudos visitors gave the gold profile this week.
    me?.kudos?.let { card.addView(Ui.text(this, getString(R.string.home_kudos, fmt.format(it.week)), 13f, Ui.MUTED)) }
    box.addView(card)
}

internal fun MainActivity.paintAdsOffer() {
    val card = findViewById<View>(R.id.ads_offer) ?: return
    val prefs = getSharedPreferences(Tabs.PREFS, android.content.Context.MODE_PRIVATE)
    // 2.7.1: they opened Google's sheet and closed it: the offer is back the day after, whatever "not now" said.
    if (Ads.closedBefore(this)) prefs.edit().remove(Tabs.KEY_ADS_OFFER_UNTIL).apply()
    // 2.7: the draft reader shown at work, in place of this card, wherever it can run.
    val reader = LostPick.wanted(this) && Welcome.wasBubbleUsed(this) &&
        findViewById<View>(R.id.home_lost)?.visibility != View.VISIBLE &&
        System.currentTimeMillis() >= prefs.getLong(Tabs.KEY_ADS_OFFER_UNTIL, 0L)
    if (ReaderCard.paint(this, reader) { prefs.edit().putLong(Tabs.KEY_ADS_OFFER_UNTIL, System.currentTimeMillis() + 5L * 24 * 60 * 60 * 1000).apply() }) {
        card.visibility = View.GONE
        return
    }
    // 1.52: from the first ad, once the bubble has been used. It waited for a second
    // day with ads, and nearly half of new phones open the app on one day only.
    val show = Ads.SOLD && !Ads.removed(this) && Ads.adDays(this) >= 1 && Welcome.wasBubbleUsed(this) &&
        findViewById<View>(R.id.home_lost)?.visibility != View.VISIBLE &&
        System.currentTimeMillis() >= prefs.getLong(Tabs.KEY_ADS_OFFER_UNTIL, 0L)
    card.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) return
    val holder = findViewById<android.widget.FrameLayout>(R.id.ads_offer_ring)
    if (holder.childCount == 0) {
        holder.addView(Rings.preview(this, Rings.SUPPORTER, (40 * resources.displayMetrics.density).toInt(), spin = true))
    }
    // 1.53: one perk at a time, a different one each day, over the price; the
    // whole list was one long sentence nobody read to the end.
    val price = Ads.price()
    val today = java.time.LocalDate.now()
    val perks = listOfNotNull(
        // 2.6: what most buyers come for, first and every other time.
        getString(R.string.sup_reader).takeIf { DraftReader.supported() },
        getString(R.string.sup_year).takeIf { YearReview.yearOn(today) != null },
        getString(R.string.sup_kept),
        getString(R.string.sup_giveaway),
        Rings.next(today)?.let { (r, day) ->
            getString(R.string.ring_next, getString(r.name), day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(AppLang.locale(AppLang.current(this)))))
        },
        getString(R.string.sup_no_ads),
        getString(R.string.sup_records),
        getString(R.string.sup_profile),
        getString(R.string.sup_xp),
    )
    // 1.53: what is already waiting for this player takes its turn with the perks.
    val tag = Account.tag(this)
    val mine = listOfNotNull(
        HomeYear.data?.takeIf { it.second == tag }?.first?.let { y ->
            getString(R.string.sup_wait_story, YearActivity.title(this, y), java.text.NumberFormat.getIntegerInstance(AppLang.locale(AppLang.current(this))).format(y.games))
        },
        tag.takeIf { it.isNotEmpty() }?.let { Season.archived(this, it).size }?.takeIf { it > 0 }?.let { getString(R.string.sup_wait_seasons, it) },
    )
    val perk = if (today.toEpochDay() % 2 == 0L && DraftReader.supported()) perks[0]
        else (mine + perks.drop(if (DraftReader.supported()) 1 else 0)).let { it[((today.toEpochDay() / 2) % it.size).toInt()] }
    val gold = android.text.SpannableString(perk).apply {
        setSpan(android.text.style.ForegroundColorSpan(Ui.GOLD), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    findViewById<TextView>(R.id.ads_offer_body).text = android.text.SpannableStringBuilder(gold).append("\n").append(
        if (price != null) "$price · ${getString(R.string.sup_once)}" else getString(R.string.sup_once),
    )
    findViewById<View>(R.id.ads_offer_later).setOnClickListener {
        // 1.53: back after 5 days (was 14), owner: "show it more often".
        prefs.edit().putLong(Tabs.KEY_ADS_OFFER_UNTIL, System.currentTimeMillis() + 5L * 24 * 60 * 60 * 1000).apply()
        card.visibility = View.GONE
    }
    findViewById<View>(R.id.ads_offer_buy).setOnClickListener { SupporterActivity.open(this, "home_card") }
}

// ------------------------------------------------------------------ Season

internal fun MainActivity.paintSeasonPage() {
    val tag = Account.tag(this)
    findViewById<View>(R.id.season_empty).visibility = if (tag.isEmpty()) View.VISIBLE else View.GONE
    paintInsights(tag)
    paintSeasonPages()
    // The phone's own reading of the running season sits under the site's numbers.
    findViewById<View>(R.id.season_insights).visibility =
        if (tag.isNotEmpty() && SeasonPages.page == SeasonPages.STATS && SeasonPages.which == SeasonPages.NOW) View.VISIBLE else View.GONE
}

private fun MainActivity.paintInsights(tag: String) {
    val caption = findViewById<View>(R.id.insights_caption)
    val card = findViewById<View>(R.id.insights_card)
    if (tag.isEmpty()) {
        caption.visibility = View.GONE
        card.visibility = View.GONE
        return
    }
    caption.visibility = View.VISIBLE
    card.visibility = View.VISIBLE
    val read = Insights.read(this, tag)
    val rows = findViewById<LinearLayout>(R.id.insights_rows)
    rows.removeAllViews()
    val nemesis = Rivals.nemesis(this, tag)?.let { n -> Rivals.name(this, n.id)?.let { n to it } }
    val note = findViewById<TextView>(R.id.insights_note)
    val density = resources.displayMetrics.density
    fun add(icon: Int, text: String) {
        rows.addView(
            Ui.row(this, 11).apply {
                setPadding(0, (5 * density).toInt(), 0, (5 * density).toInt())
                addView(Ui.icon(this@paintInsights, icon, 26))
                addView(Ui.text(this@paintInsights, text, 14f).grow())
            },
        )
    }
    // 2026-12-02: the enemy brawler that beats the player most (Rivals).
    nemesis?.let { (n, name) -> add(R.drawable.pin_angry, getString(R.string.nemesis_line, name, n.lost, n.faced) + " " + getString(R.string.nemesis_ban)) }
    if (read.lines.isEmpty()) {
        add(R.drawable.fk_clock, if (read.games < Insights.MIN_GAMES) getString(R.string.ins_empty, Insights.MIN_GAMES - read.games) else getString(R.string.ins_flat))
        note.visibility = View.GONE
        return
    }
    val modes = Me.last(this)?.modes.orEmpty()
    for (line in read.lines) {
        when (line) {
            is Insights.Line.Hours -> add(
                if (line.best) R.drawable.fk_clock else R.drawable.pin_phew,
                getString(
                    if (line.best) R.string.ins_time_best else R.string.ins_time_worst,
                    Insights.hour(this, line.from), Insights.hour(this, line.to), line.pct,
                ),
            )
            is Insights.Line.Brawler -> add(
                if (line.up) R.drawable.fk_up else R.drawable.fk_lost,
                getString(if (line.up) R.string.ins_brawler_up else R.string.ins_brawler_down, line.name, line.pct, line.games),
            )
            is Insights.Line.Mode -> add(R.drawable.ic_trophy, getString(R.string.ins_mode, modes[line.key] ?: line.key, line.pct))
        }
    }
    note.visibility = View.VISIBLE
    note.text = getString(R.string.ins_note, read.games)
}

// ------------------------------------------------------------------ Squad

/** After paintFriends: the empty state, the feed only with friends, and teammates to add. */
internal fun MainActivity.paintSquad() {
    val tag = Account.tag(this)
    findViewById<View>(R.id.squad_no_tag).visibility = if (tag.isEmpty()) View.VISIBLE else View.GONE
    val hasFriends = Friends.tags(this).isNotEmpty()
    findViewById<View>(R.id.squad_empty_head).visibility = if (tag.isNotEmpty() && !hasFriends) View.VISIBLE else View.GONE
    paintSquadCards()
    paintClub(tag)
    paintChallenges()
    paintSquadTable()
    paintSquadNews()
    paintMates()
    if (tag.isNotEmpty() && Teammates.isStale(this) && Friends.canAddMore(this)) {
        val app = applicationContext
        Thread {
            Teammates.fetch(app)
            runOnUiThread { if (!isFinishing && !isDestroyed) paintMates() }
        }.start()
    }
}

private fun MainActivity.paintMates() {
    val caption = findViewById<View>(R.id.mates_caption)
    val card = findViewById<View>(R.id.mates_card)
    val mates = if (Account.tag(this).isEmpty() || !Friends.canAddMore(this)) emptyList() else Teammates.last(this)
    if (mates.isEmpty()) {
        caption.visibility = View.GONE
        card.visibility = View.GONE
        return
    }
    caption.visibility = View.VISIBLE
    card.visibility = View.VISIBLE
    val rows = findViewById<LinearLayout>(R.id.mates_rows)
    rows.removeAllViews()
    val density = resources.displayMetrics.density
    fun px(dp: Int) = (dp * density).toInt()
    val app = applicationContext
    for (mate in mates) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8), 0, px(8))
        }
        val icon = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(px(40), px(40))
            setBackgroundResource(R.drawable.avatar_frame)
            Ui.framed(this)
            setPadding(px(2), px(2), px(2), px(2))
        }
        row.addView(icon)
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(12) }
        }
        text.addView(TextView(this).apply {
            this.text = mate.name
            setTextColor(getColor(R.color.foreground))
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        text.addView(TextView(this).apply {
            this.text = getString(R.string.mates_line, mate.games, mate.wins)
            setTextColor(getColor(R.color.muted))
            textSize = 12f
        })
        row.addView(text)
        val add = TextView(this).apply {
            this.text = getString(R.string.mates_add)
            setBackgroundResource(R.drawable.btn_outline)
            setTextColor(getColor(R.color.foreground))
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(px(14), px(8), px(14), px(9))
        }
        add.setOnClickListener {
            add.isEnabled = false
            add.text = getString(R.string.friends_checking)
            Thread {
                val result = Friends.add(app, mate.tag)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val message = when (result) {
                        Friends.AddResult.ADDED -> null
                        Friends.AddResult.NOT_FOUND -> getString(R.string.friends_not_found)
                        Friends.AddResult.FULL -> {
                            add.isEnabled = true
                            add.text = getString(R.string.mates_add)
                            friendsFull { add.performClick() }
                            return@runOnUiThread
                        }
                        Friends.AddResult.ALREADY -> getString(R.string.friends_already)
                        Friends.AddResult.FAILED -> getString(R.string.friends_failed)
                    }
                    if (message != null) {
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                        add.isEnabled = true
                        add.text = getString(R.string.mates_add)
                        return@runOnUiThread
                    }
                    Stats.event(this, "app_friend_add", mapOf("from" to "teammates"))
                    refreshAfterFriends()
                    Thread { Widgets.updateAll(app) }.start()
                }
            }.start()
        }
        row.addView(add)
        rows.addView(row)
        gameType(row)
        Thread {
            Widgets.badge(app, mate.icon)?.let { bitmap -> runOnUiThread { if (!isDestroyed) icon.setImageBitmap(bitmap) } }
        }.start()
    }
}

// ------------------------------------------------------------------ Settings

/** One switch per kind of notification, quiet hours and the daily limit (NotifyPrefs). */
internal fun MainActivity.wireNotifications() {
    val kinds = listOf(
        R.id.notif_rewards to NotifyPrefs.Kind.REWARDS,
        R.id.notif_season to NotifyPrefs.Kind.SEASON,
        R.id.notif_patch to NotifyPrefs.Kind.PATCH,
        R.id.notif_progress to NotifyPrefs.Kind.PROGRESS,
        R.id.notif_friends to NotifyPrefs.Kind.FRIENDS,
    )
    for ((id, kind) in kinds) {
        val s = findViewById<Switch>(id)
        s.isChecked = NotifyPrefs.on(this, kind)
        s.setOnCheckedChangeListener { _, on ->
            NotifyPrefs.set(this, kind, on)
            Stats.event(this, "app_notify_setting", mapOf("kind" to kind.name.lowercase(), "on" to on))
        }
    }
    findViewById<Switch>(R.id.notif_quiet).apply {
        isChecked = NotifyPrefs.quietHours(this@wireNotifications)
        setOnCheckedChangeListener { _, on -> NotifyPrefs.setQuietHours(this@wireNotifications, on) }
    }
    findViewById<Switch>(R.id.notif_limit).apply {
        isChecked = NotifyPrefs.dailyLimit(this@wireNotifications)
        setOnCheckedChangeListener { _, on -> NotifyPrefs.setDailyLimit(this@wireNotifications, on) }
    }
    paintNotificationRows()
    // 1.50: a picture before each kind, like the rows on the Settings page itself.
    for ((id, icon) in listOf(
        R.id.notif_rewards to R.drawable.fk_gift,
        R.id.notif_season to R.drawable.ic_ranked,
        R.id.notif_patch to R.drawable.ic_tier_list,
        R.id.notif_progress to R.drawable.fk_up,
        R.id.notif_friends to R.drawable.fk_club,
    )) (findViewById<View>(id).parent as? LinearLayout)?.addView(
        Ui.iconTile(this, icon, 38),
        0,
        LinearLayout.LayoutParams(Ui.px(this, 38), Ui.px(this, 38)).apply { marginEnd = Ui.px(this@wireNotifications, 12) },
    )
    findViewById<Switch>(R.id.alerts_switch).setOnCheckedChangeListener { _, on ->
        Alerts.setEnabled(this, on)
        paintNotificationRows()
        if (on) requestNotifications()
    }
}

/** The kinds dim while "All notifications" is off. */
private fun MainActivity.paintNotificationRows() {
    val all = Alerts.enabled(this)
    for (id in listOf(R.id.notif_rewards, R.id.notif_season, R.id.notif_patch, R.id.notif_progress, R.id.notif_friends, R.id.notif_quiet, R.id.notif_limit)) {
        findViewById<Switch>(id).isEnabled = all
        (findViewById<View>(id).parent as? View)?.alpha = if (all) 1f else 0.45f
    }
}

/** Every widget, with Android's own "add this widget?" sheet behind each Add. */
internal fun MainActivity.paintWidgets() {
    val rows = findViewById<LinearLayout>(R.id.widgets_rows)
    rows.removeAllViews()
    val manager = AppWidgetManager.getInstance(this)
    val canPin = manager.isRequestPinAppWidgetSupported
    val density = resources.displayMetrics.density
    fun px(dp: Int) = (dp * density).toInt()
    val list = listOf(
        Triple(R.string.card_title, CardWidget::class.java, R.drawable.ic_brawlers),
        Triple(R.string.widget_rank_name, RankWidget::class.java, R.drawable.ic_ranked),
        Triple(R.string.widget_goal_name, GoalWidget::class.java, R.drawable.fk_aim),
        Triple(R.string.widget_meta_name, MetaWidget::class.java, R.drawable.ic_tier_list),
        Triple(R.string.widget_name, RewardsWidget::class.java, R.drawable.fk_news),
        Triple(R.string.widget_small_name, SmallRewardWidget::class.java, R.drawable.fk_gift),
        Triple(R.string.widget_trophies_name, TrophiesWidget::class.java, R.drawable.ic_trophy),
        Triple(R.string.widget_friends_name, FriendsWidget::class.java, R.drawable.fk_club),
        Triple(R.string.widget_ask_name, AskWidget::class.java, R.drawable.pin_question),
    )
    for ((label, provider, icon) in list) {
        val have = runCatching { manager.getAppWidgetIds(ComponentName(this, provider)).isNotEmpty() }.getOrDefault(false)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(7), 0, px(7))
        }
        row.addView(Ui.iconTile(this, icon, 40), LinearLayout.LayoutParams(px(40), px(40)).apply { marginEnd = px(12) })
        row.addView(TextView(this).apply {
            setText(label)
            setTextColor(getColor(R.color.foreground))
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val button = TextView(this).apply {
            text = getString(if (have) R.string.widgets_added else R.string.widgets_add)
            setTextColor(getColor(if (have) R.color.victory else R.color.foreground))
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (!have && canPin) setBackgroundResource(R.drawable.btn_outline)
            setPadding(px(14), px(7), px(14), px(8))
        }
        if (!have && canPin) {
            button.setOnClickListener {
                runCatching { manager.requestPinAppWidget(ComponentName(this, provider), null, null) }
                Stats.event(this, "app_widget_add", mapOf("widget" to provider.simpleName))
            }
        } else if (!canPin) {
            button.text = ""
        }
        row.addView(button)
        rows.addView(row)
    }
    if (!canPin) {
        rows.addView(TextView(this).apply {
            setText(R.string.widgets_hint)
            setTextColor(getColor(R.color.muted))
            textSize = 12f
            setPadding(0, px(6), 0, 0)
        })
    }
    // 1.47: one look for every widget; Obsidian and Holo for Bubble Supporters.
    if (Ads.SOLD) rows.addView(widgetLookRow(::px))
    // Lilita One on the new labels, like the rest of the screen.
    gameType(rows)
}

/** "Widget look: Classic · Obsidian · Holo" (1.47). A locked look opens the Supporter offer. */
private fun MainActivity.widgetLookRow(px: (Int) -> Int): View {
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, px(12), 0, px(4))
    }
    box.addView(TextView(this).apply {
        setText(R.string.widget_look)
        setTextColor(getColor(R.color.foreground))
        textSize = 15f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    })
    val chips = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, px(8), 0, 0)
    }
    val supporter = Supporter.active(this)
    val drawn = Widgets.look(this)
    val looks = listOf(
        Widgets.LOOK_CLASSIC to R.string.widget_look_classic,
        Widgets.LOOK_OBSIDIAN to R.string.theme_obsidian,
        Widgets.LOOK_HOLO to R.string.theme_holo,
    )
    for ((look, label) in looks) {
        val locked = look != Widgets.LOOK_CLASSIC && !supporter
        val on = look == drawn
        chips.addView(TextView(this).apply {
            textSize = 13f
            text = Icons.rich(this@widgetLookRow, (if (locked) "⭐ " else if (on) "✓ " else "") + getString(label), textSize)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(if (on) R.color.brand else if (locked) R.color.muted else R.color.foreground))
            if (on) setBackgroundResource(R.drawable.btn_outline)
            setPadding(px(14), px(7), px(14), px(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = px(6)
            }
            setOnClickListener {
                if (locked) {
                    supporterOffer("widget_look", getString(R.string.widget_look_locked))
                    return@setOnClickListener
                }
                if (look == drawn) return@setOnClickListener
                Widgets.setLook(this@widgetLookRow, look)
                Stats.event(this@widgetLookRow, "app_widget_look", mapOf("look" to look))
                val app = applicationContext
                Thread { Widgets.updateAll(app) }.start()
                paintWidgets()
            }
        })
    }
    box.addView(chips)
    return box
}

/**
 * The friends list is full (1.47). Supporters get 15 places instead of 5, so
 * for anyone who has not bought it, this is the moment the pack answers a
 * want they just had: an offer with the price and a buy button, where it was
 * a toast saying no. Supporters, and the site build, still get the toast.
 */
internal fun MainActivity.friendsFull(retry: (() -> Unit)? = null) {
    if (Friends.canUnlock(this)) {
        friendPlaceOffer(retry)
        return
    }
    if (!Ads.SOLD || Supporter.active(this)) {
        Toast.makeText(this, getString(R.string.friends_full, Friends.max(this)), Toast.LENGTH_SHORT).show()
        return
    }
    supporterOffer("friends_full", getString(R.string.friends_full_offer, Friends.MAX, Friends.MAX_SUPPORTER))
}

/**
 * One more friend place for a video (2026-12-03, owner: "first one is free
 * if you want one more you need to watch a video"). [retry] is the add that
 * was refused, run again once the place is open. When no video comes (no
 * fill, no network), the place opens anyway: the squad, its feed and the
 * challenges are what bring players back, so a missing ad never blocks them.
 */
private fun MainActivity.friendPlaceOffer(retry: (() -> Unit)?) {
    Stats.event(this, "app_offer", mapOf("from" to "friend_place"))
    val app = applicationContext
    val opened = { free: Boolean ->
        Friends.addSlot(app)
        if (!isFinishing && !isDestroyed) {
            Toast.makeText(this, if (free) R.string.friend_place_free else R.string.friend_place_done, Toast.LENGTH_SHORT).show()
            paintFriends()
            retry?.invoke()
        }
    }
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.friend_place_title)
        .setMessage(getString(R.string.friend_place_body, Friends.MAX, Friends.MAX_SUPPORTER))
        .setPositiveButton(R.string.friend_place_watch) { _, _ ->
            Rewarded.watch(this, "friend_place", onReward = { opened(false) }, onUnavailable = { opened(true) })
        }
        .setNegativeButton(R.string.pin_later, null)
        .apply {
            if (Ads.SOLD) {
                setNeutralButton(R.string.friend_place_supporter) { _, _ ->
                    SupporterActivity.open(this@friendPlaceOffer, "friend_place", getString(R.string.friends_full_offer, Friends.MAX, Friends.MAX_SUPPORTER))
                }
            }
        }
        .show()
}

/**
 * The Supporter page opened where someone just reached for a Supporter thing
 * (1.47's dialog, a page since 1.51): [lead] says what they reached for.
 * [from] goes to the anonymous app_offer count.
 */
internal fun MainActivity.supporterOffer(from: String, lead: String) = SupporterActivity.open(this, from, lead)
