package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.grow

/**
 * "Map check" (2.5, MapPool): the Ranked maps the player is ready for, the
 * ones they are not, and who to learn next. Everyone sees every map and the
 * first brawler to learn; a Supporter sees the whole plan.
 */
class PoolActivity : AppCompatActivity() {

    companion object {
        private const val FROM = "from"
        /** Opens a brawler's build in the app (HomeActivity). */
        const val ACTION_BUILD = "net.brawlzone.bubble.OPEN_BUILD"
        const val BRAWLER = "brawler"
        fun open(context: Context, from: String) = context.startActivity(Intent(context, PoolActivity::class.java).putExtra(FROM, from))
    }

    private class Model(val read: MapPool.Read, val guide: MapGuide.Data, val meta: Battles.Meta)

    private lateinit var page: Page
    private var model: Model? = null
    private var reading = true
    private var active = false

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Skins.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, getString(R.string.pool_title))
        active = Supporter.active(this)
        paint()
        load()
    }

    override fun onResume() {
        super.onResume()
        // Back from the Supporter page.
        if (Supporter.active(this) != active) {
            active = Supporter.active(this)
            paint()
        }
    }

    private fun load() {
        val app = applicationContext
        val rank = DraftReader.rank(this)
        reading = Account.tag(this).isNotEmpty()
        paint()
        if (!reading) return
        Thread {
            fun tell(last: Boolean) {
                val m = PoolUi.read(app, rank)?.let { (read, guide) -> Model(read, guide, Battles.meta(app)) }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    model = m
                    reading = !last
                    paint()
                    if (last && m != null) Stats.event(this, "app_pool", mapOf("from" to (intent.getStringExtra(FROM) ?: ""), "ready" to m.read.ready, "supporter" to active))
                }
            }
            tell(false)
            runCatching { MapGuide.fresh(app, rank) }
            runCatching { Owned.refresh(app) }
            runCatching { Battles.fetch(app) }
            tell(true)
        }.start()
    }

    private fun gap(dp: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.px(this@PoolActivity, dp) }

    private fun paint() {
        val box = page.content
        box.removeAllViews()
        val m = model
        when {
            m != null -> pool(box, m)
            reading -> box.addView(Ui.skeleton(this, listOf(130, 170, 64, 64, 64)), gap(8))
            Account.tag(this).isEmpty() -> {
                box.addView(Ui.text(this, getString(R.string.pool_tag), 15f), gap(12))
                box.addView(Ui.button(this, getString(R.string.stuck_tag_go)) { startActivity(Intent(this, OnboardingActivity::class.java)) }, gap(12))
            }
            else -> {
                box.addView(Ui.text(this, getString(R.string.mapguide_offline), 14f, Ui.MUTED), gap(12))
                box.addView(Ui.button(this, Ui.retry(this), gold = false) { load() }, gap(12))
            }
        }
        FeedView.gameType(this, box)
    }

    private fun pool(box: LinearLayout, m: Model) {
        val r = m.read
        box.addView(PoolUi.head(this, r), gap(8))
        val first = r.learn.firstOrNull()
        if (first == null) box.addView(Ui.text(this, getString(R.string.pool_full), 15f, bold = true), gap(16))
        else {
            box.addView(Ui.heading(this, R.drawable.pin_light, getString(R.string.pool_learn)), gap(20))
            box.addView(learn(m, first, big = true), gap(8))
            val rest = r.learn.drop(1)
            if (rest.isNotEmpty()) {
                box.addView(Ui.heading(this, null, getString(R.string.pool_then)), gap(18))
                if (active) for (l in rest) box.addView(learn(m, l, big = false), gap(8))
                else box.addView(locked(rest), gap(8))
            }
        }
        for ((state, label) in listOf(MapPool.State.NONE to R.string.pool_none, MapPool.State.OWNED to R.string.pool_try, MapPool.State.READY to R.string.pool_good)) {
            val spots = r.spots.filter { it.state == state }
            if (spots.isEmpty()) continue
            box.addView(
                Ui.row(this, 8).apply {
                    addView(View(context).apply { background = Ui.rounded(context, PoolUi.color(state), 5, 0) }, LinearLayout.LayoutParams(Ui.px(context, 10), Ui.px(context, 10)))
                    addView(Ui.text(context, getString(label), 16.5f, bold = true, lines = 2).grow())
                    addView(Ui.text(context, spots.size.toString(), 16.5f, PoolUi.color(state), bold = true))
                }, gap(22),
            )
            box.addView(
                Ui.card(this, 0).apply {
                    for ((i, s) in spots.withIndex()) {
                        if (i > 0) addView(Ui.line(context))
                        addView(row(m, s))
                    }
                }, gap(8),
            )
        }
        if (reading) box.addView(Ui.text(this, getString(R.string.coach_reading), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }, gap(14))
    }

    private fun name(m: Model, id: Int) = m.guide.brawlers[id]?.name ?: BattleUi.brawler(this, m.meta, id)

    private fun face(m: Model, id: Int, size: Int, rim: Int): View = Ui.image(this, size, size / 4).apply {
        background = Ui.rounded(context, getColor(R.color.surface_3), size / 4, 2, rim)
        val p = Ui.px(context, 2)
        setPadding(p, p, p, p)
        contentDescription = name(m, id)
        Ui.load(this@PoolActivity, this, m.guide.brawlers[id]?.icon)
    }

    /** Somebody to learn: who, how many maps that adds, and which. */
    private fun learn(m: Model, l: MapPool.Learn, big: Boolean): View = Ui.card(this, 10).apply {
        addView(
            Ui.row(context, 13).apply {
                addView(face(m, l.id, if (big) 72 else 50, Ui.GOLD))
                addView(
                    Ui.column(context, 2).apply {
                        addView(Ui.text(context, name(m, l.id), if (big) 21f else 16.5f, bold = true, lines = 1))
                        if (!l.owned) addView(Ui.text(context, getString(R.string.pool_raise), 13f, Ui.MUTED))
                    }.grow(),
                )
                addView(
                    Ui.column(context).apply {
                        gravity = Gravity.END
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        addView(Ui.text(context, "+${l.maps.size}", if (big) 28f else 20f, BattleUi.WIN, bold = true, lines = 1).apply { includeFontPadding = false })
                        addView(Ui.text(context, getString(R.string.pool_maps), 12f, Ui.MUTED, lines = 1))
                    },
                )
            },
        )
        addView(Ui.text(context, l.maps.mapNotNull { m.guide.map(it)?.name }.joinToString(", "), 13.5f, Ui.MUTED))
        if (big) {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Stats.event(this@PoolActivity, "app_pool_learn")
                startActivity(Intent(context, HomeActivity::class.java).setAction(ACTION_BUILD).putExtra(BRAWLER, l.id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }
    }

    /** How many maps each next step adds; who it is comes with Supporter. */
    private fun locked(rest: List<MapPool.Learn>): View = Ui.card(this, 11).apply {
        for (l in rest) addView(
            Ui.row(context, 11).apply {
                addView(Ui.iconTile(context, R.drawable.ic_brawlers, 42))
                addView(View(context).apply { background = Ui.rounded(context, getColor(R.color.surface_3), 6, 0) }, LinearLayout.LayoutParams(Ui.px(context, 90), Ui.px(context, 12)))
                addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
                addView(Ui.text(context, "+${l.maps.size}", 18f, BattleUi.WIN, bold = true, lines = 1))
                addView(Ui.icon(context, R.drawable.ic_lock, 18, Ui.MUTED))
            },
        )
        addView(
            Ui.button(context, getString(R.string.pool_see)) {
                Stats.event(this@PoolActivity, "app_pool_more")
                SupporterActivity.open(this@PoolActivity, "pool", getString(R.string.pool_lead))
            },
        )
    }

    private fun row(m: Model, s: MapPool.Spot): View = Ui.row(this, 11).apply {
        minimumHeight = Ui.px(context, 62)
        val e = m.guide.map(s.map)
        // 2.6: a map opens in the guide, with who to pick and ban there.
        if (e != null) {
            isClickable = true
            isFocusable = true
            setOnClickListener { MapsActivity.open(this@PoolActivity, "pool", e.key) }
        }
        addView(Ui.image(context, 42, 9).also { Ui.load(this@PoolActivity, it, e?.picture) })
        addView(
            Ui.column(context, 1).apply {
                addView(Ui.text(context, e?.name ?: s.map, 14.5f, bold = true, lines = 2))
                addView(
                    Ui.row(context, 5).apply {
                        val mode = e?.let { m.guide.modes[it.mode] }
                        addView(Ui.image(context, 15, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER; background = null }.also { Ui.load(this@PoolActivity, it, mode?.icon) })
                        addView(Ui.text(context, mode?.name ?: "", 12f, Ui.MUTED, lines = 1).grow())
                    },
                )
            }.grow(),
        )
        // Theirs; on a map with none, the two it wants most.
        val ids = s.fits.take(3).ifEmpty { e?.picks.orEmpty().take(2).map { it.id } }
        for (id in ids) addView(
            face(m, id, 36, if (s.state == MapPool.State.NONE) Ui.OUTLINE else if (id in m.read.played) BattleUi.WIN else Ui.GOLD).apply { if (s.state == MapPool.State.NONE) alpha = 0.5f },
        )
    }
}

/** The pool's parts that other pages use too. */
internal object PoolUi {
    fun color(s: MapPool.State): Int = when (s) {
        MapPool.State.READY -> BattleUi.WIN
        MapPool.State.OWNED -> Ui.GOLD
        MapPool.State.NONE -> BattleUi.LOSE
    }

    /** From what the phone has; null until the map guide and the brawlers are known. Off the main thread. */
    fun read(app: Context, rank: String): Pair<MapPool.Read, MapGuide.Data>? {
        val tag = Account.tag(app)
        val guide = MapGuide.last(app, rank) ?: return null
        val roster = Owned.last(app) ?: return null
        val played = MapPool.played(Battles.matches(Battles.of(app, tag).filter { it.ranked }))
        return MapPool.read(guide.maps.map { m -> m.key to m.picks.map { it.id } }, played) { roster.canPick(it) } to guide
    }

    /** "Ready on 14 of 24 maps", and every map as a piece of one bar. */
    fun head(a: Activity, r: MapPool.Read): View = Ui.card(a, 11).apply {
        addView(Ui.text(a, a.getString(R.string.pool_ready, r.ready, r.spots.size), 21f, bold = true))
        addView(
            Ui.row(a, 3).apply {
                for (s in r.spots.sortedBy { it.state.ordinal }) addView(
                    View(a).apply { background = Ui.rounded(a, color(s.state), 3, 0) },
                    LinearLayout.LayoutParams(0, Ui.px(a, 16), 1f),
                )
            },
        )
        addView(Ui.text(a, a.getString(R.string.pool_means), 13f, Ui.MUTED))
    }

    /** The way to the page from another one. */
    fun link(a: Activity, from: String): View = Ui.row(a, 12).apply {
        setBackgroundResource(R.drawable.card_surface)
        val p = Ui.px(a, 12)
        setPadding(p, p, p, p)
        isClickable = true
        isFocusable = true
        addView(Ui.icon(a, R.drawable.fk_map, 38))
        addView(
            Ui.column(a, 2).apply {
                addView(Ui.text(a, a.getString(R.string.pool_title), 16f, bold = true, lines = 1))
                addView(Ui.text(a, a.getString(R.string.pool_link), 13f, Ui.MUTED, lines = 2))
            }.grow(),
        )
        addView(Ui.icon(a, R.drawable.ic_next, 20))
        setOnClickListener { PoolActivity.open(a, from) }
    }
}
