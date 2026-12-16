package net.brawlzone.bubble

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.brawlzone.bubble.Ui.grow
import java.io.File

/** A page of its own (2.1): the bar with the way back, and a column that scrolls under it. */
internal class Page(private val activity: Activity, title: String, vararg actions: Triple<Int, String, () -> Unit>) {
    val content: LinearLayout = Ui.column(activity).apply {
        clipChildren = false
        clipToPadding = false
        setPadding(Ui.px(activity, 16), Ui.px(activity, 4), Ui.px(activity, 16), Ui.px(activity, 32))
    }
    val scroll = ScrollView(activity).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(content)
    }
    val root: FrameLayout

    init {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val column = Ui.column(activity)
        column.addView(
            Ui.row(activity, 6).apply {
                setPadding(Ui.px(activity, 8), Ui.px(activity, 4), Ui.px(activity, 8), Ui.px(activity, 4))
                addView(round(R.drawable.ic_back, activity.getString(R.string.back)) { activity.finish() })
                addView(Ui.text(activity, title, 20f, bold = true, lines = 1).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }.grow())
                for ((icon, label, onTap) in actions) addView(round(icon, label, onTap))
            },
        )
        column.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root = FrameLayout(activity).apply {
            setBackgroundResource(R.drawable.bg_screen)
            addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        activity.setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            column.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        FeedView.gameType(activity, root)
    }

    private fun round(icon: Int, label: String, onTap: () -> Unit): View = FrameLayout(activity).apply {
        layoutParams = LinearLayout.LayoutParams(Ui.px(activity, 48), Ui.px(activity, 48))
        contentDescription = label
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
        addView(Ui.icon(activity, icon, 26), FrameLayout.LayoutParams(Ui.px(activity, 26), Ui.px(activity, 26), Gravity.CENTER))
    }
}

/** Something on the screen as a picture to share (2.1): the app's colours round it and where to get it below. */
internal object ViewShot {
    fun share(activity: Activity, view: View, name: String, text: String) {
        if (view.width == 0 || view.height == 0) return
        val pad = Ui.px(activity, 20)
        val foot = Ui.px(activity, 44)
        val w = view.width + pad * 2
        val h = view.height + pad + foot
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), activity.getColor(R.color.screen_top), activity.getColor(R.color.background), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        canvas.save()
        canvas.translate(pad.toFloat(), pad.toFloat())
        view.draw(canvas)
        canvas.restore()
        paint.shader = null
        paint.color = Ui.GOLD
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = Ui.px(activity, 15).toFloat()
        paint.typeface = ResourcesCompat.getFont(activity, R.font.lilita_one) ?: Typeface.DEFAULT_BOLD
        canvas.drawText("brawlzone.net/bubble", w / 2f, h - foot * 0.38f, paint)
        val app = activity.applicationContext
        Thread {
            val file = runCatching {
                val dir = File(app.cacheDir, "share").apply { mkdirs() }
                File(dir, "$name.png").also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }.getOrNull()
            activity.runOnUiThread {
                if (file != null && !activity.isFinishing && !activity.isDestroyed) Share.sendFile(activity, file, name, text)
            }
        }.start()
    }
}
