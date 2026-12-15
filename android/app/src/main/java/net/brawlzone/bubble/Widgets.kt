package net.brawlzone.bubble

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import java.io.File
import java.security.MessageDigest
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * Every home-screen widget (1.40), drawn from the hourly check's saved answers.
 *
 * Five kinds share one renderer: small (free reward), medium (reward and the
 * top pick), large (Ranked meta: the top five for all modes or one mode, the
 * reward and the season countdown), "My rank" (with the daily goal's streak
 * since 1.40) and Friends (1.40). Each widget keeps its own
 * settings (mode, reward on/off, background opacity), set when it is placed.
 *
 * Pictures are downloaded by the check, off the main thread, and kept in files
 * named after their URL, so a widget never fetches anything while drawing.
 */
object Widgets {

    const val ACTION_REFRESH = "net.brawlzone.bubble.WIDGET_REFRESH"

    enum class Kind { SMALL, MEDIUM, LARGE, RANK, FRIENDS, TROPHIES, GOAL, CARD }

    data class Settings(val mode: String?, val reward: Boolean, val opacity: Int)

    private const val PREFS = "brawlzone-widgets"
    private const val IMAGES = "widget-images"
    private const val KEY_LOOK = "look"

    private val PROVIDERS: List<Pair<Class<out AppWidgetProvider>, Kind>> = listOf(
        SmallRewardWidget::class.java to Kind.SMALL,
        RewardsWidget::class.java to Kind.MEDIUM,
        MetaWidget::class.java to Kind.LARGE,
        RankWidget::class.java to Kind.RANK,
        FriendsWidget::class.java to Kind.FRIENDS,
        TrophiesWidget::class.java to Kind.TROPHIES,
        GoalWidget::class.java to Kind.GOAL,
        CardWidget::class.java to Kind.CARD,
    )

    private val TIER_COLORS = mapOf(
        "S" to Color.parseColor("#FF5C7A"),
        "A" to Color.parseColor("#FF9F43"),
        "B" to Color.parseColor("#FFD43B"),
        "C" to Color.parseColor("#69DB7C"),
        "D" to Color.parseColor("#4DABF7"),
    )

    // ------------------------------------------------------------ settings

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun settings(context: Context, id: Int): Settings {
        val p = prefs(context)
        return Settings(
            mode = p.getString("mode_$id", null),
            reward = p.getBoolean("reward_$id", true),
            opacity = p.getInt("opacity_$id", 100),
        )
    }

    fun save(context: Context, id: Int, settings: Settings) {
        prefs(context).edit()
            .putString("mode_$id", settings.mode)
            .putBoolean("reward_$id", settings.reward)
            .putInt("opacity_$id", settings.opacity)
            .apply()
    }

    fun forget(context: Context, ids: IntArray) {
        val e = prefs(context).edit()
        for (id in ids) e.remove("mode_$id").remove("reward_$id").remove("opacity_$id")
        e.apply()
    }

    fun kindOf(context: Context, id: Int): Kind? {
        val provider = AppWidgetManager.getInstance(context)?.getAppWidgetInfo(id)?.provider?.className ?: return null
        return PROVIDERS.firstOrNull { it.first.name == provider }?.second
    }

    // ------------------------------------------------------------- drawing

    /** Redraws every placed widget from saved data. Safe off the main thread. */
    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val alerts = Alerts.last(context)
        val me = Me.last(context)
        for ((cls, kind) in PROVIDERS) {
            for (id in manager.getAppWidgetIds(ComponentName(context, cls))) {
                draw(context, manager, id, kind, alerts, me)
            }
        }
    }

    fun draw(context: Context, manager: AppWidgetManager, id: Int, kind: Kind, alerts: Alerts.Data?, me: Me.Data?) {
        val views = when (kind) {
            Kind.SMALL -> small(context, id, alerts)
            Kind.MEDIUM -> medium(context, id, alerts)
            Kind.LARGE -> large(context, id, alerts)
            Kind.RANK -> rank(context, id, me)
            Kind.FRIENDS -> friends(context, id)
            Kind.TROPHIES -> trophies(context, id)
            Kind.GOAL -> goal(context, id, me)
            Kind.CARD -> card(context, id)
        }
        runCatching { manager.updateAppWidget(id, views) }
    }

    fun drawOne(context: Context, id: Int) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val kind = kindOf(context, id) ?: return
        draw(context, manager, id, kind, Alerts.last(context), Me.last(context))
    }

    private fun small(context: Context, id: Int, data: Alerts.Data?): RemoteViews {
        val local = AppLang.wrap(context)
        val v = RemoteViews(context.packageName, R.layout.widget_small)
        background(context, v, settings(context, id))
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, id))
        v.setTextViewText(R.id.widget_reward_label, local.getString(R.string.widget_reward_label))
        reward(context, v, id, data, local)
        return v
    }

    private fun medium(context: Context, id: Int, data: Alerts.Data?): RemoteViews {
        val local = AppLang.wrap(context)
        val s = settings(context, id)
        val v = RemoteViews(context.packageName, R.layout.widget_rewards)
        background(context, v, s)
        header(context, v, id, RewardsWidget::class.java, local)
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, id))
        v.setViewVisibility(R.id.widget_reward_block, if (s.reward) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.widget_reward_label, local.getString(R.string.widget_reward_label))
        reward(context, v, id, data, local)

        val mode = data?.mode(s.mode)
        val pick = if (mode != null) mode.top.firstOrNull() else data?.topPick
        v.setTextViewText(
            R.id.widget_pick_label,
            if (mode != null) local.getString(R.string.widget_mode_pick_label, mode.label.uppercase())
            else local.getString(R.string.widget_pick_label),
        )
        if (pick != null) {
            v.setTextViewText(R.id.widget_pick_name, pick.name)
            v.setTextViewText(R.id.widget_pick_line, local.getString(R.string.widget_pick_line, pick.tier, percent(pick.winRate)))
            portrait(context, v, R.id.widget_pick_icon, pick.imageUrl)
            v.setOnClickPendingIntent(R.id.widget_pick_row, counters(context, pick.brawlerId, id * 10 + 1))
        } else {
            v.setTextViewText(R.id.widget_pick_name, local.getString(R.string.widget_loading))
            v.setTextViewText(R.id.widget_pick_line, "")
            v.setViewVisibility(R.id.widget_pick_icon, View.GONE)
        }
        return v
    }

    private fun large(context: Context, id: Int, data: Alerts.Data?): RemoteViews {
        val local = AppLang.wrap(context)
        val s = settings(context, id)
        val v = RemoteViews(context.packageName, R.layout.widget_meta)
        background(context, v, s)
        header(context, v, id, MetaWidget::class.java, local)
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, id))
        v.setViewVisibility(R.id.widget_reward_block, if (s.reward) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.widget_reward_label, local.getString(R.string.widget_reward_label))
        reward(context, v, id, data, local)

        val mode = data?.mode(s.mode)
        val list = mode?.top ?: data?.metaAll.orEmpty()
        v.setTextViewText(
            R.id.widget_meta_label,
            if (mode != null) local.getString(R.string.widget_mode_label, mode.label.uppercase())
            else local.getString(R.string.widget_meta_label),
        )
        val rows = listOf(
            Row(R.id.widget_row_1, R.id.widget_row_icon_1, R.id.widget_row_name_1, R.id.widget_row_tier_1, R.id.widget_row_wr_1),
            Row(R.id.widget_row_2, R.id.widget_row_icon_2, R.id.widget_row_name_2, R.id.widget_row_tier_2, R.id.widget_row_wr_2),
            Row(R.id.widget_row_3, R.id.widget_row_icon_3, R.id.widget_row_name_3, R.id.widget_row_tier_3, R.id.widget_row_wr_3),
            Row(R.id.widget_row_4, R.id.widget_row_icon_4, R.id.widget_row_name_4, R.id.widget_row_tier_4, R.id.widget_row_wr_4),
            Row(R.id.widget_row_5, R.id.widget_row_icon_5, R.id.widget_row_name_5, R.id.widget_row_tier_5, R.id.widget_row_wr_5),
        )
        rows.forEachIndexed { i, row ->
            val pick = list.getOrNull(i)
            if (pick == null) {
                v.setViewVisibility(row.root, if (i == 0) View.VISIBLE else View.GONE)
                if (i == 0) v.setTextViewText(row.name, local.getString(R.string.widget_loading))
                return@forEachIndexed
            }
            v.setViewVisibility(row.root, View.VISIBLE)
            v.setTextViewText(row.name, pick.name)
            v.setTextViewText(row.tier, pick.tier)
            v.setTextColor(row.tier, TIER_COLORS[pick.tier] ?: Color.parseColor("#A9B6E0"))
            v.setTextViewText(row.rate, percent(pick.winRate))
            portrait(context, v, row.icon, pick.imageUrl, hideWhenMissing = false)
            v.setOnClickPendingIntent(row.root, counters(context, pick.brawlerId, id * 10 + 2 + i))
        }
        v.setTextViewText(R.id.widget_season, seasonLine(context, data, local))
        return v
    }

    private fun rank(context: Context, id: Int, me: Me.Data?): RemoteViews {
        val local = AppLang.wrap(context)
        val v = RemoteViews(context.packageName, R.layout.widget_rank)
        background(context, v, settings(context, id))
        header(context, v, id, RankWidget::class.java, local)
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, id))
        if (me == null || me.rank == null) {
            v.setViewVisibility(R.id.widget_rank_body, View.GONE)
            v.setViewVisibility(R.id.widget_rank_empty, View.VISIBLE)
            // "Add your tag" only when there is none (1.41): with a tag set,
            // no data yet means offline or a game API outage, and no rank
            // means no Ranked games this season.
            val message = when {
                Account.tag(context).isEmpty() -> R.string.widget_rank_none
                me == null -> R.string.widget_rank_waiting
                else -> R.string.widget_rank_unranked
            }
            v.setTextViewText(R.id.widget_rank_empty, local.getString(message))
            return v
        }
        v.setViewVisibility(R.id.widget_rank_body, View.VISIBLE)
        v.setViewVisibility(R.id.widget_rank_empty, View.GONE)
        v.setTextViewText(R.id.widget_rank_player, me.name)
        v.setTextViewText(R.id.widget_rank_name, me.rank)
        val eloText = me.elo?.let { local.getString(R.string.widget_elo, NumberFormat.getIntegerInstance().format(it)) } ?: ""
        // 1.45: the season's kills per death so far, from the games on the phone.
        val from = Season.current(context, me.tag)?.from?.let { day ->
            runCatching { java.time.LocalDate.parse(day).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        }
        val fight = if (from != null) Combat.between(context, me.tag, from) else Combat.thisWeek(context, me.tag)
        val kd = if (fight.games >= Combat.MIN_GAMES) "${local.getString(R.string.kd)} ${Combat.ratio(fight.kd)}" else null
        v.setTextViewText(R.id.widget_rank_elo, listOfNotNull(eloText.takeIf { it.isNotEmpty() }, kd).joinToString(" · "))
        cached(context, me.rankIcon)?.let { v.setImageViewBitmap(R.id.widget_rank_badge, it) }
        v.setProgressBar(R.id.widget_rank_bar, 100, ((me.share ?: 1.0) * 100).toInt().coerceIn(0, 100), false)
        // 1.42: the season graph, when the widget has the height for it.
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
        val tallDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val points = EloLog.points(context, me.tag, Alerts.last(context)?.season?.number)
        val window = EloGraph.window(context, me.tag)
        val density = context.resources.displayMetrics.density
        val graph = if (tallDp >= 170 && widthDp > 60 && window != null) {
            EloGraph.bitmap(context, ((widthDp - 26) * density).toInt(), (44 * density).toInt(), points, window.first, window.second)
        } else null
        if (graph != null) {
            v.setImageViewBitmap(R.id.widget_rank_graph, graph)
            v.setViewVisibility(R.id.widget_rank_graph, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.widget_rank_graph, View.GONE)
        }
        val next = when {
            me.next == null -> local.getString(R.string.widget_rank_top)
            me.winsToNext != null && me.winsToNext >= 2 -> local.getString(R.string.widget_rank_wins, me.winsToNext, me.next)
            me.toNext != null -> local.getString(R.string.widget_rank_elo_to, NumberFormat.getIntegerInstance().format(me.toNext), me.next)
            else -> ""
        }
        v.setTextViewText(R.id.widget_rank_next, next)
        v.setTextViewText(
            R.id.widget_rank_last,
            if (me.games > 0) local.getString(R.string.widget_rank_last, me.games, me.wins, me.losses, me.stars) else "",
        )
        // 1.40: the daily goal's streak and today's wins.
        val goal = Goal.goal(context)
        if (goal > 0) {
            v.setViewVisibility(R.id.widget_rank_goal, View.VISIBLE)
            v.setTextViewText(R.id.widget_rank_streak, Goal.streak(context, me.tag).toString())
            v.setTextViewCompoundDrawablesRelative(R.id.widget_rank_streak, R.drawable.mini_fire, 0, 0, 0)
            v.setTextViewText(
                R.id.widget_rank_today,
                local.getString(R.string.widget_today, Goal.todayWins(context, me.tag).coerceAtMost(goal), goal),
            )
        } else {
            v.setViewVisibility(R.id.widget_rank_goal, View.GONE)
        }
        return v
    }

    /** Friends (1.40): the player and up to five friends by elo, each with this week's record. */
    private fun friends(context: Context, id: Int): RemoteViews {
        val local = AppLang.wrap(context)
        val v = RemoteViews(context.packageName, R.layout.widget_friends)
        background(context, v, settings(context, id))
        header(context, v, id, FriendsWidget::class.java, local)
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, id))
        v.setTextViewText(R.id.widget_friends_label, local.getString(R.string.widget_friends_label))
        val ladder = Friends.ladder(context)
        val rows = listOf(
            FriendRow(R.id.widget_friend_1, R.id.widget_friend_pos_1, R.id.widget_friend_badge_1, R.id.widget_friend_name_1, R.id.widget_friend_elo_1, R.id.widget_friend_week_1),
            FriendRow(R.id.widget_friend_2, R.id.widget_friend_pos_2, R.id.widget_friend_badge_2, R.id.widget_friend_name_2, R.id.widget_friend_elo_2, R.id.widget_friend_week_2),
            FriendRow(R.id.widget_friend_3, R.id.widget_friend_pos_3, R.id.widget_friend_badge_3, R.id.widget_friend_name_3, R.id.widget_friend_elo_3, R.id.widget_friend_week_3),
            FriendRow(R.id.widget_friend_4, R.id.widget_friend_pos_4, R.id.widget_friend_badge_4, R.id.widget_friend_name_4, R.id.widget_friend_elo_4, R.id.widget_friend_week_4),
            FriendRow(R.id.widget_friend_5, R.id.widget_friend_pos_5, R.id.widget_friend_badge_5, R.id.widget_friend_name_5, R.id.widget_friend_elo_5, R.id.widget_friend_week_5),
            FriendRow(R.id.widget_friend_6, R.id.widget_friend_pos_6, R.id.widget_friend_badge_6, R.id.widget_friend_name_6, R.id.widget_friend_elo_6, R.id.widget_friend_week_6),
        )
        val lonely = ladder.none { !it.you }
        v.setViewVisibility(R.id.widget_friends_empty, if (lonely) View.VISIBLE else View.GONE)
        val fmt = NumberFormat.getIntegerInstance()
        rows.forEachIndexed { i, row ->
            val entry = ladder.getOrNull(i)
            if (entry == null || lonely) {
                v.setViewVisibility(row.root, View.GONE)
                return@forEachIndexed
            }
            v.setViewVisibility(row.root, View.VISIBLE)
            v.setTextViewText(row.pos, (i + 1).toString())
            v.setTextViewText(row.name, if (entry.you) local.getString(R.string.friends_you, entry.data.name) else entry.data.name)
            v.setTextColor(row.name, if (entry.you) Color.parseColor("#FFC53D") else Color.parseColor("#EEF1FA"))
            v.setTextViewText(row.elo, entry.data.elo?.let { fmt.format(it) } ?: "–")
            v.setTextViewText(row.week, if (entry.weekWins + entry.weekLosses > 0) "${entry.weekWins}–${entry.weekLosses}" else "")
            portrait(context, v, row.badge, entry.data.rankIcon, hideWhenMissing = false)
        }
        return v
    }

    private data class FriendRow(val root: Int, val pos: Int, val badge: Int, val name: Int, val elo: Int, val week: Int)

    /**
     * The live trophy maps (1.41), each with the player's best brawler to push
     * there and its trophies; without a tag, the map's best brawler. A tap
     * opens the panel on its Trophies tab.
     */
    private fun trophies(context: Context, id: Int): RemoteViews {
        val local = AppLang.wrap(context)
        val v = RemoteViews(context.packageName, R.layout.widget_trophies)
        background(context, v, settings(context, id))
        header(context, v, id, TrophiesWidget::class.java, local)
        v.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(
                context,
                id * 10 + 3,
                Intent(context, MainActivity::class.java).setAction(Shortcuts.ACTION_TROPHIES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        v.setTextViewText(R.id.widget_trophies_label, local.getString(R.string.widget_trophies_label))
        val now = System.currentTimeMillis()
        val events = Trophy.last(context)?.events.orEmpty().filter { e -> Trophy.endsAtMs(e.endsAt)?.let { it > now } ?: true }
        v.setViewVisibility(R.id.widget_trophies_empty, if (events.isEmpty()) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.widget_trophies_empty, local.getString(R.string.widget_trophies_none))
        val rows = listOf(
            TrophyRow(R.id.widget_trophy_1, R.id.widget_trophy_face_1, R.id.widget_trophy_map_1, R.id.widget_trophy_sub_1, R.id.widget_trophy_count_1),
            TrophyRow(R.id.widget_trophy_2, R.id.widget_trophy_face_2, R.id.widget_trophy_map_2, R.id.widget_trophy_sub_2, R.id.widget_trophy_count_2),
            TrophyRow(R.id.widget_trophy_3, R.id.widget_trophy_face_3, R.id.widget_trophy_map_3, R.id.widget_trophy_sub_3, R.id.widget_trophy_count_3),
            TrophyRow(R.id.widget_trophy_4, R.id.widget_trophy_face_4, R.id.widget_trophy_map_4, R.id.widget_trophy_sub_4, R.id.widget_trophy_count_4),
        )
        val fmt = NumberFormat.getIntegerInstance()
        rows.forEachIndexed { i, row ->
            val e = events.getOrNull(i)
            if (e == null) {
                v.setViewVisibility(row.root, View.GONE)
                return@forEachIndexed
            }
            val who = e.yours ?: e.best
            v.setViewVisibility(row.root, View.VISIBLE)
            v.setTextViewText(row.map, e.map)
            val hours = Trophy.endsAtMs(e.endsAt)?.let { ((it - now) / 3_600_000L + 1).toInt() }
            val left = when {
                hours == null -> ""
                hours <= 1 -> local.getString(R.string.widget_trophies_soon)
                else -> local.getString(R.string.widget_trophies_left, hours)
            }
            v.setTextViewText(row.sub, listOfNotNull(who?.name, left.takeIf { it.isNotEmpty() }).joinToString(" · "))
            v.setTextViewText(row.count, who?.trophies?.let { fmt.format(it) } ?: "")
            v.setTextViewCompoundDrawablesRelative(row.count, if (who?.trophies != null) R.drawable.mini_trophy else 0, 0, 0, 0)
            portrait(context, v, row.face, who?.icon, hideWhenMissing = false)
        }
        return v
    }

    private data class TrophyRow(val root: Int, val face: Int, val map: Int, val sub: Int, val count: Int)

    /**
     * Next goal (1.41): the wins it takes to reach the next rank, how far into
     * this one the player is, and today's goal with the streak. Opens the app.
     */
    private fun goal(context: Context, id: Int, me: Me.Data?): RemoteViews {
        val local = AppLang.wrap(context)
        val v = RemoteViews(context.packageName, R.layout.widget_goal)
        background(context, v, settings(context, id))
        header(context, v, id, GoalWidget::class.java, local)
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, id))
        v.setTextViewText(R.id.widget_goal_label, local.getString(R.string.widget_goal_label))
        val tag = Account.tag(context)
        if (tag.isEmpty() || me == null || me.rank == null) {
            v.setViewVisibility(R.id.widget_goal_body, View.GONE)
            v.setViewVisibility(R.id.widget_goal_today_row, View.GONE)
            v.setViewVisibility(R.id.widget_goal_empty, View.VISIBLE)
            v.setTextViewText(
                R.id.widget_goal_empty,
                local.getString(
                    when {
                        tag.isEmpty() -> R.string.widget_rank_none
                        me == null -> R.string.widget_rank_waiting
                        else -> R.string.widget_rank_unranked
                    },
                ),
            )
            return v
        }
        v.setViewVisibility(R.id.widget_goal_empty, View.GONE)
        v.setViewVisibility(R.id.widget_goal_body, View.VISIBLE)
        val next = me.next
        val wins = me.winsToNext
        v.setTextViewText(
            R.id.widget_goal_wins,
            when {
                next == null -> local.getString(R.string.widget_goal_top)
                wins != null && wins > 0 -> local.getString(R.string.widget_goal_wins, wins, next)
                else -> local.getString(R.string.widget_goal_next, next)
            },
        )
        v.setProgressBar(R.id.widget_goal_bar, 100, ((me.share ?: 1.0) * 100).toInt().coerceIn(0, 100), false)
        val elo = me.elo?.let { " · " + local.getString(R.string.widget_elo, NumberFormat.getIntegerInstance().format(it)) } ?: ""
        v.setTextViewText(R.id.widget_goal_rank, me.rank + elo)
        cached(context, me.rankIcon)?.let { v.setImageViewBitmap(R.id.widget_goal_badge, it) }
        val target = Goal.goal(context)
        if (target > 0) {
            v.setViewVisibility(R.id.widget_goal_today_row, View.VISIBLE)
            val today = Goal.todayWins(context, tag)
            v.setTextViewText(
                R.id.widget_goal_today,
                if (today >= target) local.getString(R.string.widget_goal_done, target) else local.getString(R.string.widget_goal_today, today.coerceAtMost(target), target),
            )
            val streak = Goal.streak(context, tag)
            v.setTextViewText(R.id.widget_goal_streak, if (streak >= 2) streak.toString() else "")
            v.setTextViewCompoundDrawablesRelative(R.id.widget_goal_streak, if (streak >= 2) R.drawable.mini_fire else 0, 0, 0, 0)
        } else {
            v.setViewVisibility(R.id.widget_goal_today_row, View.GONE)
        }
        return v
    }

    private data class Row(val root: Int, val icon: Int, val name: Int, val tier: Int, val rate: Int)

    private fun reward(context: Context, v: RemoteViews, id: Int, data: Alerts.Data?, local: Context) {
        val reward = data?.rewards?.firstOrNull()
        if (reward != null) {
            v.setTextViewText(R.id.widget_reward_name, reward.name)
            v.setTextViewText(R.id.widget_claim, local.getString(R.string.widget_claim))
            v.setOnClickPendingIntent(R.id.widget_claim, view(context, id * 10 + 8, reward.url))
        } else {
            v.setTextViewText(R.id.widget_reward_name, local.getString(R.string.widget_no_reward))
            v.setTextViewText(R.id.widget_claim, local.getString(R.string.widget_rewards_link))
            v.setOnClickPendingIntent(R.id.widget_claim, view(context, id * 10 + 8, "${Http.SITE}/rewards"))
        }
    }

    private fun header(context: Context, v: RemoteViews, id: Int, provider: Class<out AppWidgetProvider>, local: Context) {
        val at = Alerts.lastFetchedAt(context)
        v.setTextViewText(
            R.id.widget_updated,
            if (at > 0) local.getString(R.string.widget_updated, android.text.format.DateFormat.getTimeFormat(context).format(Date(at))) else "",
        )
        val refresh = PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, provider).setAction(ACTION_REFRESH).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.widget_refresh, refresh)
    }

    private fun background(context: Context, v: RemoteViews, s: Settings) {
        val res = when (look(context)) {
            LOOK_OBSIDIAN -> when {
                s.opacity <= 50 -> R.drawable.widget_background_obsidian_50
                s.opacity <= 80 -> R.drawable.widget_background_obsidian_80
                else -> R.drawable.widget_background_obsidian
            }
            LOOK_HOLO -> when {
                s.opacity <= 50 -> R.drawable.widget_background_holo_50
                s.opacity <= 80 -> R.drawable.widget_background_holo_80
                else -> R.drawable.widget_background_holo
            }
            else -> when {
                s.opacity <= 50 -> R.drawable.widget_background_50
                s.opacity <= 80 -> R.drawable.widget_background_80
                else -> R.drawable.widget_background
            }
        }
        v.setInt(R.id.widget_root, "setBackgroundResource", res)
    }

    /*
     * The widgets' look (1.47, Bubble Supporter): Classic for everyone, or
     * the two Supporter themes, Obsidian and Holo, for every widget at once.
     * Chosen in the app's Widgets section. A refund (or a phone without the
     * purchase) draws Classic again without forgetting the choice.
     */
    const val LOOK_CLASSIC = "classic"
    const val LOOK_OBSIDIAN = "obsidian"
    const val LOOK_HOLO = "holo"
    val LOOKS = listOf(LOOK_CLASSIC, LOOK_OBSIDIAN, LOOK_HOLO)

    /** The look chosen, whatever the purchase says (the picker's tick). */
    fun chosenLook(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LOOK, LOOK_CLASSIC)
            ?.takeIf { it in LOOKS } ?: LOOK_CLASSIC

    /** The look drawn: Supporter looks only for a supporter. */
    fun look(context: Context): String = chosenLook(context).takeIf { it == LOOK_CLASSIC || Supporter.active(context) } ?: LOOK_CLASSIC

    fun setLook(context: Context, look: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LOOK, look).apply()
    }

    private fun seasonLine(context: Context, data: Alerts.Data?, local: Context): String {
        val season = data?.season ?: return ""
        val end = runCatching { LocalDate.parse(season.endsOn ?: data.nextStartsOn ?: "") }.getOrNull() ?: return ""
        val locale = local.resources.configuration.locales[0] ?: Locale.getDefault()
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd")
        return local.getString(R.string.widget_season_ends, season.number, end.format(DateTimeFormatter.ofPattern(pattern, locale)))
    }

    private fun percent(rate: Double) = String.format(Locale.getDefault(), "%.1f%%", rate * 100)

    /** The player's card as a picture (2.0): the small drawing, or the whole one where there is room for its numbers. */
    private fun card(context: Context, id: Int): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_card)
        val tag = Account.tag(context)
        val d = if (tag.isEmpty()) null else Rating.last(context, tag)?.takeIf { it.ready }
        val wide = AppWidgetManager.getInstance(context)?.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val bitmap = runCatching {
            val view = PlayerCardView(AppLang.wrap(context), compact = wide < 190)
            view.still(d, if (d != null) Rating.finish(context, d) else CardFinish.rank(-1), picture(context, d?.art), cached(context, d?.rankIcon))
            view.faceUp = d != null && Rating.opened(context, tag)
            val w = 480
            val h = (w * PlayerCardView.H / PlayerCardView.W).toInt()
            view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }.getOrNull()
        if (bitmap != null) v.setImageViewBitmap(R.id.widget_card, bitmap)
        v.setContentDescription(R.id.widget_card, AppLang.wrap(context).getString(R.string.card_title))
        v.setOnClickPendingIntent(
            R.id.widget_root,
            if (tag.isEmpty()) openApp(context, id) else PendingIntent.getActivity(
                context,
                id * 10 + 4,
                Intent(context, PlayerCardActivity::class.java).putExtra("from", "widget").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        return v
    }

    /** The card widgets only, after it was opened or given another finish. Off the main thread. */
    fun updateCards(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, CardWidget::class.java))
        if (ids.isEmpty()) return
        val d = Rating.last(context, Account.tag(context))
        picture(context, d?.art)
        badge(context, d?.rankIcon)
        for (id in ids) draw(context, manager, id, Kind.CARD, null, null)
    }

    // ------------------------------------------------------------- intents

    private fun openApp(context: Context, id: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            id * 10,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun view(context: Context, code: Int, url: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            code,
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** A brawler tap: the bubble opens on Counters with that brawler (1.40). */
    private fun counters(context: Context, brawlerId: Int, code: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            code,
            Intent(context, MainActivity::class.java)
                .setAction(Shortcuts.ACTION_COUNTERS)
                .putExtra(Shortcuts.EXTRA_BRAWLER, brawlerId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    // -------------------------------------------------------------- images

    /** Downloads every picture the placed widgets need. Off the main thread. */
    fun prefetch(context: Context, alerts: Alerts.Data?, me: Me.Data?) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val urls = mutableSetOf<String>()
        val badges = mutableSetOf<String>()
        for ((cls, kind) in PROVIDERS) {
            for (id in manager.getAppWidgetIds(ComponentName(context, cls))) {
                val s = settings(context, id)
                when (kind) {
                    Kind.MEDIUM -> (alerts?.mode(s.mode)?.top?.firstOrNull() ?: alerts?.topPick)?.imageUrl?.let(urls::add)
                    Kind.LARGE -> (alerts?.mode(s.mode)?.top ?: alerts?.metaAll.orEmpty()).mapNotNullTo(urls) { it.imageUrl }
                    Kind.RANK -> me?.rankIcon?.let(badges::add)
                    Kind.FRIENDS -> Friends.ladder(context).mapNotNullTo(badges) { it.data.rankIcon }
                    Kind.SMALL -> Unit
                    Kind.TROPHIES -> Trophy.last(context)?.events.orEmpty().take(4).mapNotNullTo(urls) { (it.yours ?: it.best)?.icon }
                    Kind.GOAL -> me?.rankIcon?.let(badges::add)
                    Kind.CARD -> Rating.last(context, Account.tag(context))?.let {
                        picture(context, it.art)
                        it.rankIcon?.let(badges::add)
                    }
                }
            }
        }
        for (url in urls) download(context, url, round = true)
        for (url in badges) download(context, url, round = false)
    }

    /** A rank badge for the app screen (1.40): the widget's copy, else fetched and kept. Off the main thread. */
    fun badge(context: Context, url: String?): Bitmap? {
        if (url == null) return null
        download(context, url, round = false)
        return cached(context, url)
    }

    /** A large picture (1.45: the brawler behind a Season card), up to 520 px, kept beside the small ones. */
    fun picture(context: Context, url: String?): Bitmap? {
        if (url == null) return null
        val target = file(context, "big:$url")
        if (!target.exists()) {
            val bitmap = runCatching { Http.open(url).use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return null
            val out = fit(bitmap, 520)
            runCatching { target.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        return runCatching { if (target.exists()) BitmapFactory.decodeFile(target.path) else null }.getOrNull()
    }

    private fun file(context: Context, url: String): File {
        val dir = File(context.filesDir, IMAGES).apply { mkdirs() }
        // "v2:" since badges keep their shape (1.40): the stretched copies saved before are never read again.
        val hash = MessageDigest.getInstance("SHA-1").digest(("v2:" + url).toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.png")
    }

    private fun download(context: Context, url: String, round: Boolean) {
        val target = file(context, url)
        if (target.exists()) return
        val bitmap = runCatching { Http.open(url).use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return
        val out = if (round) rounded(bitmap) else fit(bitmap, 160)
        runCatching { target.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** A saved image, never a download (1.42: the bubble's face draws on the main thread). */
    fun cachedImage(context: Context, url: String?): Bitmap? = cached(context, url)

    private fun cached(context: Context, url: String?): Bitmap? = url?.let {
        runCatching {
            val f = file(context, it)
            if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        }.getOrNull()
    }

    private fun portrait(context: Context, v: RemoteViews, viewId: Int, url: String?, hideWhenMissing: Boolean = true) {
        val bitmap = cached(context, url)
        if (bitmap != null) {
            v.setImageViewBitmap(viewId, bitmap)
            v.setViewVisibility(viewId, View.VISIBLE)
        } else {
            v.setViewVisibility(viewId, if (hideWhenMissing) View.GONE else View.INVISIBLE)
        }
    }

    /** Scaled to fit a box, keeping its shape: rank badges are taller than they are wide. */
    private fun fit(source: Bitmap, box: Int): Bitmap {
        val scale = box.toFloat() / maxOf(source.width, source.height)
        if (scale >= 1f) return source
        return Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    private fun rounded(source: Bitmap): Bitmap {
        val size = 160
        val scaled = Bitmap.createScaledBitmap(source, size, size, true)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 32f, 32f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        return out
    }
}
