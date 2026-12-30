package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import kotlin.math.roundToInt
import net.brawlzone.bubble.Ui.grow

/**
 * The draft reader on Home (2.7), for players without it: the bar it puts on
 * the draft screen, with the real best picks of the map they played last.
 *
 * It is what most Supporters buy for, and in the two weeks to 2026-12-30 only
 * 19 of 245 phones opened its page: it was the sixth tile on Home. This takes
 * the place of the Supporter card, never shown beside it or beside [LostPick].
 */
internal object ReaderCard {
    private const val FROM = "reader_home"
    /** From this win rate on the bar calls a pick strong on the map (PickWhy). */
    private const val STRONG = 0.52

    fun paint(a: MainActivity, show: Boolean, away: () -> Unit): Boolean {
        val box = a.findViewById<LinearLayout>(R.id.home_reader) ?: return false
        val guide = if (show && DraftReader.supported()) MapGuide.last(a, DraftReader.rank(a)) else null
        val map = guide?.let { g ->
            Tally.battles(a, Account.tag(a)).filter { it.mapKey != null }.maxByOrNull { it.at }?.let { g.map(it.mapKey) }?.takeIf { it.picks.size >= 3 }
                ?: g.maps.firstOrNull { it.picks.size >= 3 }
        }
        box.removeAllViews()
        if (guide == null || map == null) {
            box.visibility = View.GONE
            return false
        }
        box.visibility = View.VISIBLE
        box.addView(
            Ui.card(a, 11).apply {
                background = Ui.rounded(a, 0xFF17404F.toInt(), 18, 2, Ui.GOLD)
                addView(Ui.heading(a, R.drawable.fk_draft, a.getString(R.string.reader_title)))
                addView(Ui.text(a, a.getString(R.string.reader_page_body), 14f, 0xFFDCE6FF.toInt()))
                addView(Ui.text(a, map.name, 13f, Ui.GOLD, bold = true, lines = 1))
                addView(bar(a, guide, map))
                addView(Ui.button(a, a.getString(R.string.reader_get)) { SupporterActivity.open(a, FROM) })
                addView(
                    Ui.text(a, a.getString(R.string.reader_not_now), 13f, Ui.MUTED, bold = true).apply {
                        gravity = Gravity.CENTER
                        minimumHeight = Ui.px(a, 40)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            box.visibility = View.GONE
                            away()
                        }
                    },
                )
            },
        )
        a.gameType(box)
        return true
    }

    /** The bar as the draft screen has it: the word, and the three best with their numbers. */
    private fun bar(a: MainActivity, guide: MapGuide.Data, map: MapGuide.Entry): View = Ui.row(a, 8).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.rounded(a, 0xFF101426.toInt(), 10)
        setPadding(Ui.px(a, 10), Ui.px(a, 8), Ui.px(a, 6), Ui.px(a, 8))
        for ((i, p) in map.picks.take(3).withIndex()) addView(
            Ui.row(a, 6).apply {
                gravity = Gravity.CENTER_VERTICAL
                contentDescription = guide.brawlers[p.id]?.name
                addView(
                    Ui.image(a, 40, 9).apply {
                        background = Ui.rounded(a, a.getColor(R.color.surface_3), 9, 2, if (i == 0) Ui.GOLD else Ui.OUTLINE)
                        Ui.load(a, this, guide.brawlers[p.id]?.icon)
                    },
                )
                addView(
                    Ui.column(a).apply {
                        addView(Ui.text(a, "${(p.rate * 100).roundToInt()}%", 16f, if (i == 0) Ui.GOLD else BattleUi.INK, bold = true, lines = 1))
                        if (i == 0 && p.rate >= STRONG) addView(Ui.text(a, a.getString(R.string.why_map), 11f, Ui.MUTED, lines = 2))
                    }.grow(),
                )
            }.grow(if (i == 0) 1.7f else 1f),
        )
    }
}

/**
 * One question after Google's sheet was closed without buying (2.7), once per
 * phone: 16 of the 28 who tapped Buy in the two weeks to 2026-12-30 closed it,
 * and nothing said why. Three answers to tap, counted anonymously (Stats).
 */
internal object WhyNot {
    private const val PREFS = "brawlzone-why-not"
    private const val KEY_ASKED = "asked"

    fun due(context: Context): Boolean = !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED, false)

    /** [unsure]: they do not know what it does, so the page shows them. */
    fun ask(a: SupporterActivity, from: String, unsure: () -> Unit) {
        a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ASKED, true).apply()
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        val card = Ui.card(a, 10)
        card.addView(Ui.text(a, a.getString(R.string.whynot_title), 19f, Ui.GOLD, bold = true))
        for ((key, label) in listOf("price" to R.string.whynot_price, "what" to R.string.whynot_what, "pay" to R.string.whynot_pay, "later" to R.string.whynot_later)) card.addView(
            Ui.button(a, a.getString(label), gold = false) {
                Stats.event(a, "app_why_not", mapOf("why" to key, "from" to from))
                dialog.dismiss()
                if (key == "what") unsure()
            },
        )
        FeedView.gameType(a, card)
        dialog = androidx.appcompat.app.AlertDialog.Builder(a).setView(card).create()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.show()
    }
}
