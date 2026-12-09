package net.brawlzone.bubble

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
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
        val picture = runCatching { BitmapFactory.decodeFile(File(filesDir, "backdrop.png").path) }.getOrNull()
        setContentView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF000000.toInt())
            picture?.let { setImageBitmap(it) }
        })
        // The emulator is Android 14; the guard only keeps lint quiet about API 26.
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }
}
