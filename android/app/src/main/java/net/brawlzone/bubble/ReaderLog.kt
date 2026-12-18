package net.brawlzone.bubble

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Test builds only: what the draft reader named, and from what.
 *
 * Every time a slot or the map is shown, the spot it was read from is kept as
 * a small picture with its score, and the whole screen at most every few
 * seconds, on the phone. "Send report" on the reader's notification zips the
 * newest of them into the share sheet, so a wrong name the tester only notices
 * later can still be looked at. Never in a release build: nothing here runs
 * unless [on], and nothing leaves the phone unless the tester sends it.
 */
object ReaderLog {
    private const val TAG = "BrawlZoneReader"
    private const val DIR = "reader-log"
    /** The folder is trimmed to this, oldest first. */
    private const val KEEP_BYTES = 40L * 1024 * 1024
    /** The newest files up to this go in a report (mail attachments stop at 25 MB). */
    private const val REPORT_BYTES = 20L * 1024 * 1024
    private const val FRAME_EVERY_MS = 3_000L
    private const val FRAME_WIDTH = 1280

    val on: Boolean get() = BuildConfig.BUILD_TYPE == "qa"

    private val writer = Executors.newSingleThreadExecutor()
    private var lastFrameAt = 0L
    private var written = 0

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    private fun stamp(): String = SimpleDateFormat("MMdd-HHmmss-SSS", Locale.US).format(Date())

    /** A line of text in the log. */
    fun note(context: Context, line: String) {
        if (!on) return
        val app = context.applicationContext
        val at = stamp()
        writer.execute {
            runCatching { File(dir(app), "log.txt").appendText("$at $line\n") }
        }
    }

    /**
     * A slot (or the map) just shown: [what] names it, [rect] is where in [image]
     * it was read. The spot is kept with a margin around it, and the whole
     * screen if none was kept in the last few seconds.
     */
    fun shown(context: Context, draft: Int, what: String, image: DraftCore.Image?, rect: DraftCore.Rect?) {
        if (!on) return
        val app = context.applicationContext
        val at = stamp()
        val now = android.os.SystemClock.elapsedRealtime()
        val frame = image != null && now - lastFrameAt >= FRAME_EVERY_MS
        if (frame) lastFrameAt = now
        writer.execute {
            runCatching {
                val d = dir(app)
                File(d, "log.txt").appendText("$at draft $draft: $what\n")
                if (image != null && rect != null) crop(image, rect)?.let { save(it, File(d, "$at-d$draft-${what.substringBefore(' ')}.png"), Bitmap.CompressFormat.PNG, 100) }
                if (image != null && frame) whole(image)?.let { save(it, File(d, "$at-d$draft-screen.jpg"), Bitmap.CompressFormat.JPEG, 85) }
                if (++written % 20 == 0) trim(d)
            }.onFailure { Log.w(TAG, "reader log failed", it) }
        }
    }

    private fun crop(image: DraftCore.Image, r: DraftCore.Rect): Bitmap? {
        val padX = r.width / 3
        val padY = r.height / 3
        val x0 = (r.left - padX).coerceIn(0, image.width - 1)
        val y0 = (r.top - padY).coerceIn(0, image.height - 1)
        val x1 = (r.right + padX).coerceIn(x0 + 1, image.width)
        val y1 = (r.bottom + padY).coerceIn(y0 + 1, image.height)
        return Bitmap.createBitmap(image.pixels, y0 * image.width + x0, image.width, x1 - x0, y1 - y0, Bitmap.Config.ARGB_8888)
    }

    private fun whole(image: DraftCore.Image): Bitmap? {
        val full = Bitmap.createBitmap(image.pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
        if (image.width <= FRAME_WIDTH) return full
        val small = Bitmap.createScaledBitmap(full, FRAME_WIDTH, image.height * FRAME_WIDTH / image.width, true)
        full.recycle()
        return small
    }

    private fun save(bitmap: Bitmap, file: File, format: Bitmap.CompressFormat, quality: Int) {
        file.outputStream().use { bitmap.compress(format, quality, it) }
        bitmap.recycle()
    }

    private fun trim(d: File) {
        val files = d.listFiles()?.filter { it.name != "log.txt" }?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (f in files) {
            total += f.length()
            if (total > KEEP_BYTES) f.delete()
        }
    }

    /** Zips the newest files and the log, then opens the share sheet from [activity] and closes it. */
    fun share(activity: Activity) {
        if (!on) {
            activity.finish()
            return
        }
        val app = activity.applicationContext
        writer.execute {
            runCatching {
                val d = dir(app)
                val out = File(File(app.cacheDir, "share").apply { mkdirs() }, "reader-report.zip")
                val files = d.listFiles()?.filter { it.name != "log.txt" }?.sortedByDescending { it.lastModified() } ?: emptyList()
                var total = 0L
                ZipOutputStream(out.outputStream().buffered()).use { zip ->
                    File(d, "log.txt").takeIf { it.exists() }?.let { log ->
                        zip.putNextEntry(ZipEntry("log.txt"))
                        log.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    for (f in files) {
                        total += f.length()
                        if (total > REPORT_BYTES) break
                        zip.putNextEntry(ZipEntry(f.name))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                val uri: Uri = FileProvider.getUriForFile(app, "${app.packageName}.share", out)
                val send = Intent(Intent.ACTION_SEND)
                    .setType("application/zip")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, "Reader report ${stamp()}")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri("", uri)
                activity.runOnUiThread {
                    runCatching { activity.startActivity(Intent.createChooser(send, "Reader report")) }
                    activity.finish()
                }
            }.onFailure {
                Log.w(TAG, "reader report failed", it)
                activity.runOnUiThread { activity.finish() }
            }
        }
    }
}
