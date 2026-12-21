package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.NumberFormat

/** A lost draft with every brawler that could have stood in the player's three places (2.2, /api/bubble/redraft). */
internal class Redraft(
    /** The draft as it was, 0-100: the coach's own number. */
    val chance: Double,
    val slots: List<Slot>,
    val theirs: List<Int>,
    val brawlers: Map<Int, Brawlers.One>,
) {
    /** A brawler in that place: the draft's [chance], its win rate on the [map], and whom of theirs it does well against. */
    data class Try(val id: Int, val chance: Double, val map: Double?, val beats: List<Int>)

    /** One of the three places: who stood there, and the rest, best first. */
    class Slot(val id: Int, val tries: List<Try>) {
        val best get() = tries.firstOrNull()
    }

    companion object {
        /** Off the main thread. The reads behind it move slowly, so one answer does for as long as the page is open. */
        fun fetch(context: Context, tag: String, g: Battles.Game): Redraft? {
            val url = "${Http.SITE}/api/bubble/redraft?tag=$tag&lang=${AppLang.current(context)}&g=${URLEncoder.encode(Coach.line(g), "UTF-8")}"
            return Http.get(url).takeIf { it.code == 200 }?.body?.let { runCatching { parse(it) }.getOrNull() }
        }

        fun parse(body: String): Redraft {
            val j = JSONObject(body)
            fun ints(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optInt(it) }
            fun objects(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
            return Redraft(
                chance = j.getDouble("chance"),
                slots = objects(j.getJSONArray("slots")).map { s ->
                    Slot(s.getInt("id"), objects(s.getJSONArray("tries")).map { Try(it.getInt("id"), it.getDouble("c"), if (it.isNull("m")) null else it.optDouble("m"), ints(it.optJSONArray("b"))) })
                },
                theirs = ints(j.getJSONArray("theirs")),
                brawlers = objects(j.getJSONArray("brawlers")).associate { o -> o.getInt("id").let { it to Brawlers.One(it, o.optString("n"), o.optString("i").takeIf { u -> u.startsWith("https://") }, null) } },
            ).also { require(it.slots.size == 3 && it.theirs.size == 3) }
        }
    }
}

/**
 * Redraft a loss (2.2, owner 2026-12-16: "this is all fun, do that"): the
 * lost draft on the table again. A tap on one of the player's three picks
 * takes it out, a tap on a brawler puts it in, and the chance moves. What was
 * tried keeps its number; the best one is there to be found, or shown.
 */
class RedraftActivity : AppCompatActivity() {

    companion object {
        private const val RED = 0xFFE5394F.toInt()
        private const val BLUE = 0xFF2F8BFF.toInt()

        fun open(context: Context, tag: String, t: String) =
            context.startActivity(Intent(context, RedraftActivity::class.java).putExtra(BattleActivity.TAG, tag).putExtra(BattleActivity.GAMES, t))
    }

    private lateinit var page: Page
    private lateinit var tag: String
    private var game: Battles.Game? = null
    private var draft: Redraft? = null
    private var meta = Battles.Meta()

    /** The place being changed, and who stands there now (null: who was picked). */
    private var slot = 0
    private var now: Redraft.Try? = null
    /** What has been tried in each place. */
    private val tried = List(3) { LinkedHashSet<Int>() }
    /** Places whose numbers are all on the table, shown on request or because the best was found. */
    private val shown = BooleanArray(3)

    private var top: View? = null
    private var big: TextView? = null
    private var delta: TextView? = null
    private var bar: View? = null
    private var mineRow: LinearLayout? = null
    private var why: LinearLayout? = null
    private var pool: LinearLayout? = null
    private var said = 0.0
    private var leaving = false

    /** 2.3: leaving a redraft that was on screen is a pause for a full-screen ad (Ads.between). */
    override fun finish() {
        if (leaving || draft == null) return super.finish()
        leaving = true
        Ads.between(this, "redraft") { super.finish() }
    }
    private var run: ValueAnimator? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ads.loadBetween(this)
        tag = intent.getStringExtra(BattleActivity.TAG) ?: ""
        page = Page(this, getString(R.string.rd_title), Triple(R.drawable.ic_share, getString(R.string.roast_share)) { share() })
        load()
    }

    private fun load() {
        page.content.removeAllViews()
        page.content.addView(Ui.skeleton(this, listOf(250, 60, 320)).below(4))
        val app = applicationContext
        val t = intent.getStringExtra(BattleActivity.GAMES) ?: ""
        Thread {
            val g = Battles.of(app, tag).firstOrNull { it.t == t }?.takeIf { Coach.can(it) }
            val names = Battles.meta(app)
            val got = g?.let { runCatching { Redraft.fetch(app, tag, it) }.getOrNull() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (g == null) {
                    finish()
                    return@runOnUiThread
                }
                game = g
                meta = names
                draft = got
                if (got == null) failed() else {
                    said = got.chance
                    Stats.event(this, "app_redraft_open")
                    paint()
                    Ui.enter(page.content)
                }
            }
        }.start()
    }

    private fun failed() {
        page.content.removeAllViews()
        page.content.addView(
            Ui.card(this).apply {
                addView(Ui.text(this@RedraftActivity, getString(R.string.panel_retry), 15f).apply { gravity = Gravity.CENTER })
                isClickable = true
                isFocusable = true
                setOnClickListener { load() }
            }.below(4),
        )
        FeedView.gameType(this, page.content)
    }

    private fun share(points: Double): String = percent().format(points / 100)
    private fun percent(): NumberFormat = NumberFormat.getPercentInstance(BattleUi.locale(this)).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }

    private fun name(id: Int): String = draft?.brawlers?.get(id)?.name?.takeIf { it.isNotEmpty() } ?: BattleUi.brawler(this, meta, id)
    private fun one(id: Int): Brawlers.One = draft?.brawlers?.get(id) ?: Brawlers.One(id, name(id), BattleUi.faceUrl(meta, id), null)

    // ------------------------------------------------------------------ the table

    private fun paint() {
        val d = draft ?: return
        val g = game ?: return
        val content = page.content
        content.removeAllViews()
        val (frame, body) = Ui.hero(this, 0xFF24408F.toInt())
        top = frame
        body.gravity = Gravity.CENTER_HORIZONTAL
        val place = listOfNotNull(BattleUi.map(meta, g.map), BattleUi.mode(this, meta, g.mode)).joinToString(" · ")
        body.addView(Ui.text(this, place, 14f, 0xFFDCE6FF.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        big = Ui.text(this, share(said), 52f, bold = true, lines = 1).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        body.addView(big)
        delta = Ui.text(this, "", 14.5f, 0xFFDCE6FF.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER }
        body.addView(delta)
        val track = FrameLayout(this).apply {
            background = Ui.rounded(this@RedraftActivity, RED, 14, 0)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this@RedraftActivity, 14))
        }
        // As wide as the chance: scaled, so it moves with the number.
        val part = View(this).apply {
            setBackgroundColor(BLUE)
            pivotX = 0f
        }
        bar = part
        track.addView(part, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) track.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ -> part.pivotX = (r - l).toFloat() }
        body.addView(track.below(4))
        mineRow = Ui.row(this, 12).apply { gravity = Gravity.CENTER }
        body.addView(mineRow!!.below(8))
        body.addView(Ui.icon(this, R.drawable.ic_versus, 30).apply { layoutParams = LinearLayout.LayoutParams(Ui.px(this@RedraftActivity, 30), Ui.px(this@RedraftActivity, 30)) })
        body.addView(
            Ui.row(this, 12).apply {
                gravity = Gravity.CENTER
                for (id in d.theirs) addView(place(id, RED, 56, on = false, changed = false, you = false))
            },
        )
        content.addView(frame)
        why = Ui.column(this, 6)
        content.addView(why!!.below(12))
        pool = Ui.column(this)
        content.addView(pool!!.below(6))
        table(false)
        FeedView.gameType(this, content)
    }

    /** One brawler of a team, with its name under it. */
    private fun place(id: Int, rim: Int, size: Int, on: Boolean, changed: Boolean, you: Boolean): View = Ui.column(this, 3).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@RedraftActivity, size + 22), LinearLayout.LayoutParams.WRAP_CONTENT)
        addView(WeeklyUi.face(this@RedraftActivity, one(id), size, if (on) Ui.GOLD else if (changed) Ui.VICTORY else rim))
        addView(Ui.text(this@RedraftActivity, name(id), 12f, if (on) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        if (you) addView(Ui.text(this@RedraftActivity, getString(R.string.you), 10.5f, Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
    }

    /** Everything a tap changes: the three, the chance, the reasons and the board. */
    private fun table(moved: Boolean) {
        val d = draft ?: return
        val row = mineRow ?: return
        val chance = now?.chance ?: d.chance
        row.removeAllViews()
        for ((i, s) in d.slots.withIndex()) {
            val here = i == slot
            val id = if (here) now?.id ?: s.id else s.id
            row.addView(
                place(id, BLUE, if (here) 66 else 56, on = here, changed = false, you = i == 0).apply {
                    isClickable = true
                    isFocusable = true
                    isSelected = here
                    if (!here) setOnClickListener {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        slot = i
                        now = null
                        table(false)
                    }
                    if (here && moved) {
                        scaleX = 1.35f
                        scaleY = 1.35f
                        animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(OvershootInterpolator(2f)).start()
                    }
                },
            )
        }
        count(chance)
        delta?.apply {
            val by = Math.round((chance - d.chance) * 10) / 10.0
            text = if (now == null) getString(R.string.battle_chance) else "${getString(R.string.rd_was, share(d.chance))} (${if (by > 0) "+" else if (by < 0) "−" else "±"}${NumberFormat.getNumberInstance(BattleUi.locale(this@RedraftActivity)).format(Math.abs(by))})"
            setTextColor(if (now == null || by == 0.0) 0xFFDCE6FF.toInt() else if (by > 0) 0xFF8CF5BE.toInt() else 0xFFFFB3BC.toInt())
        }
        reasons()
        board()
        FeedView.gameType(this, page.content)
    }

    private fun count(to: Double) {
        run?.cancel()
        val from = said
        fun set(v: Double) {
            said = v
            big?.text = share(v)
            big?.setTextColor(if (v > 50) Ui.GOLD else BattleUi.INK)
            bar?.scaleX = (v / 100).toFloat()
        }
        if (from == to) return set(to)
        run = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = android.view.animation.DecelerateInterpolator(1.8f)
            addUpdateListener { set(from + (to - from) * (it.animatedValue as Float)) }
            start()
        }
    }

    /** Why the brawler on the table does better or worse, or what to do first. */
    private fun reasons() {
        val box = why ?: return
        val t = now
        box.removeAllViews()
        if (t == null) {
            box.addView(Ui.text(this, getString(R.string.rd_hint, name(draft!!.slots[slot].id)), 15.5f, Ui.GOLD, bold = true, lines = 3).apply { gravity = Gravity.CENTER })
            return
        }
        fun line(icon: Int, text: String) = box.addView(
            Ui.row(this, 8).apply {
                gravity = Gravity.CENTER
                addView(Ui.icon(this@RedraftActivity, icon, 20))
                addView(Ui.text(this@RedraftActivity, text, 14f, lines = 2))
            },
        )
        if (t.id == draft!!.slots[slot].best?.id && t.chance > draft!!.chance) line(R.drawable.pin_goat, getString(R.string.rd_found))
        if (t.map != null) line(R.drawable.fk_map, getString(R.string.coach_map_only, share(t.map)))
        if (t.beats.isNotEmpty()) line(R.drawable.fk_fist, getString(R.string.coach_beats, t.beats.joinToString(", ") { name(it) }))
    }

    // ------------------------------------------------------------------ the board

    private fun board() {
        val d = draft ?: return
        val box = pool ?: return
        val s = d.slots[slot]
        box.removeAllViews()
        if (s.tries.isEmpty()) {
            box.addView(Ui.text(this, getString(R.string.od_perfect), 14.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }.below(10))
            return
        }
        // With the numbers on the table the best stands first; before that by name, which gives nothing away.
        val rows = if (shown[slot]) s.tries else s.tries.sortedBy { name(it.id) }
        val none = (s.best?.chance ?: 0.0) <= d.chance
        if (shown[slot] && none) box.addView(Ui.text(this, getString(R.string.od_perfect), 14.5f, bold = true).apply { gravity = Gravity.CENTER }.below(6))
        if (!shown[slot]) box.addView(
            Ui.button(this, getString(R.string.rd_show), gold = false) {
                shown[slot] = true
                Stats.event(this, "app_redraft_show", mapOf("tried" to tried[slot].size))
                if (none) table(false) else put(s.tries.first())
            }.below(4),
        )
        val width = resources.configuration.screenWidthDp
        val across = if (width >= 600) 10 else if (width >= 480) 8 else if (Ui.room(this) < 340) 5 else 6
        for (group in rows.chunked(across)) box.addView(
            Ui.row(this, 6).apply {
                gravity = Gravity.TOP
                for (t in group) addView(choice(t, d.chance).grow())
                for (i in group.size until across) addView(View(this@RedraftActivity).grow())
            }.below(8),
        )
    }

    private fun choice(t: Redraft.Try, was: Double): View = Ui.column(this, 1).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val on = now?.id == t.id
        val known = shown[slot] || t.id in tried[slot]
        addView(
            object : FrameLayout(this@RedraftActivity) {
                // Square, whatever width its place in the row has.
                override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
            }.apply {
                background = Ui.rounded(this@RedraftActivity, getColor(R.color.surface_3), 12, 2, if (on) Ui.GOLD else Ui.OUTLINE)
                val edge = Ui.px(this@RedraftActivity, if (on) 3 else 2)
                setPadding(edge, edge, edge, edge)
                addView(
                    ImageView(this@RedraftActivity).apply {
                        background = Ui.rounded(this@RedraftActivity, getColor(R.color.surface_3), 10, 0)
                        clipToOutline = true
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        Ui.load(this@RedraftActivity, this, one(t.id).icon)
                    },
                    FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
                )
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            },
        )
        addView(Ui.text(this@RedraftActivity, name(t.id), 10f, if (on) Ui.GOLD else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        addView(
            Ui.text(this@RedraftActivity, if (known) BattleUi.percent(this@RedraftActivity, t.chance / 100) else " ", 12f, if (t.chance > was) Ui.VICTORY else 0xFFFF9AA6.toInt(), bold = true, lines = 1)
                .apply { gravity = Gravity.CENTER },
        )
        isClickable = true
        isFocusable = true
        isSelected = on
        setOnClickListener { if (on) put(null) else put(t) }
    }

    private fun put(t: Redraft.Try?) {
        val d = draft ?: return
        now = t
        page.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val best = d.slots[slot].best
        val found = t != null && t.id == best?.id && t.chance > d.chance && !shown[slot]
        if (t != null) tried[slot] += t.id
        if (found) shown[slot] = true
        table(t != null)
        if (t != null) page.scroll.smoothScrollTo(0, 0)
        if (!found) return
        Stats.event(this, "app_redraft_found", mapOf("tried" to tried[slot].size))
        val fx = BubbleFx.preview(this, if (Supporter.active(this)) BubbleLook.fxStyle(this) else "confetti", Ui.px(this, 60).toFloat())
        val side = resources.displayMetrics.widthPixels
        page.root.addView(fx, FrameLayout.LayoutParams(side, side, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Ui.px(this@RedraftActivity, 20) })
        fx.start { page.root.removeView(fx) }
    }

    private fun share() {
        val card = top ?: return
        val d = draft ?: return
        Stats.event(this, "app_redraft_share")
        ViewShot.share(this, card, "redraft", getString(R.string.rd_share_text, share(d.chance), share(now?.chance ?: d.chance)))
    }
}

/** The way into it, from a lost match and from the top of Battles. */
internal object RedraftUi {
    fun card(activity: Activity, tag: String, g: Battles.Game, face: View, title: String, from: String): View = Ui.row(activity, 12).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1F6FB8.toInt(), 0xFF1B2A6B.toInt())).apply {
            cornerRadius = Ui.px(activity, 18).toFloat()
            setStroke(Ui.px(activity, 2), Ui.GOLD)
        }
        val p = Ui.px(activity, 12)
        setPadding(p, p, p, p)
        addView(face)
        addView(
            Ui.column(activity, 1).apply {
                addView(Ui.text(activity, title, 17f, bold = true, lines = 1))
                addView(Ui.text(activity, activity.getString(R.string.rd_open_sub), 13.5f, 0xFFDCE9FF.toInt(), lines = 2))
            }.grow(),
        )
        addView(Ui.icon(activity, R.drawable.ic_next, 20))
        isClickable = true
        isFocusable = true
        setOnClickListener {
            Stats.event(activity, "app_redraft_tap", mapOf("from" to from))
            RedraftActivity.open(activity, tag, g.t)
        }
    }
}
