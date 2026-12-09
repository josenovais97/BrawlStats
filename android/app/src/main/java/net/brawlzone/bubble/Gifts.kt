package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import kotlin.random.Random

/**
 * The daily gift (1.48, owner 2026-12-09: "add interstitials, to get rewards
 * ... nice rewards that players would love to have and make them watch
 * videos").
 *
 * Every day a player gets a line-up of gifts, one video each, up to
 * [PER_DAY]: a legendary ring they don't own, worn for 24 hours; a Bubble
 * Supporter theme (Obsidian or Holo) for 24 hours; +100 Bubble Pass XP (a
 * whole tier); a streak shield for the week; 2x XP for 24 hours; the Prism
 * ring for 24 hours. The day's order is fixed by the date and the tag, the
 * first gift always one of the two looks, and gifts that make no sense right
 * now (a ring already worn, XP at tier 10, a shield with no streak) are
 * skipped.
 *
 * Two ways in. The Home card under the pass (a tap plays a video at once),
 * and once a day an offer that comes up by itself when the player switches
 * tabs: the rewarded interstitial AdMob makes for that. AdMob asks that such
 * a video never starts without a screen first that says what the reward is
 * and lets the player say no, so the offer is a dialog with the gift, a
 * five-second countdown and "No thanks".
 *
 * Nothing for Supporters (no ads in their app) or in the site build. Never
 * in the bubble or over the game: only on the app's own screens, as Play's
 * ads policy wants.
 */
internal object Gifts {

    const val PER_DAY = 3
    /** The XP gift: one whole tier. Pass.BONUS_CAP keeps it to three a week. */
    const val XP = 100

    private const val PREFS = "brawlzone-gifts"
    private const val KEY_DAY = "day"
    private const val KEY_CLAIMED = "claimed"
    private const val KEY_OFFERED = "offered"
    private const val KEY_RING = "ring"
    private const val KEY_RING_UNTIL = "ring_until"
    private const val KEY_RING_BEFORE = "ring_before"
    private const val KEY_THEME = "theme"
    private const val KEY_THEME_UNTIL = "theme_until"
    private const val KEY_THEME_BEFORE = "theme_before"
    private const val HOURS = 24
    private const val COUNTDOWN_S = 5
    /** Time on the app's screens before the automatic offer may come up. */
    private const val SETTLE_MS = 20_000L
    /** No automatic offer in the first day after install: the app is new enough. */
    private const val NEW_INSTALL_MS = 24 * 3_600_000L

    enum class Kind(val id: String) { RING("ring"), THEME("theme"), XP("xp"), SHIELD("shield"), BOOST("boost"), PRISM("prism") }

    data class Gift(val kind: Kind, val ring: Rings.Ring? = null, val theme: BubbleLook.Theme? = null)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun now() = System.currentTimeMillis()

    private fun today() = LocalDate.now().toString()

    // ------------------------------------------------------------ 24-hour looks

    /** The legendary ring a gift lent, while its 24 hours run. */
    fun giftRing(context: Context): String? = prefs(context).getString(KEY_RING, null)

    fun wearsRing(context: Context, id: String): Boolean =
        id == giftRing(context) && prefs(context).getLong(KEY_RING_UNTIL, 0L) > now()

    fun ringBefore(context: Context): String? = prefs(context).getString(KEY_RING_BEFORE, null)

    /** Hours left on the gift ring, rounded up; 0 when it is not running. */
    fun ringHoursLeft(context: Context): Int = hoursLeft(prefs(context).getLong(KEY_RING_UNTIL, 0L))

    fun giftTheme(context: Context): String? = prefs(context).getString(KEY_THEME, null)

    fun wearsTheme(context: Context, id: String): Boolean =
        id == giftTheme(context) && prefs(context).getLong(KEY_THEME_UNTIL, 0L) > now()

    fun themeBefore(context: Context): String? = prefs(context).getString(KEY_THEME_BEFORE, null)

    private fun hoursLeft(until: Long): Int {
        val left = until - now()
        return if (left <= 0) 0 else ((left + 3_599_999L) / 3_600_000L).toInt()
    }

    private fun startRing(context: Context, ring: Rings.Ring) {
        val e = prefs(context).edit().putString(KEY_RING, ring.id).putLong(KEY_RING_UNTIL, now() + HOURS * 3_600_000L)
        val chosen = BubbleLook.chosenRing(context)
        if (chosen != ring.id) {
            if (chosen == null) e.remove(KEY_RING_BEFORE) else e.putString(KEY_RING_BEFORE, chosen)
        }
        e.apply()
        BubbleLook.setRing(context, ring.id)
    }

    private fun startTheme(context: Context, theme: BubbleLook.Theme) {
        val e = prefs(context).edit().putString(KEY_THEME, theme.id).putLong(KEY_THEME_UNTIL, now() + HOURS * 3_600_000L)
        val worn = BubbleLook.theme(context).id
        if (worn != theme.id) e.putString(KEY_THEME_BEFORE, worn)
        e.apply()
        BubbleLook.setTheme(context, theme.id)
    }

    // ------------------------------------------------------------ the day's gifts

    /** Gifts may be offered here at all: a Play build with a video unit, ads not removed, a tag set. */
    fun offered(context: Context): Boolean =
        (Ads.GIFT || Ads.REWARDED) && !Ads.removed(context) && Account.tag(context).isNotEmpty()

    private fun claimed(context: Context): Set<String> {
        val p = prefs(context)
        return if (p.getString(KEY_DAY, null) == today()) p.getStringSet(KEY_CLAIMED, null) ?: emptySet() else emptySet()
    }

    fun claimedToday(context: Context): Int = claimed(context).size

    /** The next gift today, or null once [PER_DAY] are claimed or none makes sense. */
    fun next(context: Context): Gift? {
        val taken = claimed(context)
        if (taken.size >= PER_DAY) return null
        return lineup(context).firstOrNull { it.kind.id !in taken }
    }

    /** Today's gifts in order, the ones that make sense for this player right now. */
    private fun lineup(context: Context): List<Gift> {
        val seed = today() + Account.tag(context)
        val random = Random(seed.hashCode())
        val order = listOf(Kind.RING, Kind.THEME).shuffled(random) +
            listOf(Kind.XP, Kind.SHIELD, Kind.BOOST, Kind.PRISM).shuffled(random)
        val week = Pass.week(context)
        return order.mapNotNull { kind ->
            when (kind) {
                Kind.RING -> {
                    // A legendary ring the player has not earned, never the one this week's pass gives.
                    val owned = Pass.owned(context)
                    val worn = BubbleLook.ring(context)
                    val pool = Rings.LEGENDARY.filter { it.id !in owned && it.id != week?.legendary?.id && it.id != worn }
                    if (pool.isEmpty() || ringHoursLeft(context) > 0) null
                    else Gift(kind, ring = pool[Random((seed + "ring").hashCode()).nextInt(pool.size)])
                }
                Kind.THEME -> {
                    val pool = BubbleLook.THEMES.filter { it.supporter }
                    if (pool.isEmpty() || hoursLeft(prefs(context).getLong(KEY_THEME_UNTIL, 0L)) > 0) null
                    else Gift(kind, theme = pool[Random((seed + "theme").hashCode()).nextInt(pool.size)])
                }
                Kind.XP -> if (week != null && week.tier < Pass.TIERS && Pass.bonusXp(context) + XP <= Pass.BONUS_CAP) Gift(kind) else null
                Kind.SHIELD -> if (week != null && week.streak > 0 && week.tier < Pass.TIERS && !Pass.shielded(context)) Gift(kind) else null
                Kind.BOOST -> if (week != null && week.tier < Pass.TIERS && !Pass.boostActive(context)) Gift(kind) else null
                Kind.PRISM -> if (!VideoRing.active(context)) Gift(kind) else null
            }
        }
    }

    /** What the gift is, in a line: "Galaxy ring for 24 hours". */
    fun label(context: Context, gift: Gift): String = when (gift.kind) {
        Kind.RING -> context.getString(R.string.gift_ring, context.getString(gift.ring!!.name))
        Kind.THEME -> context.getString(R.string.gift_theme, context.getString(gift.theme!!.label))
        Kind.XP -> context.getString(R.string.gift_xp, XP)
        Kind.SHIELD -> context.getString(R.string.gift_shield)
        Kind.BOOST -> context.getString(R.string.gift_boost)
        Kind.PRISM -> context.getString(R.string.gift_ring, context.getString(Rings.PRISM.name))
    }

    private fun grant(context: Context, gift: Gift) {
        when (gift.kind) {
            Kind.RING -> startRing(context, gift.ring!!)
            Kind.THEME -> startTheme(context, gift.theme!!)
            Kind.XP -> {
                Pass.addBonusXp(context, XP)
                // A tier reached by the gift unlocks its ring like any other (shown on the pass screen).
                Pass.update(context, post = false)
            }
            Kind.SHIELD -> Pass.shieldWeek(context)
            Kind.BOOST -> Pass.startBoost(context)
            Kind.PRISM -> VideoRing.start(context)
        }
        val p = prefs(context)
        val taken = HashSet(claimed(context))
        taken += gift.kind.id
        p.edit().putString(KEY_DAY, today()).putStringSet(KEY_CLAIMED, taken).apply()
    }

    // ------------------------------------------------------------ the video

    /**
     * Plays a video for [gift]: the gift unit's if one is loaded, else the
     * rewarded unit's (a tap on the card waits for one, up to Rewarded's 15 s).
     * [auto] is the offer that came up by itself, which only ever uses a
     * video already loaded.
     */
    private fun play(activity: Activity, gift: Gift, auto: Boolean, repaint: () -> Unit) {
        val app = activity.applicationContext
        val data = mapOf("gift" to gift.kind.id, "auto" to auto)
        Stats.event(activity, "app_gift", data)
        val alive = { !activity.isFinishing && !activity.isDestroyed }
        val reward = {
            grant(app, gift)
            Stats.event(app, "app_gift_done", data)
            if (alive()) {
                Toast.makeText(activity, activity.getString(R.string.gift_got, label(activity, gift)), Toast.LENGTH_LONG).show()
                repaint()
            }
        }
        val closed = { if (alive()) repaint() }
        if (Ads.showGift(activity, onReward = reward, onClosed = closed)) return
        if (auto) return
        if (Ads.showRewarded(activity, onReward = reward, onClosed = closed)) return
        Rewarded.watch(
            activity,
            "gift_${gift.kind.id}",
            onReward = reward,
            onUnavailable = {
                if (alive()) {
                    Toast.makeText(activity, R.string.rewarded_none, Toast.LENGTH_SHORT).show()
                    repaint()
                }
            },
        )
    }

    // ------------------------------------------------------------ Home card

    /**
     * Home's gift card, under the pass card: the gift's look, "DAILY GIFT
     * 1/3", what it is, and "▶ Watch". Shown once a video has loaded (a tap
     * never waits on nothing), hidden when the day's gifts are done.
     */
    fun paintCard(activity: Activity, card: View, repaint: () -> Unit) {
        val gift = if (offered(activity)) next(activity) else null
        if (gift == null) {
            card.visibility = View.GONE
            return
        }
        val ready = Ads.giftReady(activity) || Ads.rewardedReady(activity)
        if (!ready) {
            card.visibility = View.GONE
            val again = { if (!activity.isFinishing && !activity.isDestroyed) repaint() }
            Ads.loadGift(activity, again)
            Ads.loadRewarded(activity, onReady = again)
            return
        }
        card.visibility = View.VISIBLE
        val holder = card.findViewById<FrameLayout>(R.id.gift_card_art)
        val key = gift.kind.id + (gift.ring?.id ?: gift.theme?.id ?: "")
        if (holder.tag != key) {
            holder.removeAllViews()
            holder.addView(art(activity, gift, (40 * activity.resources.displayMetrics.density).toInt()))
            holder.tag = key
        }
        card.findViewById<TextView>(R.id.gift_card_caption).text =
            activity.getString(R.string.gift_caption, claimedToday(activity) + 1, PER_DAY)
        card.findViewById<TextView>(R.id.gift_card_title).text = label(activity, gift)
        card.findViewById<TextView>(R.id.gift_card_watch).text = activity.getString(R.string.gift_watch)
        card.setOnClickListener { play(activity, gift, auto = false, repaint = repaint) }
    }

    // ------------------------------------------------------------ the daily offer

    private var resumedAt = 0L

    /** The app's screens came to the front (onResume): fetch a gift video ahead, start the settle clock. */
    fun resumed(activity: Activity) {
        resumedAt = SystemClock.elapsedRealtime()
        if (offered(activity)) Ads.loadGift(activity)
    }

    /**
     * The once-a-day offer, at a tab switch the player made: only with a gift
     * video already loaded, after [SETTLE_MS] on the app's screens, not on
     * the first day after install, and not again today once it has come up
     * (taken or not).
     */
    fun maybeOffer(activity: Activity, repaint: () -> Unit) {
        if (!Ads.GIFT || !offered(activity) || !Ads.giftReady(activity)) return
        if (SystemClock.elapsedRealtime() - resumedAt < SETTLE_MS) return
        val p = prefs(activity)
        if (p.getString(KEY_OFFERED, null) == today()) return
        val installed = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).firstInstallTime }.getOrDefault(0L)
        // The test build skips the first-day wait, so a fresh install can try the offer.
        if (BuildConfig.BUILD_TYPE != "qa" && now() - installed < NEW_INSTALL_MS) return
        val gift = next(activity) ?: return
        p.edit().putString(KEY_OFFERED, today()).apply()
        offer(activity, gift, repaint)
    }

    /** The screen before the video: the gift, what it is, a countdown, "No thanks" and "Watch". */
    private fun offer(activity: Activity, gift: Gift, repaint: () -> Unit) {
        val density = activity.resources.displayMetrics.density
        fun px(v: Int) = (v * density).toInt()
        Stats.event(activity, "app_gift_offer", mapOf("gift" to gift.kind.id))
        val count = TextView(activity).apply {
            setTextColor(activity.getColor(R.color.muted))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, px(10), 0, 0)
        }
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(24), px(20), px(24), px(4))
            addView(art(activity, gift, px(72)), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(TextView(activity).apply {
                text = label(activity, gift)
                setTextColor(activity.getColor(R.color.foreground))
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, px(14), 0, 0)
            })
            addView(TextView(activity).apply {
                text = activity.getString(R.string.gift_intro)
                setTextColor(activity.getColor(R.color.muted))
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(0, px(6), 0, 0)
            })
            addView(count)
        }
        val main = Handler(Looper.getMainLooper())
        var left = COUNTDOWN_S
        var started = false
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        val go = {
            if (!started) {
                started = true
                main.removeCallbacksAndMessages(null)
                dialog.dismiss()
                if (!activity.isFinishing && !activity.isDestroyed) play(activity, gift, auto = true, repaint = repaint)
            }
        }
        val tick = object : Runnable {
            override fun run() {
                if (started) return
                if (left <= 0) {
                    go()
                    return
                }
                count.text = activity.getString(R.string.gift_countdown, left)
                left--
                main.postDelayed(this, 1000L)
            }
        }
        dialog = androidx.appcompat.app.AlertDialog.Builder(activity)
            .setTitle(R.string.gift_title)
            .setView(body)
            .setPositiveButton(R.string.gift_watch) { _, _ -> go() }
            .setNegativeButton(R.string.gift_skip) { _, _ ->
                Stats.event(activity, "app_gift_skip", mapOf("gift" to gift.kind.id))
            }
            .setOnDismissListener { if (!started) main.removeCallbacksAndMessages(null) }
            .create()
        dialog.show()
        main.post(tick)
    }

    // ------------------------------------------------------------ art

    /** The gift drawn: the ring around the bubble, the bubble in the theme, or a badge with a sign. */
    private fun art(context: Context, gift: Gift, size: Int): View = when (gift.kind) {
        Kind.RING -> Rings.preview(context, gift.ring, size, spin = true)
        Kind.PRISM -> Rings.preview(context, Rings.PRISM, size, spin = true)
        Kind.THEME -> FrameLayout(context).apply {
            val pad = size / 8
            addView(
                View(context).apply { background = BubbleLook.badge(context, gift.theme!!) },
                FrameLayout.LayoutParams(size, size).apply { setMargins(pad, pad, pad, pad) },
            )
        }
        else -> TextView(context).apply {
            text = when (gift.kind) {
                Kind.XP -> "+$XP"
                Kind.SHIELD -> "🛡️"
                else -> "2×"
            }
            gravity = Gravity.CENTER
            setTextColor(context.getColor(R.color.foreground))
            textSize = if (gift.kind == Kind.SHIELD) size / context.resources.displayMetrics.density * 0.42f
            else size / context.resources.displayMetrics.density * 0.30f
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x22FFC53D)
                setStroke((2 * context.resources.displayMetrics.density).toInt(), 0xFFFFC53D.toInt())
            }
            val pad = size / 8
            layoutParams = FrameLayout.LayoutParams(size + 2 * pad, size + 2 * pad)
            minimumWidth = size + 2 * pad
            minimumHeight = size + 2 * pad
        }
    }
}
