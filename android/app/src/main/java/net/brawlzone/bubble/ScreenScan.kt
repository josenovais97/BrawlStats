package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.util.Log
import java.nio.ByteOrder

/**
 * One screen-capture session for the draft reader (2.4, rebuilt from 1.13's).
 *
 * Android asks "share your screen?" once per session and will not let a token
 * be used twice, so the reader keeps one session for as long as the bubble is
 * up and takes frames from it. Nothing here writes a frame anywhere: a frame
 * is read into memory, measured and dropped. The only copy that outlives a
 * read is the last frame, kept in memory so a correction in the panel can be
 * learned from the pixels it corrects.
 *
 * Android 14 rules this follows, each of which ends a session if broken:
 * the callback is registered before the virtual display is made; there is
 * one virtual display per session, resized in place, never a second one; and
 * the service stays in the foreground with the mediaProjection type for the
 * whole session (BubbleService.enterForeground).
 *
 * Frames are captured at most [MAX_WIDTH] wide. The recognition is tested at
 * 1560 wide and holds when scaled, and a phone's full 2400-wide frame would
 * only cost memory and battery.
 */
class ScreenScan(
    private val context: Context,
    private val handler: Handler,
    val id: Long,
) {

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    @Volatile
    private var reader: ImageReader? = null

    /** The session's own surface, put aside while a recording feeds the reader through another (ScreenRecorder). */
    private var plain: ImageReader? = null
    private var recorder: ScreenRecorder? = null
    private var screenLong = 0
    private var screenShort = 0
    private var screenDpi = 0
    val recording: Boolean get() = recorder != null

    /** Whether the whole screen is shared for sure, so that the bubble's own picks are in a video (2.7). */
    var whole = false
    var width = 0
        private set
    var height = 0
        private set
    private var retired = false

    /** Whether frames can be taken now without asking again. */
    val live: Boolean get() = projection != null && !retired

    /**
     * Whether the shared content can be seen (Android 14+: a single shared
     * app that went to the background is not). Frames taken while it is
     * hidden are blank and say nothing about the draft.
     */
    @Volatile
    var visible = true
        private set

    /** Called when the system ends the session: the stop chip, the screen locking. Never for a session retired here. */
    var onLost: ((ScreenScan) -> Unit)? = null

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            handler.post {
                if (retired) return@post
                release()
                onLost?.invoke(this@ScreenScan)
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
        }

        override fun onCapturedContentResize(w: Int, h: Int) {
            Log.i(TAG, "shared content is ${w}x$h")
        }
    }

    /**
     * A granted consent into a live session. The service must already be in
     * the foreground with the mediaProjection type, or Android 14 throws.
     */
    fun start(resultCode: Int, data: Intent, screenW: Int, screenH: Int, dpi: Int): Boolean {
        release()
        return try {
            val manager = context.getSystemService(MediaProjectionManager::class.java) ?: return false
            val p = manager.getMediaProjection(resultCode, data) ?: return false
            projection = p
            p.registerCallback(callback, handler)
            // Landscape from the start, whatever way the phone is held now: the
            // game is always landscape, and the capture is never resized (after a
            // resize Android stopped sending frames, on a rotation and back).
            // A portrait screen shows small in the middle, and is never a draft.
            val long = maxOf(screenW, screenH)
            val short = minOf(screenW, screenH)
            val (w, h) = scaled(long, short)
            width = w
            height = h
            screenLong = long
            screenShort = short
            screenDpi = dpi
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            reader = r
            display = p.createVirtualDisplay(
                "brawlzone-reader", w, h, scaledDpi(dpi, long, w),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
            )
            true
        } catch (e: Throwable) {
            Log.w(TAG, "could not start screen capture", e)
            release()
            false
        }
    }

    /** Stopped with the callback still on, so it is told like an end by the system (the test build's). */
    fun testLose() {
        runCatching { projection?.stop() }
    }

    /** A video is being prepared: the encoders take a moment, and seconds on a slow phone. */
    var starting = false
        private set

    /**
     * Starts a video of this session (2.7). The one display Android allows
     * draws into the recorder, which hands frames on to the reader. The
     * encoders open on a thread of their own; both answers come on the main
     * thread, and [onDone] only after a start that worked.
     */
    @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.Q)
    fun record(onStarted: (Boolean) -> Unit, onDone: (android.net.Uri?) -> Unit) {
        val p = projection
        if (p == null || display == null || !live || recorder != null || starting) return onStarted(false)
        starting = true
        Thread({
            var on = false
            val fed = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            val rec = runCatching {
                val (w, h) = ScreenRecorder.size(screenLong, screenShort) ?: return@runCatching null
                ScreenRecorder(context, p, w, h, fed.surface, width, height) { uri ->
                    // A read may still be on its last frame.
                    handler.postDelayed({ close(fed) }, 2_000)
                    if (on) onDone(uri)
                }.takeIf { it.start() }
            }.onFailure { Log.w(TAG, "recorder did not open", it) }.getOrNull()
            handler.post {
                starting = false
                val d = display
                if (rec == null) {
                    close(fed)
                    onStarted(false)
                } else if (d == null || !live) {
                    // The session ended while the encoders opened.
                    rec.stop()
                    onStarted(false)
                } else {
                    rec.onBroken = { stopRecording() }
                    recorder = rec
                    plain = reader
                    reader = fed
                    on = runCatching {
                        d.resize(rec.width, rec.height, scaledDpi(screenDpi, screenLong, rec.width))
                        d.surface = rec.input
                    }.onFailure { Log.w(TAG, "display would not record", it) }.isSuccess
                    if (!on) stopRecording()
                    Log.i(TAG, "recording ${if (on) "started" else "refused"}: ${rec.width}x${rec.height}")
                    onStarted(on)
                }
            }
        }, "bubble-record-open").start()
    }

    /** Ends the video and gives the reader the display back. The file is ready when record's onDone says so. */
    fun stopRecording(waitMs: Long = 0) {
        val rec = recorder ?: return
        recorder = null
        runCatching {
            display?.surface = plain?.surface
            display?.resize(width, height, scaledDpi(screenDpi, screenLong, width))
        }.onFailure { Log.w(TAG, "display did not go back", it) }
        reader = plain
        plain = null
        rec.stop()
        if (waitMs > 0) rec.await(waitMs)
    }

    /** Frames taken and empty looks since the last [counts], for the test build's log. */
    @Volatile
    var frames = 0
        private set

    @Volatile
    var misses = 0
        private set

    fun counts(): String {
        val s = "frames $frames, empty $misses, visible $visible, ${width}x$height"
        frames = 0
        misses = 0
        return s
    }

    /**
     * The newest frame the display has produced since the last call, as
     * pixels, or null when there is none. [probe] looks at the frame first,
     * straight from the buffer, and the full copy is only made when it says
     * so: most frames are the same draft as the last one.
     */
    /**
     * Whether the last [latest] came back empty because the screen had not
     * changed (no new frame, or the probe saw the same picture), rather than
     * because there was nothing to read.
     */
    @Volatile
    var unchanged = false
        private set

    fun latest(probe: (Sampler) -> Boolean): DraftCore.Image? = synchronized(inUse) { read(probe) }

    private fun read(probe: (Sampler) -> Boolean): DraftCore.Image? {
        unchanged = false
        val r = reader ?: return null
        if (!live) return null
        val image = try {
            r.acquireLatestImage()
        } catch (e: Throwable) {
            null
        }
        if (image == null) {
            // No frame since the last one: nothing on screen moved.
            unchanged = true
            misses++
            return null
        }
        frames++
        return try {
            if (image.width != width || image.height != height) return null
            val plane = image.planes[0]
            val buffer = plane.buffer.order(ByteOrder.BIG_ENDIAN)
            val sampler = Sampler(buffer, plane.rowStride, plane.pixelStride, width, height)
            if (!probe(sampler)) {
                unchanged = true
                return null
            }
            sampler.full()
        } catch (e: Throwable) {
            Log.w(TAG, "could not read frame", e)
            null
        } finally {
            image.close()
        }
    }

    /** Reads pixels out of one RGBA frame buffer. */
    class Sampler(
        private val buffer: java.nio.ByteBuffer,
        private val rowStride: Int,
        private val pixelStride: Int,
        val width: Int,
        val height: Int,
    ) {
        /** 0xAARRGGBB at (x, y). */
        fun at(x: Int, y: Int): Int {
            val i = y * rowStride + x * pixelStride
            val rgba = buffer.getInt(i)
            return (rgba ushr 8) or (0xFF shl 24)
        }

        fun full(): DraftCore.Image {
            val out = IntArray(width * height)
            val ints = buffer.asIntBuffer()
            val rowInts = rowStride / 4
            var o = 0
            for (y in 0 until height) {
                var i = y * rowInts
                for (x in 0 until width) {
                    out[o++] = (ints.get(i++) ushr 8) or (0xFF shl 24)
                }
            }
            return DraftCore.Image(out, width, height)
        }
    }

    /** Ends the session on our side; onLost never fires for it. */
    fun retire() {
        retired = true
        release()
    }

    fun release() {
        stopRecording()
        runCatching { display?.release() }
        runCatching {
            projection?.unregisterCallback(callback)
            projection?.stop()
        }
        val r = reader
        display = null
        projection = null
        reader = null
        r?.let { close(it) }
    }

    /** Held while a frame's pixels are being read. */
    private val inUse = Any()

    /**
     * Closing a reader frees its frames at once, also the one the reading
     * thread is copying: the whole app went down with it, now and then, when
     * a recording took over from a running reader (SIGSEGV in Sampler.full,
     * 2026-12-29). So it waits for that read, and not on the main thread.
     */
    private fun close(r: ImageReader) {
        Thread({ synchronized(inUse) { runCatching { r.close() } } }, "bubble-reader-close").start()
    }

    companion object {
        private const val TAG = "BrawlZoneReader"
        const val MAX_WIDTH = 1600

        fun scaled(w: Int, h: Int): Pair<Int, Int> {
            val long = maxOf(w, h)
            if (long <= MAX_WIDTH) return w to h
            val s = MAX_WIDTH.toFloat() / long
            // Even sizes: some encoders and readers reject odd ones.
            return ((w * s).toInt() and 1.inv()) to ((h * s).toInt() and 1.inv())
        }

        private fun scaledDpi(dpi: Int, screenW: Int, w: Int): Int =
            (dpi.toLong() * w / screenW.coerceAtLeast(1)).toInt().coerceAtLeast(120)
    }
}
