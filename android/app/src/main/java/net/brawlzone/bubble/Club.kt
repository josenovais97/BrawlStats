package net.brawlzone.bubble

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject

/**
 * The player's whole club by elo, in Squad (2.1, owner 2026-12-16: "yes
 * please, but give players an option to hide them"). Nobody to add: the site
 * reads the club from the player's tag (`/api/bubble/club`, the panel's club
 * ranking) and leaves out anyone who asked not to be shown. Friends are few
 * on most phones, and this is there from the first open.
 *
 * Hide puts it away for good; Settings, Account has the switch to bring it back.
 */
internal object Club {
    data class Member(val key: String, val name: String, val elo: Int?, val rank: String?, val icon: String?)
    data class Data(val name: String, val members: List<Member>, val you: String?)

    private const val PREFS = "brawlzone-club"
    private const val KEY_HIDDEN = "hidden"
    private const val FRESH_MS = 3 * 60 * 60 * 1000L
    /** The rows shown before "Show all". */
    const val TOP = 5

    var all = false
    @Volatile var asking = false

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hidden(context: Context): Boolean = prefs(context).getBoolean(KEY_HIDDEN, false)

    fun hide(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDDEN, on).apply()
        Stats.event(context, "app_club_hide", mapOf("on" to on))
    }

    /** The last answer for this tag; null before one, and for a player without a club. */
    fun last(context: Context, tag: String): Data? = prefs(context).getString("c_$tag", null)?.let { runCatching { parse(it) }.getOrNull() }

    fun stale(context: Context, tag: String): Boolean = System.currentTimeMillis() - prefs(context).getLong("at_$tag", 0L) > FRESH_MS

    /** Off the main thread. True when the site answered. */
    fun fetch(context: Context, tag: String): Boolean {
        val body = Http.get("${Http.SITE}/api/bubble/club?tag=$tag").takeIf { it.code == 200 }?.body ?: return false
        if (runCatching { JSONObject(body) }.isFailure) return false
        prefs(context).edit().putString("c_$tag", body).putLong("at_$tag", System.currentTimeMillis()).apply()
        return true
    }

    fun parse(body: String): Data? {
        val c = JSONObject(body).optJSONObject("club") ?: return null
        val a = c.optJSONArray("members") ?: return null
        fun text(o: JSONObject, key: String) = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
        val members = (0 until a.length()).mapNotNull { i ->
            val m = a.optJSONObject(i) ?: return@mapNotNull null
            Member(m.optString("key"), m.optString("name"), if (m.isNull("elo")) null else m.optInt("elo").takeIf { it > 0 }, text(m, "rank"), text(m, "rankIcon")?.takeIf { it.startsWith("https://") })
        }
        return Data(c.optString("name"), members, text(c, "you"))
    }

    /** The rows to show: the first ones, and the player's own below them when it is further down. */
    fun rows(d: Data, all: Boolean): List<Pair<Int, Member>> {
        val ranked = d.members.mapIndexed { i, m -> i + 1 to m }
        if (all || ranked.size <= TOP + 1) return ranked
        val top = ranked.take(TOP)
        val you = ranked.firstOrNull { it.second.key == d.you }
        return if (you == null || you in top) top else top + you
    }
}

internal fun MainActivity.paintClub(tag: String) {
    val box = findViewById<LinearLayout>(R.id.squad_club) ?: return
    if (tag.isEmpty() || Club.hidden(this)) {
        box.removeAllViews()
        box.tag = null
        box.visibility = View.GONE
        return
    }
    if (Club.stale(this, tag) && !Club.asking) {
        Club.asking = true
        val app = applicationContext
        Thread {
            val got = runCatching { Club.fetch(app, tag) }.getOrDefault(false)
            Club.asking = false
            if (got) runOnUiThread { if (!isFinishing && !isDestroyed) paintClub(Account.tag(this)) }
        }.start()
    }
    val data = Club.last(this, tag)?.takeIf { it.members.size > 1 }
    if (data == null) {
        box.removeAllViews()
        box.tag = null
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    // Squad repaints with every answer of the site: the same card stays, so a tap on it is never lost.
    val shows = Triple(tag, data, Club.all)
    if (box.tag == shows) return
    box.tag = shows
    box.removeAllViews()
    val place = data.members.indexOfFirst { it.key == data.you } + 1
    box.addView(
        Ui.card(this, 0).apply {
            val side = Ui.px(this@paintClub, 12)
            setPadding(side, side, side, Ui.px(this@paintClub, 8))
            addView(
                Ui.row(this@paintClub, 10).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(Ui.iconTile(this@paintClub, R.drawable.fk_club, 44, 0xFF2F4FB8.toInt()))
                    addView(
                        Ui.column(this@paintClub, 1).apply {
                            addView(Ui.text(this@paintClub, data.name, 18f, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                            val line = listOfNotNull(getString(R.string.club_title), if (place > 0) "$place/${data.members.size}" else null).joinToString(" · ")
                            addView(Ui.text(this@paintClub, line, 12.5f, Ui.MUTED, lines = 1))
                        }.grow(),
                    )
                    addView(
                        Ui.text(this@paintClub, getString(R.string.club_hide), 13.5f, Ui.MUTED, bold = true, lines = 1).apply {
                            gravity = Gravity.CENTER
                            minHeight = Ui.px(this@paintClub, 44)
                            setPadding(Ui.px(this@paintClub, 10), 0, Ui.px(this@paintClub, 4), 0)
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                Club.hide(this@paintClub, true)
                                Toast.makeText(this@paintClub, R.string.club_hidden, Toast.LENGTH_LONG).show()
                                paintClub(tag)
                            }
                        },
                    )
                },
            )
            val best = data.members.maxOf { it.elo ?: 0 }.coerceAtLeast(1)
            var before = 0
            for ((n, m) in Club.rows(data, Club.all)) {
                // A gap in the places: the player further down the list.
                addView(clubRow(n, m, m.key == data.you, best).apply { if (n > before + 1) below(10) else below(6) })
                before = n
            }
            if (data.members.size > Club.TOP + 1) addView(
                Ui.text(
                    this@paintClub, if (Club.all) getString(R.string.club_less) else getString(R.string.show_all, data.members.size), 14f, Ui.GOLD, bold = true, lines = 1,
                ).apply {
                    gravity = Gravity.CENTER
                    minHeight = Ui.px(this@paintClub, 44)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        Club.all = !Club.all
                        Stats.event(this@paintClub, "app_club_all", mapOf("on" to Club.all))
                        paintClub(tag)
                    }
                },
            )
        },
    )
    gameType(box)
    Stats.once(this, "app_club_shown", mapOf("members" to data.members.size))
}

/** The medals of the first three places. */
private val MEDALS = intArrayOf(0xFFFFC53D.toInt(), 0xFFC9D4E8.toInt(), 0xFFD98B4E.toInt())

private fun MainActivity.clubRow(place: Int, m: Club.Member, you: Boolean, best: Int): View = Ui.row(this, 10).apply {
    gravity = Gravity.CENTER_VERTICAL
    background = Ui.rounded(this@clubRow, getColor(if (you) R.color.surface_3 else R.color.surface_2), 13, if (you) 2 else 0, Ui.GOLD)
    setPadding(Ui.px(this@clubRow, 9), Ui.px(this@clubRow, 7), Ui.px(this@clubRow, 12), Ui.px(this@clubRow, 7))
    addView(
        Ui.text(this@clubRow, place.toString(), 15f, MEDALS.getOrNull(place - 1) ?: Ui.MUTED, bold = true, lines = 1).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(Ui.px(this@clubRow, 24), LinearLayout.LayoutParams.WRAP_CONTENT)
        },
    )
    val badge = Ui.image(this@clubRow, 34, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    addView(badge)
    if (m.elo != null) Ui.load(this@clubRow, badge, m.icon)
    addView(
        Ui.column(this@clubRow, 4).apply {
            addView(Ui.text(this@clubRow, if (you) "${m.name} · ${getString(R.string.you)}" else m.name, 14.5f, if (you) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
            addView(Ui.bar(this@clubRow, (m.elo ?: 0).toDouble() / best, if (you) Ui.GOLD else Ui.OTHER, 5))
        }.grow(),
    )
    addView(Ui.text(this@clubRow, m.elo?.let { BattleUi.whole(this@clubRow, it) } ?: "–", 15.5f, if (m.elo == null) Ui.MUTED else BattleUi.INK, bold = true, lines = 1))
}
