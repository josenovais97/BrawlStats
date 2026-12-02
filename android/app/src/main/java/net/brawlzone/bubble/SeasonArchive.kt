package net.brawlzone.bubble

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.text.NumberFormat

/**
 * Past seasons (1.47, Bubble Supporter; owner 2026-12-02): every Ranked
 * season finished since this phone got Bubble, at the foot of the Season
 * tab's Rank page. One row each: the peak badge, the season, its peak and
 * best brawler, the win rate and the record.
 *
 * The seasons are kept for everyone (Season.archived); only the list is a
 * Supporter's. Anyone else sees how many are waiting and the offer, so the
 * day they buy, the history is already there. Play build only: the site
 * build sells nothing.
 */
internal fun MainActivity.paintSeasonArchive() {
    val box = findViewById<LinearLayout>(R.id.season_archive) ?: return
    box.removeAllViews()
    val tag = Account.tag(this)
    if (tag.isEmpty() || !Ads.SOLD) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val seasons = Season.archived(this, tag)
    val locale = AppLang.locale(AppLang.current(this))
    box.addView(Ui.caption(this, getString(R.string.archive_caption)).below(18))
    val card = Ui.card(this, 12)
    if (!Supporter.active(this)) {
        card.addView(Ui.text(this, getString(R.string.archive_locked, seasons.size), 16f, Ui.GOLD, bold = true))
        card.addView(Ui.text(this, getString(R.string.archive_locked_body), 13.5f, Ui.MUTED))
        card.addView(
            Ui.button(this, "⭐ " + getString(R.string.archive_unlock)) {
                supporterOffer("season_archive", R.string.archive_caption, getString(R.string.archive_locked_body))
            },
        )
    } else if (seasons.isEmpty()) {
        card.addView(Ui.text(this, getString(R.string.archive_empty), 14f, Ui.MUTED))
    } else {
        val percent = NumberFormat.getPercentInstance(locale)
        val whole = NumberFormat.getIntegerInstance(locale)
        for ((i, s) in seasons.withIndex()) {
            if (i > 0) {
                card.addView(
                    View(this).apply {
                        setBackgroundColor(getColor(R.color.surface_2))
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this@paintSeasonArchive, 1))
                    },
                )
            }
            card.addView(
                Ui.row(this, 12).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    val badge = Ui.image(this@paintSeasonArchive, 44, 0)
                    badge.scaleType = ImageView.ScaleType.FIT_CENTER
                    addView(badge)
                    if (s.peakIcon != null) Ui.load(this@paintSeasonArchive, badge, s.peakIcon) else badge.visibility = View.INVISIBLE
                    addView(
                        Ui.column(this@paintSeasonArchive).apply {
                            addView(Ui.text(this@paintSeasonArchive, getString(R.string.season_n, s.number), 16f, bold = true, lines = 1))
                            val line = listOfNotNull(
                                s.peakName?.let { getString(R.string.archive_peak, it) },
                                s.best?.let { getString(R.string.archive_best, it) },
                            ).joinToString(" · ")
                            if (line.isNotEmpty()) addView(Ui.text(this@paintSeasonArchive, line, 12.5f, Ui.MUTED, lines = 2))
                        }.grow(),
                    )
                    addView(
                        Ui.column(this@paintSeasonArchive).apply {
                            gravity = Gravity.END
                            val rate = if (s.games > 0) percent.format(s.wins.toDouble() / s.games) else "–"
                            addView(Ui.text(this@paintSeasonArchive, rate, 17f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.END })
                            addView(
                                Ui.text(this@paintSeasonArchive, "${whole.format(s.wins)}–${whole.format(s.games - s.wins)}", 12.5f, Ui.MUTED, lines = 1)
                                    .apply { gravity = Gravity.END },
                            )
                        },
                    )
                },
            )
        }
    }
    box.addView(card.below(10))
    gameType(box)
}
