package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The year in review (1.53, YearReview), one page at a time like a story: a
 * tap on the right goes on, on the left goes back. Everyone sees the first
 * page; a Supporter sees the rest and ends on a card to share (the site's
 * `/api/bubble/card?kind=year`), anyone else on the offer.
 */
class YearActivity : AppCompatActivity() {

    companion object {
        fun open(context: Context) = context.startActivity(Intent(context, YearActivity::class.java))
    }

    private lateinit var data: YearReview.Data
    private lateinit var stage: LinearLayout
    private lateinit var bars: LinearLayout
    private var pages: List<() -> Unit> = emptyList()
    private var at = 0
    private var supporter = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        data = YearReview.of(this) ?: run {
            finish()
            return
        }
        supporter = Supporter.active(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2A1F5C.toInt(), 0xFF0B0F1D.toInt(), 0xFF3A2A08.toInt()))
        }
        val column = Ui.column(this).apply { setPadding(Ui.px(context, 18), Ui.px(context, 10), Ui.px(context, 18), Ui.px(context, 18)) }
        bars = Ui.row(this, 4)
        column.addView(bars)
        column.addView(
            Ui.row(this, 8).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.text(context, getString(R.string.year_home_title, data.year), 15f, Ui.MUTED, bold = true, lines = 1).grow())
                addView(
                    FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(Ui.px(context, 44), Ui.px(context, 44))
                        contentDescription = getString(R.string.back)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { finish() }
                        addView(Ui.icon(context, R.drawable.ic_close, 22), FrameLayout.LayoutParams(Ui.px(context, 22), Ui.px(context, 22), Gravity.CENTER))
                    },
                )
            }.below(6),
        )
        stage = Ui.column(this, 14).apply { gravity = Gravity.CENTER }
        column.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(Ui.text(this, getString(R.string.year_tap), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        // Full screen, so the stage takes the whole height and every tap on it turns the page.
        root.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        // A tap on the stage: the right two thirds go on, the left third goes back (the other way round right to left).
        stage.setOnTouchListener { v, e ->
            if (e.action == MotionEvent.ACTION_UP) {
                val rtl = v.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val back = if (rtl) e.x > v.width * 2 / 3f else e.x < v.width / 3f
                show(if (back) at - 1 else at + 1)
                v.performClick()
            }
            true
        }
        pages = if (supporter) listOfNotNull(
            ::intro, ::results, ::brawlers,
            ::mapAndDay.takeIf { data.bestMap != null || data.bestDay != null },
            ::stars,
            ::people.takeIf { data.mate != null || data.nemesis != null },
            ::peak.takeIf { data.peakElo > 0 },
            ::share,
        ) else listOf(::intro, ::locked)
        Stats.event(this, "app_year_open", mapOf("supporter" to supporter))
        show(0)
    }

    private fun show(i: Int) {
        if (i >= pages.size) return finish()
        at = i.coerceAtLeast(0)
        bars.removeAllViews()
        for (k in pages.indices) bars.addView(
            View(this).apply { background = Ui.rounded(context, if (k <= at) Ui.GOLD else 0x40FFFFFF, 4, 0) },
            LinearLayout.LayoutParams(0, Ui.px(this, 4), 1f),
        )
        stage.removeAllViews()
        pages[at]()
        FeedView.gameType(this, stage)
    }

    private val locale get() = AppLang.locale(AppLang.current(this))
    private fun whole(n: Int) = java.text.NumberFormat.getIntegerInstance(locale).format(n)
    private fun pct(wins: Int, games: Int) = BattleUi.percent(this, wins.toDouble() / maxOf(1, games))
    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))

    private fun big(value: String, label: String, color: Int = Ui.GOLD) {
        stage.addView(Ui.text(this, value, 64f, color, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        stage.addView(Ui.text(this, label, 17f, Ui.MUTED).apply { gravity = Gravity.CENTER })
    }

    private fun title(text: String) = stage.addView(Ui.text(this, text, 26f, bold = true).apply { gravity = Gravity.CENTER })

    private fun line(text: String, color: Int = Ui.MUTED) = stage.addView(Ui.text(this, text, 16f, color).apply { gravity = Gravity.CENTER })

    private fun face(id: Int, size: Int) = stage.addView(
        BattleUi.face(this, Battles.meta(this), id, size, rim = Ui.GOLD),
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL },
    )

    private fun intro() {
        // The header already says "Your 2026 in Brawl Stars": the page opens on the year itself.
        stage.addView(Ui.text(this, data.year.toString(), 88f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        line(getString(R.string.year_from, day(data.from)))
        big(whole(data.games), getString(R.string.year_games))
        line(getString(R.string.year_days, data.days))
    }

    private fun results() {
        big(pct(data.wins, data.wins + data.losses), getString(R.string.squad_rate))
        line(getString(R.string.year_record, data.wins, data.losses))
        if (data.streak >= 2) big(whole(data.streak), getString(R.string.year_streak), 0xFFFF9A3D.toInt())
    }

    private fun brawlers() {
        val meta = Battles.meta(this)
        val first = data.top.firstOrNull() ?: return line("–")
        title(getString(R.string.year_top))
        face(first.brawler, 132)
        stage.addView(Ui.text(this, BattleUi.brawler(this, meta, first.brawler), 34f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        line(getString(R.string.year_top_line, first.games, pct(first.wins, first.games)))
        if (data.top.size > 1) stage.addView(
            Ui.row(this, 18).apply {
                gravity = Gravity.CENTER
                for (t in data.top.drop(1)) addView(
                    Ui.column(this@YearActivity, 4).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        addView(BattleUi.face(this@YearActivity, meta, t.brawler, 58))
                        addView(Ui.text(this@YearActivity, getString(R.string.games_n, t.games), 13f, Ui.MUTED, lines = 1).apply { gravity = Gravity.CENTER })
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
            }.below(8),
        )
    }

    private fun mapAndDay() {
        data.bestMap?.let { (map, r) ->
            title(getString(R.string.year_map))
            stage.addView(Ui.text(this, BattleUi.map(Battles.meta(this), map) ?: map, 32f, Ui.GOLD, bold = true, lines = 2).apply { gravity = Gravity.CENTER })
            line(getString(R.string.year_top_line, r.games, pct(r.wins, r.games)))
        }
        data.bestDay?.let { (d, r) ->
            stage.addView(Ui.line(this).below(10))
            title(getString(R.string.records_best_day))
            line(d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)), Ui.GOLD)
            // A day's record the way Battle History writes it (8–1): no "1 losses".
            line("${r.wins}–${r.games - r.wins} · ${getString(R.string.year_top_line, r.games, pct(r.wins, r.games)).substringAfter(" · ")}")
        }
    }

    private fun stars() {
        big(whole(data.stars), getString(R.string.year_stars))
        if (data.kills > 0) big(whole(data.kills), getString(R.string.year_kills), 0xFFFF6B6B.toInt())
    }

    private fun people() {
        data.mate?.let { (name, games) ->
            title(getString(R.string.year_mate))
            stage.addView(Ui.text(this, name, 32f, Ui.GOLD, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
            line(getString(R.string.year_mate_line, games))
        }
        data.nemesis?.let { (id, r) ->
            stage.addView(Ui.line(this).below(10))
            title(getString(R.string.year_nemesis))
            face(id, 96)
            stage.addView(Ui.text(this, BattleUi.brawler(this, Battles.meta(this), id), 26f, 0xFFFF6B6B.toInt(), bold = true, lines = 1).apply { gravity = Gravity.CENTER })
            line(getString(R.string.year_nemesis_line, pct(r.wins, r.games), r.games))
        }
    }

    private fun peak() {
        val index = Ranks.index(data.peakElo)
        title(getString(R.string.year_peak))
        val badge = Ui.image(this, 140, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        stage.addView(badge, LinearLayout.LayoutParams(Ui.px(this, 140), Ui.px(this, 140)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        Ui.load(this, badge, Ranks.badge(index), large = true)
        big(whole(data.peakElo), "Elo", Ranks.color(index))
    }

    private fun share() {
        title(getString(R.string.year_share_title))
        line(getString(R.string.year_share_body))
        val button = Ui.button(this, getString(R.string.year_share)) {}
        button.setOnClickListener {
            Stats.event(this, "app_year_share")
            Share.year(this, data) { busy -> button.isEnabled = !busy; button.alpha = if (busy) 0.6f else 1f }
        }
        stage.addView(button.below(10))
    }

    private fun locked() {
        stage.addView(Ui.icon(this, R.drawable.fk_crown, 84), LinearLayout.LayoutParams(Ui.px(this, 84), Ui.px(this, 84)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        title(getString(R.string.year_locked_title))
        line(getString(R.string.year_locked_body))
        stage.addView(
            Ui.button(this, getString(R.string.year_locked_button)) {
                Stats.event(this, "app_year_offer")
                SupporterActivity.open(this, "year", getString(R.string.year_offer))
            }.below(10),
        )
    }
}
