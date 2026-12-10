package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import net.brawlzone.bubble.Ui.grow
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** What Battle History's list, its stats and a game's page (1.50) draw alike. */
internal object BattleUi {
    const val WIN = 0xFF35D07F.toInt()
    const val LOSE = 0xFFFF5C72.toInt()
    const val TIE = 0xFF8FA2E6.toInt()
    /** The game's own team colours, on the scoreboard. */
    const val BLUE = 0xFF3D8BFF.toInt()
    const val RED = 0xFFFF4D62.toInt()
    const val INK = 0xFFEEF1FA.toInt()

    fun color(win: Boolean?): Int = when (win) {
        true -> WIN
        false -> LOSE
        null -> TIE
    }

    fun word(context: Context, win: Boolean?): String = context.getString(
        when (win) {
            true -> R.string.last_victory
            false -> R.string.last_defeat
            null -> R.string.battle_draw
        },
    )

    fun locale(context: Context): Locale = AppLang.locale(AppLang.current(context))
    fun whole(context: Context, n: Number): String = NumberFormat.getIntegerInstance(locale(context)).format(n)
    fun percent(context: Context, n: Double): String = NumberFormat.getPercentInstance(locale(context)).format(n)
    fun signed(n: Int): String = if (n > 0) "+$n" else if (n < 0) "−${-n}" else "0"

    /** "2:14". */
    fun length(seconds: Int): String = "${seconds / 60}:" + (seconds % 60).toString().padStart(2, '0')

    fun clock(context: Context, at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime()
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale(context)))

    fun day(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

    /** "Today", "Yesterday", or the day in words. */
    fun dayName(context: Context, day: LocalDate): String {
        val today = LocalDate.now(ZoneId.systemDefault())
        return when (day) {
            today -> context.getString(R.string.day_today)
            today.minusDays(1) -> context.getString(R.string.day_yesterday)
            else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale(context))).replaceFirstChar { it.titlecase(locale(context)) }
        }
    }

    /** A brawler's face. The site sends the address with the games; a brawler it did not name has a fixed one. */
    fun faceUrl(meta: Battles.Meta, id: Int): String? = when {
        id <= 0 -> null
        else -> meta.brawlers[id]?.icon ?: "https://cdn.brawlify.com/brawlers/borders/$id.png"
    }

    fun brawler(context: Context, meta: Battles.Meta, id: Int): String =
        meta.brawlers[id]?.name?.takeIf { it.isNotEmpty() } ?: Me.last(context)?.brawlerNames?.get(id) ?: "?"

    fun map(meta: Battles.Meta, key: String?): String? = key?.let { meta.maps[it]?.name?.takeIf { n -> n.isNotEmpty() } ?: it }

    fun mode(context: Context, meta: Battles.Meta, key: String?): String? =
        key?.let { meta.modes[it]?.name?.takeIf { n -> n.isNotEmpty() } ?: Feed.modeName(context, it) }

    fun modeIcon(context: Context, meta: Battles.Meta, key: String?): String? = key?.let { meta.modes[it]?.icon ?: Me.last(context)?.modeIcons?.get(it) }

    /** A brawler's face in its frame; the Star Player wears a star on the corner. */
    fun face(activity: Activity, meta: Battles.Meta, id: Int, size: Int, star: Boolean = false, rim: Int = Ui.OUTLINE, banned: Boolean = false): FrameLayout =
        FrameLayout(activity).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(Ui.px(activity, size), Ui.px(activity, size))
            contentDescription = brawler(activity, meta, id)
            val radius = (size * 0.24f).toInt()
            addView(
                FrameLayout(activity).apply {
                    background = Ui.rounded(activity, activity.getColor(R.color.surface_3), radius, 2, rim)
                    val pad = Ui.px(activity, 2)
                    setPadding(pad, pad, pad, pad)
                    addView(
                        ImageView(activity).apply {
                            background = Ui.rounded(activity, activity.getColor(R.color.surface_3), radius - 2, 0)
                            clipToOutline = true
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            if (banned) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.1f) })
                            Ui.load(activity, this, faceUrl(meta, id))
                        },
                        FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
                    )
                },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
            )
            if (banned) addView(
                Ui.icon(activity, R.drawable.ic_ban, size),
                FrameLayout.LayoutParams(Ui.px(activity, size), Ui.px(activity, size), Gravity.CENTER),
            )
            if (star) {
                val s = (size * 0.46f).toInt()
                addView(
                    Ui.icon(activity, R.drawable.ic_star, s),
                    FrameLayout.LayoutParams(Ui.px(activity, s), Ui.px(activity, s), Gravity.TOP or Gravity.END).apply {
                        topMargin = -Ui.px(activity, s * 0.28f)
                        marginEnd = -Ui.px(activity, s * 0.28f)
                    },
                )
            }
        }

    /** A picture of ours and a number beside it: the fist and the kills, the skull and the deaths. */
    fun stat(activity: Activity, icon: Int, value: String, size: Float = 13.5f, color: Int = INK): LinearLayout = Ui.row(activity, 4).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addView(Ui.icon(activity, icon, (size * 1.15f).toInt()))
        addView(Ui.text(activity, value, size, color, bold = true, lines = 1))
    }

    /** The last games as little blocks, newest at the end: green won, red lost. */
    fun form(activity: Activity, results: List<Boolean?>): LinearLayout = Ui.row(activity, 3).apply {
        for (r in results) addView(
            View(activity).apply { background = Ui.rounded(activity, color(r), 4, 0) },
            LinearLayout.LayoutParams(0, Ui.px(activity, if (r == true) 18 else 12), 1f),
        )
        gravity = Gravity.BOTTOM
    }

    /** A card lit from its left side by the result. */
    fun lit(context: Context, color: Int): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(mix(color, 0xFF16224F.toInt(), 0.30f), 0xFF1B285C.toInt(), 0xFF1B285C.toInt()),
    ).apply {
        cornerRadius = Ui.px(context, 14).toFloat()
        setStroke(Ui.px(context, 2), Ui.OUTLINE)
    }

    fun mix(a: Int, b: Int, k: Float): Int {
        fun c(shift: Int) = (((a shr shift) and 0xFF) * k + ((b shr shift) and 0xFF) * (1 - k)).toInt()
        return (0xFF shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }

    /** A number over its name, with its picture: the tiles of a summary. */
    fun tile(activity: Activity, icon: Int?, value: CharSequence, label: CharSequence, color: Int = INK): View = Ui.column(activity, 1).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        background = Ui.rounded(activity, activity.getColor(R.color.surface_2), 14)
        setPadding(Ui.px(activity, 4), Ui.px(activity, 9), Ui.px(activity, 4), Ui.px(activity, 9))
        if (icon != null) addView(Ui.icon(activity, icon, 20))
        addView(Ui.text(activity, value, 19f, color, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
        addView(Ui.text(activity, label, 11f, Ui.MUTED, lines = 2).apply { gravity = Gravity.CENTER })
    }

    /** Tiles in rows of [across], the last row filled out so every tile keeps its width. */
    fun tiles(activity: Activity, list: List<View>, across: Int = 3): LinearLayout = Ui.column(activity, 8).apply {
        for (group in list.chunked(across)) addView(
            Ui.row(activity, 8).apply {
                for (v in group) addView(v.apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f) })
                for (i in group.size until across) addView(View(activity).grow())
            },
        )
    }

    /** Both sides of one number as one bar, blue against red, with the numbers at its ends. */
    fun duel(activity: Activity, label: String, mine: Int, foes: Int, show: (Int) -> String): View = Ui.column(activity, 5).apply {
        addView(
            Ui.row(activity).apply {
                addView(Ui.text(activity, show(mine), 16f, if (mine >= foes) INK else Ui.MUTED, bold = true).grow())
                addView(Ui.text(activity, label, 12.5f, Ui.MUTED))
                addView(Ui.text(activity, show(foes), 16f, if (foes >= mine) INK else Ui.MUTED, bold = true).apply { gravity = Gravity.END }.grow())
            },
        )
        addView(
            Ui.row(activity, 3).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(activity, 9))
                val total = (mine + foes).coerceAtLeast(1)
                addView(View(activity).apply { background = Ui.rounded(activity, BLUE, 5, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (mine.toFloat() / total).coerceAtLeast(0.02f)))
                addView(View(activity).apply { background = Ui.rounded(activity, RED, 5, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (foes.toFloat() / total).coerceAtLeast(0.02f)))
            },
        )
    }

    /** The mode's own number: its name, or null for one the app has no word for. */
    fun counts(key: String?): Int? = when (key) {
        "goals" -> R.string.count_goals
        "gemsHeld" -> R.string.count_gems
        "bountyStars" -> R.string.count_stars
        "hotZoneTime" -> R.string.count_zone
        "safeDamage" -> R.string.count_safe
        else -> null
    }

    fun pill(activity: Activity, text: CharSequence, color: Int, ink: Int = INK): TextView = Ui.text(activity, text, 12.5f, ink, bold = true, lines = 1).apply {
        background = Ui.rounded(activity, color, 9, 0)
        gravity = Gravity.CENTER
        setPadding(Ui.px(activity, 9), Ui.px(activity, 4), Ui.px(activity, 9), Ui.px(activity, 5))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }
}
