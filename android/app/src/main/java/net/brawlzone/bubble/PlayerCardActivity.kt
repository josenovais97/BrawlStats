package net.brawlzone.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * A Player Card on its own page (2.0): the player's, or a friend's.
 *
 * The first time it lies face down and is opened with a tap. After that it
 * turns with the phone and the finger, with what each number means below it,
 * the one to work on, the finishes a Bubble Supporter can wear, how it moved
 * day by day, and the squad's cards. A friend's card is set beside the
 * player's own, number by number.
 */
class PlayerCardActivity : AppCompatActivity(), SensorEventListener {

    companion object {
        private const val TAG = "tag"
        private const val FROM = "from"
        private const val FINISH = "finish"
        /** Days of the line everyone sees; a Supporter sees all of them. */
        private const val FREE_DAYS = 30

        /** [finish]: one of the foils to show the player's card in (the Supporter page). */
        fun open(context: Context, tag: String, from: String, finish: String? = null) =
            context.startActivity(Intent(context, PlayerCardActivity::class.java).putExtra(TAG, tag).putExtra(FROM, from).putExtra(FINISH, finish))
    }

    private lateinit var stage: FrameLayout
    private lateinit var rest: LinearLayout
    private lateinit var card: PlayerCardView
    private lateinit var rays: Rays
    private lateinit var tag: String
    private var data: Rating.Data? = null
    private var finish: CardFinish? = null
    private var mine = false
    private var opening = false
    private var wide = 0

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    private var leaving = false

    /** 2.3: leaving the Player Card is a pause for a full-screen ad (Ads.between). */
    override fun finish() {
        if (leaving || !::tag.isInitialized || tag.isEmpty()) return super.finish()
        leaving = true
        Ads.between(this, "card") { super.finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tag = intent.getStringExtra(TAG).orEmpty().ifEmpty { Account.tag(this) }
        if (tag.isEmpty()) {
            finish()
            return
        }
        mine = tag == Account.tag(this)
        if (mine) finish = intent.getStringExtra(FINISH)?.let { CardFinish.foil(it) }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = Ui.column(this).apply { setBackgroundResource(R.drawable.bg_screen) }
        root.addView(
            Ui.row(this, 6).apply {
                setPadding(Ui.px(context, 8), Ui.px(context, 4), Ui.px(context, 8), Ui.px(context, 4))
                addView(round(R.drawable.ic_back, getString(R.string.back)) { finish() })
                addView(Ui.text(context, getString(R.string.card_title), 20f, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }.grow())
                addView(round(R.drawable.ic_share, getString(R.string.roast_share)) { share() })
            },
        )
        val content = Ui.column(this).apply {
            clipChildren = false
            setPadding(Ui.px(context, 16), 0, Ui.px(context, 16), Ui.px(context, 28))
        }
        root.addView(
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                clipChildren = false
                addView(content)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        // The card takes what the screen gives it, with room for what is below to show.
        val metrics = resources.displayMetrics
        wide = minOf(metrics.widthPixels - Ui.px(this, 72), (metrics.heightPixels * 0.56f * PlayerCardView.W / PlayerCardView.H).toInt(), Ui.px(this, 320))
        val tall = (wide * PlayerCardView.H / PlayerCardView.W).toInt()
        stage = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        rays = Rays(this)
        // Drawn at half its size (Rays.SCALE): it is all soft edges, and a quarter of the picture to keep.
        val glow = ((tall + Ui.px(this, 220)) / Rays.SCALE).toInt()
        stage.addView(rays, FrameLayout.LayoutParams(glow, glow, Gravity.CENTER))
        card = PlayerCardView(this).apply {
            alive = true
            cameraDistance = 11000f * metrics.density / 2
        }
        stage.addView(card, FrameLayout.LayoutParams(wide, tall, Gravity.CENTER))
        content.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tall + Ui.px(this, 34)))
        rest = Ui.column(this)
        content.addView(rest)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        touch()
        FeedView.gameType(this, root)
        Stats.event(this, "app_card_open", mapOf("from" to (intent.getStringExtra(FROM) ?: ""), "you" to mine))

        val kept = Rating.last(this, tag)
        if (kept != null) show(kept) else {
            card.visibility = View.INVISIBLE
            rest.addView(Ui.skeleton(this, listOf(64, 260)))
        }
        if (kept == null || Rating.stale(this, tag)) ask()
    }

    private fun round(icon: Int, label: String, onTap: () -> Unit): View = FrameLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@PlayerCardActivity, 48), Ui.px(this@PlayerCardActivity, 48))
        contentDescription = label
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
        addView(Ui.icon(this@PlayerCardActivity, icon, 26), FrameLayout.LayoutParams(Ui.px(this@PlayerCardActivity, 26), Ui.px(this@PlayerCardActivity, 26), Gravity.CENTER))
    }

    private fun ask() {
        val app = applicationContext
        Thread {
            val got = runCatching { Rating.fetch(app, tag) }.getOrNull()
            // The player's own card too, to set a friend's beside.
            val own = Account.tag(app)
            if (!mine && own.isNotEmpty() && Rating.stale(app, own)) runCatching { Rating.fetch(app, own) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (got != null) show(got) else if (data == null) failed()
            }
        }.start()
    }

    private fun failed() {
        rest.removeAllViews()
        rest.addView(
            Ui.card(this, 10).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(Ui.icon(this@PlayerCardActivity, R.drawable.pin_question, 64))
                addView(Ui.text(this@PlayerCardActivity, getString(R.string.panel_retry), 15f, Ui.MUTED).apply { gravity = Gravity.CENTER })
                isClickable = true
                isFocusable = true
                setOnClickListener { ask() }
            },
        )
        FeedView.gameType(this, rest)
    }

    private fun show(d: Rating.Data) {
        // Mid-reveal: the new numbers wait for the next look.
        if (opening) return
        data = d
        val worn = finish ?: Rating.finish(this, d)
        card.visibility = View.VISIBLE
        card.show(this, d, worn)
        rays.color = worn.glow
        val first = mine && d.ready && !Rating.opened(this, tag)
        if (first) faceDown() else paint(d)
    }

    // ------------------------------------------------------------- the first look

    private fun faceDown() {
        card.faceUp = false
        card.dealt = 0f
        card.counting = 0
        rest.removeAllViews()
        rest.addView(
            Ui.text(this, getString(R.string.card_open), 22f, Ui.GOLD, bold = true, lines = 1).apply {
                gravity = Gravity.CENTER
                val beat = ValueAnimator.ofFloat(1f, 1.07f).apply {
                    duration = 620
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener {
                        scaleX = it.animatedValue as Float
                        scaleY = it.animatedValue as Float
                    }
                }
                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = beat.start()
                    override fun onViewDetachedFromWindow(v: View) = beat.cancel()
                })
            }.below(10),
        )
        FeedView.gameType(this, rest)
    }

    /** Three knocks, the turn, the number counting up, then the six stats one after the other. */
    private fun reveal() {
        val d = data ?: return
        if (opening || card.faceUp) return
        opening = true
        Rating.markOpened(this, tag)
        Stats.event(this, "app_card_reveal", mapOf("overall" to d.overall, "type" to d.type))
        rest.animate().alpha(0f).setDuration(180).start()
        rays.burst()
        val knock = ValueAnimator.ofFloat(0f, 3f).apply {
            duration = 900
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                card.rotation = (sin(t * 2 * PI) * (2.5 + t * 2)).toFloat()
                card.scaleX = 1f + t * 0.02f
                card.scaleY = card.scaleX
            }
        }
        for (k in 0L..2L) card.postDelayed({ card.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }, 80 + k * 300)
        knock.start()
        card.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            card.rotation = 0f
            card.animate().rotationY(90f).setDuration(170).setInterpolator(LinearInterpolator()).withEndAction {
                card.faceUp = true
                card.rotationY = -90f
                card.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                card.animate().rotationY(0f).scaleX(1f).scaleY(1f).setDuration(620).setInterpolator(OvershootInterpolator(1.6f)).withEndAction { deal(d) }.start()
                val fx = BubbleFx.preview(this, if (Supporter.active(this)) BubbleLook.fxStyle(this) else "confetti", wide / 2f)
                stage.addView(fx, FrameLayout.LayoutParams(wide * 2, wide * 2, Gravity.CENTER))
                fx.start { stage.removeView(fx) }
            }.start()
        }, 900)
    }

    private fun deal(d: Rating.Data) {
        ValueAnimator.ofInt(0, d.overall).apply {
            duration = 1100
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { card.counting = it.animatedValue as Int }
            start()
        }
        ValueAnimator.ofFloat(0f, 6f).apply {
            duration = 1500
            startDelay = 700
            interpolator = LinearInterpolator()
            addUpdateListener { card.dealt = it.animatedValue as Float }
            start()
        }
        card.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            card.counting = null
            card.dealt = 6f
            opening = false
            paint(d)
            rest.alpha = 0f
            rest.translationY = Ui.px(this, 30).toFloat()
            rest.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(DecelerateInterpolator()).start()
        }, 2400)
    }

    // ------------------------------------------------------------------- below it

    private fun paint(d: Rating.Data) {
        rest.removeAllViews()
        rest.alpha = 1f
        card.faceUp = true
        card.counting = null
        card.dealt = 6f
        if (!d.ready) {
            rest.addView(Ui.text(this, getString(R.string.card_few), 16f, bold = true).apply { gravity = Gravity.CENTER }.below(8))
            if (mine) squad()
            FeedView.gameType(this, rest)
            return
        }
        moved(d)
        if (mine) {
            rest.addView(Ui.button(this, getString(R.string.card_share)) { share() }.below(12))
        } else {
            Rating.last(this, Account.tag(this))?.takeIf { it.ready }?.let { compare(it, d) }
        }
        range(d)
        numbers(d)
        if (mine) {
            tip(d)
            if (Ads.SOLD) finishes(d)
            line()
            squad()
        }
        FeedView.gameType(this, rest)
    }

    /** "+2 this week". */
    private fun moved(d: Rating.Data) {
        val change = if (mine) Rating.change(this, tag) else null
        val text = when {
            change == null -> return
            change > 0 -> getString(R.string.card_up, change)
            change < 0 -> getString(R.string.card_down, -change)
            else -> getString(R.string.card_same)
        }
        rest.addView(
            Ui.text(this, text, 15f, if (change != null && change > 0) BattleUi.WIN else Ui.MUTED, bold = true, lines = 3).apply { gravity = Gravity.CENTER }.below(6),
        )
    }

    private fun whole(n: Int) = java.text.NumberFormat.getIntegerInstance(BattleUi.locale(this)).format(n)

    private fun scoreColor(score: Int) = if (score >= 90) Ui.GOLD else if (score >= 70) BattleUi.WIN else if (score >= 55) 0xFF8FB4FF.toInt() else BattleUi.LOSE

    /** Where the overall stands between the first and last card of the rank, and what the next rank starts at. */
    private fun range(d: Rating.Data) {
        val b = d.band ?: return
        val metal = CardFinish.rank(d.rankIndex).metal[1]
        rest.addView(
            Ui.card(this, 10).apply {
                addView(Ui.heading(this@PlayerCardActivity, R.drawable.ic_ranked, getString(R.string.card_rank_first)))
                addView(
                    Ui.row(this@PlayerCardActivity, 10).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        fun badge(url: String?, faded: Boolean) = Ui.image(this@PlayerCardActivity, 46, 0).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            if (faded) alpha = 0.55f
                            Ui.load(this@PlayerCardActivity, this, url)
                        }
                        addView(badge(d.rankIcon, false))
                        addView(
                            Ui.column(this@PlayerCardActivity, 4).apply {
                                addView(
                                    Ui.row(this@PlayerCardActivity, 6).apply {
                                        addView(Ui.text(this@PlayerCardActivity, b.from.toString(), 14f, Ui.MUTED, bold = true, lines = 1).grow())
                                        addView(Ui.text(this@PlayerCardActivity, d.overall.toString(), 22f, metal, bold = true, lines = 1))
                                        addView(Ui.text(this@PlayerCardActivity, b.to.toString(), 14f, Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.END }.grow())
                                    },
                                )
                                addView(Ui.bar(this@PlayerCardActivity, ((d.overall - b.from + 1).toDouble() / (b.to - b.from + 1)).coerceIn(0.06, 1.0), metal, 12))
                            }.grow(),
                        )
                        if (b.nextIcon != null) addView(badge(b.nextIcon, true))
                    },
                )
                addView(Ui.text(this@PlayerCardActivity, getString(R.string.card_range, b.rank, b.from, b.to), 15f, bold = true))
                if (b.next != null) addView(Ui.text(this@PlayerCardActivity, getString(R.string.card_range_next, b.next, b.nextFrom), 13.5f, Ui.MUTED))
            }.below(14),
        )
    }

    /** The six numbers in words: how far up each one is. */
    private fun numbers(d: Rating.Data) {
        val box = Ui.card(this, 13)
        box.addView(Ui.heading(this, R.drawable.fk_podium, getString(R.string.card_against, whole(d.players))))
        for (kind in Rating.STATS) {
            val s = d.stat(kind.key) ?: continue
            box.addView(
                Ui.row(this, 11).apply {
                    addView(Ui.icon(this@PlayerCardActivity, kind.icon, 30))
                    addView(
                        Ui.column(this@PlayerCardActivity, 5).apply {
                            addView(
                                Ui.row(this@PlayerCardActivity, 6).apply {
                                    addView(Ui.text(this@PlayerCardActivity, getString(kind.label), 15f, bold = true, lines = 1).grow())
                                    addView(Ui.text(this@PlayerCardActivity, getString(R.string.card_top, s.top), 12.5f, Ui.MUTED, lines = 1))
                                },
                            )
                            addView(Ui.bar(this@PlayerCardActivity, (s.score - 35) / 64.0, scoreColor(s.score), 9))
                        }.grow(),
                    )
                    addView(
                        Ui.text(this@PlayerCardActivity, s.score.toString(), 23f, scoreColor(s.score), bold = true, lines = 1).apply {
                            gravity = Gravity.END
                            minWidth = Ui.px(this@PlayerCardActivity, 34)
                        },
                    )
                },
            )
        }
        box.addView(Ui.text(this, getString(R.string.card_same_brawlers, d.days), 12.5f, Ui.MUTED))
        rest.addView(box.below(14))
    }

    private fun tip(d: Rating.Data) {
        val low = Rating.weakest(d) ?: return
        val kind = Rating.kind(low.key)
        rest.addView(
            Ui.card(this, 8).apply {
                addView(Ui.heading(this@PlayerCardActivity, R.drawable.pin_brain, getString(R.string.card_work, getString(kind.label))))
                addView(Ui.text(this@PlayerCardActivity, getString(kind.tip), 14.5f))
            }.below(12),
        )
        // 2.5: the matches behind it.
        if (mine) rest.addView(StuckUi.link(this, "card").below(12))
    }

    /** The player's card in each foil. A Supporter wears the one they tap; anyone else sees their own card in it. */
    private fun finishes(d: Rating.Data) {
        val active = Supporter.active(this)
        val box = Ui.card(this, 10)
        box.addView(Ui.heading(this, R.drawable.fk_supporter, getString(R.string.card_finish)))
        box.addView(Ui.text(this, getString(R.string.card_finish_body), 13.5f, Ui.MUTED))
        val cells = mutableListOf<Pair<CardFinish, FrameLayout>>()
        var buy: View? = null
        fun mark() {
            val on = finish ?: Rating.finish(this, d)
            for ((f, cell) in cells) cell.background = if (f.key == on.key) Ui.rounded(this, 0x33FFC53D, 14, 2, Ui.GOLD) else null
            buy?.visibility = if (!active && on.foil != null) View.VISIBLE else View.GONE
        }
        // Without the purchase the card's own finish is first, to go back to.
        val all = if (active) CardFinish.FOILS else listOf(CardFinish.rank(d.rankIndex)) + CardFinish.FOILS
        box.addView(
            Ui.strip(this, 6) {
                for (f in all) {
                    val small = PlayerCardView(this@PlayerCardActivity, compact = true)
                    small.show(this@PlayerCardActivity, d, f)
                    val pad = Ui.px(this@PlayerCardActivity, 6)
                    val cell = FrameLayout(this@PlayerCardActivity).apply {
                        setPadding(pad, pad, pad, pad)
                        contentDescription = getString(f.label)
                        isClickable = true
                        isFocusable = true
                        addView(small, FrameLayout.LayoutParams(Ui.px(this@PlayerCardActivity, 76), Ui.px(this@PlayerCardActivity, 112)))
                        setOnClickListener {
                            finish = f
                            card.show(this@PlayerCardActivity, d, f)
                            rays.color = f.glow
                            (stage.parent.parent as ScrollView).smoothScrollTo(0, 0)
                            spin()
                            if (active) Supporter.setTheme(this@PlayerCardActivity, f.key)
                            Stats.event(this@PlayerCardActivity, "app_card_finish", mapOf("finish" to f.key.ifEmpty { "gold" }, "supporter" to active))
                            mark()
                        }
                    }
                    cells += f to cell
                    addView(cell)
                }
            },
        )
        if (!active) buy = Ui.button(this, getString(R.string.card_finish_get)) {
            SupporterActivity.open(this, "card_finish", getString(R.string.card_finish_body))
        }.also { box.addView(it) }
        // The brawler on it.
        box.addView(Ui.line(this))
        box.addView(
            Ui.row(this, 10).apply {
                minimumHeight = Ui.px(this@PlayerCardActivity, 48)
                addView(Ui.icon(this@PlayerCardActivity, R.drawable.fk_player, 30))
                addView(
                    Ui.column(this@PlayerCardActivity).apply {
                        addView(Ui.text(this@PlayerCardActivity, getString(R.string.card_brawler), 15f, bold = true, lines = 1))
                        d.brawlerName?.let { addView(Ui.text(this@PlayerCardActivity, it, 13f, Ui.MUTED, lines = 1)) }
                    }.grow(),
                )
                addView(Ui.icon(this@PlayerCardActivity, if (active) R.drawable.ic_next else R.drawable.ic_lock, 18))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (!active) {
                        SupporterActivity.open(this@PlayerCardActivity, "card_brawler", getString(R.string.card_brawler_lead))
                        return@setOnClickListener
                    }
                    Face.pickCover(this@PlayerCardActivity) {
                        val app = applicationContext
                        Thread {
                            // The site draws the card with it once it knows.
                            Supporter.sync(app)
                            val got = Rating.fetch(app, this@PlayerCardActivity.tag)
                            runOnUiThread { if (got != null && !isFinishing && !isDestroyed) show(got) }
                        }.start()
                    }
                }
            },
        )
        mark()
        rest.addView(box.below(12))
    }

    /** The overall day by day: a month for everyone, every day for a Supporter. */
    private fun line() {
        val all = Rating.history(this, tag)
        val from = LocalDate.now().toEpochDay() - FREE_DAYS
        val active = Supporter.active(this)
        val days = if (active) all else all.filter { it.first >= from }
        if (days.size < 3) return
        rest.addView(
            Ui.card(this, 10).apply {
                addView(Ui.heading(this@PlayerCardActivity, R.drawable.fk_up, getString(R.string.card_history)))
                addView(
                    CardLine(this@PlayerCardActivity, days),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this@PlayerCardActivity, 120)),
                )
                if (!active && Ads.SOLD) addView(Ui.text(this@PlayerCardActivity, getString(R.string.card_history_free), 12.5f, Ui.MUTED))
            }.below(12),
        )
    }

    /** Every friend's card, best first. Asked for one after the other the first time. */
    private fun squad() {
        val tags = Friends.tags(this)
        if (tags.isEmpty()) return
        val box = Ui.card(this, 10)
        box.addView(Ui.heading(this, R.drawable.fk_club, getString(R.string.card_squad)))
        val holder = Ui.column(this)
        box.addView(holder)
        fun fill() {
            holder.removeAllViews()
            val cards = tags.mapNotNull { Rating.last(this, it) }.filter { it.ready }.sortedByDescending { it.overall }
            box.visibility = if (cards.isEmpty()) View.GONE else View.VISIBLE
            holder.addView(
                Ui.strip(this, 10) {
                    for (c in cards) addView(small(c))
                },
            )
        }
        fill()
        rest.addView(box.below(12))
        val app = applicationContext
        Thread {
            for (t in tags.filter { Rating.stale(app, it) }) {
                if (isFinishing || isDestroyed) return@Thread
                if (runCatching { Rating.fetch(app, t) }.getOrNull() != null) runOnUiThread { if (!isFinishing && !isDestroyed) fill() }
            }
        }.start()
    }

    private fun small(d: Rating.Data): View = PlayerCardView(this, compact = true).apply {
        show(this@PlayerCardActivity, d)
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@PlayerCardActivity, 92), Ui.px(this@PlayerCardActivity, 135))
        isClickable = true
        isFocusable = true
        setOnClickListener { open(this@PlayerCardActivity, d.tag, "card_squad") }
    }

    /**
     * The player beside the friend on the same days (2.7.1, owner: four weeks of
     * yours beside one good evening of a friend you always play with said
     * nothing). A card the site has fewer days of starts later: the other side
     * is asked again from that day. Until it answers the place stays empty.
     */
    private fun compare(me: Rating.Data, them: Rating.Data) {
        val holder = Ui.column(this)
        rest.addView(holder.below(12))
        val a = me.from
        val b = them.from
        if (a == null || b == null || a == b) {
            holder.addView(versus(me, them, null))
            return
        }
        val later = maxOf(a, b)
        val app = applicationContext
        Thread {
            val again = runCatching { Rating.fetchSince(app, if (later == b) me.tag else them.tag, later) }.getOrNull()?.takeIf { it.ready }
            runOnUiThread {
                // Drawn again meanwhile (a fresher card): that pass made its own.
                if (isFinishing || isDestroyed || holder.parent == null) return@runOnUiThread
                holder.addView(
                    when {
                        again == null -> versus(me, them, null)
                        later == b -> versus(again, them, later)
                        else -> versus(me, again, later)
                    },
                )
            }
        }.start()
    }

    /** The player's numbers beside the friend's, the better one in gold; `since` when both count the same days. */
    private fun versus(me: Rating.Data, them: Rating.Data, since: String?): View {
        val box = Ui.card(this, 9)
        fun row(left: Int, label: String, icon: Int?, right: Int, large: Boolean = false) = box.addView(
            Ui.row(this, 8).apply {
                val size = if (large) 34f else 20f
                fun n(v: Int, best: Boolean) = Ui.text(this@PlayerCardActivity, v.toString(), size, if (best) Ui.GOLD else Ui.MUTED, bold = true, lines = 1).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(Ui.px(this@PlayerCardActivity, if (large) 64 else 44), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                addView(n(left, left >= right))
                addView(
                    Ui.row(this@PlayerCardActivity, 7).apply {
                        gravity = Gravity.CENTER
                        if (icon != null) addView(Ui.icon(this@PlayerCardActivity, icon, 22))
                        addView(Ui.text(this@PlayerCardActivity, label, if (large) 17f else 14f, bold = true, lines = 2).apply { gravity = Gravity.CENTER })
                    }.grow(),
                )
                addView(n(right, right >= left))
            },
        )
        row(me.overall, getString(R.string.card_vs, them.name), null, them.overall, large = true)
        if (since != null) {
            val locale = AppLang.locale(AppLang.current(this))
            val day = runCatching {
                LocalDate.parse(since).format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMM"), locale))
            }.getOrDefault(since)
            box.addView(Ui.text(this, getString(R.string.card_same_days, day), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        }
        if (me.rankIndex >= 0 && them.rankIndex >= 0) box.addView(
            Ui.row(this, 8).apply {
                gravity = Gravity.CENTER_VERTICAL
                fun side(d: Rating.Data, best: Boolean) = Ui.column(this@PlayerCardActivity, 1).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    val art = Ui.image(this@PlayerCardActivity, 40, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    addView(art)
                    Ui.load(this@PlayerCardActivity, art, d.rankIcon)
                    addView(Ui.text(this@PlayerCardActivity, d.rank ?: "", 13f, if (best) Ui.GOLD else Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                }
                addView(side(me, me.rankIndex >= them.rankIndex).grow())
                addView(Ui.text(this@PlayerCardActivity, getString(R.string.season_page_rank), 14f, bold = true, lines = 1))
                addView(side(them, them.rankIndex >= me.rankIndex).grow())
            },
        )
        for (k in Rating.STATS) row(me.stat(k.key)?.score ?: 0, getString(k.label), k.icon, them.stat(k.key)?.score ?: 0)
        return box
    }

    // ------------------------------------------------------------------- turning it

    private var gyro: SensorManager? = null
    private var restX = 0f
    private var restY = 0f
    private var settled = false
    private var dragX = 0f
    private var held = false

    private fun lean(x: Float, y: Float) {
        card.tilt(x, y)
        if (opening) return
        card.rotationY = card.tiltX * 16f
        card.rotationX = -card.tiltY * 11f
    }

    /** A finger across the card turns it; up and down still scrolls the page. A tap opens a closed card. */
    private fun touch() {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var x0 = 0f
        var y0 = 0f
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX
                    y0 = e.rawY
                    held = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!held && abs(e.rawX - x0) > slop && abs(e.rawX - x0) > abs(e.rawY - y0)) {
                        held = true
                        v.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    if (held) {
                        dragX = ((e.rawX - x0) / (wide * 0.6f)).coerceIn(-1f, 1f)
                        lean(dragX, ((y0 - e.rawY) / (wide * 0.9f)).coerceIn(-1f, 1f))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!held && e.actionMasked == MotionEvent.ACTION_UP) {
                        v.performClick()
                        if (card.faceUp) spin() else reveal()
                    } else if (held) settle()
                    held = false
                }
            }
            true
        }
    }

    /** Back to level after a drag, when no sensor is holding it. */
    private fun settle() {
        val x = card.tiltX
        val y = card.tiltY
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 620
            interpolator = OvershootInterpolator(1.4f)
            addUpdateListener { if (!held) lean(x * it.animatedValue as Float, y * it.animatedValue as Float) }
            start()
        }
    }

    /** Once round, for a tap and for a new finish. */
    private fun spin() {
        if (opening || !card.faceUp) return
        opening = true
        card.animate().rotationYBy(360f).setDuration(760).setInterpolator(DecelerateInterpolator(1.7f)).withEndAction {
            card.rotationY = 0f
            opening = false
        }.start()
    }

    override fun onResume() {
        super.onResume()
        settled = false
        gyro = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = gyro?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: gyro?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        gyro?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onPause() {
        gyro?.unregisterListener(this)
        super.onPause()
        if (!mine) return
        val app = applicationContext
        Thread { runCatching { Widgets.updateCards(app) } }.start()
    }

    /** How far the phone leans from how it is being held, which is taken as level and followed slowly. */
    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        if (!settled) {
            restX = x
            restY = y
            settled = true
        }
        restX += (x - restX) * 0.012f
        restY += (y - restY) * 0.012f
        if (held) return
        val tx = (-(x - restX) / 3.2f).coerceIn(-1f, 1f)
        val ty = ((y - restY) / 3.2f).coerceIn(-1f, 1f)
        lean(card.tiltX + (tx - card.tiltX) * 0.16f, card.tiltY + (ty - card.tiltY) * 0.16f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    // --------------------------------------------------------------------- sharing

    /** The card on a story-sized picture, drawn here on the phone. */
    private fun share() {
        val d = data?.takeIf { it.ready } ?: return
        // Not before it has been seen.
        if (!card.faceUp) return reveal()
        Stats.event(this, "app_card_share", mapOf("overall" to d.overall, "you" to mine))
        val view = PlayerCardView(this).apply {
            copyFrom(card)
            tilt(0.16f, 0.1f)
        }
        val worn = finish?.takeIf { Supporter.active(this) } ?: Rating.finish(this, d)
        val lines = getString(R.string.card_title) to getString(R.string.card_get)
        val latin = AppLang.byCode(AppLang.current(this))?.latin != false
        val face = if (latin) ResourcesCompat.getFont(this, R.font.lilita_one) else android.graphics.Typeface.DEFAULT_BOLD
        view.show(this, d, worn)
        val app = applicationContext
        Thread {
            val file = runCatching {
                val w = 1080
                val h = 1920
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(bitmap)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = RadialGradient(w / 2f, h * 0.46f, 1150f, intArrayOf(worn.glow, worn.deep, 0xFF050A1F.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = 0x17FFFFFF
                c.save()
                c.translate(w / 2f, h * 0.46f)
                c.drawPath(Rays.path(1500f), p)
                c.restore()
                // The card, 800 wide.
                val cw = 800
                val ch = (cw * PlayerCardView.H / PlayerCardView.W).toInt()
                view.measure(View.MeasureSpec.makeMeasureSpec(cw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ch, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                c.save()
                c.translate((w - view.measuredWidth) / 2f, h * 0.46f - ch / 2f)
                view.draw(c)
                c.restore()
                p.typeface = face
                p.textAlign = Paint.Align.CENTER
                fun words(text: String, y: Float, size: Float, color: Int) {
                    p.textSize = size
                    while (p.measureText(text) > 960f && p.textSize > 24f) p.textSize -= 2f
                    p.color = color
                    p.setShadowLayer(2f, 0f, 5f, 0xCC050A1F.toInt())
                    c.drawText(text, w / 2f, y, p)
                }
                words(lines.first, 205f, 92f, 0xFFFFFFFF.toInt())
                words(lines.second, 1640f, 52f, 0xFFFFE6A8.toInt())
                words("brawlzone.net", 1716f, 44f, 0xE6FFFFFF.toInt())
                val dir = File(app.cacheDir, "share").apply { mkdirs() }
                File(dir, "player-card.png").also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }.getOrNull()
            runOnUiThread {
                if (file == null || isFinishing || isDestroyed) return@runOnUiThread
                Share.sendFile(this, file, "player-card", if (mine) getString(R.string.card_share_text, d.overall) else "${d.name}: ${d.overall}. ${getString(R.string.card_get)}, brawlzone.net/bubble")
            }
        }.start()
    }
}

/** The light behind a card: a glow in its colour and rays that turn slowly. */
internal class Rays(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var spin: ValueAnimator? = null

    var color: Int = 0xFF4A6AE0.toInt()
        set(value) {
            field = value
            invalidate()
        }

    init {
        // One picture, turned by the GPU.
        setLayerType(LAYER_TYPE_HARDWARE, null)
        alpha = 0.75f
        scaleX = SCALE
        scaleY = SCALE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 60_000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { rotation = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        spin?.cancel()
        super.onDetachedFromWindow()
    }

    /** Brighter and bigger for a moment: a card is being opened. */
    fun burst() {
        animate().scaleX(SCALE * 1.35f).scaleY(SCALE * 1.35f).alpha(1f).setDuration(1000).setInterpolator(DecelerateInterpolator()).withEndAction {
            animate().scaleX(SCALE).scaleY(SCALE).alpha(0.75f).setDuration(1600).start()
        }.start()
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        if (r <= 0f) return
        canvas.translate(width / 2f, height / 2f)
        val soft = color and 0x00FFFFFF
        paint.shader = RadialGradient(0f, 0f, r, intArrayOf(soft or (0xCC shl 24), soft or (0x55 shl 24), soft), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, r, paint)
        paint.shader = RadialGradient(0f, 0f, r, intArrayOf(0x40FFFFFF, 0x1AFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.6f, 0.95f), Shader.TileMode.CLAMP)
        canvas.drawPath(path(r), paint)
        paint.shader = null
    }

    companion object {
        const val SCALE = 2f

        /** Twelve rays from the middle. */
        fun path(r: Float): Path = Path().apply {
            for (k in 0 until 24 step 2) {
                val a = 2 * PI * k / 24
                val b = 2 * PI * (k + 1) / 24
                moveTo(0f, 0f)
                lineTo((r * cos(a)).toFloat(), (r * sin(a)).toFloat())
                lineTo((r * cos(b)).toFloat(), (r * sin(b)).toFloat())
                close()
            }
        }
    }
}

/** The overall day by day, as a gold line with its first and last number. */
internal class CardLine(context: Context, private val days: List<Pair<Long, Int>>) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = days.joinToString { it.second.toString() }
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val low = days.minOf { it.second } - 1
        val high = days.maxOf { it.second } + 1
        val first = days.first().first
        val span = (days.last().first - first).coerceAtLeast(1)
        val left = 6 * d
        val right = width - 40 * d
        val top = 12 * d
        val bottom = height - 12 * d
        fun x(day: Long) = left + (right - left) * (day - first) / span
        fun y(o: Int) = bottom - (bottom - top) * (o - low) / (high - low)
        val path = Path()
        for ((i, p) in days.withIndex()) if (i == 0) path.moveTo(x(p.first), y(p.second)) else path.lineTo(x(p.first), y(p.second))
        val under = Path(path).apply {
            lineTo(right, bottom + 8 * d)
            lineTo(left, bottom + 8 * d)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, top, 0f, bottom + 8 * d, 0x66FFC53D, 0x00FFC53D, Shader.TileMode.CLAMP)
        canvas.drawPath(under, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3 * d
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Ui.GOLD
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        val last = days.last()
        canvas.drawCircle(x(last.first), y(last.second), 5 * d, paint)
        paint.typeface = ResourcesCompat.getFont(context, R.font.lilita_one)
        paint.textSize = 18 * d
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(last.second.toString(), right + 10 * d, y(last.second) + 6.5f * d, paint)
    }
}
