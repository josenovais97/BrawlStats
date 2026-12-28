package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat.Type

/**
 * First-run setup (1.40): allow the bubble, add a tag, open Brawl Stars.
 *
 * Before this the first screen was the whole settings page, and most installs
 * never got the bubble on screen (Play: 34 installs, 8 first opens). Three
 * steps in order, each one button, with the next step lit. Any step can be done
 * out of order, the tag can be skipped, and the whole thing can be skipped.
 */
class OnboardingActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    private var tagSkipped = false
    private var tagSaved = false
    /** A finished tag step opened again by its title (2.5). */
    private var tagOpen = false
    /** The step lit last, so the page moves only when one is done. */
    private var shownStep = 0
    private lateinit var tagField: EditText
    private lateinit var tagStatus: TextView
    private lateinit var nameSearch: NameSearch
    private lateinit var clip: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)
        GameType.apply(this, findViewById(R.id.onb_root))
        fitSystemBars()
        // 1.43: the setup funnel, anonymously (Stats): seen, each step, done or skipped.
        Stats.firstOpen(this)
        Stats.once(this, "app_onb_view")

        tagField = findViewById(R.id.onb_tag)
        tagStatus = findViewById(R.id.onb_tag_status)
        clip = findViewById(R.id.onb_clip)
        listOf(R.id.onb_img1, R.id.onb_img3).forEach { findViewById<View>(it).clipToOutline = true }

        tagSaved = Account.tag(this).isNotEmpty()
        if (tagSaved) tagField.setText("#" + Account.tag(this))

        /*
         * Find by name here too (1.41; the main screen has had it since 1.40):
         * most players know their name, not their tag. Typing a name lists
         * matching players; tapping one saves its tag straight away.
         */
        nameSearch = NameSearch(
            this,
            findViewById(R.id.onb_tag_matches),
            onPick = { picked, _ ->
                tagField.setText("#$picked")
                tagField.setSelection(tagField.text.length)
                saveTag(picked)
            },
            onState = { state ->
                val text = when (state) {
                    NameSearch.State.SEARCHING -> R.string.name_searching
                    NameSearch.State.FOUND -> R.string.name_pick
                    NameSearch.State.NONE -> R.string.name_none
                    NameSearch.State.IDLE -> null
                }
                if (text != null) {
                    tagStatus.visibility = View.VISIBLE
                    tagStatus.setTextColor(getColor(R.color.muted))
                    tagStatus.setText(text)
                }
            },
        )
        tagField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val raw = s?.toString().orEmpty()
                // A tag (or something typed as one) is saved with the button;
                // anything else is a name to look up.
                if (raw.trim().startsWith("#") || Account.isValid(raw)) nameSearch.clear() else nameSearch.query(raw)
            }
        })

        findViewById<Button>(R.id.onb_allow).setOnClickListener {
            Stats.once(this, "app_onb_allow_tap")
            // Overlay toggles are disabled while anything draws over the screen.
            stopService(Intent(this, BubbleService::class.java))
            OverlayAsk.open(this)
        }
        // 2.6: what to tap on Android's page, right above the button that opens it.
        findViewById<android.widget.LinearLayout>(R.id.onb_step1).apply {
            val row = OverlayAsk.row(this@OnboardingActivity)
            addView(
                row,
                indexOfChild(findViewById(R.id.onb_allow)),
                android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.px(this@OnboardingActivity, 12) },
            )
            GameType.apply(this@OnboardingActivity, row)
        }
        findViewById<Button>(R.id.onb_save_tag).setOnClickListener { saveTag(tagField.text.toString()) }
        findViewById<Button>(R.id.onb_skip_tag).setOnClickListener {
            Stats.once(this, "app_onb_tag_skip")
            tagSkipped = true
            tagOpen = false
            paint()
        }
        clip.setOnClickListener {
            val tag = clip.tag as? String ?: return@setOnClickListener
            tagField.setText("#$tag")
            saveTag(tag)
        }
        findViewById<Button>(R.id.onb_play).setOnClickListener {
            if (!overlayGranted()) {
                findViewById<ScrollView>(R.id.onb_scroll).smoothScrollTo(0, findViewById<View>(R.id.onb_step1).top)
                findViewById<View>(R.id.onb_step1).animate().scaleX(1.03f).scaleY(1.03f).setDuration(120)
                    .withEndAction { findViewById<View>(R.id.onb_step1).animate().scaleX(1f).scaleY(1f).setDuration(120).start() }
                    .start()
                return@setOnClickListener
            }
            Onboarding.markDone(this)
            Stats.once(this, "app_onb_done", mapOf("tag" to Account.tag(this).isNotEmpty()))
            Shortcuts.startBubble(this, null)
            Shortcuts.openGame(this)
            finish()
        }
        findViewById<TextView>(R.id.onb_skip_all).setOnClickListener {
            Stats.once(this, "app_onb_skip_all")
            Onboarding.markDone(this)
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
        AlertJob.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        if (overlayGranted()) Stats.once(this, "app_onb_overlay")
        paint()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android lets an app read the clipboard only while it has focus.
        if (!hasFocus || tagSaved || tagSkipped || tagField.text.isNotBlank()) return
        val found = ClipTag.find(this) ?: return
        clip.tag = found
        clip.text = getString(R.string.onb_paste, "#$found")
        clip.visibility = View.VISIBLE
    }

    private fun saveTag(raw: String) {
        if (!Account.isValid(raw)) {
            tagStatus.visibility = View.VISIBLE
            tagStatus.setTextColor(getColor(R.color.muted))
            // Not a tag: a name, unless it was typed as one.
            if (raw.trim().startsWith("#") || raw.trim().length < 2) {
                tagStatus.text = getString(R.string.tag_invalid)
            } else {
                tagStatus.text = getString(R.string.name_searching)
                nameSearch.query(raw)
            }
            return
        }
        nameSearch.clear()
        val tag = Account.normalise(raw)
        tagStatus.visibility = View.VISIBLE
        tagStatus.setTextColor(getColor(R.color.muted))
        tagStatus.text = getString(R.string.tag_checking)
        AccountLookup.lookupStatus(tag) { result, unavailable ->
            if (result == null && unavailable) {
                // The tag looks right and could not be checked: keep it (1.41).
                Account.save(this, tag, Account.filter(this), Account.hide(this))
                tagStatus.text = getString(R.string.tag_unavailable)
                clip.visibility = View.GONE
                tagSaved = true
                tagOpen = false
                paint()
                return@lookupStatus
            }
            if (result == null) {
                tagStatus.text = getString(R.string.tag_not_found)
                return@lookupStatus
            }
            Account.save(this, tag, Account.filter(this), Account.hide(this))
            Account.rememberAccount(this, tag, result.name)
            if (result.iconUrl.isNotEmpty()) AccountLookup.icon(result.iconUrl) { bmp -> bmp?.let { Account.saveIcon(this, it) } }
            tagStatus.setTextColor(getColor(R.color.victory))
            tagStatus.text = "✓ " + result.name
            clip.visibility = View.GONE
            tagSaved = true
            tagOpen = false
            paint()
            cardReady(tag)
            stuckReady(tag)
        }
    }

    /** 2.5: what costs them matches, from the games the site already has: the reason to have put the tag in. */
    private fun stuckReady(tag: String) {
        val app = applicationContext
        Thread {
            runCatching { Battles.fetch(app) }
            val read = runCatching { Stuck.read(Battles.matches(Battles.of(app, tag).filter { it.ranked }), emptyMap()) }.getOrNull()
            val first = read?.problems?.firstOrNull() ?: return@Thread
            val meta = Battles.meta(app)
            runOnUiThread {
                if (isFinishing || isDestroyed || Account.tag(this) != tag) return@runOnUiThread
                val card = findViewById<android.widget.LinearLayout>(R.id.onb_card)
                val parent = card.parent as android.widget.LinearLayout
                parent.findViewWithTag<View>("stuck")?.let { parent.removeView(it) }
                val row = Ui.row(this, 12).apply {
                    this.tag = "stuck"
                    setBackgroundResource(R.drawable.chip)
                    val p = Ui.px(this@OnboardingActivity, 10)
                    setPadding(p, p, p, p)
                    isClickable = true
                    isFocusable = true
                    addView(StuckUi.picture(this@OnboardingActivity, meta, first, 52))
                    addView(
                        Ui.column(this@OnboardingActivity, 2).apply {
                            addView(Ui.text(this@OnboardingActivity, getString(R.string.stuck_title), 16f, Ui.GOLD, bold = true))
                            addView(Ui.text(this@OnboardingActivity, StuckUi.title(this@OnboardingActivity, meta, first), 13.5f, lines = 2))
                        },
                        android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(Ui.icon(this@OnboardingActivity, R.drawable.ic_next, 20))
                    setOnClickListener { StuckActivity.open(this@OnboardingActivity, "setup") }
                }
                parent.addView(
                    row, parent.indexOfChild(card) + 1,
                    android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.px(this@OnboardingActivity, 10) },
                )
                GameType.apply(this, row)
            }
        }.start()
    }

    /** 2.0: the new player's card, as soon as the site has made it: something to open in the first minute. */
    private fun cardReady(tag: String) {
        val app = applicationContext
        Thread {
            val card = runCatching { Rating.fetch(app, tag) }.getOrNull()?.takeIf { it.ready } ?: return@Thread
            runOnUiThread {
                if (isFinishing || isDestroyed || Account.tag(this) != tag) return@runOnUiThread
                val box = findViewById<android.widget.LinearLayout>(R.id.onb_card)
                box.removeAllViews()
                box.visibility = View.VISIBLE
                box.addView(
                    PlayerCardView(this, compact = true).apply {
                        show(this@OnboardingActivity, card, Rating.finish(this@OnboardingActivity, card))
                        faceUp = false
                    },
                    android.widget.LinearLayout.LayoutParams(Ui.px(this, 60), Ui.px(this, 88)),
                )
                box.addView(
                    Ui.text(this, getString(R.string.card_ready), 16f, Ui.GOLD, bold = true, lines = 3).apply { setPaddingRelative(Ui.px(this@OnboardingActivity, 14), 0, 0, 0) },
                    android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                box.setOnClickListener { PlayerCardActivity.open(this, tag, "setup") }
                GameType.apply(this, box)
                box.alpha = 0f
                box.animate().alpha(1f).setDuration(260).start()
            }
        }.start()
    }

    private fun overlayGranted() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    /** Badges turn green when done; the next step to do is fully lit, the rest dimmed. */
    private fun paint() {
        val one = overlayGranted()
        val two = tagSaved || tagSkipped
        badge(R.id.onb_badge1, "1", one)
        badge(R.id.onb_badge2, "2", tagSaved)
        badge(R.id.onb_badge3, "3", false)
        findViewById<Button>(R.id.onb_allow).visibility = if (one) View.GONE else View.VISIBLE
        // 2.5: a finished step is its title and tick, so the next button is on the screen without scrolling.
        fold(R.id.onb_step1, one, emptySet())
        fold(R.id.onb_step2, two && !tagOpen, setOf(R.id.onb_tag_status, R.id.onb_card))
        findViewById<android.widget.LinearLayout>(R.id.onb_step2).getChildAt(0).apply {
            setOnClickListener {
                if (!tagSaved && !tagSkipped) return@setOnClickListener
                tagOpen = !tagOpen
                paint()
            }
            isClickable = two
        }
        val current = when {
            !one -> R.id.onb_step1
            !two -> R.id.onb_step2
            else -> R.id.onb_step3
        }
        for (id in listOf(R.id.onb_step1, R.id.onb_step2, R.id.onb_step3)) {
            findViewById<View>(id).alpha = if (id == current || (id == R.id.onb_step2 && tagOpen)) 1f else 0.7f
        }
        // A step done (2.5): the next one comes to the reader; on a small phone its button was below the screen.
        if (shownStep != 0 && shownStep != current) {
            val scroll = findViewById<ScrollView>(R.id.onb_scroll)
            // After the page has settled: a finished step loses its button, and the new card may come in.
            scroll.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                val box = android.graphics.Rect()
                val step = findViewById<View>(current)
                step.getDrawingRect(box)
                scroll.offsetDescendantRectToMyCoords(step, box)
                scroll.smoothScrollTo(0, (box.bottom + Ui.px(this, 24) - scroll.height + scroll.paddingBottom).coerceIn(0, maxOf(0, box.top - Ui.px(this, 12))))
            }, 350)
        }
        shownStep = current
    }

    /** What a folded step hid, so opening it shows that again and nothing else. */
    private val folded = HashMap<Int, List<View>>()

    private fun fold(id: Int, on: Boolean, keep: Set<Int>) {
        val step = findViewById<android.widget.LinearLayout>(id)
        if (on) {
            val hide = (1 until step.childCount).map { step.getChildAt(it) }
                .filter { it.visibility == View.VISIBLE && it.id !in keep && it.tag != "stuck" }
            hide.forEach { it.visibility = View.GONE }
            folded[id] = folded[id].orEmpty() + hide
        } else {
            folded.remove(id)?.forEach { it.visibility = View.VISIBLE }
        }
    }

    private fun badge(id: Int, number: String, done: Boolean) {
        val view = findViewById<TextView>(id)
        view.setBackgroundResource(if (done) R.drawable.step_badge_done else R.drawable.step_badge)
        view.text = if (done) "✓" else number
    }

    private fun fitSystemBars() {
        val scroll = findViewById<ScrollView>(R.id.onb_scroll)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        scroll.clipToPadding = false
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(Type.systemBars() or Type.displayCutout())
            val ime = insets.getInsets(Type.ime()).bottom
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime))
            insets
        }
    }
}

/** Whether to show the setup screen. Installs that already allowed the bubble skip it. */
object Onboarding {
    private const val PREFS = "brawlzone-onboarding"
    private const val KEY_DONE = "done"

    fun needed(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DONE, false)) return false
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        return !granted
    }

    fun markDone(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply()
    }
}
