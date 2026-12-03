package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.TextView
import android.widget.Toast

/**
 * The Prism ring for a video (2026-12-03, owner: "add another one for a
 * cool ring as well! i feel people would like that"). One rewarded video
 * puts Rings.PRISM on the bubble for 24 hours; another restarts the 24 hours.
 * When they run out the bubble goes back to the ring it wore before
 * (BubbleLook.ring). Supporters wear it any time, with no video (their
 * pack has no ads). Offered on Home's pass card and in the pass screen's
 * ring grid.
 */
internal object VideoRing {

    private const val PREFS = "brawlzone-video-ring"
    private const val KEY_UNTIL = "until"
    private const val KEY_BEFORE = "before"
    private const val HOURS = 24

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun until(context: Context): Long = prefs(context).getLong(KEY_UNTIL, 0L)

    /** The ring is the player's to wear right now. */
    fun active(context: Context): Boolean = Supporter.active(context) || until(context) > System.currentTimeMillis()

    /** Hours left, rounded up (0 when not running or for a Supporter). */
    fun hoursLeft(context: Context): Int {
        if (Supporter.active(context)) return 0
        val left = until(context) - System.currentTimeMillis()
        return if (left <= 0) 0 else ((left + 3_599_999L) / 3_600_000L).toInt()
    }

    /** A video can earn it here: a Play build with a rewarded unit, not a Supporter. */
    fun offered(context: Context): Boolean = Ads.REWARDED && !Supporter.active(context)

    /** The ring worn before the Prism ring, to go back to. */
    fun before(context: Context): String? = prefs(context).getString(KEY_BEFORE, null)

    /** The video was watched: 24 hours from now, and the bubble wears it. */
    fun start(context: Context) {
        val e = prefs(context).edit().putLong(KEY_UNTIL, System.currentTimeMillis() + HOURS * 3_600_000L)
        val chosen = BubbleLook.chosenRing(context)
        if (chosen != Rings.PRISM.id) {
            if (chosen == null) e.remove(KEY_BEFORE) else e.putString(KEY_BEFORE, chosen)
        }
        e.apply()
        BubbleLook.setRing(context, Rings.PRISM.id)
    }

    fun watch(activity: Activity, from: String, repaint: () -> Unit) {
        val app = activity.applicationContext
        Rewarded.watch(
            activity,
            "ring_$from",
            onReward = {
                start(app)
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(activity, R.string.ring_video_started, Toast.LENGTH_LONG).show()
                    repaint()
                }
            },
            onUnavailable = {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(activity, R.string.rewarded_none, Toast.LENGTH_SHORT).show()
                    repaint()
                }
            },
        )
    }

    /**
     * Home's button under the 2x XP one: "Watch a video: Prism ring for 24
     * hours" once a video has loaded; hidden while the ring is on (the pass
     * screen shows the hours left), for Supporters and in the site build.
     */
    fun paintButton(activity: Activity, view: TextView, from: String, repaint: () -> Unit) {
        when {
            !offered(activity) || hoursLeft(activity) > 0 -> view.visibility = View.GONE
            Ads.rewardedReady(activity) -> {
                view.visibility = View.VISIBLE
                view.text = activity.getString(R.string.ring_video_button)
                view.setOnClickListener { watch(activity, from, repaint) }
            }
            else -> {
                view.visibility = View.GONE
                Ads.loadRewarded(activity, onReady = { if (!activity.isFinishing && !activity.isDestroyed) repaint() })
            }
        }
    }
}
