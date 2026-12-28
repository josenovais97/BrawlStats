package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.grow

/**
 * "Why am I stuck?" (2.5): the report of [Stuck]. Everyone sees the thing
 * that costs them most and what to do about it; a Supporter sees all of them.
 */
class StuckActivity : AppCompatActivity() {

    companion object {
        private const val FROM = "from"
        /** Drafts asked about in one visit; the answers stay on the phone. */
        private const val ASK = 36

        fun open(context: Context, from: String) = context.startActivity(Intent(context, StuckActivity::class.java).putExtra(FROM, from))
    }

    private class Model(val read: Stuck.Read, val meta: Battles.Meta, val guide: MapGuide.Data?, val roster: Owned.Roster?, val step: PlanLookup.Step?)

    private lateinit var page: Page
    private var model: Model? = null
    /** Still looking: a line at the bottom says so. */
    private var reading = true
    private var active = false
    private var seen = false

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Skins.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, getString(R.string.stuck_title), Triple(R.drawable.ic_share, getString(R.string.streak_share)) { share() })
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
        val tag = Account.tag(this)
        val rank = DraftReader.rank(this)
        if (tag.isEmpty()) {
            reading = false
            paint()
            return
        }
        Thread {
            var step: PlanLookup.Step? = null
            fun tell(last: Boolean) {
                val matches = runCatching { Battles.matches(Battles.of(app, tag).filter { it.ranked }) }.getOrDefault(emptyList())
                val m = Model(Stuck.read(matches, Coach.of(app, tag)), Battles.meta(app), MapGuide.last(app, rank), Owned.last(app), step)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    model = m
                    reading = !last
                    paint()
                    if (last && !seen) {
                        seen = true
                        val first = m.read.problems.firstOrNull()
                        Stats.event(this, "app_stuck", mapOf("from" to (intent.getStringExtra(FROM) ?: ""), "n" to m.read.problems.size, "first" to (first?.kind?.name?.lowercase() ?: "none"), "supporter" to active))
                    }
                }
            }
            // What the phone knows first, then the fresh games and the drafts.
            tell(false)
            runCatching { Battles.fetch(app) }
            tell(false)
            runCatching { MapGuide.fresh(app, rank) }
            runCatching { Owned.refresh(app) }
            runCatching { Coach.ask(app, tag, Battles.matches(Battles.of(app, tag).filter { it.ranked }).take(Stuck.LOOK), ASK) }
            step = runCatching { PlanLookup.fetch(tag, AppLang.current(app))?.steps?.firstOrNull() }.getOrNull()
            tell(true)
        }.start()
    }

    private fun gap(dp: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.px(this@StuckActivity, dp) }

    private fun paint() {
        val box = page.content
        box.removeAllViews()
        val m = model
        if (m == null && !reading) {
            // No tag, so no games.
            box.addView(Ui.text(this, getString(R.string.stuck_tag), 15f), gap(12))
            box.addView(Ui.button(this, getString(R.string.stuck_tag_go)) { startActivity(Intent(this, OnboardingActivity::class.java)) }, gap(12))
        } else if (m == null || (reading && m.read.all.games < Stuck.MIN)) {
            box.addView(Ui.skeleton(this, listOf(90, 200, 120)), gap(12))
        } else {
            report(box, m)
        }
        FeedView.gameType(this, box)
    }

    private fun report(box: LinearLayout, m: Model) {
        val all = m.read.all
        if (all.games > 0) box.addView(
            Ui.card(this, 9).apply {
                addView(
                    Ui.row(this@StuckActivity, 8).apply {
                        addView(Ui.text(context, getString(R.string.stuck_matches, all.games), 15f, bold = true).grow())
                        addView(Ui.text(context, BattleUi.percent(context, Stuck.share(all)), 20f, if (all.wins * 2 >= all.games) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1))
                    },
                )
                addView(Ui.winBar(this@StuckActivity, all.wins, all.games))
            }, gap(8),
        )
        val list = m.read.problems
        when {
            all.games < Stuck.MIN -> box.addView(Ui.text(this, getString(R.string.stuck_more_games, Stuck.MIN - all.games), 15f), gap(16))
            list.isEmpty() && !reading -> box.addView(Ui.text(this, getString(R.string.stuck_none), 15f), gap(16))
            list.isNotEmpty() -> {
                box.addView(Ui.heading(this, R.drawable.pin_angry, getString(R.string.stuck_first)), gap(18))
                val first = StuckUi.card(this, m.meta, list.first(), fix(m, list.first())).also { opens(it, m, list.first()) }
                box.addView(first, gap(8))
                lead = first
                val rest = list.drop(1)
                if (rest.isNotEmpty()) {
                    box.addView(Ui.heading(this, null, getString(R.string.stuck_rest)), gap(20))
                    if (active) for (p in rest) box.addView(StuckUi.card(this, m.meta, p, fix(m, p)).also { opens(it, m, p) }, gap(10))
                    else box.addView(locked(rest), gap(8))
                }
            }
        }
        m.step?.let { s ->
            box.addView(Ui.heading(this, R.drawable.fk_up, getString(R.string.stuck_upgrade)), gap(20))
            box.addView(
                Ui.card(this, 0).apply {
                    addView(
                        Ui.row(context, 11).apply {
                            addView(Ui.image(context, 46).also { Ui.load(this@StuckActivity, it, s.icon.ifEmpty { null }) })
                            addView(
                                Ui.column(context, 2).apply {
                                    addView(Ui.text(context, s.name, 15.5f, bold = true, lines = 1))
                                    addView(Ui.text(context, s.detail, 13f, Ui.MUTED))
                                }.grow(),
                            )
                            if (s.gain.isNotEmpty()) addView(Ui.text(context, s.gain, 14f, BattleUi.WIN, bold = true))
                        },
                    )
                }, gap(8),
            )
        }
        box.addView(PoolUi.link(this, "stuck"), gap(20))
        if (reading) box.addView(Ui.text(this, getString(R.string.coach_reading), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }, gap(14))
    }

    /** The card with the biggest problem, for the share button. */
    private var lead: View? = null

    private fun share() {
        val card = lead ?: return
        val first = model?.read?.problems?.firstOrNull() ?: return
        Stats.event(this, "app_stuck_share", mapOf("kind" to first.kind.name.lowercase()))
        ViewShot.share(this, card, "stuck", getString(R.string.stuck_title))
    }

    /** 2.6: a problem opens what it is about: the map in the guide, or the brawler's own matches. */
    private fun opens(card: View, m: Model, p: Stuck.Problem) {
        val go: () -> Unit = when {
            p.kind == Stuck.Kind.MAP -> m.guide?.map(p.map)?.key?.let { key -> { MapsActivity.open(this, "stuck", key) } } ?: return
            p.kind == Stuck.Kind.BRAWLER && p.id != 0 -> {
                {
                    BattleHistory.who = null
                    BattleHistory.brawler = p.id
                    BattleHistory.map = null
                    startActivity(
                        Intent(this, HomeActivity::class.java).setAction(Tabs.ACTION_OPEN_BESTS)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    )
                }
            }
            else -> return
        }
        card.isClickable = true
        card.isFocusable = true
        card.setOnClickListener {
            Stats.event(this, "app_stuck_tap", mapOf("kind" to p.kind.name.lowercase()))
            go()
        }
    }

    /** What the others are about, without saying who: the page behind the button has them. */
    private fun locked(rest: List<Stuck.Problem>): View = Ui.card(this, 11).apply {
        for (p in rest) addView(
            Ui.row(context, 11).apply {
                addView(Ui.icon(context, StuckUi.icon(p.kind), 30))
                addView(Ui.text(context, getString(StuckUi.about(p.kind)), 15f, bold = true, lines = 1).grow())
                addView(Ui.icon(context, R.drawable.ic_lock, 18, Ui.MUTED))
            },
        )
        addView(
            Ui.button(context, getString(R.string.stuck_see_all)) {
                Stats.event(this@StuckActivity, "app_stuck_more", mapOf("n" to rest.size))
                SupporterActivity.open(this@StuckActivity, "stuck", getString(R.string.stuck_lead))
            },
        )
    }

    private fun fix(m: Model, p: Stuck.Problem): StuckUi.Fix = when (p.kind) {
        Stuck.Kind.BRAWLER -> StuckUi.Fix(if (p.better.isEmpty()) getString(R.string.stuck_fix_brawler) else getString(R.string.stuck_fix_instead), p.better)
        Stuck.Kind.DRAFT -> StuckUi.Fix(if (p.better.isEmpty()) getString(R.string.stuck_fix_draft) else getString(R.string.coach_pick_more), p.better)
        Stuck.Kind.FOE -> StuckUi.Fix(getString(R.string.stuck_fix_foe), emptyList())
        Stuck.Kind.DEATHS -> StuckUi.Fix(getString(R.string.stuck_fix_deaths, p.most, BattleUi.percent(this, p.other)), emptyList())
        Stuck.Kind.TILT -> StuckUi.Fix(getString(R.string.stuck_fix_tilt), emptyList())
        Stuck.Kind.MAP -> {
            // The map's best picks they can field, else the map's best.
            val picks = p.map?.let { m.guide?.map(it) }?.picks.orEmpty().map { it.id }
            val own = m.roster?.let { r -> picks.filter { r.canPick(it) } }.orEmpty().ifEmpty { picks }.take(4)
            if (own.isEmpty()) StuckUi.Fix(getString(R.string.stuck_fix_map), emptyList()) else StuckUi.Fix(getString(R.string.mapguide_picks), own)
        }
    }
}

/** How a problem looks, on its page and on Home. */
internal object StuckUi {
    class Fix(val text: String, val faces: List<Int>)

    fun icon(k: Stuck.Kind): Int = when (k) {
        Stuck.Kind.BRAWLER -> R.drawable.ic_brawlers
        Stuck.Kind.MAP -> R.drawable.fk_map
        Stuck.Kind.FOE -> R.drawable.ic_banned
        Stuck.Kind.DRAFT -> R.drawable.fk_draft
        Stuck.Kind.DEATHS -> R.drawable.fk_dead
        Stuck.Kind.TILT -> R.drawable.pin_angry
    }

    fun about(k: Stuck.Kind): Int = when (k) {
        Stuck.Kind.BRAWLER -> R.string.stuck_a_brawler
        Stuck.Kind.MAP -> R.string.stuck_a_map
        Stuck.Kind.FOE -> R.string.stuck_a_foe
        Stuck.Kind.DRAFT -> R.string.coach_drafts
        Stuck.Kind.DEATHS -> R.string.stuck_a_deaths
        Stuck.Kind.TILT -> R.string.stuck_a_tilt
    }

    fun title(a: Activity, meta: Battles.Meta, p: Stuck.Problem): String = when (p.kind) {
        Stuck.Kind.BRAWLER -> a.getString(R.string.stuck_brawler, BattleUi.brawler(a, meta, p.id))
        Stuck.Kind.MAP -> a.getString(R.string.stuck_map, BattleUi.map(meta, p.map) ?: "")
        Stuck.Kind.FOE -> a.getString(R.string.stuck_foe, BattleUi.brawler(a, meta, p.id))
        Stuck.Kind.DRAFT -> a.getString(R.string.stuck_draft)
        Stuck.Kind.DEATHS -> a.getString(R.string.stuck_deaths)
        Stuck.Kind.TILT -> a.getString(R.string.stuck_tilt)
    }

    /** The way to the report from another page. */
    fun link(a: Activity, from: String): View = Ui.row(a, 12).apply {
        setBackgroundResource(R.drawable.card_surface)
        val p = Ui.px(a, 12)
        setPadding(p, p, p, p)
        isClickable = true
        isFocusable = true
        addView(Ui.icon(a, R.drawable.pin_angry, 38))
        addView(
            Ui.column(a, 2).apply {
                addView(Ui.text(a, a.getString(R.string.stuck_title), 16f, bold = true, lines = 1))
                addView(Ui.text(a, a.getString(R.string.stuck_link), 13f, Ui.MUTED, lines = 2))
            }.grow(),
        )
        addView(Ui.icon(a, R.drawable.ic_next, 20))
        setOnClickListener { StuckActivity.open(a, from) }
    }

    /** "3 of 11 won. Your other matches: 58%" */
    fun numbers(a: Activity, p: Stuck.Problem): String = a.getString(if (p.kind == Stuck.Kind.DEATHS) R.string.stuck_numbers_games else R.string.stuck_numbers, p.here.wins, p.here.games, BattleUi.percent(a, p.other))

    fun picture(a: Activity, meta: Battles.Meta, p: Stuck.Problem, size: Int): View =
        if (p.id != 0) BattleUi.face(a, meta, p.id, size, rim = BattleUi.LOSE) else Ui.iconTile(a, icon(p.kind), size)

    fun card(a: Activity, meta: Battles.Meta, p: Stuck.Problem, fix: Fix): View = Ui.card(a, 11).apply {
        addView(
            Ui.row(a, 12).apply {
                addView(picture(a, meta, p, 56))
                addView(
                    Ui.column(a, 2).apply {
                        addView(Ui.text(a, title(a, meta, p), 17f, bold = true))
                        addView(Ui.text(a, numbers(a, p), 13f, Ui.MUTED))
                    }.grow(),
                )
                addView(Ui.text(a, BattleUi.percent(a, p.rate), 21f, BattleUi.LOSE, bold = true, lines = 1))
            },
        )
        addView(Ui.line(a))
        addView(
            Ui.row(a, 9).apply {
                addView(Ui.icon(a, R.drawable.pin_light, 28))
                addView(Ui.text(a, fix.text, 14.5f, bold = true).grow())
            },
        )
        if (fix.faces.isNotEmpty()) addView(
            Ui.row(a, 10).apply {
                for (id in fix.faces) addView(
                    Ui.column(a, 3).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        addView(BattleUi.face(a, meta, id, 48, rim = BattleUi.WIN))
                        addView(Ui.text(a, BattleUi.brawler(a, meta, id), 12f, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                    }.grow(),
                )
                // No height of its own: a plain view takes all there is.
                for (i in fix.faces.size until 4) addView(View(a), LinearLayout.LayoutParams(0, 0, 1f))
            },
        )
    }
}
