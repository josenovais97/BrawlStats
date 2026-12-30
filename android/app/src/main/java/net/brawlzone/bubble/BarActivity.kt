package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

/** The stats bar's page (2.7, GameBar): on or off, with a recording, and which numbers it shows. */
class BarActivity : AppCompatActivity() {
    companion object {
        private const val FROM = "from"
        fun open(context: Context, from: String) = context.startActivity(Intent(context, BarActivity::class.java).putExtra(FROM, from))
    }

    private lateinit var page: Page

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Skins.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, getString(R.string.bar_title))
        GameBar.saw(this)
        if (savedInstanceState == null) Stats.event(this, "app_bar_page", mapOf("from" to (intent.getStringExtra(FROM) ?: "")))
    }

    override fun onResume() {
        super.onResume()
        numbers = null
        paint()
    }

    private fun paint() {
        val box = page.content
        box.removeAllViews()
        box.addView(
            Ui.card(this, 0).apply {
                setPadding(0, 0, 0, 0)
                addView(switchRow(R.drawable.fk_podium, getString(R.string.bar_title), getString(R.string.bar_body), GameBar.on(context)) { GameBar.setOn(context, it, "page") })
                if (DraftReader.allowed(context)) {
                    addView(Ui.line(context))
                    addView(switchRow(R.drawable.fk_eyes, getString(R.string.bar_recording), getString(R.string.bar_recording_body), GameBar.whenRecording(context)) { GameBar.setWhenRecording(context, it) })
                }
            }, gap(8),
        )
        val items = GameBar.items(this)
        box.addView(
            Ui.card(this, 10).apply {
                addView(Ui.text(context, getString(R.string.bar_pick), 15.5f, bold = true))
                addView(preview(items))
                addView(
                    Ui.strip(context, 8) {
                        for ((key, label) in listOf(GameBar.RANK to R.string.season_page_rank, GameBar.TODAY to R.string.day_today, GameBar.SEASON to R.string.squad_season, GameBar.KD to R.string.kd)) {
                            addView(Ui.chip(context, getString(label), key in items) {
                                GameBar.toggle(context, key)
                                paint()
                            })
                        }
                    },
                )
            }, gap(12),
        )
        box.addView(Ui.text(this, getString(R.string.bar_note), 13f, Ui.MUTED), gap(12))
        FeedView.gameType(this, box)
    }

    private var numbers: GameBar.Numbers? = null

    /** The bar as it will be over the game, with the player's own numbers where there are any. */
    private fun preview(items: Set<String>): View {
        val line = LinearLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun draw(n: GameBar.Numbers) = GameBar.Face(this, line, { getString(it) }, roomy = false).draw(n, null, items, n.elo)
        val known = numbers
        if (known != null) draw(known) else Thread {
            val sample = GameBar.sample(Me.last(applicationContext)?.rankNames ?: emptyList())
            val own = runCatching { GameBar.read(applicationContext) }.getOrNull()
            // What is not known yet (no game today) is shown with a stand-in, so every chip changes the picture.
            val n = if (own == null) sample else own.copy(
                elo = own.elo ?: sample.elo, badge = if (own.elo == null) sample.badge else own.badge, next = if (own.elo == null) sample.next else own.next,
                today = own.today ?: sample.today, season = own.season ?: sample.season, kd = own.kd ?: sample.kd,
                form = if (own.today == null) sample.form else own.form,
            )
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                numbers = n
                draw(n)
            }
        }.start()
        return android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(line, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Ui.px(this@BarActivity, GameBar.HEIGHT)))
        }
    }

    private fun gap(dp: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.px(this@BarActivity, dp) }
}
