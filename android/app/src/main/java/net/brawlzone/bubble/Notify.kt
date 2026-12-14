package net.brawlzone.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * Free reward and Ranked season notifications (1.40).
 *
 * Two channels, so a player can keep one and mute the other in Android's own
 * settings. Both sit behind one switch on the app's screen.
 *
 * Quiet by construction: a reward is announced once, ever (ids are kept);
 * the first check after install only learns what already exists, so nobody
 * gets a burst of old rewards; and each season produces at most two
 * notifications, one when it starts and one two days before it ends.
 */
object Notify {

    private const val CH_REWARDS = "brawlzone-rewards"
    private const val CH_SEASON = "brawlzone-season"
    private const val CH_PROGRESS = "brawlzone-progress"
    private const val CH_GOAL = "brawlzone-goal"
    private const val CH_FRIENDS = "brawlzone-friends"
    private const val CH_PATCH = "brawlzone-patch"
    private const val CH_ONLINE = "brawlzone-online"
    private const val CH_WELCOME = "brawlzone-welcome"
    /** 1.43: where quiet hours and the daily limit send a notification, silent but still shown. */
    private const val CH_QUIET = "brawlzone-quiet"
    private const val KEY_PATCH_SEEN = "seen_patch"
    private const val KEY_PATCH_TAG = "seen_patch_tag"
    private const val KEY_PRESTIGE_SEEN = "seen_prestige"
    private const val KEY_PRESTIGE_DAY = "prestige_day"
    /** Trophies from the next prestige that make a heads-up worth sending. */
    private const val PRESTIGE_NEAR = 50

    private const val KEY_SEEN = "seen_rewards"
    private const val KEY_SEASON_START = "season_start_sent"
    private const val KEY_SEASON_END = "season_end_sent"
    private const val MAX_SEEN = 60

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun channels(context: Context) {
        val local = AppLang.wrap(context)
        val m = manager(context) ?: return
        m.createNotificationChannel(
            NotificationChannel(CH_REWARDS, local.getString(R.string.channel_rewards), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_SEASON, local.getString(R.string.channel_season), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, local.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_GOAL, local.getString(R.string.channel_goal), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_FRIENDS, local.getString(R.string.channel_friends), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_PATCH, local.getString(R.string.channel_patch), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_ONLINE, local.getString(R.string.channel_online), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_WELCOME, local.getString(R.string.channel_welcome), NotificationManager.IMPORTANCE_DEFAULT),
        )
        m.createNotificationChannel(
            NotificationChannel(CH_QUIET, local.getString(R.string.channel_quiet), NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** The Settings switch a channel answers to (1.43). */
    private fun kindOf(channel: String): NotifyPrefs.Kind = when (channel) {
        CH_REWARDS -> NotifyPrefs.Kind.REWARDS
        CH_SEASON -> NotifyPrefs.Kind.SEASON
        CH_PATCH -> NotifyPrefs.Kind.PATCH
        CH_FRIENDS, CH_ONLINE -> NotifyPrefs.Kind.FRIENDS
        else -> NotifyPrefs.Kind.PROGRESS
    }

    /**
     * Every notification goes out here (1.43): skipped when its kind is
     * switched off, moved to the silent channel inside quiet hours or past
     * the daily limit, otherwise posted as it is.
     */
    private fun deliver(context: Context, channel: String, id: Int, builder: Notification.Builder) {
        if (!NotifyPrefs.on(context, kindOf(channel))) return
        if (!NotifyPrefs.takeLoud(context)) builder.setChannelId(CH_QUIET)
        runCatching { manager(context)?.notify(id, builder.build()) }
        Stats.event(context, "app_notify", mapOf("kind" to kindOf(channel).name.lowercase()))
    }

    /** Rank-ups and the Sunday recap (1.40, Progress). Tapping opens Brawl Stars with the bubble. */
    fun postProgress(context: Context, id: Int, title: String, text: String) =
        post(context, CH_PROGRESS, id, title, text, Tabs.ACTION_OPEN_SEASON)

    /** The daily goal and streak (1.40, Goal). Tapping opens Brawl Stars with the bubble. */
    fun postGoal(context: Context, id: Int, title: String, text: String) =
        post(context, CH_GOAL, id, title, text, Tabs.ACTION_OPEN_HOME)

    /** Bubble Pass (1.43): a ring unlocked, or a new week. Tapping opens the pass. */
    fun postPass(context: Context, id: Int, title: String, text: String) =
        post(context, CH_PROGRESS, id, title, text, Pass.ACTION_OPEN)

    /** A friend's rank-up (1.40, Friends). Tapping opens the app, where the ladder is. */
    fun postFriend(context: Context, id: Int, title: String, text: String) =
        post(context, CH_FRIENDS, id, title, text, Tabs.ACTION_OPEN_SQUAD)

    /** A friend reacted to a post about the player (1.42, Feed); tapping opens the feed. */
    fun postReaction(context: Context, title: String, text: String) =
        post(context, CH_FRIENDS, 7360, title, text, Feed.ACTION_OPEN)

    /** The welcome week's tip of the day (1.42, Welcome); the tap does what the tip says. */
    fun postWelcome(context: Context, id: Int, title: String, text: String, action: String?) =
        post(context, CH_WELCOME, id, title, text, action)

    /** A friend started a Ranked session (1.42, Online): tapping starts the bubble and the game. */
    fun postOnline(context: Context, id: Int, title: String, text: String) =
        post(context, CH_ONLINE, id, title, text, Tabs.ACTION_OPEN_SQUAD)

    /** The end-of-session recap (1.44, SessionRecap): tapping opens Home, with today's games and the last one. */
    fun postRecap(context: Context, title: String, text: String) =
        post(context, CH_PROGRESS, 7600, title, text, Tabs.ACTION_OPEN_BATTLES)

    /** The daily challenge is waiting (2026-12-02, Daily); tapping opens Home, where its card is. */
    fun postDaily(context: Context, title: String, text: String) =
        post(context, CH_PROGRESS, 7720, title, text, Tabs.ACTION_OPEN_HOME)

    /** Monday's recap of last week (1.47, WeekRecap). */
    fun postWeekly(context: Context, title: String, text: String) =
        post(context, CH_PROGRESS, 7601, title, text, Tabs.ACTION_OPEN_HOME)

    /** A finished season's Wrapped (1.40, Season). Tapping makes the card and opens the share sheet. */
    /**
     * The season just ended: its Wrapped, with the player's own numbers in the
     * text since 1.41 ("1,002 games · 51% wins · best streak 12"), so the
     * notification itself is worth reading. Tapping shares the card.
     */
    fun postWrapped(context: Context, number: Int, games: Int = 0, wins: Int = 0, longest: Int = 0) {
        val local = AppLang.wrap(context)
        val text = if (games > 0) {
            local.getString(
                R.string.alert_wrapped_stats,
                java.text.NumberFormat.getIntegerInstance(AppLang.locale(AppLang.current(context))).format(games),
                (wins * 100 / games),
                longest,
            )
        } else {
            local.getString(R.string.alert_wrapped_text)
        }
        post(context, CH_SEASON, 7003, local.getString(R.string.alert_wrapped_title, number), text, Share.ACTION_WRAPPED)
    }

    /**
     * A brawler within 50 trophies of its next 1,000-trophy prestige (1.41):
     * once per brawler and prestige, at most one a day. Tapping opens the
     * panel on its Trophies tab, where today's maps say where to push.
     */
    fun prestige(context: Context, data: Trophy.Data?, post: Boolean) {
        data ?: return
        if (Account.tag(context).isEmpty()) return
        val close = data.prestige.filter { it.toNext in 1..PRESTIGE_NEAR }.minByOrNull { it.toNext } ?: return
        val key = "${close.brawlerId}:${close.trophies / 1000 + 1}"
        val prefs = Alerts.prefs(context)
        val seen = HashSet(prefs.getStringSet(KEY_PRESTIGE_SEEN, null) ?: emptySet())
        if (key in seen) return
        val today = LocalDate.now().toString()
        if (prefs.getString(KEY_PRESTIGE_DAY, null) == today) return
        prefs.edit()
            .putStringSet(KEY_PRESTIGE_SEEN, (seen + key).toList().takeLast(MAX_SEEN).toSet())
            .putString(KEY_PRESTIGE_DAY, today)
            .apply()
        if (!post) return
        val local = AppLang.wrap(context)
        post(
            context,
            CH_PROGRESS,
            7010,
            local.getString(R.string.prestige_title, close.name),
            local.getString(R.string.prestige_text, close.toNext),
            Shortcuts.ACTION_TROPHIES,
        )
    }

    /** 1.53: a giveaway skin a Supporter won (Prize). Opens Home, whose card has the link. */
    fun prize(context: Context, prize: String, id: Int) {
        val local = AppLang.wrap(context)
        post(context, CH_REWARDS, 7700 + id, local.getString(R.string.prize_note_title), local.getString(R.string.prize_note_text, prize), null)
    }

    private fun post(context: Context, channel: String, id: Int, title: String, text: String, action: String?) {
        if (manager(context)?.areNotificationsEnabled() != true) return
        channels(context)
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (action != null) intent.action = action
        val open = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_bubble_mono)
            .setColor(context.getColor(R.color.brand))
            .setContentTitle(Icons.plain(title))
            .setContentText(Icons.plain(text))
            .setStyle(Notification.BigTextStyle().bigText(Icons.plain(text)))
            .setContentIntent(open)
            .setAutoCancel(true)
        // 1.50: the title's emoji as a picture beside it.
        (Icons.first(title) ?: Icons.first(text))?.let { notification.setLargeIcon(Icons.bitmap(context, it)) }
        deliver(context, channel, id, notification)
    }

    /** New rewards since the last check, at most three at once. Runs off the main thread. */
    fun rewards(context: Context, rewards: List<Alerts.Reward>, post: Boolean) {
        val prefs = Alerts.prefs(context)
        val stored = prefs.getStringSet(KEY_SEEN, null)
        val ids = rewards.map { it.id }
        if (stored == null) {
            // First check on this install: learn what exists, announce nothing.
            prefs.edit().putStringSet(KEY_SEEN, ids.toSet()).apply()
            return
        }
        val seen = HashSet(stored)
        val fresh = rewards.filter { it.id !in seen }
        if (fresh.isEmpty()) return
        prefs.edit().putStringSet(KEY_SEEN, (seen + fresh.map { it.id }).toList().takeLast(MAX_SEEN).toSet()).apply()
        if (!post || manager(context)?.areNotificationsEnabled() != true) return
        for (reward in fresh.take(3)) postReward(context, reward)
    }

    /**
     * Balance changes to the player's mains (1.41), one notification for all
     * the new ones: "Mortis nerfed · Bo buffed". The first look and a new tag
     * only record what is already out: a change from last week is not news.
     * Tapping opens the first brawler's page on brawlzone.net.
     */
    fun patch(context: Context, changes: List<Patch.Change>, post: Boolean) {
        val prefs = Alerts.prefs(context)
        val tag = Account.tag(context)
        val stored = prefs.getStringSet(KEY_PATCH_SEEN, null)
        val ids = changes.map { it.id }
        if (stored == null || prefs.getString(KEY_PATCH_TAG, null) != tag) {
            prefs.edit().putStringSet(KEY_PATCH_SEEN, ids.toSet()).putString(KEY_PATCH_TAG, tag).apply()
            return
        }
        val seen = HashSet(stored)
        val fresh = changes.filter { it.id !in seen }
        if (fresh.isEmpty()) return
        prefs.edit().putStringSet(KEY_PATCH_SEEN, (seen + fresh.map { it.id }).toList().takeLast(MAX_SEEN).toSet()).apply()
        if (!post || manager(context)?.areNotificationsEnabled() != true) return
        channels(context)
        val local = AppLang.wrap(context)
        val lines = fresh.distinctBy { it.brawlerId to it.kind }.map { c ->
            when (c.kind) {
                "buff" -> local.getString(R.string.patch_buff, c.name)
                "nerf" -> local.getString(R.string.patch_nerf, c.name)
                else -> local.getString(R.string.patch_change, c.name)
            }
        }
        val open = PendingIntent.getActivity(
            context,
            KEY_PATCH_SEEN.hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse(fresh.first().url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = Notification.Builder(context, CH_PATCH)
            .setSmallIcon(R.drawable.ic_bubble_mono)
            .setColor(context.getColor(R.color.brand))
            .setContentTitle(local.getString(R.string.patch_title))
            .setContentText(lines.joinToString(" · "))
            .setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
        deliver(context, CH_PATCH, KEY_PATCH_SEEN.hashCode(), builder)
    }

    private fun postReward(context: Context, reward: Alerts.Reward) {
        channels(context)
        val local = AppLang.wrap(context)
        run {
            val open = PendingIntent.getActivity(
                context,
                reward.id.hashCode(),
                Intent(Intent.ACTION_VIEW, Uri.parse(reward.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val builder = Notification.Builder(context, CH_REWARDS)
                .setSmallIcon(R.drawable.ic_bubble_mono)
                .setColor(context.getColor(R.color.brand))
                .setContentTitle(Icons.plain(local.getString(R.string.alert_reward_title)))
                .setContentText(local.getString(R.string.alert_reward_text, reward.name))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setLargeIcon(Icons.bitmap(context, R.drawable.fk_gift))
            picture(reward.image)?.let { bitmap ->
                builder.setLargeIcon(bitmap)
                builder.setStyle(Notification.BigPictureStyle().bigPicture(bitmap).bigLargeIcon(null as Bitmap?))
            }
            deliver(context, CH_REWARDS, reward.id.hashCode(), builder)
        }
    }

    /**
     * "Season N just started" in its first two days, and "ends in two days"
     * (or "tomorrow", if the check missed the day before) near its end. Each
     * at most once per season number.
     */
    fun season(context: Context, data: Alerts.Data, post: Boolean) {
        val season = data.season ?: return
        val today = LocalDate.now(ZoneOffset.UTC)
        val prefs = Alerts.prefs(context)
        val start = runCatching { LocalDate.parse(season.startsOn) }.getOrNull()
        val end = runCatching { LocalDate.parse(season.endsOn ?: data.nextStartsOn ?: "") }.getOrNull()

        val startDue = start != null && !today.isBefore(start) &&
            ChronoUnit.DAYS.between(start, today) <= 2 &&
            prefs.getInt(KEY_SEASON_START, 0) != season.number
        val daysLeft = end?.let { ChronoUnit.DAYS.between(today, it) }
        val endDue = daysLeft != null && daysLeft in 1..2 &&
            prefs.getInt(KEY_SEASON_END, 0) != season.number

        if (!startDue && !endDue) return
        // Mark first: a season is announced once even if posting is off or fails.
        prefs.edit().apply {
            if (startDue) putInt(KEY_SEASON_START, season.number)
            if (endDue) putInt(KEY_SEASON_END, season.number)
        }.apply()
        if (!post || manager(context)?.areNotificationsEnabled() != true) return
        postSeason(context, season.number, startDue, daysLeft)
    }

    private fun postSeason(context: Context, number: Int, start: Boolean, daysLeft: Long?) {
        channels(context)
        val local = AppLang.wrap(context)

        // Tapping either one starts the bubble and opens Brawl Stars.
        val play = PendingIntent.getActivity(
            context,
            7001,
            Intent(context, MainActivity::class.java)
                .setAction(Tabs.ACTION_OPEN_SEASON)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val (title, text) = if (start) {
            local.getString(R.string.alert_season_start_title, number) to
                local.getString(R.string.alert_season_start_text)
        } else {
            local.getString(if (daysLeft == 1L) R.string.alert_season_end1_title else R.string.alert_season_end2_title) to
                local.getString(R.string.alert_season_end_text)
        }
        val notification = Notification.Builder(context, CH_SEASON)
            .setSmallIcon(R.drawable.ic_bubble_mono)
            .setColor(context.getColor(R.color.brand))
            .setContentTitle(Icons.plain(title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(play)
            .setAutoCancel(true)
            .setLargeIcon(Icons.bitmap(context, if (start) R.drawable.ic_ranked else R.drawable.fk_clock))
        deliver(context, CH_SEASON, if (start) 7001 else 7002, notification)
    }

    /**
     * The test build's "Send test notifications" (1.40, qa only): the newest
     * reward and both season notifications, posted now, through the same code
     * players get, without touching what has been announced. Off the main thread.
     */
    fun test(context: Context) {
        val data = Alerts.last(context) ?: runCatching { Alerts.parse(Http.text(Alerts.URL)) }.getOrNull()
        val reward = data?.rewards?.firstOrNull()
            ?: Alerts.Reward("test", "10x Gems", "${Http.SITE}/rewards", null)
        val number = data?.season?.number ?: 50
        postReward(context, reward.copy(id = "test-" + reward.id))
        postSeason(context, number + 1, start = true, daysLeft = null)
        postSeason(context, number, start = false, daysLeft = 2L)
        Progress.test(context)
        Goal.test(context)
        Friends.test(context)
        // 1.42: a few feed posts about the player, and what a friend's reaction looks like.
        Feed.sample(context)
        postReaction(context, AppLang.wrap(context).getString(R.string.feed_react_title, "Alex", "\uD83D\uDD25"), Feed.posts(context).firstOrNull()?.let { Feed.text(context, it).first } ?: "")
        postWrapped(context, number)
    }

    private fun picture(url: String?): Bitmap? = url?.let {
        runCatching { Http.open(it).use { stream -> BitmapFactory.decodeStream(stream) } }.getOrNull()
    }
}
