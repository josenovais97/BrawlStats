package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.grow
import kotlin.math.roundToInt

/**
 * Every Ranked map (2.5, MapGuide): who to pick, who to ban, the trios that
 * win and how the player does there, at the rank they choose. For everyone.
 */
class MapsActivity : AppCompatActivity() {

    companion object {
        private const val FROM = "from"
        private const val FACES = 5
        /** Maps drawn at once; the rest follow, a few a frame, so the page answers a finger from the start. */
        private const val AT_ONCE = 4
        private const val A_FRAME = 2

        private const val MAP = "map"
        /** Games with a brawler on a map before it can be one of the player's best there. */
        private const val ENOUGH = 3

        /** With [map], that map's card first and open. */
        fun open(context: Context, from: String, map: String? = null) = context.startActivity(Intent(context, MapsActivity::class.java).putExtra(FROM, from).putExtra(MAP, map))
    }

    private lateinit var page: Page
    private var rank = "mythic"
    private var mode: String? = null
    private var open: String? = null
    /** The map the page was opened for: it stands first. */
    private var lead: String? = null
    private var data: MapGuide.Data? = null
    private var failed = false
    /** Each map's card on the page, so a tap redraws only the ones that change. */
    private val cards = LinkedHashMap<String, android.view.ViewGroup>()
    private var painting = 0
    private var mine: Map<String, List<Tally.Battle>> = emptyMap()

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Skins.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rank = savedInstanceState?.getString("rank") ?: DraftReader.rank(this)
        mode = savedInstanceState?.getString("mode")
        lead = intent.getStringExtra(MAP)
        open = if (savedInstanceState == null) lead else savedInstanceState.getString("open")
        page = Page(this, getString(R.string.mapguide_title))
        if (savedInstanceState == null) Stats.event(this, "app_maps_open", mapOf("from" to (intent.getStringExtra(FROM) ?: "")))
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("rank", rank)
        outState.putString("mode", mode)
        outState.putString("open", open)
    }

    private fun load() {
        val app = applicationContext
        val asked = rank
        data = MapGuide.last(this, asked)
        failed = false
        paint()
        if (data != null && !MapGuide.stale(this, asked)) return
        Thread {
            val got = runCatching { MapGuide.fetch(app, asked) }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed || asked != rank) return@runOnUiThread
                // Nothing newer: what is on the page stays, and so does the place it is scrolled to.
                if (got != null && got === data) return@runOnUiThread
                data = got
                failed = got == null
                paint()
            }
        }.start()
    }

    private fun paint() {
        val box = page.content
        box.removeAllViews()
        cards.clear()
        val round = ++painting
        val d = data
        if (d == null) {
            if (failed) {
                box.addView(Ui.text(this, getString(R.string.mapguide_offline), 14f, Ui.MUTED))
                box.addView(Ui.button(this, Ui.retry(this), gold = false) { load() })
            } else box.addView(Ui.skeleton(this, listOf(44, 44, 120, 120, 120)))
            FeedView.gameType(this, box)
            return
        }
        box.addView(
            Ui.strip(this, 8) {
                for (slug in MapGuide.RANKS) d.ranks[slug]?.let { r ->
                    addView(Ui.chip(this@MapsActivity, r.name, slug == rank) {
                        if (slug != rank) {
                            rank = slug
                            Stats.event(this@MapsActivity, "app_maps_rank", mapOf("rank" to slug))
                            load()
                        }
                    })
                }
            }, gap(6),
        )
        box.addView(
            Ui.strip(this, 8) {
                addView(Ui.chip(this@MapsActivity, getString(R.string.battles_all), mode == null) { mode = null; paint() })
                for ((key, m) in d.modes) if (d.maps.any { it.mode == key }) addView(Ui.chip(this@MapsActivity, m.name, mode == key) { mode = key; paint() })
            }, gap(10),
        )
        if (Account.tag(this).isNotEmpty()) box.addView(PoolUi.link(this, "maps"), gap(12))
        mine = Tally.battles(this, Account.tag(this)).filter { it.mapKey != null }.groupBy { MapGuide.plain(it.mapKey!!) }
        FeedView.gameType(this, box)
        add(d, d.maps.filter { mode == null || it.mode == mode }.sortedByDescending { it.key == lead }, round, AT_ONCE)
    }

    /** The first [n] of [left] now, the others from the next frame on; stops when the page was painted again. */
    private fun add(d: MapGuide.Data, left: List<MapGuide.Entry>, round: Int, n: Int) {
        if (round != painting || isFinishing || isDestroyed) return
        for (m in left.take(n)) {
            val frame = FrameLayout(this)
            cards[m.key] = frame
            page.content.addView(frame, gap(12))
            fill(d, m)
        }
        if (left.size > n) page.content.post { add(d, left.drop(n), round, A_FRAME) }
    }

    private fun fill(d: MapGuide.Data, m: MapGuide.Entry) {
        val frame = cards[m.key] ?: return
        frame.removeAllViews()
        frame.addView(card(d, m, mine[MapGuide.plain(m.key)].orEmpty()))
        FeedView.gameType(this, frame)
    }

    private fun gap(dp: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.px(this@MapsActivity, dp) }

    private fun card(d: MapGuide.Data, m: MapGuide.Entry, games: List<Tally.Battle>): View = Ui.card(this, 12).apply {
        val on = m.key == open
        isClickable = true
        isFocusable = true
        setOnClickListener {
            val before = open
            open = if (on) null else m.key
            if (!on) Stats.event(this@MapsActivity, "app_maps_map", mapOf("map" to m.key))
            fill(d, m)
            if (before != null && before != m.key) d.map(before)?.let { fill(d, it) }
        }
        addView(
            Ui.row(this@MapsActivity, 12).apply {
                val art = Ui.image(this@MapsActivity, 52, 10)
                addView(art)
                Ui.load(this@MapsActivity, art, m.picture)
                addView(
                    Ui.column(this@MapsActivity, 2).apply {
                        addView(Ui.text(this@MapsActivity, m.name, 16.5f, bold = true, lines = 2))
                        val wins = games.count { it.win }
                        val here = if (games.isEmpty()) null else getString(R.string.mapguide_you, wins, games.size - wins)
                        addView(Ui.text(this@MapsActivity, listOfNotNull(d.modes[m.mode]?.name, here).joinToString(" · "), 13f, Ui.MUTED, lines = 1))
                    }.grow(),
                )
                val icon = Ui.image(this@MapsActivity, 28, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                addView(icon)
                Ui.load(this@MapsActivity, icon, d.modes[m.mode]?.icon)
            },
        )
        if (on) addView(Ui.caption(this@MapsActivity, getString(R.string.mapguide_picks)))
        addView(faces(d, m.picks.take(FACES).map { it.id to it.rate }, BattleUi.WIN))
        if (!on) return@apply
        if (m.picks.size > FACES) addView(faces(d, m.picks.drop(FACES).take(FACES).map { it.id to it.rate }, BattleUi.WIN))
        // 2.6: the player's own best brawlers on this map.
        val own = games.filter { it.bid > 0 }.groupBy { it.bid }.filter { it.value.size >= ENOUGH }
            .map { (id, list) -> Triple(id, list.count { it.win }.toDouble() / list.size, list.size) }
            .sortedWith(compareByDescending<Triple<Int, Double, Int>> { it.second }.thenByDescending { it.third })
        if (own.isNotEmpty()) {
            addView(Ui.caption(this@MapsActivity, getString(R.string.map_yours)))
            addView(faces(d, own.take(FACES).map { it.first to it.second }, Ui.GOLD))
        }
        if (m.bans.isNotEmpty()) {
            addView(Ui.caption(this@MapsActivity, getString(R.string.mapguide_bans)))
            addView(faces(d, m.bans.take(FACES), 0xFFFF8797.toInt()))
        }
        if (m.trios.isNotEmpty()) {
            addView(Ui.caption(this@MapsActivity, getString(R.string.mapguide_trios)))
            for (t in m.trios.take(3)) addView(
                Ui.row(this@MapsActivity, 8).apply {
                    for (id in t.ids) addView(face(d, id, 42))
                    addView(View(this@MapsActivity).grow())
                    addView(Ui.text(this@MapsActivity, BattleUi.percent(this@MapsActivity, t.rate), 15f, BattleUi.WIN, bold = true))
                },
            )
        }
        addView(Ui.button(this@MapsActivity, getString(R.string.mapguide_practise), gold = false) { OutdraftActivity.open(this@MapsActivity, "maps") })
    }

    private fun face(d: MapGuide.Data, id: Int, size: Int): ImageView = Ui.image(this, size, 10).apply {
        background = Ui.rounded(this@MapsActivity, getColor(R.color.surface_3), 10)
        contentDescription = d.brawlers[id]?.name
        Ui.load(this@MapsActivity, this, d.brawlers[id]?.icon)
    }

    /** Five to a row at the same width, however many there are. */
    private fun faces(d: MapGuide.Data, rows: List<Pair<Int, Double>>, color: Int): View = Ui.row(this, 6).apply {
        gravity = Gravity.TOP
        for ((id, rate) in rows) addView(
            Ui.column(this@MapsActivity, 3).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(face(d, id, 48))
                addView(Ui.text(this@MapsActivity, d.brawlers[id]?.name.orEmpty(), 11.5f, BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                addView(Ui.text(this@MapsActivity, "${(rate * 100).roundToInt()}%", 12.5f, color, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
            }.grow(),
        )
        repeat(FACES - rows.size) { addView(View(this@MapsActivity).grow()) }
    }
}
