package net.brawlzone.bubble

import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below

/**
 * The squad's Player Cards at the top of Squad (2.0): the player and every
 * friend, best overall first. A tap opens a card; a friend's is set beside the
 * player's own there. Asked for one after the other, as they go out of date.
 */
internal object SquadCards {
    @Volatile var asking = false
}

internal fun MainActivity.paintSquadCards() {
    val box = findViewById<LinearLayout>(R.id.squad_cards) ?: return
    box.removeAllViews()
    val mine = Account.tag(this)
    val friends = Friends.tags(this)
    if (mine.isEmpty() || friends.isEmpty()) {
        box.visibility = View.GONE
        return
    }
    val tags = listOf(mine) + friends
    val cards = tags.mapNotNull { Rating.last(this, it) }.filter { it.ready }.sortedByDescending { it.overall }
    box.visibility = if (cards.isEmpty()) View.GONE else View.VISIBLE
    if (cards.isNotEmpty()) {
        box.addView(Ui.heading(this, R.drawable.ic_brawlers, getString(R.string.card_squad)))
        box.addView(
            Ui.strip(this, 10) {
                for (c in cards) addView(
                    PlayerCardView(this@paintSquadCards, compact = true).apply {
                        show(this@paintSquadCards, c, Rating.finish(this@paintSquadCards, c))
                        // The player's own stays face down here too until it has been opened.
                        faceUp = c.tag != mine || Rating.opened(this@paintSquadCards, mine)
                        layoutParams = LinearLayout.LayoutParams(Ui.px(this@paintSquadCards, 100), Ui.px(this@paintSquadCards, 147))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { PlayerCardActivity.open(this@paintSquadCards, c.tag, "squad") }
                    },
                )
            }.below(8),
        )
        gameType(box)
    }
    val stale = tags.filter { Rating.stale(this, it) }
    if (stale.isEmpty() || SquadCards.asking) return
    SquadCards.asking = true
    val app = applicationContext
    Thread {
        var got = false
        for (t in stale) if (runCatching { Rating.fetch(app, t) }.getOrNull() != null) got = true
        SquadCards.asking = false
        if (got) runOnUiThread { if (!isFinishing && !isDestroyed) paintSquadCards() }
    }.start()
}
