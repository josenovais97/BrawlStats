package net.brawlzone.bubble

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.ImageView
import java.io.File

/**
 * Test build only (src/qa, 2026-12-09): a still game scene filling the
 * screen in landscape, so the footage run can film the bubble the way it is
 * used, over a match. The picture is `files/backdrop.png`, put there by the
 * run with film mode (Film.kt). Never in a release build.
 */
class FilmBackdropActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge to edge, into the camera cutout, as the game draws: inside the
        // cut-out window CENTER_CROP shifted the picture half the cutout to the
        // right and cut that much off the far side, which no game screen does
        // (the reader check then read every slot 44 px off).
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        val picture = runCatching { BitmapFactory.decodeFile(File(filesDir, "backdrop.png").path) }.getOrNull()
        val frame = android.widget.FrameLayout(this)
        frame.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF000000.toInt())
            picture?.let { setImageBitmap(it) }
        })
        // A game draws every frame; a still picture draws once, and a screen
        // capture resized after a rotation then never gets a frame to read.
        // Two pixels in the top corner that blink keep frames coming.
        val blink = android.view.View(this)
        frame.addView(blink, android.widget.FrameLayout.LayoutParams(2, 2))
        setContentView(frame)
        val ticker = object : Runnable {
            var on = false
            override fun run() {
                on = !on
                blink.setBackgroundColor(if (on) 0xFF010101.toInt() else 0xFF000000.toInt())
                blink.postDelayed(this, 250L)
            }
        }
        blink.post(ticker)
        // The emulator is Android 14; the guard only keeps lint quiet about API 26.
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }
}
