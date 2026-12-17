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
    private var reader: ImageReader? = null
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
            val (w, h) = scaled(screenW, screenH)
            width = w
            height = h
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            reader = r
            display = p.createVirtualDisplay(
                "brawlzone-reader", w, h, scaledDpi(dpi, screenW, w),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
            )
            true
        } catch (e: Throwable) {
            Log.w(TAG, "could not start screen capture", e)
            release()
            false
        }
    }

    /**
     * Keeps the capture the shape of the screen (a rotation, a fold): the one
     * virtual display is resized in place onto a new reader, never replaced.
     */
    fun ensureSize(screenW: Int, screenH: Int, dpi: Int): Boolean {
        if (screenW <= 0 || screenH <= 0) return false
        val (w, h) = scaled(screenW, screenH)
        if (w == width && h == height) return false
        val d = display ?: return false
        return runCatching {
            val fresh = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            d.resize(w, h, scaledDpi(dpi, screenW, w))
            d.surface = fresh.surface
            reader?.close()
            reader = fresh
            width = w
            height = h
            true
        }.getOrElse {
            Log.w(TAG, "could not resize capture", it)
            false
        }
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

    fun latest(probe: (Sampler) -> Boolean): DraftCore.Image? {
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
            return null
        }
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
        runCatching { display?.release() }
        runCatching {
            projection?.unregisterCallback(callback)
            projection?.stop()
        }
        runCatching { reader?.close() }
        display = null
        projection = null
        reader = null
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
