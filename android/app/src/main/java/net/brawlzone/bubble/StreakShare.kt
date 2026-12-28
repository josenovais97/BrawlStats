package net.brawlzone.bubble

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow

/**
 * The win streak on Home (1.48, owner 2026-12-09: "streak share card"): on
 * three Ranked wins in a row or more, a line with the run; a tap on it (a Share
 * button until 2.6) opens the site's story image of it (`/api/bubble/card?kind=streak`):
 * the number on a flame, the brawlers it was won with, the rank. Gone when
 * the run ends or cools off (Review.streak, 90 minutes), as the bubble's
 * fire does.
 */
internal fun MainActivity.paintHomeStreak() {
    val box = findViewById<LinearLayout>(R.id.home_streak)
    val run = (Review.streak(this) ?: StreakDemo.mine(this))?.takeIf { it.win && it.count >= 3 }
    box.removeAllViews()
    if (run == null) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    // The bubble's own colours: orange fire, blue-white from eight.
    val hot = run.count >= 8
    val accent = if (hot) 0xFF9BE8FF.toInt() else 0xFFFF9A3D.toInt()
    val card = Ui.row(this, 12).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(if (hot) 0x3359C8FF else 0x40FF6A2B, 0x10FFC53D),
        ).apply {
            cornerRadius = Ui.px(this@paintHomeStreak, 18).toFloat()
            setStroke(Ui.px(this@paintHomeStreak, 2), accent and 0x00FFFFFF or 0x88000000.toInt())
        }
        setPadding(Ui.px(this@paintHomeStreak, 14), Ui.px(this@paintHomeStreak, 9), Ui.px(this@paintHomeStreak, 14), Ui.px(this@paintHomeStreak, 9))
    }
    card.addView(
        Ui.icon(this, if (hot) R.drawable.fk_streak else R.drawable.fk_fire, 32),
    )
    card.addView(Ui.text(this, getString(R.string.streak_wins, run.count), 17f, accent, bold = true, lines = 2).grow())
    card.addView(Ui.icon(this, R.drawable.ic_share, 22))
    card.isClickable = true
    card.isFocusable = true
    card.contentDescription = getString(R.string.streak_wins, run.count) + ". " + getString(R.string.streak_share)
    card.setOnClickListener {
        Stats.event(this, "app_streak_share", mapOf("n" to run.count))
        Share.streak(this, run) { busy ->
            card.isEnabled = !busy
            card.alpha = if (busy) 0.6f else 1f
        }
    }
    box.addView(card)
    gameType(box)
}
