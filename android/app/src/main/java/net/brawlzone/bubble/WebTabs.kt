package net.brawlzone.bubble

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import java.io.ByteArrayInputStream

/**
 * Profile and Builds (1.47): two tabs that are brawlzone.net pages.
 *
 * Owner, 2026-12-02: "include a tab called profile where you display all the
 * info we have on the profile page in brawlzone.net, so people who have the
 * app don't require the site version, and even add the best builds for each
 * brawler there".
 *
 * The app screen is otherwise native, and on purpose (see HomeActivity). These
 * two are not, because what they show already exists on the site and keeps
 * growing there: the profile has a dozen sections and five tabs, and a native
 * copy would fall behind with every site release while this one cannot. Each
 * loads a page made for it, without the site's header and footer:
 *
 *  - Profile: `/player/<tag>/app` (in the app's language when the site has it).
 *  - Builds: `/bubble/panel/builds`, the bubble panel's Builds view on its own,
 *    in the panel's theme, with the account seeded as the panel's is.
 *
 * What makes them app tabs rather than a browser:
 *  - A link to another player's profile stays in the tab; every other link
 *    opens in the browser, so the site is never browsed inside the app.
 *    Next.js changes page without a page load, which a WebViewClient never
 *    sees, so a click handler in the page asks this class first.
 *  - Google's ad hosts are refused, so no web ad can ever show inside the
 *    app (Play's policy, AdSense's terms, and our own Play listing).
 *  - Back goes back inside the tab first; pull to refresh reloads the
 *    profile; tapping the open tab's button scrolls to the top.
 *  - The WebView is made on first open, never at startup.
 */
internal class WebTabs(private val activity: MainActivity) {

    private class Page(val index: Int, val frame: FrameLayout, val spinner: View, val retry: View) {
        var web: WebView? = null
        /** The address loaded, without its hash. */
        var url: String? = null
        var loadedAt = 0L
        var failed = false
        var onLoaded: (() -> Unit)? = null
    }

    private val pages: Map<Int, Page> = mapOf(
        Tabs.PROFILE to Page(
            Tabs.PROFILE,
            activity.findViewById(R.id.page_profile),
            activity.findViewById(R.id.profile_spinner),
            activity.findViewById(R.id.profile_retry),
        ),
        Tabs.BUILDS to Page(
            Tabs.BUILDS,
            activity.findViewById(R.id.page_builds),
            activity.findViewById(R.id.builds_spinner),
            activity.findViewById(R.id.builds_retry),
        ),
        // 2026-12-02: the daily challenge (Daily), opened from its Home card.
        Tabs.DAILY to Page(
            Tabs.DAILY,
            activity.findViewById(R.id.page_daily),
            activity.findViewById(R.id.daily_spinner),
            activity.findViewById(R.id.daily_retry),
        ),
        // 1.49: the giveaway (Giveaway), opened from its Home card.
        Tabs.GIVEAWAY to Page(
            Tabs.GIVEAWAY,
            activity.findViewById(R.id.page_giveaway),
            activity.findViewById(R.id.giveaway_spinner),
            activity.findViewById(R.id.giveaway_retry),
        ),
    )

    init {
        for (page in pages.values) page.retry.setOnClickListener { load(page, force = true) }
        activity.findViewById<View>(R.id.profile_empty_cta).setOnClickListener {
            activity.findViewById<View>(R.id.setup_cta).performClick()
        }
        // Registered before the Settings menu's, so that one asks first and
        // hands over when it has nothing to close.
        activity.onBackPressedDispatcher.addCallback(
            activity,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val web = pages[activity.tab]?.web
                    if (web != null && web.visibility == View.VISIBLE && web.canGoBack()) {
                        web.goBack()
                        return
                    }
                    isEnabled = false
                    activity.onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            },
        )
    }

    fun isWeb(index: Int): Boolean = index in pages

    /** The tab came into view: loads it the first time, or when what it should show changed. */
    fun shown(index: Int) {
        val page = pages[index] ?: return
        load(page, force = false)
        if (index == Tabs.BUILDS) {
            // The theme can change in Settings; the page swaps it without a reload.
            val id = org.json.JSONObject.quote(BubbleLook.theme(activity).id)
            page.web?.evaluateJavascript("window.__bzTheme && window.__bzTheme($id);", null)
        }
    }

    /**
     * The open tab's button tapped again: back to the top of the page. On a
     * friend's profile (1.48), back to the player's own.
     */
    fun toTop(index: Int) {
        val page = pages[index] ?: return
        val web = page.web ?: return
        val own = page.url
        if (index == Tabs.PROFILE && own != null && web.url?.substringBefore('#') != own) {
            page.spinner.visibility = View.VISIBLE
            web.loadUrl(own)
            return
        }
        web.evaluateJavascript("window.scrollTo({top: 0, behavior: 'smooth'});", null)
    }

    /**
     * A friend's profile in the Profile tab (1.48, the friend's card in
     * Squad). Loaded over the player's own, so Back returns to it; when the
     * own profile has not loaded yet, it goes first.
     */
    fun openProfile(tag: String) {
        val page = pages.getValue(Tabs.PROFILE)
        val friend = profileUrl(sitePrefix(), tag)
        val ready = page.web != null && page.url != null && !page.failed
        if (!ready) {
            page.onLoaded = {
                val web = page.web
                if (web != null && !page.failed) {
                    page.spinner.visibility = View.VISIBLE
                    web.loadUrl(friend)
                }
            }
        }
        activity.selectTab(Tabs.PROFILE)
        if (ready) {
            page.spinner.visibility = View.VISIBLE
            page.web?.loadUrl(friend)
        }
    }

    /** One brawler's build in the Builds tab (2.5, a face on Home). */
    fun openBuild(id: Int) {
        val page = pages.getValue(Tabs.BUILDS)
        // The page sets the handler once it runs, so ask for a few seconds.
        val js = "(function(n){var i=setInterval(function(){if(window.__bzOpenBuild){window.__bzOpenBuild($id);clearInterval(i)}else if(--n<0)clearInterval(i)},150)})(40);"
        val ready = page.web != null && page.url != null && !page.failed
        if (!ready) page.onLoaded = { if (!page.failed) page.web?.evaluateJavascript(js, null) }
        activity.selectTab(Tabs.BUILDS)
        if (ready) page.web?.evaluateJavascript(js, null)
    }

    /**
     * Whether pull to refresh should leave the gesture to the page. Builds
     * never refreshes that way: its brawler sheet scrolls inside the page,
     * where a pull down would otherwise reload it under the reader's thumb.
     */
    fun canScrollUp(index: Int): Boolean {
        // A pull mid-puzzle reloaded the page and lost the guess being typed
        // (2026-12-14): the daily challenge renews itself on a new day instead.
        if (index == Tabs.BUILDS || index == Tabs.DAILY) return true
        val web = pages[index]?.web ?: return false
        return web.visibility == View.VISIBLE && (web.canScrollVertically(-1) || web.scrollY > 0)
    }

    /** Pull to refresh on the profile: the page again, [done] once it is in. */
    fun reload(index: Int, done: () -> Unit) {
        val page = pages[index]
        if (page == null) {
            done()
            return
        }
        page.onLoaded = done
        load(page, force = true)
        if (page.web == null || page.url == null) {
            page.onLoaded = null
            done()
        }
    }

    fun destroy() {
        for (page in pages.values) {
            page.web?.destroy()
            page.web = null
        }
    }

    // ------------------------------------------------------------------ pages

    private fun urlFor(page: Page): String? = when (page.index) {
        Tabs.PROFILE -> {
            val tag = Account.tag(activity)
            if (tag.isEmpty()) null else profileUrl(sitePrefix(), tag)
        }
        Tabs.DAILY -> BuildConfig.PANEL_ORIGIN + sitePrefix() + "/daily-challenge/app?app=bubble"
        Tabs.GIVEAWAY -> BuildConfig.PANEL_ORIGIN + sitePrefix() + "/giveaway/app?app=bubble"
        else -> BuildConfig.PANEL_ORIGIN + "/bubble/panel/builds?app=bubble#th=" + BubbleLook.theme(activity).id
    }

    private fun profileUrl(prefix: String, tag: String): String =
        BuildConfig.PANEL_ORIGIN + prefix + "/player/" + Uri.encode(tag.removePrefix("#")) + "/app?app=bubble"

    /** The site's language prefix for the app's language, or "" for English and the rest. */
    private fun sitePrefix(): String {
        val base = AppLang.current(activity).lowercase().substringBefore('-')
        return if (base in SITE_LANGS) "/$base" else ""
    }

    private fun load(page: Page, force: Boolean) {
        val url = urlFor(page)
        if (page.index == Tabs.PROFILE) {
            activity.findViewById<View>(R.id.profile_empty).visibility = if (url == null) View.VISIBLE else View.GONE
        }
        if (url == null) {
            page.web?.visibility = View.GONE
            page.spinner.visibility = View.GONE
            page.retry.visibility = View.GONE
            page.url = null
            return
        }
        val bare = url.substringBefore('#')
        val web = page.web ?: create(page)
        // 2026-12-09 (owner: "daily challenge is kinda buggy"): a puzzle page
        // loaded before midnight UTC is yesterday's, however fresh it is.
        val newDay = page.index == Tabs.DAILY && page.loadedAt > 0 &&
            java.time.Instant.ofEpochMilli(page.loadedAt).atZone(java.time.ZoneOffset.UTC).toLocalDate() != java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val stale = System.currentTimeMillis() - page.loadedAt > STALE_MS || newDay
        if (!force && bare == page.url && !page.failed && !stale) return
        val first = page.url != bare
        page.url = bare
        page.failed = false
        page.retry.visibility = View.GONE
        web.visibility = View.VISIBLE
        // A new page shows a spinner; the same page again stays on screen while it reloads.
        if (first) page.spinner.visibility = View.VISIBLE
        web.loadUrl(url)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(page: Page): WebView {
        val web = WebView(activity).apply {
            setBackgroundColor(activity.getColor(R.color.background))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    view?.evaluateJavascript(Account.bootstrapScript(activity), null)
                    Skins.script(activity).takeIf { it.isNotEmpty() }?.let { view?.evaluateJavascript(it, null) }
                    view?.evaluateJavascript(CLICKS, null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    page.spinner.visibility = View.GONE
                    view?.evaluateJavascript(CLICKS, null)
                    Skins.script(activity).takeIf { it.isNotEmpty() }?.let { view?.evaluateJavascript(it, null) }
                    if (!page.failed) page.loadedAt = System.currentTimeMillis()
                    page.onLoaded?.invoke()
                    page.onLoaded = null
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (!request.isForMainFrame) return
                    page.failed = true
                    page.spinner.visibility = View.GONE
                    page.retry.visibility = View.VISIBLE
                    view.visibility = View.GONE
                    page.onLoaded?.invoke()
                    page.onLoaded = null
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val host = request.url.host ?: return null
                    if (AD_HOSTS.none { host == it || host.endsWith(".$it") }) return null
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    return route(view, request.url)
                }
            }
            setDownloadListener { url, _, _, _, _ -> openExternally(Uri.parse(url)) }
            addJavascriptInterface(Bridge(this), "BrawlZoneTab")
        }
        page.frame.addView(web, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        page.web = web
        return web
    }

    /**
     * Where a link goes. True when this class handled it (another player's
     * profile, loaded in the tab; anything else, in the browser); false lets
     * the page follow it (the app's own pages).
     */
    private fun route(view: WebView, url: Uri): Boolean {
        if (url.host == Uri.parse(BuildConfig.PANEL_ORIGIN).host) {
            val path = url.path ?: "/"
            if (APP_PATH.matches(path)) return false
            PROFILE_PATH.matchEntire(path)?.let { m ->
                view.loadUrl(profileUrl(m.groupValues[1], Uri.decode(m.groupValues[2])))
                return true
            }
        }
        openExternally(url)
        return true
    }

    private fun openExternally(uri: Uri) {
        if (uri.scheme != "https" && uri.scheme != "http") return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    /** What the pages call: the click handler (see [CLICKS]), and the daily challenge's board. */
    private inner class Bridge(private val web: WebView) {
        @JavascriptInterface
        fun open(href: String) {
            val uri = runCatching { Uri.parse(href) }.getOrNull() ?: return
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) route(web, uri)
            }
        }

        /**
         * 1.53: the phone's share sheet for the daily challenge's score and the
         * giveaway's link (lib/app-share on the site): a WebView has no
         * navigator.share, and its clipboard API refuses.
         */
        @JavascriptInterface
        fun share(text: String) {
            if (text.isBlank() || text.length > 2000) return
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                runCatching {
                    activity.startActivity(
                        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null),
                    )
                }
            }
        }

        /** 2026-12-02: a finished daily puzzle (components/challenge/daily-hub), for the streak and the squad feed. */
        @JavascriptInterface
        fun solved(mode: String, solved: Boolean, guesses: Int, day: String) {
            val app = activity.applicationContext
            if (!Daily.record(app, day, mode, solved, guesses)) return
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) activity.paintHomeTiles()
            }
        }
    }

    private companion object {
        /** Reloaded on opening the tab when older than this. */
        const val STALE_MS = 30 * 60 * 1000L

        val SITE_LANGS = setOf("es", "pt", "tr", "de", "ru", "fr")

        /** The app's own pages: the profile's app view and the panel's pages. */
        val APP_PATH = Regex("^(/(es|pt|tr|de|ru|fr))?/(player/[^/]+/app|bubble/panel|daily-challenge/app|giveaway/app)(/.*)?$")

        /** A site profile, which opens as the app's profile instead. */
        val PROFILE_PATH = Regex("^((?:/(?:es|pt|tr|de|ru|fr))?)/player/([^/]+)/?$")

        /** Google's ad and ad-measurement hosts: never fetched inside the app. */
        val AD_HOSTS = listOf(
            "googlesyndication.com",
            "doubleclick.net",
            "googleadservices.com",
            "adtrafficquality.google",
            "fundingchoicesmessages.google.com",
        )

        /**
         * Catches a link before Next.js turns it into an in-page navigation.
         * Same-page links (the profile's tabs live in the hash) and the app's
         * own pages are left alone; everything else goes to [Bridge.open].
         */
        val CLICKS = """
            (function () {
              if (window.__bzTabClicks) return;
              window.__bzTabClicks = true;
              document.addEventListener('click', function (e) {
                var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
                if (!a || !window.BrawlZoneTab) return;
                var u;
                try { u = new URL(a.getAttribute('href'), location.href); } catch (err) { return; }
                if (u.protocol !== 'https:' && u.protocol !== 'http:') return;
                if (u.origin === location.origin) {
                  if (u.pathname === location.pathname) return;
                  if (/^(\/(es|pt|tr|de|ru|fr))?\/(player\/[^/]+\/app|bubble\/panel|daily-challenge\/app|giveaway\/app)(\/|$)/.test(u.pathname)) return;
                }
                e.preventDefault();
                e.stopPropagation();
                window.BrawlZoneTab.open(u.href);
              }, true);
            })();
        """.trimIndent()
    }
}
