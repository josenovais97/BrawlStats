package net.brawlzone.bubble

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Records the screen from the draft reader's own capture (2.7).
 *
 * Android gives the screen to one app at a time, so a player's screen recorder
 * and the reader could never run together. And Android 14 allows one virtual
 * display per consent, so the reader cannot open a second one for a video.
 * Instead the one display draws into [input] while recording, and each frame is
 * drawn from there twice: every one into the video, a few a second into the
 * reader's own surface, at the size it always reads.
 *
 * The video goes straight to the gallery (Movies/Bubble) and nowhere else. The
 * sound is the game's (playback capture), never the microphone; without the
 * permission the video has no sound.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class ScreenRecorder(
    private val context: Context,
    private val projection: MediaProjection,
    val width: Int,
    val height: Int,
    private val readerSurface: Surface,
    private val readerWidth: Int,
    private val readerHeight: Int,
    /** On the main thread, once: the saved video, or null when there is none. */
    private val onDone: (Uri?) -> Unit,
) {
    /** What the virtual display draws into while recording. */
    lateinit var input: Surface
        private set

    private val thread = HandlerThread("bubble-record").apply { start() }
    private val gl = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val finished = CountDownLatch(1)

    // The file.
    private var uri: Uri? = null
    private var file: ParcelFileDescriptor? = null
    private var muxer: MediaMuxer? = null
    private val lock = Any()
    private var videoTrack = -1
    private var audioTrack = -1
    private var muxing = false
    private var written = 0
    private var baseUs = -1L
    private var lastVideoUs = -1L
    private var lastAudioUs = -1L

    // The picture.
    private var video: MediaCodec? = null
    private var encoderSurface: Surface? = null
    private var egl = EGL14.EGL_NO_DISPLAY
    private var eglContext = EGL14.EGL_NO_CONTEXT
    private var toVideo: EGLSurface = EGL14.EGL_NO_SURFACE
    private var toReader: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture: SurfaceTexture? = null
    private var program = 0
    private var textureId = 0
    private val matrix = FloatArray(16)
    private var drawnNs = 0L
    private var readerAt = 0L
    private var readerDue = false

    // The sound.
    private var record: AudioRecord? = null
    private var audio: MediaCodec? = null
    private var audioThread: Thread? = null

    @Volatile
    private var stopping = false
    private var closed = false

    /** Opens the file, the encoders and the drawing. False when any of it fails, with nothing left behind. */
    fun start(): Boolean {
        val ready = CountDownLatch(1)
        var ok = false
        gl.post {
            ok = runCatching { open() }.onFailure { Log.w(TAG, "recording did not start", it) }.isSuccess
            if (!ok) close(keep = false)
            ready.countDown()
        }
        if (!ready.await(START_MS, TimeUnit.MILLISECONDS)) {
            // Something hangs: given up, and cleaned up when it gets there.
            gl.post { if (!closed) close(keep = false) }
            return false
        }
        return ok
    }

    /** Ends the video; [onDone] says how it went. The display must draw elsewhere already. */
    fun stop() {
        if (stopping) return
        stopping = true
        gl.post { finish() }
    }

    /** For a service that is going away: the file is only a video once it is closed. */
    fun await(ms: Long) = finished.await(ms, TimeUnit.MILLISECONDS)

    // ------------------------------------------------------------------ opening

    private fun open() {
        val name = "Bubble " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date()) + ".mp4"
        val row = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Bubble")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val at = context.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), row)
            ?: error("no place in the gallery")
        uri = at
        val fd = context.contentResolver.openFileDescriptor(at, "rw") ?: error("no file")
        file = fd
        muxer = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        val codec = MediaCodec.createEncoderByType(VIDEO)
        video = codec
        codec.configure(
            MediaFormat.createVideoFormat(VIDEO, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITS)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                // A still screen sends no frames; the video still has to go on.
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        val surface = codec.createInputSurface()
        encoderSurface = surface
        codec.start()
        openGl(surface)
        // Before the sound: it decides whether the file waits for a second track.
        openSound()
        gl.postDelayed(pump, PUMP_MS)
    }

    private fun openGl(encoder: Surface) {
        egl = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(egl, v, 0, v, 1)) { "eglInitialize" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        val want = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE, 1, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(egl, want, 0, configs, 0, 1, n, 0) && n[0] > 0) { "eglChooseConfig" }
        val config = configs[0]
        eglContext = EGL14.eglCreateContext(egl, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(eglContext != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        val none = intArrayOf(EGL14.EGL_NONE)
        toVideo = EGL14.eglCreateWindowSurface(egl, config, encoder, none, 0)
        check(toVideo != EGL14.EGL_NO_SURFACE) { "video surface" }
        toReader = EGL14.eglCreateWindowSurface(egl, config, readerSurface, none, 0)
        check(toReader != EGL14.EGL_NO_SURFACE) { "reader surface" }
        // The reader takes frames when it wants them: never wait for it, or the video would.
        check(EGL14.eglMakeCurrent(egl, toReader, toReader, eglContext)) { "eglMakeCurrent" }
        EGL14.eglSwapInterval(egl, 0)
        check(EGL14.eglMakeCurrent(egl, toVideo, toVideo, eglContext)) { "eglMakeCurrent" }

        program = GLES20.glCreateProgram()
        for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, code)
            GLES20.glCompileShader(s)
            GLES20.glAttachShader(program, s)
        }
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] == GLES20.GL_TRUE) { "program: " + GLES20.glGetProgramInfoLog(program) }
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        for ((k, value) in listOf(
            GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE,
        )) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, value)
        texture = SurfaceTexture(textureId).also {
            it.setDefaultBufferSize(width, height)
            it.setOnFrameAvailableListener({ _ -> if (!closed && !stopping) guarded { frame() } }, gl)
            input = Surface(it)
        }
    }

    // ------------------------------------------------------------------ the picture

    private fun frame() {
        val t = texture ?: return
        EGL14.eglMakeCurrent(egl, toVideo, toVideo, eglContext)
        t.updateTexImage()
        t.getTransformMatrix(matrix)
        draw(width, height)
        drawnNs = maxOf(System.nanoTime(), drawnNs + 1_000)
        EGLExt.eglPresentationTimeANDROID(egl, toVideo, drawnNs)
        check(EGL14.eglSwapBuffers(egl, toVideo)) { "video frame" }
        drainVideo()
        val now = SystemClock.uptimeMillis()
        if (now - readerAt >= READER_MS) {
            forReader()
        } else if (!readerDue) {
            // The last change before the screen goes still must reach the reader too.
            readerDue = true
            gl.postDelayed({ if (readerDue && !closed && !stopping) guarded { forReader() } }, READER_MS - (now - readerAt))
        }
    }

    private fun forReader() {
        readerDue = false
        readerAt = SystemClock.uptimeMillis()
        EGL14.eglMakeCurrent(egl, toReader, toReader, eglContext)
        draw(readerWidth, readerHeight)
        EGL14.eglSwapBuffers(egl, toReader)
    }

    private fun draw(w: Int, h: Int) {
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(program)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "m"), 1, false, matrix, 0)
        val p = GLES20.glGetAttribLocation(program, "p")
        GLES20.glEnableVertexAttribArray(p)
        GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, QUAD)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** The encoder's output is also taken while no frame comes: it repeats the last one by itself. */
    private val pump = object : Runnable {
        override fun run() {
            if (closed || stopping) return
            guarded { drainVideo() }
            gl.postDelayed(this, PUMP_MS)
        }
    }

    private val videoInfo = MediaCodec.BufferInfo()

    /** True once the encoder has given its last frame. */
    private fun drainVideo(waitUs: Long = 0): Boolean {
        val codec = video ?: return true
        while (true) {
            val i = codec.dequeueOutputBuffer(videoInfo, waitUs)
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track(codec.outputFormat, sound = false)
            } else if (i >= 0) {
                codec.getOutputBuffer(i)?.let { write(it, videoInfo, sound = false) }
                codec.releaseOutputBuffer(i, false)
                if (videoInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
            } else {
                return false
            }
        }
    }

    // ------------------------------------------------------------------ the sound

    @SuppressLint("MissingPermission")
    private fun openSound() {
        if (!canHear(context)) return
        runCatching {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val r = AudioRecord.Builder().setAudioPlaybackCaptureConfig(config).setAudioFormat(format).setBufferSizeInBytes(RATE * FRAME_BYTES / 2).build()
            record = r
            check(r.state == AudioRecord.STATE_INITIALIZED) { "audio record" }
            val codec = MediaCodec.createEncoderByType(AUDIO)
            audio = codec
            codec.configure(
                MediaFormat.createAudioFormat(AUDIO, RATE, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 2)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            codec.start()
            r.startRecording()
            check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "not recording sound" }
            audioThread = Thread({ guarded { hear(r, codec) } }, "bubble-record-sound").apply { start() }
        }.onFailure {
            // A video without sound is still a video.
            Log.w(TAG, "no sound in this recording", it)
            closeSound()
        }
    }

    private fun closeSound() {
        runCatching { record?.stop() }
        runCatching { record?.release() }
        runCatching { audio?.stop() }
        runCatching { audio?.release() }
        record = null
        audio = null
    }

    /**
     * Sound against the clock: what the game played, and silence wherever
     * nothing arrived for a while, so picture and sound stay together.
     */
    private fun hear(r: AudioRecord, codec: MediaCodec) {
        val start = System.nanoTime()
        val chunk = ByteArray(CHUNK)
        var samples = 0L
        var got = 0
        val info = MediaCodec.BufferInfo()
        fun feed(size: Int, end: Boolean = false): Boolean {
            val i = codec.dequeueInputBuffer(20_000)
            if (i < 0) return false
            codec.getInputBuffer(i)!!.apply { clear(); put(chunk, 0, size) }
            codec.queueInputBuffer(i, 0, size, start / 1000 + samples * 1_000_000 / RATE, if (end) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            samples += size / FRAME_BYTES
            return true
        }
        fun drain(waitUs: Long): Boolean {
            while (true) {
                val i = codec.dequeueOutputBuffer(info, waitUs)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) track(codec.outputFormat, sound = true)
                else if (i >= 0) {
                    codec.getOutputBuffer(i)?.let { write(it, info, sound = true) }
                    codec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                } else return false
            }
        }
        while (!stopping) {
            // A phone too slow for its own encoder: a gap, not sound that ends long before the picture.
            val behind = (System.nanoTime() - start) / 1000 * RATE / 1_000_000 - samples
            if (behind > LATE) samples += behind - CHUNK / FRAME_BYTES
            if (got < CHUNK) {
                val n = r.read(chunk, got, CHUNK - got, AudioRecord.READ_NON_BLOCKING)
                if (n > 0) got += n
            }
            if (got < CHUNK) {
                val due = (System.nanoTime() - start) / 1000 * RATE / 1_000_000
                if (due - samples - got / FRAME_BYTES > RATE / 4) {
                    chunk.fill(0, got, CHUNK)
                    got = CHUNK
                } else {
                    Thread.sleep(8)
                }
            }
            if (got == CHUNK && feed(CHUNK)) got = 0
            drain(0)
        }
        val until = SystemClock.uptimeMillis() + END_MS
        while (!feed(0, end = true)) {
            drain(0)
            if (SystemClock.uptimeMillis() > until) return
        }
        while (!drain(10_000) && SystemClock.uptimeMillis() < until) Unit
    }

    // ------------------------------------------------------------------ the file

    private fun track(format: MediaFormat, sound: Boolean) = synchronized(lock) {
        val m = muxer ?: return@synchronized
        if (muxing) return@synchronized
        if (sound) audioTrack = m.addTrack(format) else videoTrack = m.addTrack(format)
        if (videoTrack >= 0 && (audioTrack >= 0 || audioThread == null && record == null)) {
            m.start()
            muxing = true
            // What came before the file opened is gone: begin on a whole picture.
            runCatching { video?.setParameters(android.os.Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
        }
    }

    private fun write(data: ByteBuffer, info: MediaCodec.BufferInfo, sound: Boolean) = synchronized(lock) {
        val m = muxer ?: return@synchronized
        if (!muxing || info.size <= 0 || info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) return@synchronized
        if (baseUs < 0) {
            if (sound || info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME == 0) return@synchronized
            baseUs = info.presentationTimeUs
        }
        var us = info.presentationTimeUs - baseUs
        if (us < 0) return@synchronized
        // The file refuses a track that goes back in time.
        if (sound) { us = maxOf(us, lastAudioUs + 1); lastAudioUs = us } else { us = maxOf(us, lastVideoUs + 1); lastVideoUs = us }
        data.position(info.offset)
        data.limit(info.offset + info.size)
        val out = MediaCodec.BufferInfo().apply { set(info.offset, info.size, us, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()) }
        m.writeSampleData(if (sound) audioTrack else videoTrack, data, out)
        if (!sound) written++
    }

    /** Anything that breaks mid-way (a full phone, a codec taken away) ends the video, keeping what there is. */
    var onBroken: (() -> Unit)? = null
    private var broke = false

    private fun guarded(step: () -> Unit) {
        try {
            step()
        } catch (e: Throwable) {
            Log.w(TAG, "recording broke", e)
            main.post {
                if (!broke) {
                    broke = true
                    onBroken?.invoke()
                }
            }
        }
    }

    private fun finish() {
        if (closed) return
        runCatching {
            video?.signalEndOfInputStream()
            val until = SystemClock.uptimeMillis() + END_MS
            while (!drainVideo(10_000) && SystemClock.uptimeMillis() < until) Unit
        }.onFailure { Log.w(TAG, "the last frames were lost", it) }
        runCatching { audioThread?.join(END_MS + 500) }
        close(keep = true)
    }

    private fun close(keep: Boolean) {
        if (closed) return
        closed = true
        stopping = true
        if (!keep) runCatching { audioThread?.join(END_MS + 500) }
        closeSound()
        var good = false
        synchronized(lock) {
            if (muxing) good = runCatching { muxer?.stop() }.onFailure { Log.w(TAG, "file not closed", it) }.isSuccess && written > 0
            runCatching { muxer?.release() }
            muxer = null
        }
        runCatching { file?.close() }
        runCatching { video?.stop() }
        runCatching { video?.release() }
        video = null
        if (egl != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(egl, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            // Before the reader gets its surface back: one producer at a time.
            if (toReader != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(egl, toReader)
            if (toVideo != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(egl, toVideo)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(egl, eglContext)
            EGL14.eglReleaseThread()
        }
        runCatching { if (::input.isInitialized) input.release() }
        runCatching { texture?.release() }
        runCatching { encoderSurface?.release() }
        val at = uri
        val saved = if (keep && good && at != null) {
            runCatching {
                context.contentResolver.update(at, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                at
            }.getOrNull()
        } else {
            at?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            null
        }
        Log.i(TAG, "recording closed: frames $written, sound ${audioTrack >= 0}, saved ${saved != null}")
        finished.countDown()
        if (keep) main.post { onDone(saved) }
        thread.quitSafely()
    }

    companion object {
        private const val TAG = "BrawlZoneRecord"
        private const val VIDEO = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val AUDIO = MediaFormat.MIMETYPE_AUDIO_AAC
        private const val VIDEO_BITS = 10_000_000
        private const val FPS = 60
        private const val RATE = 44_100
        /** 16-bit stereo. */
        private const val FRAME_BYTES = 4
        private const val CHUNK = 4096
        /** Samples the sound may fall behind the clock before it jumps to it. */
        private const val LATE = RATE * 2L
        private const val READER_MS = 200L
        private const val PUMP_MS = 30L
        private const val START_MS = 20_000L
        private const val END_MS = 1_500L
        /** Below this much free space there is no point in starting (about five minutes of video). */
        private const val ROOM = 400L * 1024 * 1024
        private const val EGL_RECORDABLE = 0x3142
        const val MAX_WIDTH = 1920

        private const val VERTEX = "uniform mat4 m; attribute vec4 p; varying vec2 t; void main() { gl_Position = p; t = (m * vec4(p.xy * 0.5 + 0.5, 0.0, 1.0)).xy; }"
        private const val FRAGMENT = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 t; uniform samplerExternalOES s; void main() { gl_FragColor = vec4(texture2D(s, t).rgb, 1.0); }"
        private val QUAD = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

        fun canHear(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        fun hasRoom(): Boolean = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes > ROOM }.getOrDefault(true)

        /** The video's size for a landscape screen: at most [MAX_WIDTH] wide, and one the phone can encode. */
        fun size(long: Int, short: Int): Pair<Int, Int>? {
            val video = runCatching {
                val codec = MediaCodec.createEncoderByType(VIDEO)
                try { codec.codecInfo.getCapabilitiesForType(VIDEO).videoCapabilities } finally { codec.release() }
            }.getOrNull() ?: return null
            for (max in intArrayOf(MAX_WIDTH, 1600, 1280)) {
                val (w, h) = fit(long, short, max, video.widthAlignment, video.heightAlignment)
                if (video.isSizeSupported(w, h)) return w to h
            }
            return null
        }

        /** [long] x [short] scaled down to [max] wide, in steps the encoder takes (never odd). */
        internal fun fit(long: Int, short: Int, max: Int, alignW: Int, alignH: Int): Pair<Int, Int> {
            val s = minOf(1f, max.toFloat() / long)
            fun step(v: Float, a: Int): Int { val by = maxOf(2, a); return (v / by).toInt().coerceAtLeast(1) * by }
            return step(long * s, alignW) to step(short * s, alignH)
        }
    }
}
