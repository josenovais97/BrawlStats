package net.brawlzone.bubble

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * What is new, once, on the first open after an update (1.53, owner
 * 2026-12-14: "users need to start looking more at what supporters get").
 *
 * Play's "What's new" text is read by almost nobody, and an update changes
 * nothing anyone can see on Home, so the new Supporter perks went unnoticed.
 * One sheet per version, only for players who updated (a new install has the
 * setup to go through first), only once they have a tag, and never on top
 * of an invite. The Supporter lines are in gold; anyone who is not one yet
 * has the way to the Supporter page under them.
 */
object News {
    private const val PREFS = "brawlzone-news"
    private const val KEY_SEEN = "seen_code"

    /** The versionCode the lines below were written for: a later version shows nothing until they are rewritten. */
    private const val WRITTEN_FOR = 75
    /** 2.6's versionCode: whoever comes from before it gets 2.6's lines under 2.7's. */
    private const val WHY_CAME = 74
    /** 2.5's versionCode: whoever comes from before it gets 2.5's lines under 2.6's. */
    private const val STRIP_CAME = 73
    /** 2.4's versionCode: whoever comes from before it gets 2.3's lines under 2.5's. */
    private const val READER_CAME = 72
    /** 2.2's versionCode: whoever comes from before it gets 2.2's lines under 2.3's. */
    private const val LINES_CAME = 70
    /** 2.1's versionCode: whoever comes from before it gets its lines too. */
    private const val LEVELS_CAME = 69

    /** The lines of this version: a picture, the words, and whether it is a Supporter's. [from] is the version last told about. */
    private fun lines(context: Context, from: Int): List<Triple<Int, String, Boolean>> {
        val older = from < LEVELS_CAME
        val before22 = from < LINES_CAME
        val before24 = from < READER_CAME
        val before25 = from < STRIP_CAME
        val before26 = from < WHY_CAME
        return listOfNotNull(
            // 2.7 (2026-12-29), each opening what it is about (GO): the stats bar, recording, the reader's restart and recap, Ranked-only cards.
            Triple(R.drawable.fk_podium, context.getString(R.string.news_bar), false),
            Triple(R.drawable.ic_ranked, context.getString(R.string.news_ranked), false),
            Triple(R.drawable.fk_eyes, context.getString(R.string.news_record), true),
            Triple(R.drawable.fk_draft, context.getString(R.string.news_recap), true),
            // 2.6 (2026-12-24): a reason under each pick, their own Ranked record, a word before they lock in, the reading light.
            Triple(R.drawable.fk_draft, context.getString(R.string.news_why), true).takeIf { before26 },
            Triple(R.drawable.fk_battles, context.getString(R.string.news_yours), true).takeIf { before26 },
            Triple(R.drawable.fk_aim, context.getString(R.string.news_check), true).takeIf { before26 },
            Triple(R.drawable.shortcut_bubble, context.getString(R.string.news_led), true).takeIf { before26 },
            // 2.6 (2026-12-28), for everyone: the page by page round.
            Triple(R.drawable.fk_map, context.getString(R.string.news_home), false).takeIf { before26 },
            Triple(R.drawable.fk_podium, context.getString(R.string.news_parts), false).takeIf { before26 },
            Triple(R.drawable.ic_brawlers, context.getString(R.string.news_yourmaps), false).takeIf { before26 },
            Triple(R.drawable.fk_club, context.getString(R.string.news_duo), false).takeIf { before26 },
            // 2.5 (2026-12-23): the reader works on every phone and shows its picks in the game; the map guide.
            Triple(R.drawable.pin_angry, context.getString(R.string.news_stuck), false).takeIf { before25 },
            Triple(R.drawable.fk_draft, context.getString(R.string.news_reader), true).takeIf { before25 },
            Triple(R.drawable.fk_target, context.getString(R.string.news_plan), true).takeIf { before25 },
            Triple(R.drawable.fk_map, context.getString(R.string.news_guide), false).takeIf { before25 },
            // 2.3 (2026-12-17).
            Triple(R.drawable.fk_up, context.getString(R.string.news_rankup), false).takeIf { before24 },
            Triple(R.drawable.fk_supporter, context.getString(R.string.rankup_gold), true).takeIf { before24 },
            Triple(R.drawable.fk_target, context.getString(R.string.news_sgoal), false).takeIf { before24 },
            Triple(R.drawable.shortcut_bubble, context.getString(R.string.news_bubble_only), false).takeIf { before24 },
            Triple(R.drawable.fk_nav_builds, context.getString(R.string.news_marks), false).takeIf { before24 },
            Triple(R.drawable.fk_podium, context.getString(R.string.news_weekly), false).takeIf { before22 },
            Triple(R.drawable.fk_draft, context.getString(R.string.news_redraft), false).takeIf { before22 },
            Triple(R.drawable.ic_brawlers, context.getString(R.string.news_levels), false).takeIf { older },
            Triple(R.drawable.fk_map, context.getString(R.string.news_maps), false).takeIf { before22 },
            Triple(R.drawable.fk_club, context.getString(R.string.news_club), false).takeIf { older },
            Triple(R.drawable.ic_ranked, context.getString(R.string.news_card_rank), false).takeIf { older },
            Triple(R.drawable.fk_frost, context.getString(R.string.news_winter), false).takeIf { older && Winter.season() },
            Triple(R.drawable.fk_supporter, context.getString(R.string.lvl_sup), true).takeIf { older },
        )
    }

    fun maybeShow(activity: MainActivity) {
        val p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = BuildConfig.VERSION_CODE
        if (code != WRITTEN_FOR || p.getInt(KEY_SEEN, 0) >= WRITTEN_FOR) return
        val info = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0) }.getOrNull() ?: return
        // A new install: nothing is new to them. Remembered, so it never shows later either.
        if (info.firstInstallTime == info.lastUpdateTime || Account.tag(activity).isEmpty()) {
            p.edit().putInt(KEY_SEEN, code).apply()
            return
        }
        if (Invite.toAsk(activity) != null) return
        val from = p.getInt(KEY_SEEN, 0)
        p.edit().putInt(KEY_SEEN, code).apply()
        show(activity, from)
    }

    private fun show(activity: MainActivity, from: Int) {
        val sold = Ads.SOLD && !Supporter.active(activity)
        Stats.event(activity, "app_news", mapOf("supporter" to Supporter.active(activity)))
        lateinit var dialog: AlertDialog
        val lines = lines(activity, from)
        val content = Ui.card(activity, 12)
        content.addView(
            Ui.row(activity, 12).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.icon(activity, R.drawable.fk_megaphone, 44))
                addView(
                    Ui.text(activity, activity.getString(R.string.news_title, BuildConfig.VERSION_NAME.substringBefore('-')), 21f, Ui.GOLD, bold = true, lines = 2).grow(),
                )
            },
        )
        // 2.7: a line of this version opens the thing it is about.
        val go = mapOf<String, () -> Unit>(
            activity.getString(R.string.news_bar) to { BarActivity.open(activity, "news") },
            activity.getString(R.string.news_ranked) to { Account.tag(activity).let { if (it.isNotEmpty()) PlayerCardActivity.open(activity, it, "news") } },
            activity.getString(R.string.news_record) to { ReaderActivity.open(activity, "news") },
            activity.getString(R.string.news_recap) to { ReaderActivity.open(activity, "news") },
        )
        for ((icon, text, gold) in lines) content.addView(
            Ui.row(activity, 12).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.iconTile(activity, icon, 42, if (gold) 0xFF6B4A12.toInt() else activity.getColor(R.color.surface_3)))
                addView(Ui.text(activity, text, 14.5f, if (gold) 0xFFFFE6A8.toInt() else BattleUi.INK, bold = gold, lines = 3).grow())
                go[text]?.let { open ->
                    addView(Ui.icon(activity, R.drawable.ic_next, 18, Ui.MUTED))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        dialog.dismiss()
                        open()
                    }
                }
            },
        )
        if (lines.any { it.third }) content.addView(
            Ui.text(activity, activity.getString(R.string.news_gold), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER },
        )
        if (sold) content.addView(
            Ui.button(activity, activity.getString(R.string.news_see_supporter), gold = false) {
                dialog.dismiss()
                SupporterActivity.open(activity, "news")
            }.below(2),
        )
        content.addView(
            Ui.button(activity, activity.getString(R.string.bar_title), gold = true) {
                dialog.dismiss()
                BarActivity.open(activity, "news")
            },
        )
        content.addView(
            Ui.button(activity, activity.getString(R.string.news_ok), gold = false) { dialog.dismiss() },
        )
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        FeedView.gameType(activity, content)
        dialog = AlertDialog.Builder(activity).setView(scroll).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
    }
}
