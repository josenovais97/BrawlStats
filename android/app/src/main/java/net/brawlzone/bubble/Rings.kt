package net.brawlzone.bubble

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Bubble Pass rings (1.43): the cosmetics the pass unlocks, worn around the
 * bubble over the game.
 *
 * Four common rings come from tiers 2, 4, 6 and 8 and are kept for good once
 * earned. Tier 10 gives the week's legendary ring, one of eight in turn, so a
 * week missed comes round again eight weeks later. Legendary rings turn, glow
 * and have parts that move on their own.
 *
 * What a ring looks like is in RingArt (1.51): the colours here are only for
 * what stands in for a ring where there is no room to draw one.
 */
object Rings {
    data class Ring(
        val id: String,
        val name: Int,
        val colors: IntArray,
        val legendary: Boolean = false,
        val sparks: Int = 0,
        /** Bubble Supporter's own ring (1.46): never in the pass, worn by those who bought it. */
        val supporter: Boolean = false,
        /** 1.47: the Rookie ring, only from the first days' checklist (Start). */
        val starter: Boolean = false,
        /** 2026-12-03: the Prism ring, worn for 24 hours after a rewarded video (VideoRing). */
        val video: Boolean = false,
        /** 1.48: the Sunrise ring, kept for good after daily gifts seven days in a row (Gifts). */
        val calendar: Boolean = false,
        /** 1.53: a monthly Supporter ring, out from this day (ISO date); null is out already. */
        val from: String? = null,
        /** 2.1: the winter ring, given to everyone who opens the app over the holidays (Winter). */
        val winter: Boolean = false,
    )

    /**
     * The Supporter ring (1.46): metallic gold, a glint running round it, a
     * rainbow line turning the other way, a breathing halo and three twinkling
     * stars. Drawn by SupporterRingView, not RingView.
     */
    val SUPPORTER = Ring(
        "supporter",
        R.string.ring_supporter,
        intArrayOf(0xFFFFE9A8.toInt(), 0xFFFFC53D.toInt(), 0xFFB8860B.toInt(), 0xFFFFF6D8.toInt(), 0xFFFFC53D.toInt(), 0xFF8A5A00.toInt(), 0xFFFFE08A.toInt(), 0xFFFFE9A8.toInt()),
        legendary = true,
        sparks = 3,
        supporter = true,
    )

    val COMMON = listOf(
        Ring("spark", R.string.ring_spark, intArrayOf(0xFFFFE37A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFC53D.toInt(), 0xFFFFFFFF.toInt()), sparks = 2),
        Ring("ember", R.string.ring_ember, intArrayOf(0xFFFF5C2A.toInt(), 0xFFFFB13D.toInt(), 0xFFFF2E63.toInt(), 0xFFFFB13D.toInt())),
        Ring("frost", R.string.ring_frost, intArrayOf(0xFF9BE8FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF4FB8FF.toInt(), 0xFFFFFFFF.toInt()), sparks = 2),
        Ring("toxic", R.string.ring_toxic, intArrayOf(0xFF7CFF4F.toInt(), 0xFFB44DFF.toInt(), 0xFF7CFF4F.toInt(), 0xFFB44DFF.toInt())),
    )

    val LEGENDARY = listOf(
        Ring("galaxy", R.string.ring_galaxy, intArrayOf(0xFF7A5CFF.toInt(), 0xFFFF5CE1.toInt(), 0xFF4FD8FF.toInt(), 0xFF7A5CFF.toInt()), true, 3),
        Ring("rainbow", R.string.ring_rainbow, intArrayOf(0xFFFF5C5C.toInt(), 0xFFFFC53D.toInt(), 0xFF5CFF8A.toInt(), 0xFF4FB8FF.toInt(), 0xFFB45CFF.toInt(), 0xFFFF5C5C.toInt()), true, 3),
        Ring("lava", R.string.ring_lava, intArrayOf(0xFFFF3D00.toInt(), 0xFFFFB300.toInt(), 0xFFFF1744.toInt(), 0xFFFF3D00.toInt()), true, 3),
        Ring("neon", R.string.ring_neon, intArrayOf(0xFF00F5FF.toInt(), 0xFFFF00E5.toInt(), 0xFF00F5FF.toInt()), true, 3),
        Ring("royal", R.string.ring_royal, intArrayOf(0xFFFFD700.toInt(), 0xFFFFF6C2.toInt(), 0xFFB8860B.toInt(), 0xFFFFD700.toInt()), true, 4),
        Ring("aurora", R.string.ring_aurora, intArrayOf(0xFF3DFFB4.toInt(), 0xFF3DA9FF.toInt(), 0xFFB47CFF.toInt(), 0xFF3DFFB4.toInt()), true, 3),
        Ring("storm", R.string.ring_storm, intArrayOf(0xFFB0C4FF.toInt(), 0xFF5A6BFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFB0C4FF.toInt()), true, 3),
        Ring("candy", R.string.ring_candy, intArrayOf(0xFFFF7AC8.toInt(), 0xFFFFFFFF.toInt(), 0xFF7AE1FF.toInt(), 0xFFFF7AC8.toInt()), true, 3),
    )

    /** The first days' checklist's ring (1.47, Start): mint and white, two sparks. */
    val ROOKIE = Ring(
        "rookie",
        R.string.ring_rookie,
        intArrayOf(0xFF5CFFD0.toInt(), 0xFFFFFFFF.toInt(), 0xFF2EC4B6.toInt(), 0xFFFFFFFF.toInt()),
        sparks = 2,
        starter = true,
    )

    /**
     * The Prism ring (2026-12-03, owner: "add another one for a cool ring"):
     * a pastel hologram with four sparks, 24 hours per rewarded video
     * (VideoRing). Supporters wear it whenever they like.
     */
    val PRISM = Ring(
        "prism",
        R.string.ring_prism,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFFF9AE8.toInt(), 0xFF9AF0FF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFF39A.toInt(), 0xFFB79AFF.toInt(), 0xFFFFFFFF.toInt()),
        legendary = true,
        sparks = 4,
        video = true,
    )

    /**
     * The Sunrise ring (1.48, owner: "claim a daily gift 7 days in a row and
     * keep a special ring for good"): coral, gold and pink, like the sky at
     * dawn, with four sparks. Only from the gift calendar; Supporters wear it
     * whenever they like.
     */
    val SUNRISE = Ring(
        "sunrise",
        R.string.ring_sunrise,
        intArrayOf(0xFFFF6B5C.toInt(), 0xFFFFC53D.toInt(), 0xFFFFF1C2.toInt(), 0xFFFF8AC8.toInt(), 0xFF8A7CFF.toInt(), 0xFFFF6B5C.toInt()),
        legendary = true,
        sparks = 4,
        calendar = true,
    )

    /** The Snowfall ring (2.1): ice with snowflakes on it. From 18 December to 6 January, kept for good. */
    val SNOWFALL = Ring(
        "snowfall",
        R.string.ring_snowfall,
        intArrayOf(0xFF9FE0FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF2F7FD0.toInt(), 0xFF9FE0FF.toInt()),
        legendary = true,
        winter = true,
    )

    /**
     * Bubble Supporter's other rings (1.51): cut diamonds, wings of fire, a
     * dark sun; 1.53 (owner: "more cool rings supporters only"): cherry
     * blossoms, gold lightning, the deep sea and a dark crown.
     */
    private val SUPPORTER_RINGS = listOf(
        SUPPORTER,
        Ring("phoenix", R.string.ring_phoenix, intArrayOf(0xFFFF6A1F.toInt(), 0xFFFFE27A.toInt(), 0xFFD4211F.toInt(), 0xFFFF6A1F.toInt()), legendary = true, supporter = true),
        Ring("diamond", R.string.theme_diamond, intArrayOf(0xFFA8F0FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF4FC8F5.toInt(), 0xFFA8F0FF.toInt()), legendary = true, supporter = true),
        Ring("eclipse", R.string.ring_eclipse, intArrayOf(0xFF2C2150.toInt(), 0xFFFFE6BF.toInt(), 0xFF0C0916.toInt(), 0xFF2C2150.toInt()), legendary = true, supporter = true),
        Ring("sakura", R.string.ring_sakura, intArrayOf(0xFFFFD6EA.toInt(), 0xFFFF8AC0.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFD6EA.toInt()), legendary = true, supporter = true),
        Ring("volt", R.string.ring_volt, intArrayOf(0xFF2A2410.toInt(), 0xFFFFD23D.toInt(), 0xFFFFEB8A.toInt(), 0xFF2A2410.toInt()), legendary = true, supporter = true),
        Ring("abyss", R.string.ring_abyss, intArrayOf(0xFF06303A.toInt(), 0xFF1FA5A5.toInt(), 0xFF3DFFE0.toInt(), 0xFF06303A.toInt()), legendary = true, supporter = true),
        Ring("shadow", R.string.ring_shadow, intArrayOf(0xFF1E1233.toInt(), 0xFF7B4DD6.toInt(), 0xFFB38AFF.toInt(), 0xFF1E1233.toInt()), legendary = true, supporter = true),
    )

    /**
     * A new Supporter ring every month (1.53, owner 2026-12-14: "make their
     * money real worth"): made ahead, each out on the first of its month.
     * Before that it is only the "next ring" line on the Supporter page.
     */
    private val MONTHLY = listOf(
        Ring("glacier", R.string.ring_glacier, intArrayOf(0xFFCFF6FF.toInt(), 0xFF6FD3FF.toInt(), 0xFFFFFFFF.toInt(), 0xFFCFF6FF.toInt()), legendary = true, supporter = true, from = "2027-01-01"),
        Ring("rose", R.string.ring_rose, intArrayOf(0xFFFF5C7A.toInt(), 0xFFFFB3C6.toInt(), 0xFFB8143A.toInt(), 0xFFFF5C7A.toInt()), legendary = true, supporter = true, from = "2027-02-01"),
        Ring("jade", R.string.ring_jade, intArrayOf(0xFF1F8F5A.toInt(), 0xFF7CF2B4.toInt(), 0xFF0B3D27.toInt(), 0xFF1F8F5A.toInt()), legendary = true, supporter = true, from = "2027-03-01"),
    )

    private fun out(r: Ring, today: java.time.LocalDate = java.time.LocalDate.now()) =
        r.from == null || !today.isBefore(java.time.LocalDate.parse(r.from))

    /** Every Supporter ring out today. */
    val SUPPORTERS: List<Ring> get() = SUPPORTER_RINGS + MONTHLY.filter { out(it) }

    /** The next monthly ring and the day it comes, or null when none is waiting. */
    fun next(today: java.time.LocalDate = java.time.LocalDate.now()): Pair<Ring, java.time.LocalDate>? =
        MONTHLY.firstOrNull { !out(it, today) }?.let { it to java.time.LocalDate.parse(it.from) }

    val ALL: List<Ring> get() = SUPPORTERS + listOf(PRISM, SUNRISE, SNOWFALL) + COMMON + LEGENDARY + ROOKIE

    /** Every ring there is, out or not, so a ring worn by id always resolves. */
    private val KNOWN = SUPPORTER_RINGS + MONTHLY + listOf(PRISM, SUNRISE, SNOWFALL) + COMMON + LEGENDARY + ROOKIE

    /** The tier each common ring comes from. */
    val COMMON_TIER = mapOf("spark" to 2, "ember" to 4, "frost" to 6, "toxic" to 8)

    fun byId(id: String?): Ring? = KNOWN.firstOrNull { it.id == id }

    /** The view that draws a ring, a [Spinner]: the Supporter ring has its own (1.46), the rest are RingArt's. */
    fun view(context: Context, ring: Ring, band: Float): View =
        RingArt.of(ring.id)?.let { LayeredRingView(context, it, band) } ?: SupporterRingView(context, ring, band)

    /** The legendary ring for the week starting on `weekStartEpochDay`. */
    fun legendaryFor(weekStartEpochDay: Long): Ring =
        LEGENDARY[Math.floorMod(weekStartEpochDay / 7, LEGENDARY.size.toLong()).toInt()]

    /**
     * A bubble wearing a ring, for the pass and the settings: the theme's badge
     * with the player's face (or the mark), the ring around it. `size` is the
     * badge's side in px; the frame is a little larger to hold the ring.
     */
    fun preview(context: Context, ring: Ring?, size: Int, spin: Boolean = false, locked: Boolean = false, theme: BubbleLook.Theme? = null): FrameLayout {
        val density = context.resources.displayMetrics.density
        val band = (size * 0.12f).toInt().coerceAtLeast((3 * density).toInt())
        val frame = FrameLayout(context)
        val outer = size + band * 4
        val face = Face.bitmap(context)
        val art = ImageView(context).apply {
            background = BubbleLook.badge(context, theme ?: BubbleLook.theme(context))
            if (face != null) {
                setImageDrawable(
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(context.resources, face).apply { isCircular = true },
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                val p = (size * 0.08f).toInt()
                setPadding(p, p, p, p)
            } else {
                setImageResource(R.drawable.bubble_glyph)
                val p = size / 4
                setPadding(p, p, p, p)
            }
            if (locked) alpha = 0.35f
        }
        frame.addView(art, FrameLayout.LayoutParams(size, size, android.view.Gravity.CENTER))
        if (ring != null) {
            val view = view(context, ring, band.toFloat()).apply { if (locked) alpha = 0.35f }
            frame.addView(view, FrameLayout.LayoutParams(outer, outer, android.view.Gravity.CENTER))
            if (spin && !locked) (view as Spinner).spin()
        }
        frame.layoutParams = FrameLayout.LayoutParams(outer, outer)
        frame.minimumWidth = outer
        frame.minimumHeight = outer
        return frame
    }

    /**
     * A player's picture in the app wearing their ring (1.51): the player's own
     * ring on their own picture, and a Supporter's on theirs wherever a friend
     * sees them. Round and [size] dp across with the ring; without one, the
     * square picture it always was.
     */
    fun portrait(activity: android.app.Activity, url: String?, ring: Ring?, size: Int, radius: Int): View {
        if (ring == null) return Ui.image(activity, size, radius).also { Ui.load(activity, it, url) }
        val side = Ui.px(activity, size + 6)
        val band = side * 0.075f
        return FrameLayout(activity).apply {
            clipChildren = false
            layoutParams = android.widget.LinearLayout.LayoutParams(side, side)
            val inner = (side - band * 4).toInt()
            val face = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(activity.getColor(R.color.surface_3))
                }
                clipToOutline = true
            }
            addView(face, FrameLayout.LayoutParams(inner, inner, android.view.Gravity.CENTER))
            Ui.load(activity, face, url)
            val art = view(activity, ring, band)
            addView(art, FrameLayout.LayoutParams(side, side))
            (art as Spinner).spin()
        }
    }

    /** The ring others see on a player: a Supporter's own pick, or gold when the app they use does not say. */
    fun shown(supporter: Boolean, id: String?): Ring? = if (!supporter) null else byId(id) ?: SUPPORTER

    /** The ring the player wears, for their own picture. */
    fun own(context: Context): Ring? = byId(BubbleLook.ring(context))
}

/** A ring that can turn: LayeredRingView and SupporterRingView. */
interface Spinner {
    fun spin()
    fun stop()
}

/**
 * A ring that turns only while it is on screen. Animators know nothing of
 * views: started before the view was attached, or left going on a page under
 * another one, they ran on for nobody.
 */
abstract class SpinnerView(context: Context) : FrameLayout(context), Spinner {
    private val running = mutableListOf<android.animation.Animator>()
    private var wanted = false
    private var seen = false

    /** New animators for the ring's moving parts, not started. */
    protected abstract fun motion(): List<android.animation.Animator>

    final override fun spin() {
        wanted = true
        sync()
    }

    final override fun stop() {
        wanted = false
        sync()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        seen = isVisible
        sync()
    }

    override fun onDetachedFromWindow() {
        seen = false
        sync()
        super.onDetachedFromWindow()
    }

    private fun sync() {
        if (wanted && seen) {
            if (running.isEmpty()) {
                running += motion()
                running.forEach { it.start() }
            }
        } else {
            running.forEach { it.cancel() }
            running.clear()
        }
    }
}
