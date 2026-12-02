package net.brawlzone.bubble

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import net.brawlzone.bubble.Ui.grow
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date

/**
 * The Supporter wall (1.47, owner 2026-12-02): every Bubble Supporter whose
 * badge is up, newest first, names in gold (/api/bubble/supporters). Buyers
 * get seen, and everyone else sees that real players back the app. A tap
 * opens that player's brawlzone.net profile, which is gold too. Play build
 * only, from Settings and from the Supporter offer.
 */
internal fun MainActivity.openSupporterWall() {
    Stats.event(this, "app_supporter_wall")
    val list = Ui.column(this, 12)
    val pad = Ui.px(this, 22)
    list.setPadding(pad, Ui.px(this, 6), pad, pad)
    list.addView(Ui.skeleton(this, listOf(40, 40, 40)))
    val dialog = AlertDialog.Builder(this)
        .setTitle(R.string.wall_title)
        .setView(ScrollView(this).apply { addView(list) })
        .setPositiveButton(R.string.roast_close, null)
        .show()
    Thread {
        val reply = Http.get("${Http.SITE}/api/bubble/supporters")
        val json = reply.body?.takeIf { reply.code in 200..299 }?.let { runCatching { JSONObject(it) }.getOrNull() }
        runOnUiThread {
            if (isFinishing || !dialog.isShowing) return@runOnUiThread
            list.removeAllViews()
            if (json == null) {
                list.addView(Ui.text(this, getString(R.string.wall_error), 14f, Ui.MUTED))
                return@runOnUiThread
            }
            val people = json.optJSONArray("supporters")
            val count = json.optInt("count")
            val locale = AppLang.locale(AppLang.current(this))
            val month = SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMyyyy"), locale)
            list.addView(Ui.text(this, getString(R.string.wall_count, count), 13.5f, Ui.MUTED, bold = true))
            if (people == null || people.length() == 0) {
                list.addView(Ui.text(this, getString(R.string.wall_empty), 16f, Ui.GOLD, bold = true))
            }
            for (i in 0 until (people?.length() ?: 0)) {
                val o = people!!.optJSONObject(i) ?: continue
                val tag = o.optString("tag")
                val since = runCatching { month.format(Date.from(Instant.parse(o.optString("since")))) }.getOrNull()
                list.addView(
                    Ui.row(this, 12).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            runCatching {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${Http.SITE}/player/${tag.removePrefix("#")}")))
                            }
                        }
                        val icon = Ui.image(this@openSupporterWall, 40, 12)
                        addView(icon)
                        Ui.load(this@openSupporterWall, icon, o.optString("icon").takeIf { it.startsWith("https://") })
                        addView(
                            Ui.column(this@openSupporterWall).apply {
                                addView(Ui.text(this@openSupporterWall, Supporter.goldName(o.optString("name"), true), 15.5f, lines = 1))
                                if (since != null) {
                                    addView(Ui.text(this@openSupporterWall, getString(R.string.wall_since, since), 12f, Ui.MUTED, lines = 1))
                                }
                            }.grow(),
                        )
                        addView(Ui.text(this@openSupporterWall, "›", 20f, getColor(R.color.muted), bold = true))
                    },
                )
            }
            when {
                Ads.SOLD && !Supporter.active(this) -> list.addView(
                    Ui.button(this, "⭐ " + getString(R.string.wall_join)) {
                        dialog.dismiss()
                        supporterOffer("supporter_wall", R.string.wall_title, getString(R.string.wall_join_lead))
                    },
                )
                Supporter.active(this) && !Supporter.showBadge(this) ->
                    list.addView(Ui.text(this, getString(R.string.wall_hidden), 13f, Ui.MUTED))
            }
        }
    }.start()
}
