package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * What a Bubble Supporter gets, to try on (1.51, owner 2026-12-10: "i would
 * just improve rings, and stuff supports get").
 *
 * The player's own bubble at the top wears whatever is tapped below it: the
 * Supporter rings, themes and win effects. A Supporter puts them on with that
 * tap; anyone else sees them on and has the price at the bottom. It replaces
 * the dialog of text every locked thing used to open, so [LEAD] says what they
 * had just reached for.
 */
class SupporterActivity : AppCompatActivity() {

    companion object {
        private const val LEAD = "lead"
        private const val FROM = "from"
        private const val RING = "ring"
        private const val THEME = "theme"

        fun open(context: Context, from: String, lead: String? = null, ring: String? = null, theme: String? = null) {
            context.startActivity(Intent(context, SupporterActivity::class.java).putExtra(FROM, from).putExtra(LEAD, lead).putExtra(RING, ring).putExtra(THEME, theme))
        }
    }

    private lateinit var content: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var stage: FrameLayout
    private var ring: Rings.Ring = Rings.SUPPORTER
    private var theme: BubbleLook.Theme? = null
    private var active = false
    private val handler = Handler(Looper.getMainLooper())

    /** The things to try on, each with whether it is the one worn now, so a tap moves the mark and rebuilds nothing. */
    private val cells = mutableListOf<Pair<() -> Boolean, (Boolean) -> Unit>>()
    private val from by lazy { intent.getStringExtra(FROM) ?: "" }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        active = Supporter.active(this)
        ring = Rings.byId(intent.getStringExtra(RING)) ?: Rings.byId(BubbleLook.ring(this))?.takeIf { active } ?: Rings.SUPPORTERS[1]
        theme = BubbleLook.THEMES.firstOrNull { it.id == intent.getStringExtra(THEME) } ?: BubbleLook.theme(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = Ui.column(this).apply { setBackgroundResource(R.drawable.bg_screen) }
        root.addView(
            Ui.row(this, 6).apply {
                setPadding(Ui.px(context, 8), Ui.px(context, 4), Ui.px(context, 16), Ui.px(context, 4))
                addView(
                    FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(Ui.px(context, 48), Ui.px(context, 48))
                        contentDescription = getString(R.string.back)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { finish() }
                        addView(Ui.icon(context, R.drawable.ic_back, 26), FrameLayout.LayoutParams(Ui.px(context, 26), Ui.px(context, 26), Gravity.CENTER))
                    },
                )
                addView(Ui.text(context, "Bubble Supporter", 20f, Ui.GOLD, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }.grow())
            },
        )
        content = Ui.column(this).apply { setPadding(Ui.px(context, 16), Ui.px(context, 2), Ui.px(context, 16), Ui.px(context, 20)) }
        root.addView(
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        footer = Ui.column(this, 6).apply { setPadding(Ui.px(context, 16), Ui.px(context, 8), Ui.px(context, 16), Ui.px(context, 12)) }
        root.addView(footer)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        Stats.event(this, "app_offer", mapOf("from" to from, "page" to true))
        paint()
        FeedView.gameType(this, root)
    }

    /** A purchase is confirmed a moment after Play's sheet closes, and the price can arrive late: looked at for a while. */
    private val look = object : Runnable {
        var left = 0
        var price: String? = null
        override fun run() {
            if (isFinishing || isDestroyed) return
            val now = Supporter.active(this@SupporterActivity)
            if (now != active || price != Ads.price()) {
                active = now
                price = Ads.price()
                paint()
                FeedView.gameType(this@SupporterActivity, findViewById(android.R.id.content))
            }
            if (--left > 0) handler.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        look.left = 30
        look.price = Ads.price()
        handler.removeCallbacks(look)
        handler.postDelayed(look, 500)
    }

    override fun onPause() {
        handler.removeCallbacks(look)
        super.onPause()
    }

    private fun paint() {
        content.removeAllViews()
        cells.clear()
        hero()
        intent.getStringExtra(LEAD)?.takeIf { it.isNotEmpty() && !active }?.let { lead ->
            content.addView(
                Ui.text(this, lead, 14f).apply {
                    background = Ui.rounded(this@SupporterActivity, 0x33FFC53D, 12, 0)
                    setPadding(Ui.px(this@SupporterActivity, 13), Ui.px(this@SupporterActivity, 10), Ui.px(this@SupporterActivity, 13), Ui.px(this@SupporterActivity, 11))
                }.below(10),
            )
        }
        rings()
        themes()
        effects()
        rest()
        paintFooter()
    }

    // ------------------------------------------------------------------- the bubble

    private fun hero() {
        val (frame, body) = Ui.hero(this, 0xFF7A4A12.toInt())
        body.gravity = Gravity.CENTER_HORIZONTAL
        frame.clipChildren = false
        stage = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        body.clipChildren = false
        body.clipToPadding = false
        body.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 168)))
        val name = Me.last(this)?.name ?: getString(R.string.you)
        body.addView(Ui.text(this, name, 21f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        body.addView(Ui.text(this, getString(if (active) R.string.ads_removed_sub else R.string.sup_try), 13f, 0xFFFFE9C2.toInt()).apply { gravity = Gravity.CENTER })
        content.addView(frame)
        dress()
    }

    /** The bubble on the stage, in the ring and theme picked. */
    private fun dress() {
        stage.removeAllViews()
        val view = Rings.preview(this, ring, Ui.px(this, 100), spin = true, theme = theme)
        stage.addView(view, FrameLayout.LayoutParams(view.minimumWidth, view.minimumHeight, Gravity.CENTER))
        view.scaleX = 0.86f
        view.scaleY = 0.86f
        view.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
    }

    private fun burst(style: String) {
        val side = Ui.px(this, 300)
        val fx = BubbleFx.preview(this, style, Ui.px(this, 60).toFloat())
        stage.addView(fx, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        fx.start { stage.removeView(fx) }
    }

    // ---------------------------------------------------------------------- to try on

    private fun group(title: Int, body: String?, fill: LinearLayout.() -> Unit) = content.addView(
        Ui.card(this, 10).apply {
            addView(Ui.text(this@SupporterActivity, getString(title), 17f, bold = true))
            if (body != null) addView(Ui.text(this@SupporterActivity, body, 13f, Ui.MUTED))
            fill()
        }.below(12),
    )

    private fun cell(worn: () -> Boolean, label: String, art: View, w: Int, onTap: () -> Unit): View = Ui.column(this, 5).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@SupporterActivity, w), LinearLayout.LayoutParams.WRAP_CONTENT)
        setPadding(Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8), Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8))
        isClickable = true
        isFocusable = true
        contentDescription = label
        setOnClickListener { onTap() }
        addView(art)
        val name = Ui.text(this@SupporterActivity, label, if (Ui.room(this@SupporterActivity) < 340) 10.5f else 12f, BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER }
        addView(name)
        val mark = { on: Boolean ->
            background = if (on) Ui.rounded(this@SupporterActivity, 0x33FFC53D, 14, 2, Ui.GOLD) else Ui.rounded(this@SupporterActivity, getColor(R.color.surface_2), 14, 2)
            // A new background brings its own padding.
            setPadding(Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8), Ui.px(this@SupporterActivity, 4), Ui.px(this@SupporterActivity, 8))
            isSelected = on
            name.setTextColor(if (on) Ui.GOLD else BattleUi.INK)
        }
        mark(worn())
        cells += worn to mark
    }

    private fun remark() = cells.forEach { (worn, mark) -> mark(worn()) }

    private fun rings() {
        val week = Pass.weekRing()
        group(R.string.sup_rings, getString(R.string.sup_rings_body, getString(week.name))) {
            addView(
                Ui.strip(this@SupporterActivity, 8) {
                    for (r in Rings.SUPPORTERS + listOf(week, Rings.PRISM, Rings.SUNRISE).distinct()) addView(
                        cell({ r.id == ring.id }, getString(r.name), Rings.preview(this@SupporterActivity, r, Ui.px(this@SupporterActivity, 48), spin = true), 92) {
                            ring = r
                            if (active) {
                                BubbleLook.setRing(this@SupporterActivity, r.id)
                                Stats.event(this@SupporterActivity, "app_ring_equip", mapOf("ring" to r.id, "from" to "supporter"))
                            }
                            dress()
                            remark()
                        },
                    )
                },
            )
            // 1.53: a new Supporter ring each month, and which one comes next.
            Rings.next()?.let { (r, day) ->
                val date = day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(AppLang.locale(AppLang.current(this@SupporterActivity))))
                addView(
                    Ui.row(this@SupporterActivity, 10).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(Rings.preview(this@SupporterActivity, r, Ui.px(this@SupporterActivity, 30), spin = true, locked = true))
                        addView(Ui.text(this@SupporterActivity, getString(R.string.ring_next, getString(r.name), date), 13.5f, Ui.MUTED).grow())
                    }.below(10),
                )
            }
        }
    }

    private fun themes() {
        group(R.string.sup_themes, null) {
            addView(
                Ui.row(this@SupporterActivity, 8).apply {
                    for (t in BubbleLook.THEMES.filter { it.supporter }) addView(
                        cell(
                            { t.id == theme?.id }, getString(t.label),
                            View(this@SupporterActivity).apply {
                                background = BubbleLook.badge(this@SupporterActivity, t)
                                layoutParams = LinearLayout.LayoutParams(Ui.px(this@SupporterActivity, 44), Ui.px(this@SupporterActivity, 44))
                            },
                            0,
                        ) {
                            theme = t
                            if (active) BubbleLook.setTheme(this@SupporterActivity, t.id)
                            dress()
                            remark()
                        }.grow(),
                    )
                },
            )
        }
    }

    private fun effects() {
        group(R.string.fx_title, getString(R.string.fx_body)) {
            // 1.53: seven effects, four to a row.
            for (line in BubbleFx.STYLES.chunked(4)) addView(
                Ui.row(this@SupporterActivity, 8).apply {
                    for ((id, label) in line) addView(
                        cell({ active && BubbleLook.fxStyle(this@SupporterActivity) == id }, getString(label), BubbleFx.sample(this@SupporterActivity, id), 0) {
                            if (active) {
                                BubbleLook.setFxStyle(this@SupporterActivity, id)
                                BubbleLook.setWinFx(this@SupporterActivity, true)
                                Stats.event(this@SupporterActivity, "app_fx_style", mapOf("style" to id))
                                remark()
                            }
                            (content.parent as ScrollView).smoothScrollTo(0, 0)
                            stage.postDelayed({ if (!isFinishing && !isDestroyed) burst(id) }, 280)
                        }.grow(),
                    )
                    // The last row keeps the same widths.
                    repeat(4 - line.size) { addView(View(this@SupporterActivity).grow()) }
                },
            )
        }
    }

    /** Everything that is not worn. */
    private fun rest() {
        group(R.string.sup_more, null) {
            val rows = listOf(
                R.drawable.fk_shield to R.string.sup_no_ads,
                // 1.53 (owner 2026-12-14).
                R.drawable.fk_battles to R.string.sup_kept,
                R.drawable.fk_podium to R.string.sup_records,
                R.drawable.fk_calendar to R.string.sup_year,
                R.drawable.fk_daily to R.string.sup_month,
                R.drawable.fk_gift to R.string.sup_giveaway,
                R.drawable.fk_club to R.string.sup_friends_see,
                R.drawable.fk_player to R.string.sup_profile,
                R.drawable.fk_eyes to R.string.sup_views,
                R.drawable.fk_up to R.string.sup_xp,
                R.drawable.fk_calendar to R.string.sup_seasons,
                R.drawable.fk_skins to R.string.sup_icons,
                R.drawable.pin_goat to R.string.sup_reactions,
            )
            for ((icon, text) in rows) addView(
                Ui.row(this@SupporterActivity, 11).apply {
                    addView(Ui.icon(this@SupporterActivity, icon, 28))
                    addView(Ui.text(this@SupporterActivity, if (text == R.string.sup_friends_see) getString(text, Friends.MAX_SUPPORTER) else getString(text), 14f).grow())
                },
            )
        }
    }

    private fun paintFooter() {
        footer.removeAllViews()
        footer.visibility = if (active) View.GONE else View.VISIBLE
        if (active) return
        val price = Ads.price()
        footer.addView(
            Ui.button(this, if (price != null) getString(R.string.sup_buy, price) else getString(R.string.ads_offer_buy)) {
                Stats.event(this, "app_offer_buy", mapOf("from" to from, "page" to true))
                Ads.buy(this)
            },
        )
        footer.addView(Ui.text(this, getString(R.string.sup_once), 12f, Ui.MUTED).apply { gravity = Gravity.CENTER })
    }
}
