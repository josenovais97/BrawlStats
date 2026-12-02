package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.grow

/**
 * The first days' checklist on Home (1.47, owner 2026-12-02): three small
 * things for a new install, each one tap away: use the bubble in a match,
 * pick a daily win goal, share the rank card. All three unlock the Rookie
 * ring, which nothing else gives. Shown for the first week after install,
 * until the ring is claimed or the card is hidden.
 */
object Start {
    private const val PREFS = "brawlzone-start"
    private const val KEY_SHARED = "shared"
    private const val KEY_DONE = "done"
    private const val KEY_HIDDEN = "hidden"
    private const val SHOW_DAYS = 7L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Any share card sent (Share.send). */
    fun noteShared(context: Context) = prefs(context).edit().putBoolean(KEY_SHARED, true).apply()

    fun bubbleDone(context: Context) = Welcome.wasBubbleUsed(context)
    fun goalDone(context: Context) = Goal.chosen(context)
    fun shareDone(context: Context) = prefs(context).getBoolean(KEY_SHARED, false)

    fun claimed(context: Context) = prefs(context).getBoolean(KEY_DONE, false)

    fun visible(context: Context): Boolean {
        val p = prefs(context)
        if (p.getBoolean(KEY_DONE, false) || p.getBoolean(KEY_HIDDEN, false)) return false
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }.getOrDefault(0L)
        return System.currentTimeMillis() - installed < SHOW_DAYS * 24 * 60 * 60 * 1000
    }

    fun hide(context: Context) = prefs(context).edit().putBoolean(KEY_HIDDEN, true).apply()

    /** All three done: the Rookie ring is the player's, and on the bubble. */
    fun claim(context: Context) {
        prefs(context).edit().putBoolean(KEY_DONE, true).apply()
        Pass.grant(context, Rings.ROOKIE.id)
        BubbleLook.setRing(context, Rings.ROOKIE.id)
        Stats.event(context, "app_start_done")
    }
}

/** The checklist card (Start), at the top of Home. */
internal fun MainActivity.paintStart() {
    val box = findViewById<LinearLayout>(R.id.home_start) ?: return
    box.removeAllViews()
    if (!Start.visible(this)) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val tasks = listOf(
        Triple(getString(R.string.start_bubble), Start.bubbleDone(this)) { findViewById<View>(R.id.start).performClick() },
        Triple(getString(R.string.start_goal), Start.goalDone(this)) {
            selectTab(Tabs.SEASON)
            findViewById<View>(R.id.season_goal_row).performClick()
        },
        Triple(getString(R.string.start_share), Start.shareDone(this)) { Share.rank(this) },
    )
    val done = tasks.count { it.second }
    val card = Ui.card(this, 10)
    card.addView(
        Ui.row(this, 12).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Rings.preview(this@paintStart, Rings.ROOKIE, Ui.px(this@paintStart, 40), spin = true))
            addView(
                Ui.column(this@paintStart).apply {
                    addView(Ui.text(this@paintStart, getString(R.string.start_title), 16f, bold = true, lines = 1))
                    addView(Ui.text(this@paintStart, getString(R.string.start_reward), 12.5f, Ui.MUTED, lines = 2))
                }.grow(),
            )
            addView(Ui.text(this@paintStart, "$done/3", 16f, Ui.GOLD, bold = true))
        },
    )
    for ((label, ok, go) in tasks) {
        card.addView(
            Ui.row(this, 10).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Ui.px(this@paintStart, 40)
                addView(Ui.text(this@paintStart, if (ok) "✅" else "⬜", 16f))
                addView(Ui.text(this@paintStart, label, 14f, if (ok) Ui.MUTED else 0xFFEEF1FA.toInt(), bold = !ok, lines = 2).grow())
                if (!ok) {
                    addView(Ui.text(this@paintStart, "›", 20f, Ui.GOLD, bold = true))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { go() }
                }
            },
        )
    }
    if (done == 3) {
        card.addView(
            Ui.button(this, getString(R.string.start_claim)) {
                Start.claim(this)
                android.widget.Toast.makeText(this, getString(R.string.start_claimed), android.widget.Toast.LENGTH_LONG).show()
                paintHome()
            },
        )
    } else {
        card.addView(
            Ui.text(this, getString(R.string.start_hide), 12.5f, Ui.MUTED).apply {
                gravity = Gravity.END
                setPadding(0, Ui.px(this@paintStart, 4), 0, 0)
                setOnClickListener {
                    Start.hide(this@paintStart)
                    paintHome()
                }
            },
        )
    }
    box.addView(card)
}
