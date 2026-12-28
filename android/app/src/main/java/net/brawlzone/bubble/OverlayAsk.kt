package net.brawlzone.bubble

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import java.lang.ref.WeakReference

/**
 * Android's own page for "Display over other apps", and back by itself (2.6).
 * Since Android 11 that page is a list of every app on the phone, and nothing
 * on it leads back here once the switch is on.
 */
internal object OverlayAsk {
    private const val LOOK_MS = 250L
    private const val LOOKS = 12
    private var watching: AppOpsManager.OnOpChangedListener? = null
    private val handler = Handler(Looper.getMainLooper())

    /** Opens the page. Once allowed, [activity] comes back in front and [then] runs there. */
    fun open(activity: Activity, then: (() -> Unit)? = null) {
        val app = activity.applicationContext
        val ops = app.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
        stop(ops)
        val who = WeakReference(activity)
        val listener = AppOpsManager.OnOpChangedListener { _, name -> if (name == app.packageName) handler.post { look(app, ops, who, then, LOOKS) } }
        watching = listener
        runCatching { ops?.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, app.packageName, listener) }
        runCatching { activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${app.packageName}"))) }
            .onFailure { stop(ops) }
    }

    /** The answer can lag the switch by a moment on some phones. */
    private fun look(app: Context, ops: AppOpsManager?, who: WeakReference<Activity>, then: (() -> Unit)?, left: Int) {
        if (watching == null) return
        if (!Settings.canDrawOverlays(app)) {
            if (left > 0) handler.postDelayed({ look(app, ops, who, then, left - 1) }, LOOK_MS)
            return
        }
        stop(ops)
        val a = who.get()?.takeIf { !it.isFinishing && !it.isDestroyed } ?: return
        // Up from under Android's page, which closes; on a phone that refuses it, Back does the same as before.
        runCatching { a.startActivity(Intent(a, a.javaClass).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        if (then != null) handler.postDelayed({ if (!a.isFinishing && !a.isDestroyed) then() }, 700)
    }

    private fun stop(ops: AppOpsManager?) {
        watching?.let { l -> runCatching { ops?.stopWatchingMode(l) } }
        watching = null
    }

    /** The app's row as Android's list shows it, switched on. */
    fun row(a: Activity): View = Ui.row(a, 12).apply {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.chip)
        val p = Ui.px(a, 10)
        setPadding(p, p, p, p)
        addView(
            android.widget.ImageView(a).apply { setImageDrawable(a.applicationInfo.loadIcon(a.packageManager)) },
            LinearLayout.LayoutParams(Ui.px(a, 36), Ui.px(a, 36)),
        )
        addView(
            Ui.column(a, 1).apply {
                addView(Ui.text(a, a.applicationInfo.loadLabel(a.packageManager).toString(), 15f, bold = true, lines = 1))
                addView(Ui.text(a, a.getString(R.string.onb_step1_row), 13f, Ui.MUTED, lines = 2))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        addView(
            // A picture of a switch: the real one is on Android's page.
            android.widget.FrameLayout(a).apply {
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.px(a, 12).toFloat(); setColor(a.getColor(R.color.victory)) }
                addView(
                    View(a).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xFFFFFFFF.toInt()) } },
                    android.widget.FrameLayout.LayoutParams(Ui.px(a, 18), Ui.px(a, 18), Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = Ui.px(a, 3) },
                )
            },
            LinearLayout.LayoutParams(Ui.px(a, 42), Ui.px(a, 24)),
        )
    }
}
