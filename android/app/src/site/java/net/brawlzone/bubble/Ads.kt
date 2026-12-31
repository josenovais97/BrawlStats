package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The site build's half of Ads (1.46): nothing. Ads and their removal are in
 * the Google Play build only; the site stopped serving this APK on 2026-11-26.
 */
object Ads {
    const val SOLD = false

    @Suppress("UNUSED_PARAMETER")
    fun removed(context: Context): Boolean = true

    /** Nothing bought here, so no Supporter badge to put up (1.47). */
    fun token(context: Context): String? = null

    fun price(): String? = null

    @Suppress("UNUSED_PARAMETER")
    fun adDays(context: Context): Int = 0

    @Suppress("UNUSED_PARAMETER")
    fun start(activity: Activity, adSlot: FrameLayout, onChange: () -> Unit) = Unit

    fun resume() = Unit

    fun pause() = Unit

    fun release() = Unit

    @Suppress("UNUSED_PARAMETER")
    fun privacyChoicesNeeded(context: Context): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun showPrivacyChoices(activity: Activity) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun buy(activity: Activity) = Unit

    /** Play only. */
    @Suppress("UNUSED_PARAMETER")
    fun recheck(context: Context) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun restore(activity: Activity) = Unit

    /** No ad card either (2.1). */
    @Suppress("UNUSED_PARAMETER")
    fun placeCard(activity: Activity, box: LinearLayout?, index: Int) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun whyNoVideo(context: Context): String = "none"

    /** No rewarded video either (1.47). */
    val REWARDED: Boolean get() = false

    @Suppress("UNUSED_PARAMETER")
    fun rewardedReady(context: Context): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun loadRewarded(activity: Activity, onReady: (() -> Unit)? = null, onFailed: (() -> Unit)? = null) {
        onFailed?.invoke()
    }

    @Suppress("UNUSED_PARAMETER")
    fun showRewarded(activity: Activity, onReward: () -> Unit, onClosed: () -> Unit = {}): Boolean = false

    /** No daily gift video either (1.48). */
    val GIFT: Boolean get() = false

    @Suppress("UNUSED_PARAMETER")
    fun giftReady(context: Context): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun loadGift(activity: Activity, onReady: (() -> Unit)? = null) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun showGift(activity: Activity, onReward: () -> Unit, onClosed: () -> Unit = {}): Boolean = false

    /** Nothing to buy, so nothing closed (2.7). */
    val closedAt: Long get() = 0L
    fun closedBefore(context: Context): Boolean = false

    /** No full-screen ads in the site build (2.3). */
    fun loadBetween(activity: Activity) = Unit

    /** Runs [then] at once: nothing to show here. */
    fun between(activity: Activity, where: String, then: () -> Unit): Boolean {
        then()
        return false
    }
}
