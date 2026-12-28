package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * Brawler levels (2.1, Levels): the whole collection. The three best on top
 * with the total, then every brawler there is in its frame, the ones never
 * played in the dark. A tap opens a brawler; levels gained since the last
 * visit are shown first, one by one. Since 2.2 the same page holds the maps,
 * behind a switch at the top.
 */
class LevelsActivity : AppCompatActivity() {

    companion object {
        private const val FROM = "from"
        private const val BRAWLER = "brawler"
        private const val MAPS = "maps"
        const val HIGHEST = 0
        const val NEXT = 1
        const val NEW = 2

        fun open(context: Context, from: String, brawler: Int = 0, maps: Boolean = false) =
            context.startActivity(Intent(context, LevelsActivity::class.java).putExtra(FROM, from).putExtra(BRAWLER, brawler).putExtra(MAPS, maps))
    }

    private lateinit var page: Page
    private lateinit var tag: String
    private var clock: FrameClock? = null
    private var podium: View? = null
    private var grid: LinearLayout? = null
    private var sort = HIGHEST
    private var maps = false
    private var meta = Battles.Meta()
    /** Every Ranked map with its picture, from the free draft's numbers: the ones never won on are shown too. */
    private var boards: Map<String, Outdraft.Board> = emptyMap()
    private var list: List<Levels.Standing> = emptyList()
    private var entered = false
    private var revealing = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tag = Account.tag(this)
        if (tag.isEmpty()) {
            finish()
            return
        }
        maps = savedInstanceState?.getBoolean(MAPS) ?: intent.getBooleanExtra(MAPS, false)
        // 2.3: entering Brawler or map levels is a pause for a full-screen ad (Ads.between).
        if (savedInstanceState == null) window.decorView.post { if (!isFinishing && !isDestroyed) Ads.between(this, "levels") {} }
        page = Page(this, getString(R.string.lvl_page), Triple(R.drawable.ic_share, getString(R.string.roast_share)) { shareAll() })
        if (Supporter.active(this)) clock = FrameClock(page.root)
        Stats.event(this, "app_levels_open", mapOf("from" to (intent.getStringExtra(FROM) ?: ""), "maps" to maps))
        paint()
        val wanted = if (maps || savedInstanceState != null) 0 else intent.getIntExtra(BRAWLER, 0)
        if (wanted != 0) page.root.post { open(list.firstOrNull { it.id == wanted } ?: Levels.Standing(wanted, Levels.Count())) }
        val app = applicationContext
        Thread {
            val names = if (Brawlers.stale(app)) Brawlers.fetch(app) else false
            val moved = runCatching { Levels.refresh(app, tag) }.getOrDefault(false)
            val drafts = Outdraft.RANKS.none { Outdraft.last(app, it) != null } && runCatching { Outdraft.fetch(app, Outdraft.RANKS.first()) }.getOrNull() != null
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (names || moved || (drafts && maps)) paint()
                if (wanted == 0) reveal() else Levels.markSeen(this, tag, list)
            }
        }.start()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(MAPS, maps)
    }

    /** A brawler's name and picture, or a map's. */
    private fun one(s: Levels.Standing): Brawlers.One {
        s.map?.let { key -> return Brawlers.One(0, boards[key]?.name ?: BattleUi.map(meta, key) ?: key, meta.maps[key]?.icon ?: boards[key]?.picture, null) }
        Brawlers.all(this).firstOrNull { it.id == s.id }?.let { return it }
        return Brawlers.One(s.id, BattleUi.brawler(this, meta, s.id), BattleUi.faceUrl(meta, s.id), null)
    }

    private fun frame(s: Levels.Standing, size: Int? = null): LevelFrameView = LevelFrameView(this).apply {
        val b = one(s)
        show(this@LevelsActivity, b.icon, s.level, b.name, large = (size ?: 0) > 90)
        val w = size?.let { Ui.px(this@LevelsActivity, it) } ?: LinearLayout.LayoutParams.MATCH_PARENT
        layoutParams = LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT)
        clock?.add(this)
    }

    private fun paint() {
        meta = Battles.meta(this)
        if (boards.isEmpty()) boards = Outdraft.RANKS.firstNotNullOfOrNull { Outdraft.last(this, it) }?.boards?.associateBy { it.key }.orEmpty()
        list = if (maps) Levels.maps(this, tag) else Levels.of(this, tag)
        val content = page.content
        content.removeAllViews()
        clock?.clear()
        content.addView(kinds())
        val won = list.filter { it.level > 0 }
        if (won.isEmpty()) {
            content.addView(empty().below(10))
        } else {
            content.addView(hero(won).below(10))
        }
        content.addView(Ui.text(this, getString(if (maps) R.string.lvl_maps_lead else R.string.lvl_lead), 14f, Ui.MUTED).apply { gravity = Gravity.CENTER }.below(12))
        if (won.isNotEmpty() && Ads.SOLD && !Supporter.active(this)) content.addView(supporterRow(won.first()).below(12))
        content.addView(chips().below(16))
        grid = Ui.column(this).also { content.addView(it.below(10)) }
        paintGrid()
        FeedView.gameType(this, content)
        if (!entered) {
            entered = true
            Ui.enter(content)
        }
    }

    /** Brawlers or maps. */
    private fun kinds(): View = Ui.row(this, 8).apply {
        for ((key, label) in listOf(false to R.string.season_page_brawlers, true to R.string.battles_maps)) addView(
            Ui.chip(this@LevelsActivity, getString(label), maps == key) {
                if (maps != key) {
                    maps = key
                    sort = HIGHEST
                    Stats.event(this@LevelsActivity, "app_levels_kind", mapOf("maps" to key))
                    paint()
                    page.scroll.scrollTo(0, 0)
                    reveal()
                }
            }.apply { textSize = 15.5f }.grow(),
        )
    }

    private fun empty(): View = Ui.card(this, 10).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(Ui.icon(this@LevelsActivity, if (maps) R.drawable.fk_map else R.drawable.ic_brawlers, 64))
        addView(Ui.text(this@LevelsActivity, getString(if (maps) R.string.lvl_maps_empty else R.string.lvl_empty), 15.5f, bold = true).apply { gravity = Gravity.CENTER })
    }

    /** The three best, the total of every level, and how many stand in each metal. */
    private fun hero(won: List<Levels.Standing>): View {
        val (frame, body) = Ui.hero(this, podiumColor(won.first().tier))
        podium = frame
        val narrow = Ui.room(this) < 350
        val big = if (narrow) 108 else 126
        val small = if (narrow) 78 else 92
        body.addView(
            Ui.row(this, if (narrow) 6 else 12).apply {
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
                clipChildren = false
                val top = won.take(3)
                for ((place, size) in listOf(1 to small, 0 to big, 2 to small)) top.getOrNull(place)?.let { s ->
                    addView(
                        Ui.column(this@LevelsActivity, 4).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(Ui.px(this@LevelsActivity, size), LinearLayout.LayoutParams.WRAP_CONTENT)
                            addView(frame(s, size))
                            addView(Ui.text(this@LevelsActivity, one(s).name, if (place == 0) 15f else 12.5f, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                            isClickable = true
                            isFocusable = true
                            setOnClickListener { open(s) }
                        },
                    )
                }
            },
        )
        val total = Ui.text(this, "", 38f, Ui.GOLD, bold = true, lines = 1).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        body.addView(total.below(8))
        Ui.countTo(total, if (maps) "map_levels_total" else "levels_total", won.sumOf { it.level }.toDouble()) { BattleUi.whole(this, it.toInt()) }
        val all = if (maps) (boards.keys + won.mapNotNull { it.map }).size else maxOf(Brawlers.all(this).size, won.size)
        body.addView(
            Ui.text(this, "${getString(R.string.lvl_total)} · ${getString(if (maps) R.string.lvl_maps_count else R.string.lvl_count, won.size, all)}", 13.5f, 0xFFE4EAFF.toInt(), lines = 2).apply { gravity = Gravity.CENTER },
        )
        body.addView(
            Ui.row(this, 6).apply {
                for (t in Levels.Tier.values().filter { it.from > 0 }.reversed()) addView(tierTile(t, won.count { it.tier == t }).grow())
            }.below(4),
        )
        return frame
    }

    /** The podium's own colour (2.5): mixed with the page's blue, gold came out as mud. */
    private fun podiumColor(t: Levels.Tier): Int = when (t.from) {
        15 -> 0xFF1487A8.toInt()
        10 -> 0xFF9A5B0C.toInt()
        5 -> 0xFF44598F.toInt()
        else -> 0xFF7A4022.toInt()
    }

    /** One metal and how many brawlers stand in it. */
    private fun tierTile(t: Levels.Tier, n: Int): View = Ui.column(this, 1).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(t.light, t.mid, t.dark)).apply {
            cornerRadius = Ui.px(this@LevelsActivity, 12).toFloat()
            setStroke(Ui.px(this@LevelsActivity, 2), Ui.OUTLINE)
        }
        alpha = if (n == 0) 0.45f else 1f
        setPadding(Ui.px(this@LevelsActivity, 3), Ui.px(this@LevelsActivity, 5), Ui.px(this@LevelsActivity, 3), Ui.px(this@LevelsActivity, 6))
        addView(Ui.text(this@LevelsActivity, BattleUi.whole(this@LevelsActivity, n), 18f, 0xFF0A1030.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        addView(Ui.text(this@LevelsActivity, getString(t.label), 11.5f, 0xFF0A1030.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER })
    }

    /** The player's own best brawler as a Supporter's frame would show it. */
    private fun supporterRow(best: Levels.Standing): View = Ui.row(this, 12).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF5C3B00.toInt(), 0xFF2B1850.toInt())).apply {
            cornerRadius = Ui.px(this@LevelsActivity, 18).toFloat()
            setStroke(Ui.px(this@LevelsActivity, 2), Ui.GOLD)
        }
        val p = Ui.px(this@LevelsActivity, 12)
        setPadding(p, p, p, p)
        val shown = LevelFrameView(this@LevelsActivity).apply {
            show(this@LevelsActivity, one(best).icon, best.level)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(shown, LinearLayout.LayoutParams(Ui.px(this@LevelsActivity, 62), LinearLayout.LayoutParams.WRAP_CONTENT))
        FrameClock(this).add(shown)
        addView(
            Ui.column(this@LevelsActivity, 1).apply {
                addView(Ui.text(this@LevelsActivity, getString(R.string.cmp_sup), 12.5f, Ui.GOLD, bold = true, lines = 1))
                addView(Ui.text(this@LevelsActivity, getString(if (maps) R.string.lvl_maps_sup else R.string.lvl_sup), 15f, 0xFFFFF3D6.toInt(), bold = true, lines = 3))
            }.grow(),
        )
        addView(Ui.icon(this@LevelsActivity, R.drawable.ic_next, 20))
        isClickable = true
        isFocusable = true
        setOnClickListener { SupporterActivity.open(this@LevelsActivity, "levels", getString(if (maps) R.string.lvl_maps_sup else R.string.lvl_sup)) }
    }

    private fun chips(): View = Ui.row(this, 8).apply {
        for ((key, label) in listOf(HIGHEST to R.string.lvl_sort_level, NEXT to R.string.lvl_sort_next, NEW to R.string.lvl_sort_new)) addView(
            Ui.chip(this@LevelsActivity, getString(label), sort == key) {
                if (sort != key) {
                    sort = key
                    Stats.event(this@LevelsActivity, "app_levels_sort", mapOf("sort" to key))
                    val y = page.scroll.scrollY
                    paint()
                    page.scroll.post { page.scroll.scrollTo(0, y) }
                }
            }.grow(),
        )
    }

    private fun paintGrid() {
        val box = grid ?: return
        val won = list.filter { it.level > 0 }
        // The ones with no win yet, those tried first.
        val known = list.mapTo(HashSet()) { it.key }
        val others = list.filter { it.level == 0 } + if (maps) boards.keys.filter { it !in known }.map { Levels.Standing(0, Levels.Count(), it) }.sortedBy { one(it).name }
        else Brawlers.all(this).filter { it.id.toString() !in known }.map { Levels.Standing(it.id, Levels.Count()) }
        val rows = when (sort) {
            NEXT -> won.sortedWith(compareBy<Levels.Standing> { it.left }.thenByDescending { it.share }.thenByDescending { it.level })
            NEW -> others
            else -> won + others
        }
        if (rows.isEmpty()) {
            box.addView(Ui.text(this, getString(if (sort == NEW) (if (maps) R.string.lvl_maps_all else R.string.lvl_all_played) else if (maps) R.string.lvl_maps_empty else R.string.lvl_empty), 14.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }.below(16))
            return
        }
        val across = when {
            Ui.room(this) < 340 -> 3
            resources.configuration.screenWidthDp >= 600 -> 6
            else -> 4
        }
        for (group in rows.chunked(across)) box.addView(
            Ui.row(this, 10).apply {
                gravity = Gravity.TOP
                clipChildren = false
                for (s in group) addView(cell(s).grow())
                for (i in group.size until across) addView(View(this@LevelsActivity).grow())
            }.below(12),
        )
    }

    private fun cell(s: Levels.Standing): View = Ui.column(this, 3).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = true
        setOnClickListener { open(s) }
        addView(frame(s))
        addView(Ui.text(this@LevelsActivity, one(s).name, 12f, if (s.level > 0) BattleUi.INK else Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        addView(levelBar(this@LevelsActivity, s, 6))
        addView(Ui.text(this@LevelsActivity, "${s.count.wins}/${s.next}", 10.5f, Ui.MUTED, lines = 1).apply { gravity = Gravity.CENTER })
    }

    // ---------------------------------------------------------- one brawler or map

    private fun open(s: Levels.Standing) = LevelSheet.show(this, tag, s, one(s))

    private fun shareAll() {
        val card = podium ?: return
        Stats.event(this, "app_levels_share", mapOf("what" to if (maps) "maps" else "all"))
        ViewShot.share(this, card, if (maps) "map-levels" else "brawler-levels", getString(if (maps) R.string.lvl_maps_share else R.string.lvl_share_text))
    }

    // ---------------------------------------------------------------- level-ups

    private fun reveal() {
        if (revealing) return
        val ups = Levels.ups(this, tag, list, maps)
        Levels.markSeen(this, tag, list, maps)
        if (ups.isEmpty()) return
        revealing = true
        Stats.event(this, "app_level_up", mapOf("n" to ups.size, "framed" to ups.count { it.framed }, "maps" to maps))
        LevelSheet.up(this, ups.take(3), { one(it) }) { revealing = false }
    }
}

/** The bar to the next level, in the metal's colour. */
internal fun levelBar(context: Context, s: Levels.Standing, height: Int): View =
    Ui.bar(context, s.share, if (s.level == 0) Ui.OTHER else if (s.tier == Levels.Tier.BRONZE) 0xFFE79A5A.toInt() else s.tier.mid, height)

/** A brawler's own card, and the moment it levels up. Dialogs over the collection, Home or Season. */
internal object LevelSheet {

    private fun dialog(activity: Activity, content: View): AlertDialog {
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        FeedView.gameType(activity, content)
        return AlertDialog.Builder(activity).setView(scroll).create().apply { window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)) }
    }

    /** A frame on its rays, the size of a card. */
    private fun stage(activity: Activity, frame: LevelFrameView, tier: Levels.Tier, size: Int): FrameLayout = FrameLayout(activity).apply {
        clipChildren = false
        clipToPadding = false
        val rays = Rays(activity).apply { color = tier.mid }
        val glow = Ui.px(activity, size * 0.8f)
        addView(rays, FrameLayout.LayoutParams(glow, glow, Gravity.CENTER))
        addView(frame, FrameLayout.LayoutParams(Ui.px(activity, size), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(activity, size * LevelArt.TALL + 22))
    }

    fun show(activity: Activity, tag: String, s: Levels.Standing, b: Brawlers.One) {
        Stats.event(activity, if (s.map != null) "app_level_map" else "app_level_brawler", mapOf("level" to s.level))
        val games = Battles.of(activity, tag).filter { it.ranked && if (s.map != null) it.map == s.map else it.you?.brawler == s.id }
        val fought = games.mapNotNull { it.you }.filter { it.fought }
        val content = Ui.card(activity, 10).apply { clipChildren = false }
        val card = Ui.column(activity, 10).apply { clipChildren = false }
        val frame = LevelFrameView(activity).apply { show(activity, b.icon, s.level, b.name, large = true) }
        card.addView(stage(activity, frame, s.tier, 168))
        if (Supporter.active(activity) && s.level > 0) FrameClock(frame).add(frame)
        card.addView(Ui.text(activity, b.name, if (s.map != null) 23f else 27f, bold = true, lines = 2).apply { gravity = Gravity.CENTER })
        if (s.level > 0) card.addView(
            Ui.text(activity, "${activity.getString(s.tier.label)} · ${activity.getString(R.string.lvl_level, s.level)}", 15.5f, if (s.tier == Levels.Tier.BRONZE) s.tier.light else s.tier.mid, bold = true, lines = 1)
                .apply { gravity = Gravity.CENTER },
        )
        card.addView(levelBar(activity, s, 12))
        card.addView(
            Ui.text(activity, activity.getString(R.string.lvl_left, s.level + 1, BattleUi.whole(activity, s.left)), 14f, bold = true, lines = 2).apply { gravity = Gravity.CENTER },
        )
        if (s.count.games > 0) {
            val tiles = mutableListOf(
                BattleUi.tile(activity, R.drawable.ic_trophy, BattleUi.whole(activity, s.count.wins), activity.getString(R.string.squad_wins)),
                BattleUi.tile(activity, R.drawable.fk_podium, BattleUi.percent(activity, s.count.wins.toDouble() / s.count.games), activity.getString(R.string.squad_rate)),
                BattleUi.tile(activity, R.drawable.fk_battles, BattleUi.whole(activity, s.count.games), activity.getString(R.string.battles_list)),
            )
            if (fought.isNotEmpty()) {
                tiles += BattleUi.tile(activity, R.drawable.fk_target, Combat.ratio(fought.sumOf { it.kills }.toDouble() / maxOf(1, fought.sumOf { it.deaths })), activity.getString(R.string.kd))
                tiles += BattleUi.tile(activity, R.drawable.fk_fist, Combat.one(fought.sumOf { it.kills }.toDouble() / fought.size), activity.getString(R.string.stat_kills))
                tiles += BattleUi.tile(activity, R.drawable.ic_star, BattleUi.whole(activity, maxOf(s.count.stars, fought.count { it.star })), activity.getString(R.string.stat_star))
            }
            card.addView(BattleUi.tiles(activity, tiles).below(6))
            val meta = Battles.meta(activity)
            if (s.map != null) {
                val names = Brawlers.all(activity).associateBy { it.id }
                val with = games.filter { (it.you?.brawler ?: 0) > 0 }.groupBy { it.you!!.brawler }.map { (id, on) -> Triple(id, on.count { it.won }, on.size) }
                    .filter { it.second > 0 }.sortedWith(compareByDescending<Triple<Int, Int, Int>> { it.second }.thenBy { it.third }).take(3)
                if (with.isNotEmpty()) card.addView(
                    Ui.row(activity, 16).apply {
                        gravity = Gravity.CENTER
                        for ((id, won, of) in with) addView(
                            Ui.column(activity, 3).apply {
                                gravity = Gravity.CENTER_HORIZONTAL
                                layoutParams = LinearLayout.LayoutParams(Ui.px(activity, 78), LinearLayout.LayoutParams.WRAP_CONTENT)
                                addView(WeeklyUi.face(activity, names[id] ?: Brawlers.One(id, BattleUi.brawler(activity, meta, id), BattleUi.faceUrl(meta, id), null), 50))
                                addView(Ui.text(activity, names[id]?.name ?: BattleUi.brawler(activity, meta, id), 12.5f, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                                addView(Ui.text(activity, "$won–${of - won}", 12f, Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                            },
                        )
                    }.below(6),
                )
            }
            // Three games on a map before it is anyone's best.
            else games.filter { it.map != null }.groupBy { it.map!! }.filter { it.value.size >= 3 }
                .maxWithOrNull(compareBy({ it.value.count { g -> g.won }.toDouble() / it.value.size }, { it.value.size }))
                ?.takeIf { m -> m.value.any { it.won } }
                ?.let { (map, on) ->
                    val w = on.count { it.won }
                    val line = activity.getString(R.string.records_best_map, "${BattleUi.map(meta, map)} ($w–${on.size - w})")
                    card.addView(Ui.text(activity, line, 13.5f, Ui.MUTED, lines = 2).apply { gravity = Gravity.CENTER })
                }
        }
        content.addView(card)
        content.addView(ladder(activity, b, s.level).below(6))
        lateinit var dialog: AlertDialog
        if (s.level > 0) content.addView(
            Ui.button(activity, activity.getString(R.string.roast_share)) {
                Stats.event(activity, "app_levels_share", mapOf("what" to "one"))
                ViewShot.share(activity, card, "brawler-level", activity.getString(if (s.map != null) R.string.lvl_maps_share else R.string.lvl_share_text))
            }.below(6),
        )
        if (games.isNotEmpty() && s.map == null) content.addView(
            Ui.button(activity, activity.getString(R.string.lvl_see_games), gold = false) {
                dialog.dismiss()
                BattleHistory.who = null
                BattleHistory.brawler = s.id
                BattleHistory.map = null
                BattleHistory.part = BattleHistory.OVER
                BattleHistory.view = BattleHistory.LIST
                BattleHistory.shown = BattleHistory.PAGE
                activity.startActivity(Intent(activity, MainActivity::class.java).setAction(Tabs.ACTION_OPEN_BATTLES).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            },
        )
        dialog = dialog(activity, content)
        dialog.show()
    }

    /** This brawler in all four frames: what is reached, and the level the others start at. */
    private fun ladder(activity: Activity, b: Brawlers.One, level: Int): View = Ui.row(activity, 8).apply {
        for (t in Levels.Tier.values().filter { it.from > 0 }) addView(
            Ui.column(activity, 2).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(
                    LevelFrameView(activity).apply {
                        show(activity, b.icon, t.from)
                        alpha = if (level >= t.from) 1f else 0.38f
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                addView(Ui.text(activity, activity.getString(t.label), 11.5f, if (level >= t.from) BattleUi.INK else Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
            }.grow(),
        )
    }

    /** Level-ups since the last visit, one after the other: the old frame shakes, bursts and is the new one. */
    fun up(activity: Activity, ups: List<Levels.Up>, name: (Levels.Standing) -> Brawlers.One, done: () -> Unit) {
        val up = ups.firstOrNull() ?: return done()
        val s = up.standing
        val b = name(s)
        val content = Ui.card(activity, 8).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
        }
        content.addView(Ui.text(activity, activity.getString(R.string.lvl_up), 25f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        val frame = LevelFrameView(activity).apply { show(activity, b.icon, up.from, b.name, large = true) }
        val stage = stage(activity, frame, s.tier, 178)
        content.addView(stage)
        content.addView(Ui.text(activity, b.name, 24f, bold = true, lines = 2).apply { gravity = Gravity.CENTER })
        val line = if (up.framed) activity.getString(R.string.lvl_frame, activity.getString(s.tier.label)) else activity.getString(R.string.lvl_level, s.level)
        val said: TextView = Ui.text(activity, line, 16f, if (s.tier == Levels.Tier.BRONZE) s.tier.light else s.tier.mid, bold = true, lines = 2).apply {
            gravity = Gravity.CENTER
            alpha = 0f
        }
        content.addView(said)
        lateinit var dialog: AlertDialog
        content.addView(
            Ui.button(activity, activity.getString(R.string.roast_share), gold = false) {
                Stats.event(activity, "app_levels_share", mapOf("what" to "up"))
                ViewShot.share(activity, stage, "brawler-level", activity.getString(if (s.map != null) R.string.lvl_maps_share else R.string.lvl_share_text))
            }.below(8),
        )
        content.addView(Ui.button(activity, activity.getString(R.string.news_ok)) { dialog.dismiss() })
        dialog = dialog(activity, content)
        dialog.setOnDismissListener { if (!activity.isFinishing && !activity.isDestroyed) up(activity, ups.drop(1), name, done) else done() }
        dialog.show()
        val shake = android.animation.ObjectAnimator.ofFloat(frame, View.ROTATION, 0f, -4f, 5f, -7f, 8f, -9f, 0f).apply {
            duration = 640
            startDelay = 350
        }
        shake.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return
                frame.show(activity, b.icon, s.level, b.name, large = true)
                if (Supporter.active(activity)) FrameClock(frame).add(frame)
                frame.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                frame.scaleX = 1.28f
                frame.scaleY = 1.28f
                frame.animate().scaleX(1f).scaleY(1f).setDuration(520).setInterpolator(OvershootInterpolator(2.4f)).start()
                said.animate().alpha(1f).setDuration(240).start()
                val side = Ui.px(activity, 330)
                val fx = BubbleFx.preview(activity, if (Supporter.active(activity)) BubbleLook.fxStyle(activity) else "confetti", Ui.px(activity, 84).toFloat())
                stage.addView(fx, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
                fx.start { stage.removeView(fx) }
            }
        })
        shake.start()
    }
}

// ----------------------------------------------------------------------- Home

/** Whether Home has asked for a count in this run of the app. */
private var counted = 0L

/** Brawler levels on Home: what went up since the last look, then the brawlers closest to their next level. */
internal fun MainActivity.paintHomeLevels(tag: String) {
    val box = findViewById<LinearLayout>(R.id.home_levels) ?: return
    val now = System.currentTimeMillis()
    if (tag.isNotEmpty() && now - counted > 60_000L) {
        counted = now
        val app = applicationContext
        Thread {
            val names = if (Brawlers.stale(app)) runCatching { Brawlers.fetch(app) }.getOrDefault(false) else false
            val moved = runCatching { Levels.refresh(app, tag) }.getOrDefault(false)
            if (names || moved) runOnUiThread { if (!isFinishing && !isDestroyed) paintHomeLevels(Account.tag(this)) }
        }.start()
    }
    box.removeAllViews()
    val list = if (tag.isEmpty()) emptyList() else Levels.of(this, tag).filter { it.level > 0 }
    if (list.isEmpty()) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val ups = Levels.ups(this, tag, list)
    val raised = ups.map { it.standing.id }.toSet()
    // The ones played lately, the closest to a level first; a brawler last touched weeks ago is no goal.
    val lately = Tally.battles(this, tag).asReversed().map { it.bid }.filter { it > 0 }.distinct().take(12)
    val close = list.filter { it.id in lately && it.id !in raised }.sortedWith(compareBy<Levels.Standing> { it.left }.thenByDescending { it.level })
    val shown = (ups.map { it.standing } + close + list.filter { it.id !in raised && it !in close }).take(4)
    val meta = Battles.meta(this)
    val names = Brawlers.all(this).associateBy { it.id }
    // On the card, not the box: it goes with every repaint, and its clock with it.
    val card = Ui.card(this, 10)
    val clock = if (Supporter.active(this)) FrameClock(card) else null
    box.addView(
        card.apply {
            if (ups.isNotEmpty()) background = Ui.rounded(this@paintHomeLevels, getColor(R.color.surface), 18, 3, Ui.GOLD)
            addView(Ui.heading(this@paintHomeLevels, R.drawable.ic_brawlers, getString(R.string.lvl_title), getString(R.string.widget_rewards_link)) { LevelsActivity.open(this@paintHomeLevels, "home") })
            addView(
                Ui.row(this@paintHomeLevels, 10).apply {
                    gravity = Gravity.TOP
                    for (s in shown) addView(
                        Ui.column(this@paintHomeLevels, 3).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            val up = s.id in raised
                            val name = names[s.id]?.name ?: BattleUi.brawler(this@paintHomeLevels, meta, s.id)
                            val frame = LevelFrameView(this@paintHomeLevels).apply { show(this@paintHomeLevels, names[s.id]?.icon ?: BattleUi.faceUrl(meta, s.id), s.level, name) }
                            addView(frame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                            clock?.add(frame)
                            addView(Ui.text(this@paintHomeLevels, name, 12f, BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                            if (up) {
                                addView(Ui.text(this@paintHomeLevels, getString(R.string.lvl_up), 11.5f, Ui.GOLD, bold = true, lines = 2).apply { gravity = Gravity.CENTER })
                            } else {
                                addView(levelBar(this@paintHomeLevels, s, 6))
                                addView(Ui.text(this@paintHomeLevels, "${s.count.wins}/${s.next}", 10.5f, Ui.MUTED, lines = 1).apply { gravity = Gravity.CENTER })
                            }
                            isClickable = true
                            isFocusable = true
                            // A level-up is shown with the others; a brawler still on its way opens on its own card.
                            setOnClickListener { LevelsActivity.open(this@paintHomeLevels, "home_brawler", if (up) 0 else s.id) }
                        }.grow(),
                    )
                    for (i in shown.size until 4) addView(View(this@paintHomeLevels).grow())
                },
            )
            // 2.2: the map that moves next, or the one that just did.
            val maps = Levels.maps(this@paintHomeLevels, tag).filter { it.level > 0 }
            val up = Levels.ups(this@paintHomeLevels, tag, maps, maps = true).firstOrNull()?.standing
            val played = Battles.of(this@paintHomeLevels, tag).asSequence().filter { it.ranked }.mapNotNull { it.map }.distinct().take(8).toSet()
            (up ?: maps.filter { it.map in played }.minWithOrNull(compareBy<Levels.Standing> { it.left }.thenByDescending { it.level }) ?: maps.firstOrNull())?.let { s ->
                addView(Ui.line(this@paintHomeLevels))
                addView(
                    Ui.row(this@paintHomeLevels, 11).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        val name = BattleUi.map(meta, s.map) ?: ""
                        val frame = LevelFrameView(this@paintHomeLevels).apply { show(this@paintHomeLevels, meta.maps[s.map]?.icon, s.level, name) }
                        addView(frame, LinearLayout.LayoutParams(Ui.px(this@paintHomeLevels, 52), LinearLayout.LayoutParams.WRAP_CONTENT))
                        clock?.add(frame)
                        addView(
                            Ui.column(this@paintHomeLevels, 4).apply {
                                addView(Ui.text(this@paintHomeLevels, name, 14.5f, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                                if (up != null) addView(Ui.text(this@paintHomeLevels, getString(R.string.lvl_up), 13f, Ui.GOLD, bold = true, lines = 1))
                                else addView(levelBar(this@paintHomeLevels, s, 7))
                            }.grow(),
                        )
                        if (up == null) addView(Ui.text(this@paintHomeLevels, "${s.count.wins}/${s.next}", 12.5f, Ui.MUTED, bold = true, lines = 1))
                        addView(Ui.icon(this@paintHomeLevels, R.drawable.ic_next, 16))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { LevelsActivity.open(this@paintHomeLevels, "home_map", maps = true) }
                    },
                )
            }
        },
    )
    gameType(box)
}
