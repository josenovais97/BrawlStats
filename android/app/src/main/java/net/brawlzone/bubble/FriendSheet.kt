package net.brawlzone.bubble

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * Friends on fire, and a friend's card (1.48, owner 2026-12-09: "friends on
 * fire in Squad ... improve the friends ... like being able to see their
 * profile").
 *
 * The squad's lists put 🔥 and the run's length by a friend on three wins
 * or more in a row and 🧊 on two losses or more, the bubble's own streak
 * look, read from the games the phone already keeps for each friend
 * (Tally): nothing is sent to show it.
 *
 * A tap on a friend opens their card: name, rank, the streak or the week,
 * then a row of reactions while they are on a streak, and View profile,
 * Compare, Roast and Remove. A reaction goes on the squad feed's post for
 * that run (`streak.TAG.<first game>` or `tilt.…`): the same id the friend's
 * own phone gives it, so it reaches them as the feed's "Leo reacted 🔥"
 * notification, with no new server part.
 */
internal object FriendMarks {

    /** The squad's mark for a player: "🔥5", "🧊3" or "". */
    fun mark(context: Context, tag: String): String {
        val s = streak(context, tag) ?: return ""
        return (if (s.win) "🔥" else "🧊") + s.count
    }

    /** A run worth a mark: three wins or more, two losses or more (as the bubble's look). */
    fun streak(context: Context, tag: String): Review.Streak? =
        (Review.streak(context, tag, Review.FRIEND_FRESH_MS) ?: StreakDemo.friend(context, tag))
            ?.takeIf { (it.win && it.count >= 3) || (!it.win && it.count >= 2) }

    /** The feed post a reaction on this run goes to (Feed's id for it). */
    fun postId(tag: String, s: Review.Streak): String = (if (s.win) "streak" else "tilt") + "." + tag + "." + (s.since / 1000)
}

internal fun MainActivity.friendSheet(row: Friends.Row) {
    val friend = row.data
    val tag = friend.tag
    val app = applicationContext
    Stats.event(this, "app_friend_sheet", emptyMap())
    val streak = FriendMarks.streak(this, tag)
    val fmt = java.text.NumberFormat.getIntegerInstance(AppLang.locale(AppLang.current(this)))
    lateinit var dialog: AlertDialog

    val content = Ui.column(this, 0).apply {
        setBackgroundResource(R.drawable.card_surface)
        setPadding(Ui.px(this@friendSheet, 18), Ui.px(this@friendSheet, 18), Ui.px(this@friendSheet, 18), Ui.px(this@friendSheet, 10))
    }

    // Who: the rank badge, the name (gold for a Supporter), rank and elo.
    val head = Ui.row(this, 12)
    // 2.0: their Player Card where the rank badge stood, once the phone has it.
    val card = Rating.last(this, tag)?.takeIf { it.ready }
    if (card != null) head.addView(
        PlayerCardView(this, compact = true).apply {
            show(this@friendSheet, card)
            layoutParams = LinearLayout.LayoutParams(Ui.px(this@friendSheet, 74), Ui.px(this@friendSheet, 109))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                PlayerCardActivity.open(this@friendSheet, tag, "friend")
            }
        },
    ) else {
        val badge = Ui.image(this, 52, 0)
        head.addView(badge)
        Ui.load(this, badge, friend.rankIcon)
    }
    val who = Ui.column(this, 2)
    who.addView(
        Ui.text(this, friend.name, 19f, bold = true, lines = 1).apply {
            if (friend.supporter) {
                setTextColor(Supporter.GOLD)
                text = Supporter.goldName(friend.name, true)
            }
        },
    )
    val rankLine = listOfNotNull(friend.rank, friend.elo?.let { "${fmt.format(it)} elo" }).joinToString(" · ")
    if (rankLine.isNotEmpty()) who.addView(Ui.text(this, rankLine, 13.5f, Ui.MUTED, lines = 1))
    head.addView(who.grow())
    content.addView(head)

    // The streak, playing now, or the week.
    val playing = Online.playingNow(this, tag)
    val status = when {
        streak != null && streak.win -> "🔥 " + getString(R.string.streak_wins, streak.count)
        streak != null -> "🧊 " + getString(R.string.streak_losses, streak.count)
        playing -> getString(R.string.online_now)
        row.weekWins + row.weekLosses > 0 -> getString(R.string.friends_week, row.weekWins, row.weekLosses)
        else -> null
    }
    if (status != null) {
        val color = when {
            streak != null && streak.win -> 0xFFFF9A3D.toInt()
            streak != null -> 0xFF9BE8FF.toInt()
            playing -> Ui.VICTORY
            else -> Ui.MUTED
        }
        content.addView(
            Ui.text(this, status, 15f, color, bold = true).apply {
                background = Ui.rounded(this@friendSheet, color and 0x00FFFFFF or 0x1F000000, 12, 0)
                setPadding(Ui.px(this@friendSheet, 12), Ui.px(this@friendSheet, 8), Ui.px(this@friendSheet, 12), Ui.px(this@friendSheet, 9))
            }.below(14),
        )
    }

    // 2.6: the games on the same team, and how they went.
    val together = Battles.of(this, Account.tag(this)).filter { g -> g.win != null && g.mine.any { !it.you && it.tag == tag } }
    if (together.size >= 2) content.addView(
        Ui.row(this, 9).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.icon(this@friendSheet, R.drawable.fk_club, 26))
            addView(Ui.text(this@friendSheet, getString(R.string.mates_line, together.size, together.count { it.win == true }), 14f, bold = true, lines = 2).grow())
        }.below(12),
    )

    // A reaction on the run, while it lasts.
    if (streak != null) {
        val id = FriendMarks.postId(tag, streak)
        // The test build's made-up runs (StreakDemo) never reach a real friend.
        val real = Review.streak(this, tag, Review.FRIEND_FRESH_MS) != null
        val mine = Feed.reactions(this, id).firstOrNull { it.tag == Account.tag(this) }?.r
        content.addView(
            Ui.text(this, getString(if (streak.win) R.string.friend_cheer_win else R.string.friend_cheer_loss), 13f, Ui.MUTED, bold = true).below(14),
        )
        val bar = Ui.row(this, 6).below(6) as LinearLayout
        val choices = Feed.REACTIONS + if (Supporter.active(this)) Feed.SUPPORTER_REACTIONS else emptyList()
        for ((key, _) in choices) {
            bar.addView(
                android.widget.ImageView(this).apply {
                    setImageResource(Icons.reaction(key))
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    val inset = Ui.px(this@friendSheet, 7)
                    setPadding(inset, inset, inset, inset)
                    background = Ui.rounded(this@friendSheet, if (key == mine) 0x55FFC53D else getColor(R.color.surface_2), 12, if (key == mine) 2 else 0, Ui.GOLD)
                    isClickable = true
                    isFocusable = true
                    contentDescription = key
                    setOnClickListener {
                        Feed.reactLocal(app, id, key)
                        Stats.event(app, "app_friend_cheer", mapOf("r" to key, "win" to streak.win))
                        if (real) Thread { Feed.send(app, id, key) }.start()
                        Toast.makeText(this@friendSheet, Icons.plain(getString(R.string.friend_sent, Feed.glyph(key), friend.name)).replaceFirstChar { it.uppercase() }, Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                    }
                },
                LinearLayout.LayoutParams(0, Ui.px(this@friendSheet, 46), 1f),
            )
        }
        content.addView(bar)
    }

    // What to do with them.
    fun action(label: String, gold: Boolean = false, onTap: () -> Unit) = content.addView(
        Ui.button(this, label, gold) {
            dialog.dismiss()
            onTap()
        }.below(10),
    )
    action(getString(R.string.card_title), gold = true) { PlayerCardActivity.open(this, tag, "friend") }
    action(getString(R.string.friend_profile)) {
        Stats.event(app, "app_friend_profile", emptyMap())
        webTabs.openProfile(tag)
    }
    action(getString(R.string.friend_compare)) {
        Stats.event(app, "app_friend_compare", emptyMap())
        SquadTable.against = tag
        paintSquadTable()
        reveal(R.id.squad_versus)
    }
    action(getString(R.string.friend_roast)) { Roast.show(this, tag) }
    content.addView(
        Ui.text(this, getString(R.string.friends_remove), 14f, Ui.LOSS, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.px(this@friendSheet, 14), 0, Ui.px(this@friendSheet, 6))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                confirmRemoveFriend(friend)
            }
        },
    )

    gameType(content)
    dialog = AlertDialog.Builder(this).setView(content).create()
    dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    dialog.show()
}

/** "Remove Leo?", as the long press on a friend always asked. */
internal fun MainActivity.confirmRemoveFriend(friend: Me.Data) {
    val app = applicationContext
    AlertDialog.Builder(this)
        .setMessage(getString(R.string.friends_remove_confirm, friend.name))
        .setPositiveButton(R.string.friends_remove) { _, _ ->
            Friends.remove(this, friend.tag)
            paintFriends()
            Thread { Widgets.updateAll(app) }.start()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/**
 * The test build's look at the streak parts without playing for them (the
 * "send test notifications" button): for ten minutes Home shows a five-win
 * card and friends take turns on 🔥4 and 🧊3. Never in a release build.
 */
internal object StreakDemo {
    private const val DEMO_MS = 10 * 60 * 1000L
    private var until = 0L

    fun start() {
        if (BuildConfig.BUILD_TYPE == "qa") until = System.currentTimeMillis() + DEMO_MS
    }

    private fun on() = BuildConfig.BUILD_TYPE == "qa" && System.currentTimeMillis() < until

    /** The player's own made-up run: five wins with the brawlers of their newest games. */
    fun mine(context: Context): Review.Streak? {
        if (!on()) return null
        val now = System.currentTimeMillis()
        val bids = Tally.battles(context, Account.tag(context)).sortedByDescending { it.at }.map { it.bid }.filter { it > 0 }.take(5).reversed()
        return Review.Streak(true, 5, now, now - 40 * 60 * 1000L, bids)
    }

    /** Friends in turn: the first on 🔥4, the second on 🧊3, and so on. */
    fun friend(context: Context, tag: String): Review.Streak? {
        if (!on()) return null
        val i = Friends.tags(context).indexOf(tag)
        if (i < 0) return null
        val now = System.currentTimeMillis()
        return if (i % 2 == 0) Review.Streak(true, 4, now, now - 30 * 60 * 1000L) else Review.Streak(false, 3, now, now - 20 * 60 * 1000L)
    }
}
