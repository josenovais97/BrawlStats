package net.brawlzone.bubble

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.lang.ref.WeakReference

/**
 * The banner and "Remove ads forever" (1.46, Play build only; the site build
 * has an empty twin in src/site).
 *
 * One AdMob banner sits above the bottom bar of the app screen, so it shows on
 * Home, Season, Squad and Settings (2.1: or one ad card inside Games and
 * Season, never both) and nowhere else: never in the bubble, the
 * panel or the widgets, which Google Play's ads policy treats as ads outside
 * the app. It is asked for only after Google's consent message (UMP) says ads
 * may be requested, which in the EU means after the player has answered it.
 *
 * "Remove ads forever" is the one-time Play product `remove_ads`. The answer
 * is kept on the phone, so the banner never flashes in for someone who paid,
 * and checked with Play on every visit: a refund brings the ads back, and a
 * reinstall or a new phone on the same Google account gets the purchase back
 * without asking. A purchase is acknowledged as soon as Play reports it, and
 * again on the next visit if that failed, because Play refunds any purchase
 * left unacknowledged for three days.
 *
 * The test build (qa) uses Google's sample ad unit, so testing never shows or
 * clicks a real ad, and it cannot buy: its package is not on Play.
 */
object Ads {

    /** The site build sells nothing; this one sells the removal. */
    const val SOLD = true
    const val PRODUCT = "remove_ads"

    private const val PREFS = "brawlzone-ads"
    private const val KEY_REMOVED = "removed"
    private const val KEY_AD_DAYS = "ad_days"
    private const val KEY_AD_DAY = "ad_day"

    private val main = Handler(Looper.getMainLooper())
    private var screen: WeakReference<Activity>? = null
    private var slot: FrameLayout? = null
    private var banner: AdView? = null
    private var changed: (() -> Unit)? = null
    private var initialized = false

    private var billing: BillingClient? = null
    private var connecting = false
    private val waiting = mutableListOf<Pair<() -> Unit, () -> Unit>>()
    private var product: ProductDetails? = null
    /**
     * The app, for Play's answer to a purchase (2.5): the screen that tapped Buy
     * can be gone by then, and that answer is what unlocks the purchase and
     * confirms it to Play (Play refunds one left unconfirmed for 3 days).
     */
    private var appContext: Context? = null
    /**
     * When Buy was tapped (elapsed ms), until Play answers: one sheet at a time.
     * A second tap while Play's sheet was still opening made Play refuse both
     * (2026-12-22, a player in Turkey: two taps a second apart, error 5 twice,
     * "unavailable" on screen, no sale).
     */
    private var buyingSince = 0L
    /** When Google's sheet was last closed without buying (elapsed ms, 2.7), for SupporterActivity's question. */
    var closedAt = 0L
        private set
    /** Play's last answer to a connection or a price, for why Buy failed. */
    private var lastAnswer = 0
    private const val KEY_CLOSED_DAY = "sheet_closed_day"
    private const val BUY_AGAIN_MS = 1_500L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Bought, as far as this phone knows. */
    fun removed(context: Context): Boolean = prefs(context).getBoolean(KEY_REMOVED, false)

    /**
     * The purchase's Play token (1.47), kept after a refund so the Supporter
     * badge it put up can be taken down (Supporter.sync). The test build's
     * pretend purchase has a stand-in.
     */
    fun token(context: Context): String? = prefs(context).getString(KEY_TOKEN, null)

    private const val KEY_TOKEN = "token"

    /** How many different days a banner has been on screen (Home offers the removal from 2 since 1.47). */
    fun adDays(context: Context): Int = prefs(context).getInt(KEY_AD_DAYS, 0)

    private fun adShown(context: Context) {
        val today = System.currentTimeMillis() / 86_400_000L
        val p = prefs(context)
        if (p.getLong(KEY_AD_DAY, -1L) == today) return
        p.edit().putLong(KEY_AD_DAY, today).putInt(KEY_AD_DAYS, p.getInt(KEY_AD_DAYS, 0) + 1).apply()
    }

    /** The price in the player's own currency, once Play has said it. */
    fun price(): String? = product?.oneTimePurchaseOfferDetails?.formattedPrice

    /**
     * The app screen opened: check the purchase, then the consent, then the
     * banner. [onChange] repaints whatever shows the purchase or the privacy
     * choices (the Settings menu).
     */
    fun start(activity: Activity, adSlot: FrameLayout, onChange: () -> Unit) {
        screen = WeakReference(activity)
        slot = adSlot
        changed = onChange
        val app = activity.applicationContext
        appContext = app
        connect(app, then = {
            checkOwned(app)
            loadProduct(null)
        })
        if (!removed(app)) askConsent(activity)
    }

    fun resume() {
        if (!aside) banner?.resume()
        val app = screen?.get()?.applicationContext ?: return
        if (billing?.isReady == true) checkOwned(app)
    }

    fun pause() {
        banner?.pause()
    }

    fun release() {
        banner?.destroy()
        banner = null
        bannerLoaded = false
        aside = false
        dropCard()
        slot = null
        changed = null
        screen = null
        // Mid-purchase (Buy on the Supporter page, this screen closing behind it):
        // Play's answer comes through this connection, so it stays open (2.5),
        // for as long as anyone takes at Play's sheet (adding a card, a bank check).
        if (buyingSince != 0L && SystemClock.elapsedRealtime() - buyingSince < 15 * 60_000) return
        billing?.endConnection()
        billing = null
        connecting = false
        waiting.clear()
        product = null
    }

    // ------------------------------------------------------------ consent

    private fun askConsent(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                    if (info.canRequestAds()) adsAllowed(activity)
                    changed?.invoke()
                }
            },
            { _ -> if (info.canRequestAds()) adsAllowed(activity) },
        )
        // An answer given on an earlier visit counts straight away.
        if (info.canRequestAds()) adsAllowed(activity)
    }

    /** Consent allows ads: the banner, and a rewarded video waiting (1.47). */
    private fun adsAllowed(activity: Activity) {
        showBanner(activity)
        loadCard(activity)
        loadRewarded(activity, onReady = { changed?.invoke() })
    }

    /** The EU consent message asks for a way back to it; Settings shows one when it applies. */
    fun privacyChoicesNeeded(context: Context): Boolean =
        UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyChoices(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { _ -> changed?.invoke() }
    }

    // ------------------------------------------------------------- banner

    private fun showBanner(activity: Activity) {
        val holder = slot ?: return
        if (banner != null || removed(activity) || activity.isFinishing || activity.isDestroyed) return
        whenAdsReady(activity) { holder.post { addBanner(activity, holder) } }
    }

    private fun addBanner(activity: Activity, holder: FrameLayout) {
        if (banner != null || slot !== holder || removed(activity) || activity.isDestroyed) return
        val metrics = activity.resources.displayMetrics
        val width = if (holder.width > 0) holder.width else metrics.widthPixels
        val view = AdView(activity)
        view.setAdUnitId(BuildConfig.BANNER_UNIT)
        view.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, (width / metrics.density).toInt()))
        // The slot stays closed until an ad has arrived, so a failed load leaves no empty strip.
        view.setAdListener(object : AdListener() {
            override fun onAdLoaded() {
                if (slot === holder && !removed(activity)) {
                    bannerLoaded = true
                    if (!aside) holder.visibility = View.VISIBLE
                    adShown(activity)
                }
            }
        })
        holder.removeAllViews()
        holder.addView(view)
        banner = view
        view.loadAd(AdRequest.Builder().build())
    }

    private var bannerLoaded = false
    /** An ad card is on the open page, so the banner is off the screen: one ad at a time. */
    private var aside = false

    private fun setAside(value: Boolean) {
        if (aside == value) return
        aside = value
        if (value) banner?.pause() else banner?.resume()
        slot?.visibility = if (bannerLoaded && !value) View.VISIBLE else View.GONE
    }

    // ----------------------------------------------------------- the card

    /*
     * The ad card in Games and Season (2.1, owner 2026-12-15: "can't we
     * improve the ads?"): a native ad drawn as one of the app's own cards
     * (NativeCard), inside the page between two of its parts. A banner pays
     * least of all formats, and these two pages are the long ones people read.
     *
     * One ad, moved to whichever of the two is open. It is fetched ahead and
     * only ever put in while a page is being drawn, so nothing jumps under a
     * finger. A page opened again after [CARD_REST_MS] shows the next one.
     */
    private var card: NativeAdView? = null
    private var cardAd: NativeAd? = null
    private var cardAt = 0L
    private var nextCard: NativeAd? = null
    private var nextCardAt = 0L
    private var cardLoading = false
    private var cardFailedAt = 0L
    private const val CARD_REST_MS = 90_000L
    private const val CARD_KEEP_MS = 55 * 60_000L
    private const val CARD_RETRY_MS = 60_000L

    private fun clock() = android.os.SystemClock.elapsedRealtime()

    private fun loadCard(activity: Activity) {
        if (BuildConfig.NATIVE_UNIT.isEmpty() || removed(activity) || cardLoading || activity.isFinishing || activity.isDestroyed) return
        if (nextCard != null && clock() - nextCardAt < CARD_KEEP_MS) return
        if (cardFailedAt > 0 && clock() - cardFailedAt < CARD_RETRY_MS) return
        if (!UserMessagingPlatform.getConsentInformation(activity).canRequestAds()) return
        cardLoading = true
        val app = activity.applicationContext
        whenAdsReady(activity) { askCard(app) }
    }

    private fun askCard(app: Context) {
        if (slot == null || removed(app)) {
            cardLoading = false
            return
        }
        AdLoader.Builder(app, BuildConfig.NATIVE_UNIT)
            .forNativeAd { ad ->
                cardLoading = false
                // Bought, or the screen closed, while it was on its way.
                if (slot == null || removed(app)) {
                    ad.destroy()
                } else {
                    nextCard?.destroy()
                    nextCard = ad
                    nextCardAt = clock()
                    android.util.Log.i("BubbleAds", "card ready")
                }
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    cardLoading = false
                    cardFailedAt = clock()
                    android.util.Log.w("BubbleAds", "card: ${error.code} ${error.message}")
                }
            })
            .build()
            .loadAd(AdRequest.Builder().build())
    }

    /**
     * Puts the card into [box] at [index], or, with no [box], takes it away
     * and lets the banner back. Safe to call on every repaint.
     */
    fun placeCard(activity: Activity, box: LinearLayout?, index: Int) {
        if (box == null || index < 0 || index > box.childCount || removed(activity)) {
            takeCardOut()
            setAside(false)
            if (box != null) loadCard(activity)
            return
        }
        if (card?.parent === box) {
            setAside(true)
            return
        }
        takeCardOut()
        if (nextCard != null && clock() - nextCardAt >= CARD_KEEP_MS) {
            nextCard?.destroy()
            nextCard = null
        }
        val next = nextCard
        if (next != null && (card == null || clock() - cardAt > CARD_REST_MS)) {
            card?.destroy()
            cardAd?.destroy()
            card = NativeCard.view(activity, next)
            cardAd = next
            cardAt = clock()
            nextCard = null
        }
        loadCard(activity)
        val view = card
        if (view == null) {
            setAside(false)
            return
        }
        box.addView(
            view, index,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                // Clear of what is above and below, so neither is tapped for the other.
                topMargin = Ui.px(activity, 16)
                bottomMargin = Ui.px(activity, 8)
            },
        )
        setAside(true)
    }

    private fun takeCardOut() {
        (card?.parent as? ViewGroup)?.removeView(card)
    }

    private fun dropCard() {
        takeCardOut()
        card?.destroy()
        card = null
        cardAd?.destroy()
        cardAd = null
        nextCard?.destroy()
        nextCard = null
        cardFailedAt = 0L
    }

    /** Google's ad code has started; what waited for it is in [whenReady]. Main thread only. */
    private var ready = false
    private val whenReady = mutableListOf<() -> Unit>()

    /**
     * Runs [then] on the main thread once Google's ad code has started, and
     * starts it the first time.
     *
     * Nothing may ask for an ad before that (2.2, 2026-12-16). Starting holds
     * a lock and, inside it, waits for the main thread to bring up WebView;
     * an ad asked for meanwhile waits for that lock on the main thread. Each
     * waited for the other and the app froze on opening, for good: two frozen
     * starts on the test phone, with the same stacks. [MobileAds.initialize]
     * returns once that part is over.
     */
    private fun whenAdsReady(activity: Activity, then: () -> Unit) {
        if (ready) {
            then()
            return
        }
        whenReady += then
        if (initialized) return
        initialized = true
        /*
         * Rated for a general audience: the people who open this are
         * Brawl Stars players, and plenty of them are young.
         */
        MobileAds.setRequestConfiguration(
            RequestConfiguration.Builder()
                .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_PG)
                .build(),
        )
        val app = activity.applicationContext
        Thread {
            runCatching { MobileAds.initialize(app) {} }
            main.post {
                ready = true
                val waited = whenReady.toList()
                whenReady.clear()
                waited.forEach { it() }
            }
        }.start()
    }

    // ------------------------------------------------------------ rewarded

    /*
     * "Watch a video: 2x XP for 24 hours" (1.47). One rewarded video, only
     * when the player taps for it, never on its own: a rewarded ad pays many
     * times what a banner view does, and it gives a taste of the Supporter
     * pack's double XP. Off for Supporters (they have it already) and in any
     * build without a rewarded unit (BuildConfig.REWARDED_UNIT empty), and
     * asked for only once the consent message allows ads, like the banner.
     * A loaded video keeps for an hour, so one is fetched ahead and the button
     * only shows when it is there: a tap never waits on a spinner.
     */
    private var rewarded: RewardedAd? = null
    private var rewardedLoading = false
    private val rewardedListeners = mutableListOf<() -> Unit>()
    private val rewardedFailures = mutableListOf<() -> Unit>()

    /** Why the last request for a video came to nothing (AdMob's code; 3 = it had none to give). */
    private var rewardedProblem = "none"

    /** Why there is no video to play right now, for the anonymous app_video_end count (2.1). */
    fun whyNoVideo(context: Context): String = when {
        !UserMessagingPlatform.getConsentInformation(context).canRequestAds() -> "no_consent"
        rewardedLoading -> "slow"
        else -> rewardedProblem
    }

    /** A video that started and gave no reward: closed early, or refused to play (2.1). */
    private fun videoEnd(app: Context, unit: String, result: String) =
        Stats.event(app, "app_video_end", mapOf("unit" to unit, "result" to result))

    private fun rewardedFailed() {
        rewardedListeners.clear()
        val waiting = rewardedFailures.toList()
        rewardedFailures.clear()
        waiting.forEach { it() }
    }

    /** This build has a rewarded video to offer at all. */
    val REWARDED: Boolean get() = BuildConfig.REWARDED_UNIT.isNotEmpty()

    /** A video is loaded and the player may watch it. */
    fun rewardedReady(context: Context): Boolean = REWARDED && rewarded != null && !removed(context)

    /**
     * Fetches a video if none is waiting; [onReady] runs once one is, and
     * [onFailed] (2026-12-03) when none can come: no unit, Supporter, no
     * consent yet, or Google had none to give.
     */
    fun loadRewarded(activity: Activity, onReady: (() -> Unit)? = null, onFailed: (() -> Unit)? = null) {
        if (!REWARDED || removed(activity) || activity.isFinishing || activity.isDestroyed) {
            onFailed?.invoke()
            return
        }
        if (rewarded != null) { onReady?.invoke(); return }
        if (onReady != null) rewardedListeners += onReady
        if (onFailed != null) rewardedFailures += onFailed
        if (rewardedLoading) return
        if (!UserMessagingPlatform.getConsentInformation(activity).canRequestAds()) {
            rewardedFailed()
            return
        }
        rewardedLoading = true
        whenAdsReady(activity) { askRewarded(activity) }
    }

    private fun askRewarded(activity: Activity) {
        // The screen may have closed while Google's code was starting; a newer one can be waiting for this video.
        val context: Context = if (activity.isDestroyed) activity.applicationContext else activity
        RewardedAd.load(context, BuildConfig.REWARDED_UNIT, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) {
                rewardedLoading = false
                rewarded = ad
                rewardedFailures.clear()
                val waitingNow = rewardedListeners.toList()
                rewardedListeners.clear()
                waitingNow.forEach { it() }
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                rewardedLoading = false
                rewardedProblem = "load_${error.code}"
                rewardedFailed()
            }
        })
    }

    /**
     * Plays the waiting video. [onReward] runs only if Google says it was
     * watched to the end; closing it early gives nothing. False when there
     * was no video to play.
     */
    fun showRewarded(activity: Activity, onReward: () -> Unit, onClosed: () -> Unit = {}): Boolean {
        val ad = rewarded ?: return false
        if (removed(activity)) return false
        rewarded = null
        val app = activity.applicationContext
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                if (!earned) videoEnd(app, "rewarded", "closed")
                onClosed()
                loadRewarded(activity)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                videoEnd(app, "rewarded", "show_${error.code}")
                onClosed()
                loadRewarded(activity)
            }
        }
        ad.show(activity) { _ ->
            earned = true
            main.post(onReward)
        }
        return true
    }

    /*
     * The daily gift (1.48, Gifts): a rewarded interstitial, the format AdMob
     * makes for a video the app offers by itself at a pause. Gifts always puts
     * its own screen first (what the gift is, a countdown, "No thanks"), as
     * AdMob asks for this format. Fetched ahead like the rewarded video; a
     * loaded one is only good for an hour, so an older one is dropped.
     */
    private var gift: RewardedInterstitialAd? = null
    private var giftAt = 0L
    private var giftLoading = false
    private const val GIFT_KEEP_MS = 55 * 60 * 1000L

    /** This build has a gift unit (the release has none until the owner makes it). */
    val GIFT: Boolean get() = BuildConfig.GIFT_UNIT.isNotEmpty()

    fun giftReady(context: Context): Boolean =
        GIFT && gift != null && !removed(context) && android.os.SystemClock.elapsedRealtime() - giftAt < GIFT_KEEP_MS

    /** Fetches a gift video if none is waiting; [onReady] runs once one is (never on failure). */
    fun loadGift(activity: Activity, onReady: (() -> Unit)? = null) {
        if (!GIFT || removed(activity) || activity.isFinishing || activity.isDestroyed) return
        if (giftReady(activity)) {
            onReady?.invoke()
            return
        }
        gift = null
        if (giftLoading) return
        if (!UserMessagingPlatform.getConsentInformation(activity).canRequestAds()) return
        giftLoading = true
        whenAdsReady(activity) { askGift(activity, onReady) }
    }

    private fun askGift(activity: Activity, onReady: (() -> Unit)?) {
        val context: Context = if (activity.isDestroyed) activity.applicationContext else activity
        RewardedInterstitialAd.load(context, BuildConfig.GIFT_UNIT, AdRequest.Builder().build(), object : RewardedInterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedInterstitialAd) {
                giftLoading = false
                gift = ad
                giftAt = android.os.SystemClock.elapsedRealtime()
                onReady?.invoke()
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                giftLoading = false
            }
        })
    }

    /** Plays the waiting gift video; [onReward] only if it was watched to the end. False when none. */
    fun showGift(activity: Activity, onReward: () -> Unit, onClosed: () -> Unit = {}): Boolean {
        if (!giftReady(activity)) return false
        val ad = gift ?: return false
        gift = null
        val app = activity.applicationContext
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                if (!earned) videoEnd(app, "gift", "closed")
                onClosed()
                loadGift(activity)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                videoEnd(app, "gift", "show_${error.code}")
                onClosed()
                loadGift(activity)
            }
        }
        ad.show(activity) { _ ->
            earned = true
            main.post(onReward)
        }
        return true
    }

    // ------------------------------------------------------------ between

    /*
     * A full-screen ad at a pause the player made (2.3, owner 2026-12-17:
     * "use videos, full screen idk wtv increase the income"): a finished draft
     * against the Bubble or in the Weekly Outdraft, before its verdict, and
     * leaving a match page or a redraft. An interstitial unit, so Google may
     * fill it with a video or a picture. Also (owner, same day) on entering the
     * daily challenge, the giveaway, the pass or levels, and leaving the Player
     * Card. Never when the app opens, never in
     * the bubble or the panel, never for a Supporter, nothing in a new
     * install's first hour, at least [GAP_MS] apart and at most [PER_DAY] a
     * day. Fetched ahead on those screens, so a pause never waits for one.
     */
    private var between: InterstitialAd? = null
    private var betweenAt = 0L
    private var betweenLoading = false
    private const val GAP_MS = 3 * 60 * 1000L
    private const val PER_DAY = 10
    private const val NEW_INSTALL_MS = 60 * 60 * 1000L
    private const val KEY_BETWEEN_LAST = "between_last"
    private const val KEY_BETWEEN_DAY = "between_day"
    private const val KEY_BETWEEN_COUNT = "between_count"

    /** This build has the unit (the release has none until the owner makes it). */
    val BETWEEN: Boolean get() = BuildConfig.BETWEEN_UNIT.isNotEmpty()

    private fun betweenToday(context: Context): Int {
        val p = prefs(context)
        return if (p.getLong(KEY_BETWEEN_DAY, -1L) == System.currentTimeMillis() / 86_400_000L) p.getInt(KEY_BETWEEN_COUNT, 0) else 0
    }

    /** One may show now: the rules above, Supporters out. */
    private fun betweenAllowed(context: Context): Boolean {
        if (!BETWEEN || removed(context)) return false
        val now = System.currentTimeMillis()
        // The test build shows one at once, so a check can see it.
        if (BuildConfig.BUILD_TYPE != "qa") {
            val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }.getOrDefault(0L)
            if (now - installed < NEW_INSTALL_MS) return false
        }
        if (now - prefs(context).getLong(KEY_BETWEEN_LAST, 0L) < GAP_MS) return false
        return betweenToday(context) < PER_DAY
    }

    /** Fetches one ahead on a screen that ends in a pause; a loaded one keeps for under an hour. */
    fun loadBetween(activity: Activity) {
        if (!BETWEEN || removed(activity) || activity.isFinishing || activity.isDestroyed) return
        if (between != null && android.os.SystemClock.elapsedRealtime() - betweenAt < GIFT_KEEP_MS) return
        between = null
        if (betweenLoading || betweenToday(activity) >= PER_DAY) return
        if (!UserMessagingPlatform.getConsentInformation(activity).canRequestAds()) return
        betweenLoading = true
        whenAdsReady(activity) {
            val context: Context = if (activity.isDestroyed) activity.applicationContext else activity
            InterstitialAd.load(context, BuildConfig.BETWEEN_UNIT, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    betweenLoading = false
                    between = ad
                    betweenAt = android.os.SystemClock.elapsedRealtime()
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    betweenLoading = false
                }
            })
        }
    }

    /**
     * At a pause: plays the waiting ad if one may show now, and [then] runs
     * once it is closed; with none, [then] runs at once. Either way [then]
     * runs exactly once. True when an ad is showing.
     */
    fun between(activity: Activity, where: String, then: () -> Unit): Boolean {
        val ad = between
        if (ad == null || activity.isFinishing || activity.isDestroyed || !betweenAllowed(activity) ||
            android.os.SystemClock.elapsedRealtime() - betweenAt >= GIFT_KEEP_MS
        ) {
            then()
            return false
        }
        between = null
        val app = activity.applicationContext
        var done = false
        val after = {
            if (!done) {
                done = true
                then()
            }
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                val p = prefs(app)
                val today = System.currentTimeMillis() / 86_400_000L
                p.edit().putLong(KEY_BETWEEN_LAST, System.currentTimeMillis()).putLong(KEY_BETWEEN_DAY, today)
                    .putInt(KEY_BETWEEN_COUNT, betweenToday(app) + 1).apply()
                Stats.event(app, "app_between", mapOf("where" to where))
            }

            override fun onAdDismissedFullScreenContent() {
                after()
                // The second and the fifth of a day: who never sees them.
                if (betweenToday(app) == 2 || betweenToday(app) == 5) Toast.makeText(app, R.string.ad_free_line, Toast.LENGTH_LONG).show()
                if (!activity.isFinishing && !activity.isDestroyed) loadBetween(activity)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                videoEnd(app, "between", "show_${error.code}")
                after()
            }
        }
        ad.show(activity)
        return true
    }

    private fun hideBanner() {
        banner?.destroy()
        banner = null
        bannerLoaded = false
        slot?.removeAllViews()
        slot?.visibility = View.GONE
        dropCard()
    }

    // ------------------------------------------------------------ billing

    private val purchases = PurchasesUpdatedListener { result, bought ->
        main.post {
            buyingSince = 0L
            val app = screen?.get()?.applicationContext ?: appContext ?: return@post
            when (result.responseCode) {
                BillingResponseCode.OK -> {
                    val paid = bought?.any { it.purchaseState == Purchase.PurchaseState.PURCHASED } == true
                    outcome(app, if (paid) "bought" else "pending")
                    bought?.forEach { handle(app, it, announce = true) }
                }
                BillingResponseCode.ITEM_ALREADY_OWNED -> checkOwned(app) { owned -> if (owned == true) say(R.string.ads_restored) }
                BillingResponseCode.USER_CANCELED -> {
                    closedAt = android.os.SystemClock.elapsedRealtime()
                    // Home brings the offer back tomorrow, once (2.7.1): 4 of 6 buyers had closed the sheet before.
                    prefs(app).edit().putLong(KEY_CLOSED_DAY, java.time.LocalDate.now().toEpochDay()).apply()
                    outcome(app, "closed")
                }
                else -> {
                    outcome(app, "error_${result.responseCode}")
                    say(reason(result.responseCode))
                }
            }
        }
    }

    /**
     * How a tap on Buy ended (1.52), as an anonymous count: bought, closed at
     * the price, or refused by Play, which need three different fixes.
     */
    private fun outcome(app: Context, result: String) = Stats.event(app, "app_buy_result", mapOf("result" to result))

    /**
     * What to tell them (2.7.1): "try again in a moment" sent a player in
     * Brazil round in circles, whose Play Store was too old to sell anything.
     */
    private fun reason(code: Int?): Int = when (code) {
        BillingResponseCode.FEATURE_NOT_SUPPORTED -> R.string.ads_play_old
        BillingResponseCode.BILLING_UNAVAILABLE -> R.string.ads_no_pay
        else -> R.string.ads_unavailable
    }

    /** Google's sheet was closed without buying on a day before today: true once, for Home. */
    fun closedBefore(context: Context): Boolean {
        val day = prefs(context).getLong(KEY_CLOSED_DAY, 0L)
        if (day == 0L || java.time.LocalDate.now().toEpochDay() <= day) return false
        prefs(context).edit().remove(KEY_CLOSED_DAY).apply()
        return !removed(context)
    }

    private fun connect(app: Context, then: () -> Unit, failed: () -> Unit = {}) {
        val client = billing ?: BillingClient.newBuilder(app)
            .setListener(purchases)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
            .also { billing = it }
        if (client.isReady) {
            then()
            return
        }
        waiting += then to failed
        if (connecting) return
        connecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                main.post {
                    connecting = false
                    val ok = result.responseCode == BillingResponseCode.OK
                    lastAnswer = result.responseCode
                    val calls = waiting.toList()
                    waiting.clear()
                    for ((done, fail) in calls) if (ok) done() else fail()
                }
            }

            override fun onBillingServiceDisconnected() {
                // Dropped before it ever answered: whoever waits hears so (2.6; a tap on Buy was left with nothing).
                main.post {
                    connecting = false
                    val calls = waiting.toList()
                    waiting.clear()
                    for ((_, fail) in calls) fail()
                }
            }
        })
    }

    private fun loadProduct(then: (() -> Unit)?) {
        val client = billing ?: return
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        client.queryProductDetailsAsync(params) { result, found ->
            main.post {
                lastAnswer = result.responseCode
                if (result.responseCode == BillingResponseCode.OK) {
                    product = found.productDetailsList.firstOrNull { it.productId == PRODUCT }
                    changed?.invoke()
                }
                then?.invoke()
            }
        }
    }

    /**
     * Asks Play what this Google account owns. [done] gets true or false, or
     * null when Play did not answer (nothing changes then).
     */
    private fun checkOwned(app: Context, done: ((Boolean?) -> Unit)? = null) {
        // The test build's pretend purchase is not on Play; asking Play would undo it.
        if (BuildConfig.BUILD_TYPE == "qa") {
            done?.invoke(removed(app))
            return
        }
        val client = billing
        if (client == null || !client.isReady) {
            done?.invoke(null)
            return
        }
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
        ) { result, list ->
            main.post {
                if (result.responseCode != BillingResponseCode.OK) {
                    done?.invoke(null)
                    return@post
                }
                val mine = list.filter { PRODUCT in it.products }
                mine.forEach { handle(app, it, announce = false) }
                val owned = mine.any { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                // Refunded, or a different Google account on this phone: the ads come back next visit.
                if (!owned && removed(app)) setRemoved(app, false)
                done?.invoke(owned)
            }
        }
    }

    private fun handle(app: Context, purchase: Purchase, announce: Boolean) {
        if (PRODUCT !in purchase.products) return
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> {
                val fresh = !removed(app)
                if (token(app) != purchase.purchaseToken) prefs(app).edit().putString(KEY_TOKEN, purchase.purchaseToken).apply()
                setRemoved(app, true)
                // The ring is part of what was bought: worn straight away unless another is on.
                if (fresh && BubbleLook.ring(app) == null) BubbleLook.setRing(app, Rings.SUPPORTER.id)
                if (!purchase.isAcknowledged) {
                    billing?.acknowledgePurchase(
                        AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build(),
                    ) { }
                }
                if (announce || fresh) say(R.string.ads_removed_sub)
            }
            Purchase.PurchaseState.PENDING -> if (announce) say(R.string.ads_pending)
            else -> Unit
        }
    }

    private fun setRemoved(app: Context, value: Boolean) {
        if (removed(app) == value) return
        prefs(app).edit().putBoolean(KEY_REMOVED, value).apply()
        if (value) hideBanner()
        // 1.47: the badge friends see goes up or down with the purchase; a refund puts the classic icon back.
        Thread { runCatching { Supporter.sync(app) } }.start()
        if (!value) runCatching { AppIcons.check(app) }
        changed?.invoke()
    }

    /** "Remove ads forever": Play's own purchase sheet. */
    fun buy(activity: Activity) {
        screen = WeakReference(activity)
        /*
         * The test build cannot reach Play's purchase sheet (its package is not
         * on Play), so it pretends: everything a supporter gets switches on, and
         * Restore purchase switches it off again.
         */
        if (BuildConfig.BUILD_TYPE == "qa") {
            val app = activity.applicationContext
            prefs(app).edit().putString(KEY_TOKEN, "qa-test-" + Account.tag(app).ifEmpty { "none" }).apply()
            setRemoved(app, true)
            if (BubbleLook.ring(app) == null) BubbleLook.setRing(app, Rings.SUPPORTER.id)
            Toast.makeText(activity, "Test build: pretend purchase. Restore purchase undoes it.", Toast.LENGTH_LONG).show()
            return
        }
        val app = activity.applicationContext
        appContext = app
        // Taps while Play's sheet is on its way are dropped; 10 seconds at most,
        // in case Play never answers.
        val now = SystemClock.elapsedRealtime()
        if (buyingSince != 0L && now - buyingSince < 10_000) return
        buyingSince = now
        openSheet(activity, app, again = true)
    }

    /**
     * Play's sheet. Play often answers a moment later when it did not the first
     * time (2.6; 9 phones tapped Buy, got an error and never came back), so
     * one more try before the player hears about it.
     */
    private fun openSheet(activity: Activity, app: Context, again: Boolean) {
        fun failed(result: String) {
            if (again && !activity.isFinishing && !activity.isDestroyed) {
                main.postDelayed({ openSheet(activity, app, again = false) }, BUY_AGAIN_MS)
                return
            }
            buyingSince = 0L
            Stats.event(app, "app_buy_result", mapOf("result" to result, "code" to lastAnswer))
            say(reason(lastAnswer))
        }
        connect(app, then = {
            val launch = launch@{
                val details = product ?: run {
                    return@launch failed("no_product")
                }
                if (activity.isFinishing || activity.isDestroyed) {
                    buyingSince = 0L
                    return@launch
                }
                val params = BillingFlowParams.newBuilder()
                    .setProductDetailsParamsList(
                        listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).build()),
                    )
                    .build()
                val result = billing?.launchBillingFlow(activity, params)
                if (result?.responseCode != BillingResponseCode.OK) buyingSince = 0L
                when (result?.responseCode) {
                    BillingResponseCode.OK -> Unit
                    BillingResponseCode.ITEM_ALREADY_OWNED -> checkOwned(app) { owned -> if (owned == true) say(R.string.ads_restored) }
                    else -> {
                        outcome(app, "error_${result?.responseCode}")
                        say(reason(result?.responseCode))
                    }
                }
            }
            if (product != null) launch() else loadProduct(launch)
        }, failed = { failed("no_billing") })
    }

    /**
     * The Supporter page is in front again (Play's sheet closed): asks Play what
     * this account owns, so a purchase whose answer went astray unlocks there
     * and then and is confirmed to Play (2.5; before, only the app screen's
     * next start did). Also fetches the price when that page was opened from
     * the bubble, with no app screen behind it.
     */
    fun recheck(context: Context) {
        if (BuildConfig.BUILD_TYPE == "qa") return
        val app = context.applicationContext
        appContext = app
        connect(app, then = {
            checkOwned(app)
            if (product == null) loadProduct(null)
        })
    }

    /** "Restore purchase": the same check every visit makes, with an answer. */
    fun restore(activity: Activity) {
        screen = WeakReference(activity)
        if (BuildConfig.BUILD_TYPE == "qa") {
            setRemoved(activity.applicationContext, false)
            Toast.makeText(activity, "Test build: pretend purchase undone. Ads come back on the next start.", Toast.LENGTH_LONG).show()
            return
        }
        val app = activity.applicationContext
        connect(app, then = {
            checkOwned(app) { owned ->
                say(
                    when (owned) {
                        true -> R.string.ads_restored
                        false -> R.string.ads_restore_none
                        null -> R.string.ads_unavailable
                    },
                )
            }
        }, failed = { say(R.string.ads_unavailable) })
    }

    /** A short message in the app's language (the screen's context carries it). */
    private fun say(text: Int) {
        val context = screen?.get()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return
        Toast.makeText(context, context.getString(text), Toast.LENGTH_LONG).show()
    }
}
