package net.brawlzone.bubble

import android.app.Activity
import android.view.View
import android.widget.TextView
import android.widget.Toast

/**
 * The rewarded video's button (1.47), on the Home pass card and the pass
 * screen: "Watch a video: 2x XP for 24 hours" while one is loaded, "2x XP for
 * N more hours" while the boost runs, and nothing for Supporters (their XP is
 * always double), in the site build, or while no video has loaded.
 */
internal object PassBoost {

    fun paint(activity: Activity, view: TextView, from: String, repaint: () -> Unit) {
        val left = Pass.boostUntil(activity) - System.currentTimeMillis()
        when {
            !Ads.REWARDED || Supporter.active(activity) -> view.visibility = View.GONE
            left > 0 -> {
                view.visibility = View.VISIBLE
                val hours = ((left + 3_599_999L) / 3_600_000L).toInt().coerceAtLeast(1)
                view.text = Icons.rich(activity, activity.getString(R.string.pass_boost_on, hours), view.textSize)
                view.setOnClickListener(null)
                view.isClickable = false
            }
            Ads.rewardedReady(activity) -> {
                view.visibility = View.VISIBLE
                view.text = activity.getString(R.string.pass_boost_watch)
                view.setOnClickListener { watch(activity, from, repaint) }
            }
            else -> {
                view.visibility = View.GONE
                Ads.loadRewarded(activity, onReady = { if (!activity.isFinishing && !activity.isDestroyed) repaint() })
            }
        }
    }

    private fun watch(activity: Activity, from: String, repaint: () -> Unit) {
        Stats.event(activity, "app_rewarded", mapOf("from" to from))
        val shown = Ads.showRewarded(
            activity,
            onReward = {
                Pass.startBoost(activity)
                Stats.event(activity, "app_rewarded_done", mapOf("from" to from))
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(activity, R.string.pass_boost_started, Toast.LENGTH_LONG).show()
                    repaint()
                }
            },
            onClosed = { if (!activity.isFinishing && !activity.isDestroyed) repaint() },
        )
        if (!shown) repaint()
    }
}
