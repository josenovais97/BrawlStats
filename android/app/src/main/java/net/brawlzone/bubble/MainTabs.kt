package net.brawlzone.bubble

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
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
    // 1.47 (owner, 2026-12-02): the squad feed as a tab of its own, not the foot of Squad.
    const val FEED = 6
    // 2026-12-02: the daily challenge, a web page opened from its Home card (no bar button).
    const val DAILY = 7
    // 1.49: the giveaway, a web page opened from its Home card (no bar button).
    const val GIVEAWAY = 8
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

    /** The tab an OPEN_* action asks for, or null for any other intent. */
    fun forAction(action: String?): Int? = when (action) {
        ACTION_OPEN_HOME -> HOME
        ACTION_OPEN_SEASON -> SEASON
        ACTION_OPEN_SQUAD -> SQUAD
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
        findViewById<ImageView>(b.icon).imageTintList = ColorStateList.valueOf(color)
        findViewById<TextView>(b.label).setTextColor(color)
        findViewById<View>(b.button).isSelected = on
    }
}

// ------------------------------------------------------------------ Home

internal fun MainActivity.paintHome() {
    val me = Me.last(this)
    val tag = Account.tag(this)
    findViewById<TextView>(R.id.home_greeting).text = when {
        tag.isNotEmpty() && me != null && me.rank != null -> getString(R.string.home_hi_rank, me.name, me.rank)
        tag.isNotEmpty() && me != null -> getString(R.string.home_hi, me.name)
        else -> getString(R.string.tagline_short)
    }
    findViewById<View>(R.id.first_run).visibility = if (Welcome.wasBubbleUsed(this)) View.GONE else View.VISIBLE
    paintStart()
    paintDaily()
    paintGiveaway()
    paintToday(tag)
    paintHomeStreak()
    paintHomeFight()
    paintPassCard()
    paintLastGame(me, tag)
    paintHomeRank(me, tag)
    paintHomeViews(me, tag)
    paintWeekRecap(me, tag)
    paintPin()
    paintAdsOffer()
}

private fun MainActivity.colored(text: String, color: Int): CharSequence =
    SpannableStringBuilder(text).apply { setSpan(ForegroundColorSpan(color), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

/**
 * Bubble Pass on Home (1.43): the week's legendary ring turning around the
 * player's bubble, the tier, the bar to the next one and what is left.
 */
private fun MainActivity.paintPassCard() {
    val card = findViewById<View>(R.id.pass_card)
    val week = Pass.week(this)
    if (week == null) {
        card.visibility = View.GONE
        findViewById<View>(R.id.pass_card_quests).visibility = View.GONE
        findViewById<View>(R.id.pass_card_boost).visibility = View.GONE
        findViewById<View>(R.id.pass_card_ring_video).visibility = View.GONE
        findViewById<View>(R.id.gift_card).visibility = View.GONE
        return
    }
    card.visibility = View.VISIBLE
    PassBoost.paint(this, findViewById(R.id.pass_card_boost), "home") { paintHome() }
    VideoRing.paintButton(this, findViewById(R.id.pass_card_ring_video), "home") { paintHome() }
    // 1.48: the daily gift.
    Gifts.paintCard(this, findViewById(R.id.gift_card)) { paintHome() }
    val holder = findViewById<android.widget.FrameLayout>(R.id.pass_card_ring)
    if (holder.tag != week.legendary.id) {
        holder.removeAllViews()
        holder.addView(Rings.preview(this, week.legendary, (40 * resources.displayMetrics.density).toInt(), spin = true))
        holder.tag = week.legendary.id
    }
    findViewById<TextView>(R.id.pass_card_tier).text =
        if (week.left == 0) getString(R.string.pass_card_done, week.tier)
        else getString(R.string.pass_card_tier, week.tier, week.left)
    findViewById<ProgressBar>(R.id.pass_card_bar).progress =
        if (week.tier >= Pass.TIERS) 100 else week.xpInTier * 100 / Pass.XP_PER_TIER
    findViewById<TextView>(R.id.pass_card_line).text =
        getString(R.string.pass_card_line, getString(week.legendary.name), Pass.resetsOn(this, week))
    paintPassQuests(week)
    card.setOnClickListener { startActivity(Intent(this, PassActivity::class.java)) }
}

/** The ring row under the bubble look (1.43): what the bubble wears; the pass picks it. */
internal fun MainActivity.paintRingRow() {
    val row = findViewById<TextView>(R.id.look_ring)
    val ring = Rings.byId(BubbleLook.ring(this))
    row.text = getString(R.string.look_ring, ring?.let { getString(it.name) } ?: getString(R.string.ring_none))
    row.setOnClickListener { startActivity(Intent(this, PassActivity::class.java)) }
}

/** Today: Ranked wins–losses on this phone, elo moved since the day began, the daily goal. */
private fun MainActivity.paintToday(tag: String) {
    val caption = findViewById<View>(R.id.today_caption)
    val row = findViewById<View>(R.id.today_row)
    if (tag.isEmpty()) {
        caption.visibility = View.GONE
        row.visibility = View.GONE
        return
    }
    caption.visibility = View.VISIBLE
    row.visibility = View.VISIBLE
    val session = Review.session(this)
    val record = findViewById<TextView>(R.id.today_record)
    if (session == null) {
        record.text = "0–0"
    } else {
        record.text = SpannableStringBuilder()
            .append(colored(session.wins.toString(), getColor(R.color.victory)))
            .append("–")
            .append(colored(session.losses.toString(), 0xFFFF7A8C.toInt()))
    }
    val elo = findViewById<TextView>(R.id.today_elo)
    val moved = session?.elo
    elo.text = when {
        moved == null -> "–"
        moved > 0 -> "+$moved"
        moved < 0 -> "−${-moved}"
        else -> "0"
    }
    elo.setTextColor(
        when {
            moved == null || moved == 0 -> getColor(R.color.foreground)
            moved > 0 -> getColor(R.color.victory)
            else -> 0xFFFF7A8C.toInt()
        },
    )
    val goal = Goal.goal(this)
    val wins = Goal.todayWins(this, tag)
    val goalText = findViewById<TextView>(R.id.today_goal)
    val bar = findViewById<ProgressBar>(R.id.today_goal_bar)
    if (goal > 0) {
        goalText.text = "${wins.coerceAtMost(goal)}/$goal"
        bar.visibility = View.VISIBLE
        bar.progress = (wins.coerceAtMost(goal) * 100 / goal)
    } else {
        goalText.text = getString(R.string.goal_off)
        bar.visibility = View.GONE
    }
}

/**
 * The newest Ranked game the bubble reviewed, if it was today or yesterday;
 * otherwise today's newest game from the phone's own list, without a review.
 */
private fun MainActivity.paintLastGame(me: Me.Data?, tag: String) {
    val card = findViewById<View>(R.id.last_card)
    if (tag.isEmpty()) {
        card.visibility = View.GONE
        return
    }
    val game = Review.lastGame(this)
    val gameAt = game?.optString("battleTime")?.let { Tally.time(it) }
    val dayMs = 24L * 60 * 60 * 1000
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(AppLang.locale(AppLang.current(this)))
    fun clock(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(time)
    val result = findViewById<TextView>(R.id.last_result)
    val review = findViewById<View>(R.id.last_review)
    val line = findViewById<TextView>(R.id.last_line)

    if (game != null && gameAt != null && System.currentTimeMillis() - gameAt < dayMs) {
        card.visibility = View.VISIBLE
        val won = game.optString("result") == "victory"
        findViewById<TextView>(R.id.last_caption).text = getString(R.string.last_caption, clock(gameAt)).uppercase()
        val elo = if (game.isNull("eloChange")) null else game.optInt("eloChange")
        val word = getString(if (won) R.string.last_victory else R.string.last_defeat)
        result.text = when {
            elo == null -> word
            elo >= 0 -> "$word +$elo"
            else -> "$word −${-elo}"
        }
        result.setTextColor(if (won) getColor(R.color.victory) else 0xFFFF7A8C.toInt())
        val mode = game.optString("mode").takeIf { it.isNotEmpty() && it != "null" }
        val modeName = mode?.let { me?.modes?.get(it) ?: me?.modes?.get(it.lowercase()) }
        val map = game.optString("mapName").takeIf { it.isNotEmpty() && it != "null" }
        findViewById<TextView>(R.id.last_map).text = listOfNotNull(map, modeName).joinToString(" · ")
        val verdict = when (game.optString("verdict")) {
            "draftWon" -> R.string.last_v_draftWon
            "upset" -> R.string.last_v_upset
            "even" -> R.string.last_v_even
            "draftLost" -> R.string.last_v_draftLost
            "playLost" -> R.string.last_v_playLost
            else -> null
        }
        line.visibility = if (verdict != null) View.VISIBLE else View.GONE
        if (verdict != null) line.setText(verdict)
        review.visibility = View.VISIBLE
        review.setOnClickListener {
            Stats.event(this, "app_last_review")
            if (Shortcuts.startBubble(this, null)) {
                runCatching {
                    startService(
                        Intent(this, BubbleService::class.java)
                            .setAction(BubbleService.ACTION_SHOW_REVIEW)
                            .putExtra(BubbleService.EXTRA_TEXT, game.toString()),
                    )
                }
                moveTaskToBack(true)
            } else {
                Toast.makeText(this, R.string.status_perm, Toast.LENGTH_SHORT).show()
            }
        }
    } else {
        val newest = Tally.battles(this, tag).maxByOrNull { it.at }
        if (newest == null || System.currentTimeMillis() - newest.at >= dayMs) {
            card.visibility = View.GONE
            return
        }
        card.visibility = View.VISIBLE
        findViewById<TextView>(R.id.last_caption).text = getString(R.string.last_caption, clock(newest.at)).uppercase()
        result.text = getString(if (newest.win) R.string.last_victory else R.string.last_defeat)
        result.setTextColor(if (newest.win) getColor(R.color.victory) else 0xFFFF7A8C.toInt())
        val modeName = newest.mode?.let { me?.modes?.get(it) }
        findViewById<TextView>(R.id.last_map).text = listOfNotNull(newest.brawler, modeName).joinToString(" · ")
        line.visibility = View.GONE
        review.visibility = View.GONE
    }
    findViewById<View>(R.id.last_history).setOnClickListener {
        Stats.event(this, "app_last_history")
        if (Shortcuts.startBubble(this, "history")) moveTaskToBack(true)
        else Toast.makeText(this, R.string.status_perm, Toast.LENGTH_SHORT).show()
    }
}

/** The rank in one row; the full season is a tab away. */
private fun MainActivity.paintHomeRank(me: Me.Data?, tag: String) {
    val card = findViewById<View>(R.id.home_rank)
    if (tag.isEmpty() || me == null || me.rank == null) {
        card.visibility = View.GONE
        return
    }
    card.visibility = View.VISIBLE
    val fmt = java.text.NumberFormat.getIntegerInstance()
    findViewById<TextView>(R.id.home_rank_name).text = me.rank
    findViewById<TextView>(R.id.home_rank_elo).text = me.elo?.let { fmt.format(it) } ?: ""
    findViewById<ProgressBar>(R.id.home_rank_bar).progress = ((me.share ?: 1.0) * 100).toInt().coerceIn(0, 100)
    val toGo = when {
        me.next == null -> getString(R.string.widget_rank_top)
        me.winsToNext != null && me.winsToNext >= 2 -> getString(R.string.widget_rank_wins, me.winsToNext, me.next)
        me.toNext != null -> getString(R.string.widget_rank_elo_to, fmt.format(me.toNext), me.next)
        else -> ""
    }
    // 2026-12-02: the day the next rank comes at this week's pace (Rivals.forecast).
    val forecast = Rivals.forecast(this, me, Alerts.last(this)?.season?.number)
    findViewById<TextView>(R.id.home_rank_next).text =
        if (forecast == null) toGo else toGo + "\n" + getString(R.string.forecast_line, forecast.rank, Rivals.dayLabel(this, forecast.day))
    val badge = findViewById<ImageView>(R.id.home_rank_badge)
    val app = applicationContext
    Thread {
        val bitmap = Widgets.badge(app, me.rankIcon)
        runOnUiThread { if (bitmap != null && !isDestroyed) badge.setImageBitmap(bitmap) }
    }.start()
    card.setOnClickListener { selectTab(Tabs.SEASON) }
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
 * player's brawlzone.net profile this week (lib/profile-views on the site).
 * A Supporter sees the number and last week's; anyone else sees the card
 * locked, and a tap is the offer. Play build only.
 */
private fun MainActivity.paintHomeViews(me: Me.Data?, tag: String) {
    val box = findViewById<LinearLayout>(R.id.home_views) ?: return
    box.removeAllViews()
    val views = me?.views
    if (!Ads.SOLD || tag.isEmpty() || views == null) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val open = Supporter.active(this)
    val fmt = java.text.NumberFormat.getIntegerInstance(AppLang.locale(AppLang.current(this)))
    val card = Ui.card(this, 4)
    card.addView(
        Ui.row(this, 14).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(Ui.text(this@paintHomeViews, "👀", 28f))
            addView(
                Ui.column(this@paintHomeViews).apply {
                    addView(Ui.text(this@paintHomeViews, getString(R.string.views_title), 13f, Ui.MUTED, bold = true, lines = 1))
                    addView(Ui.text(this@paintHomeViews, if (open) fmt.format(views.week) else "🔒 ••", 26f, Ui.GOLD, bold = true, lines = 1))
                }.grow(),
            )
            if (open) addView(Ui.text(this@paintHomeViews, getString(R.string.views_last, fmt.format(views.previous)), 12.5f, Ui.MUTED, lines = 1))
        },
    )
    // 2026-12-02: the kudos visitors gave the gold profile this week.
    val kudos = me?.kudos
    if (open && kudos != null) card.addView(Ui.text(this, getString(R.string.home_kudos, fmt.format(kudos.week)), 13f, Ui.MUTED))
    if (!open) {
        card.addView(Ui.text(this, getString(R.string.views_locked), 12.5f, Ui.MUTED))
        card.isClickable = true
        card.setOnClickListener { supporterOffer("profile_views", R.string.views_title, getString(R.string.views_locked)) }
    }
    box.addView(card)
}

internal fun MainActivity.paintAdsOffer() {
    val card = findViewById<View>(R.id.ads_offer) ?: return
    val prefs = getSharedPreferences(Tabs.PREFS, android.content.Context.MODE_PRIVATE)
    // The test build offers it from the first day, so it can be looked at straight away.
    // 3 -> 2 days (1.47): 4 in 5 new players had stopped opening the app before day 3.
    val days = if (BuildConfig.BUILD_TYPE == "qa") 1 else 2
    val show = Ads.SOLD && !Ads.removed(this) && Ads.adDays(this) >= days &&
        System.currentTimeMillis() >= prefs.getLong(Tabs.KEY_ADS_OFFER_UNTIL, 0L)
    card.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) return
    val holder = findViewById<android.widget.FrameLayout>(R.id.ads_offer_ring)
    if (holder.childCount == 0) {
        holder.addView(Rings.preview(this, Rings.SUPPORTER, (40 * resources.displayMetrics.density).toInt(), spin = true))
    }
    val price = Ads.price()
    findViewById<TextView>(R.id.ads_offer_body).text =
        if (price != null) getString(R.string.ads_offer_body, price) else getString(R.string.ads_offer_body_noprice)
    findViewById<View>(R.id.ads_offer_later).setOnClickListener {
        prefs.edit().putLong(Tabs.KEY_ADS_OFFER_UNTIL, System.currentTimeMillis() + 14L * 24 * 60 * 60 * 1000).apply()
        card.visibility = View.GONE
    }
    findViewById<View>(R.id.ads_offer_buy).setOnClickListener { Ads.buy(this) }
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
    fun add(icon: String, text: String) {
        val view = TextView(this).apply {
            this.text = "$icon  $text"
            setTextColor(getColor(R.color.foreground))
            textSize = 14f
            setPadding(0, (5 * density).toInt(), 0, (5 * density).toInt())
        }
        rows.addView(view)
    }
    // 2026-12-02: the enemy brawler that beats the player most (Rivals).
    nemesis?.let { (n, name) -> add("😈", getString(R.string.nemesis_line, name, n.lost, n.faced) + " " + getString(R.string.nemesis_ban)) }
    if (read.lines.isEmpty()) {
        add("⏳", if (read.games < Insights.MIN_GAMES) getString(R.string.ins_empty, Insights.MIN_GAMES - read.games) else getString(R.string.ins_flat))
        note.visibility = View.GONE
        return
    }
    val modes = Me.last(this)?.modes.orEmpty()
    for (line in read.lines) {
        when (line) {
            is Insights.Line.Hours -> add(
                if (line.best) "⏰" else "🌙",
                getString(
                    if (line.best) R.string.ins_time_best else R.string.ins_time_worst,
                    Insights.hour(this, line.from), Insights.hour(this, line.to), line.pct,
                ),
            )
            is Insights.Line.Brawler -> add(
                if (line.up) "📈" else "📉",
                getString(if (line.up) R.string.ins_brawler_up else R.string.ins_brawler_down, line.name, line.pct, line.games),
            )
            is Insights.Line.Mode -> add("🏆", getString(R.string.ins_mode, modes[line.key] ?: line.key, line.pct))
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
    paintChallenges()
    paintSquadTable()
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
        R.string.widget_rank_name to RankWidget::class.java,
        R.string.widget_goal_name to GoalWidget::class.java,
        R.string.widget_meta_name to MetaWidget::class.java,
        R.string.widget_name to RewardsWidget::class.java,
        R.string.widget_small_name to SmallRewardWidget::class.java,
        R.string.widget_trophies_name to TrophiesWidget::class.java,
        R.string.widget_friends_name to FriendsWidget::class.java,
        R.string.widget_ask_name to AskWidget::class.java,
    )
    for ((label, provider) in list) {
        val have = runCatching { manager.getAppWidgetIds(ComponentName(this, provider)).isNotEmpty() }.getOrDefault(false)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(9), 0, px(9))
        }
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
            text = (if (locked) "⭐ " else if (on) "✓ " else "") + getString(label)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(if (on) R.color.brand else if (locked) R.color.muted else R.color.foreground))
            if (on) setBackgroundResource(R.drawable.btn_outline)
            setPadding(px(14), px(7), px(14), px(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = px(6)
            }
            setOnClickListener {
                if (locked) {
                    supporterOffer("widget_look", R.string.widget_look, getString(R.string.widget_look_locked))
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
    supporterOffer("friends_full", R.string.friends_full_title, getString(R.string.friends_full_offer, Friends.MAX, Friends.MAX_SUPPORTER))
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
                    Stats.event(this@friendPlaceOffer, "app_offer_buy", mapOf("from" to "friend_place"))
                    Ads.buy(this@friendPlaceOffer)
                }
            }
        }
        .show()
}

/**
 * The Supporter pack offered where someone just reached for a Supporter
 * thing (1.47): [lead] says what they reached for, then the pack, its price
 * and a buy button. [from] goes to the anonymous app_offer count.
 */
internal fun MainActivity.supporterOffer(from: String, title: Int, lead: String) {
    Stats.event(this, "app_offer", mapOf("from" to from))
    val pack = Ads.price()?.let { getString(R.string.ads_offer_body, it) } ?: getString(R.string.ads_offer_body_noprice)
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(lead + "\n\n" + pack)
        .setPositiveButton(R.string.ads_offer_buy) { _, _ ->
            Stats.event(this, "app_offer_buy", mapOf("from" to from))
            Ads.buy(this)
        }
        .setNegativeButton(R.string.pin_later, null)
        // 1.47: the players who already bought it (SupporterWall).
        .apply { if (from != "supporter_wall") setNeutralButton(R.string.wall_title) { _, _ -> openSupporterWall() } }
        .show()
}
