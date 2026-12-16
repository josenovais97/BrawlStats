package net.brawlzone.bubble

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast

/**
 * One rewarded video for something the player asked for (2026-12-03): the
 * Prism ring (VideoRing) and a friend place (friendsFull). Plays the video
 * waiting if there is one, else fetches one and plays it when it comes.
 * [onReward] runs only when Google says it was watched to the end;
 * [onUnavailable] when no video comes within [WAIT_MS] (no fill, no consent,
 * no network; counted with the reason as app_video_end since 2.1), so a tap
 * never hangs. Both run on the main thread; callers
 * check the activity is still alive before touching views.
 */
internal object Rewarded {

    private const val WAIT_MS = 15_000L

    fun watch(activity: Activity, from: String, onReward: () -> Unit, onUnavailable: () -> Unit) {
        Stats.event(activity, "app_rewarded", mapOf("from" to from))
        val reward = {
            Stats.event(activity, "app_rewarded_done", mapOf("from" to from))
            onReward()
        }
        if (Ads.showRewarded(activity, onReward = reward)) return
        Toast.makeText(activity, R.string.rewarded_loading, Toast.LENGTH_SHORT).show()
        val asked = SystemClock.elapsedRealtime()
        var settled = false
        val main = Handler(Looper.getMainLooper())
        val none = {
            Stats.event(activity, "app_video_end", mapOf("from" to from, "result" to Ads.whyNoVideo(activity)))
            onUnavailable()
        }
        val giveUp = Runnable {
            if (settled) return@Runnable
            settled = true
            none()
        }
        main.postDelayed(giveUp, WAIT_MS)
        Ads.loadRewarded(
            activity,
            onReady = {
                if (!settled) {
                    settled = true
                    main.removeCallbacks(giveUp)
                    val alive = !activity.isFinishing && !activity.isDestroyed
                    if (!alive || SystemClock.elapsedRealtime() - asked > WAIT_MS || !Ads.showRewarded(activity, onReward = reward)) none()
                }
            },
            onFailed = {
                if (!settled) {
                    settled = true
                    main.removeCallbacks(giveUp)
                    none()
                }
            },
        )
    }
}
