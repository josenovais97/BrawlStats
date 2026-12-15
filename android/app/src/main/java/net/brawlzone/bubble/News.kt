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
    private const val WRITTEN_FOR = 68
    /** 2.1 changes nothing to tell about, so someone who skips 2.0 still reads its lines. */
    private const val STILL_FOR = 69

    /** The lines of this version: a picture, the words, and whether it is a Supporter's. */
    private fun lines(context: Context): List<Triple<Int, String, Boolean>> = listOf(
        Triple(R.drawable.ic_brawlers, context.getString(R.string.news_card), false),
        Triple(R.drawable.fk_battles, context.getString(R.string.news_panel), false),
        Triple(R.drawable.fk_map, context.getString(R.string.news_climb), false),
        Triple(R.drawable.fk_calendar, context.getString(R.string.news_calendar), false),
        Triple(R.drawable.fk_eyes, context.getString(R.string.news_met), false),
        Triple(R.mipmap.ic_launcher, context.getString(R.string.news_icons), false),
        Triple(R.drawable.fk_supporter, context.getString(R.string.sup_card), true),
        Triple(R.drawable.fk_design, context.getString(R.string.sup_skins), true),
    )

    fun maybeShow(activity: MainActivity) {
        val p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = BuildConfig.VERSION_CODE
        if (code !in WRITTEN_FOR..STILL_FOR || p.getInt(KEY_SEEN, 0) >= WRITTEN_FOR) return
        val info = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0) }.getOrNull() ?: return
        // A new install: nothing is new to them. Remembered, so it never shows later either.
        if (info.firstInstallTime == info.lastUpdateTime || Account.tag(activity).isEmpty()) {
            p.edit().putInt(KEY_SEEN, code).apply()
            return
        }
        if (Invite.toAsk(activity) != null) return
        p.edit().putInt(KEY_SEEN, code).apply()
        show(activity)
    }

    fun show(activity: MainActivity) {
        val sold = Ads.SOLD && !Supporter.active(activity)
        Stats.event(activity, "app_news", mapOf("supporter" to Supporter.active(activity)))
        lateinit var dialog: AlertDialog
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
        for ((icon, text, gold) in lines(activity)) content.addView(
            Ui.row(activity, 12).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.iconTile(activity, icon, 42, if (gold) 0xFF6B4A12.toInt() else activity.getColor(R.color.surface_3)))
                addView(Ui.text(activity, text, 14.5f, if (gold) 0xFFFFE6A8.toInt() else BattleUi.INK, bold = gold, lines = 3).grow())
            },
        )
        content.addView(
            Ui.text(activity, activity.getString(R.string.news_gold), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER },
        )
        if (sold) content.addView(
            Ui.button(activity, activity.getString(R.string.news_see_supporter), gold = false) {
                dialog.dismiss()
                SupporterActivity.open(activity, "news")
            }.below(2),
        )
        content.addView(
            Ui.button(activity, activity.getString(R.string.card_home_open), gold = true) {
                dialog.dismiss()
                PlayerCardActivity.open(activity, Account.tag(activity), "news")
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
