package net.brawlzone.bubble

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * The draft reader (2.4, owner 2026-12-17: "make sure the draft reader is
 * flawless"): the bubble reads the Ranked draft off the screen and the
 * panel's Draft tab fills itself in, bans and picks, while the draft is on.
 *
 * Built on 1.13's scan (DraftCore and DraftLayout in :core, tested on real
 * captures; DraftVision for the art; ScreenScan for the capture), with what
 * that one got wrong changed:
 *
 * - **It reads by itself.** About twice a second while a session is up, a
 *   cheap look at the frame (Sampler) decides whether anything changed; only
 *   then is the frame copied and read. 1.13 needed a tap per read, in a
 *   draft with seconds on the clock.
 * - **It asks once, before the draft.** Android's "share your screen?" comes
 *   when the bubble starts (or when the reader is turned on), never in a
 *   draft. A session the system ends (the screen locking, the stop chip) is
 *   not asked for again by itself: the panel offers it.
 * - **Nothing wrong is ever filled in.** A slot is only shown once two reads
 *   in a row agree (or one is beyond doubt), a covered or unreadable slot
 *   keeps what it had, and a slot under one of our own windows is not read
 *   at all when the capture includes them.
 * - **No text model.** The map plate is matched as a picture against plates
 *   the player confirmed (DraftVision.learnPlate), so nothing goes to Google.
 *
 * For Bubble Supporters (test builds: everyone). Nothing leaves the phone:
 * frames are read in memory and dropped, the last one kept only so a
 * correction can be learned from it.
 */
class DraftReader(
    private val context: Context,
    private val main: Handler,
    private val host: Host,
) {

    interface Host {
        /** Width, height and dpi of the screen now. */
        fun screen(): Triple<Int, Int, Int>
        /** Our own windows on screen (bubble, panel), in screen pixels. */
        fun overlays(): List<Rect>
        /** Whether the panel is open, and where. */
        fun panelRect(): Rect?
        /** Into the foreground again, with or without the capture type. */
        fun foreground(withCapture: Boolean): Boolean
        /** A JSON payload for the panel page. */
        fun toPage(json: String)
        /** Our windows out of the frame for a moment, and back. */
        fun hideOverlays(hide: Boolean)
        /** The reader's state changed (the bubble's mark). */
        fun onStatus(status: Status)
    }

    enum class Status(val key: String) {
        /** Not a Supporter (or below Android 10): the panel offers it locked. */
        LOCKED("locked"),
        /** Turned off. */
        OFF("off"),
        /** Waiting for the player's answer to Android's question. */
        CONSENT("consent"),
        /** The player said no, or Android ended the session: one tap in the panel asks again. */
        STOPPED("stopped"),
        /** Building the reference art (first run: a minute on mobile data). */
        PREPARING("preparing"),
        /** Reading; no draft on screen. */
        WAITING("waiting"),
        /** Reading a draft. */
        DRAFT("draft"),
    }

    companion object {
        private const val TAG = "BrawlZoneReader"
        private const val PREFS = "brawlzone-reader"
        private const val KEY_ON = "on"
        private const val KEY_ASKED = "explained"

        const val ACTION_GRANTED = "net.brawlzone.bubble.READER_GRANTED"
        const val ACTION_DENIED = "net.brawlzone.bubble.READER_DENIED"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"

        /** Between reads while a draft is up, and while waiting for one. */
        private const val TICK_DRAFT_MS = 450L
        private const val TICK_IDLE_MS = 900L
        /** A frame that looks unchanged is still read this often. */
        private const val REFRESH_MS = 2500L
        /** No draft on screen for this long, and the next one is a new draft. */
        private const val NEW_DRAFT_GAP_MS = 20_000L
        /** A draft screen gone this long is over (the match started). */
        private const val DRAFT_GONE_MS = 6_000L
        /** Mean difference (0-255) under which two frames' strips are the same. */
        /** Fewer changed grid points than this is the same picture (see difference). */
        private const val SAME_FRAME = 3
        /** No new frame for this long: the screen is still, and the last read stands. */
        private const val STABLE_MS = 1000L
        /** A first read this sure is shown without waiting for a second. */
        private const val SURE_SCORE = 0.85f
        private const val SURE_MARGIN = 0.30f
        /** Two sessions that die this fast: the phone will not let us capture. */
        private const val QUICK_LOSS_MS = 4000L
        private const val CONSENT_TIMEOUT_MS = 60_000L
        /** Clean looks for a map our panel covers: at most this many a draft, this far apart. */
        private const val MAX_PEEKS = 2
        private const val PEEK_GAP_MS = 10_000L

        fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        fun allowed(context: Context): Boolean =
            supported() && (Supporter.active(context) || BuildConfig.BUILD_TYPE == "qa")

        fun wanted(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

        /** The explanation before Android's question: the first three times. */
        fun explain(context: Context): Boolean = prefs(context).getInt(KEY_ASKED, 0) < 3

        fun explained(context: Context) {
            val p = prefs(context)
            p.edit().putInt(KEY_ASKED, p.getInt(KEY_ASKED, 0) + 1).apply()
        }
    }

    val vision = DraftVision(context)
    private val thread = HandlerThread("bz-reader").apply { start() }
    private val work = Handler(thread.looper)
    /** Building the reference art takes a minute the first time: never on the reading thread. */
    private val prepThread = HandlerThread("bz-reader-art").apply { start() }
    private val prep = Handler(prepThread.looper)

    private var session: ScreenScan? = null
    private var sessions = 0L
    private var grantedAt = 0L
    private var quickLosses = 0
    private var consentPending = false
    @Volatile
    private var preparing = false
    @Volatile
    private var running = false

    @Volatile
    var status: Status = if (allowed(context)) Status.OFF else Status.LOCKED
        private set

    // ---- what the board shows, written on the worker thread only -----------

    /** One slot: what is shown, and the last read waiting for a second opinion. */
    private class Slot {
        var shown: Int? = null
        var pending: Int? = null
        var seen = 0
    }

    private val bans = List(6) { Slot() }
    private val allies = List(3) { Slot() }
    private val enemies = List(3) { Slot() }
    private var self: Int? = null
    private var mode: String? = null
    private var map: String? = null
    private var lastPlate: Pair<String, String?>? = null
    /** Clean looks taken for the map in this draft, and when the last one was. */
    private var peeks = 0
    private var lastPeek = 0L
    private var draft = 0
    private var seq = 0
    private var lastDraftAt = 0L
    private var inDraft = false
    private var covered = false
    /** This reader's run, so the page can tell draft 1 of today from draft 1 of an hour ago. */
    private val run = java.lang.Long.toString(System.currentTimeMillis(), 36)
    private var lastSig: IntArray? = null
    private var lastFull = 0L
    private var emptyReads = 0

    /** The frame the board was last read from, for learning a correction. */
    @Volatile
    private var lastImage: DraftCore.Image? = null
    /** Our windows in that frame: nothing under them is learned. */
    private var lastMine: List<DraftCore.Rect> = emptyList()
    private var lastReading: DraftVision.Reading? = null
    private var lastCounts = 0L
    private var lastConfirmed = false
    /** The last full look found the draft (or our panel over it). */
    private var lastLookDraft = false

    /**
     * Whether our own windows are in the frames: yes when the whole screen is
     * shared, no when only Brawl Stars is (Android 14+). Unknown until the
     * panel has been open over a read; until then, slots under the bubble
     * are not trusted.
     */
    @Volatile
    private var overlaysInFrame: Boolean? = null

    @Volatile
    private var lastPayload: String? = null

    // ---- turning it on and off ---------------------------------------------

    /** From the panel's switch: on asks Android at once (the player just tapped). */
    fun setWanted(on: Boolean) {
        if (!allowed(context)) {
            setStatus(Status.LOCKED)
            return
        }
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        Stats.event(context, "app_reader", mapOf("on" to on))
        if (on) askNow() else stop(Status.OFF)
    }

    /** As the bubble starts: if the player wants the reader, Android's question now, before any draft. */
    fun onBubbleStart() {
        if (!allowed(context)) {
            setStatus(Status.LOCKED)
            return
        }
        if (!wanted(context)) {
            setStatus(Status.OFF)
            return
        }
        prepareSoon()
        askNow()
    }

    /** Android's question, unless a session is up or the question is already showing. */
    fun askNow() {
        if (!allowed(context) || session?.live == true || consentPending) return
        if (quickLosses >= 2) {
            Log.w(TAG, "two sessions died at once; not asking again this time")
            setStatus(Status.STOPPED)
            return
        }
        consentPending = true
        setStatus(Status.CONSENT)
        // Our windows draw above everything, Android's own "share your screen"
        // question too (seen on a Pixel 10a, Android 17): out of the way until
        // the answer comes back, whatever it is.
        host.hideOverlays(true)
        val ok = runCatching {
            context.startActivity(Intent(context, ReaderConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.w(TAG, "consent screen did not start", it) }.isSuccess
        if (!ok) {
            consentPending = false
            host.hideOverlays(false)
            setStatus(Status.STOPPED)
            return
        }
        main.postDelayed({
            if (consentPending) {
                consentPending = false
                host.hideOverlays(false)
                if (session?.live != true) setStatus(Status.STOPPED)
            }
        }, CONSENT_TIMEOUT_MS)
    }

    /** The answer came back yes (ReaderConsentActivity, through the service). */
    fun onGranted(intent: Intent) {
        consentPending = false
        host.hideOverlays(false)
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA)
        }
        if (data == null) {
            setStatus(Status.STOPPED)
            return
        }
        // Android 14 throws on getMediaProjection unless the service is already
        // in the foreground with the capture type.
        if (!host.foreground(true)) {
            setStatus(Status.STOPPED)
            return
        }
        session?.retire()
        session = null
        val s = ScreenScan(context, main, ++sessions)
        s.onLost = { lost -> if (session === lost) onLost(lost) }
        val (w, h, dpi) = host.screen()
        if (!s.start(code, data, w, h, dpi)) {
            quickLosses++
            host.foreground(false)
            setStatus(Status.STOPPED)
            return
        }
        session = s
        grantedAt = SystemClock.elapsedRealtime()
        overlaysInFrame = null
        // A new session's first frame is a fresh look, whatever the last one saw.
        work.post {
            lastSig = null
            lastReading = null
            lastLookDraft = false
        }
        Stats.event(context, "app_reader_session")
        prepareSoon()
        startLoop()
    }

    fun onDenied() {
        consentPending = false
        host.hideOverlays(false)
        if (session?.live != true) setStatus(Status.STOPPED)
    }

    private fun onLost(lost: ScreenScan) {
        val alive = SystemClock.elapsedRealtime() - grantedAt
        if (alive < QUICK_LOSS_MS) quickLosses++ else quickLosses = 0
        Log.i(TAG, "session ${lost.id} ended by the system after ${alive}ms")
        session = null
        running = false
        host.foreground(false)
        setStatus(Status.STOPPED)
    }

    /** Ends the session on our side (turned off, the bubble closing). */
    fun stop(next: Status = Status.OFF) {
        running = false
        session?.retire()
        val had = session != null
        session = null
        if (had) host.foreground(false)
        setStatus(next)
    }

    fun destroy() {
        stop(Status.OFF)
        thread.quitSafely()
        prepThread.quitSafely()
    }

    /** Whether the service should be in the foreground with the capture type. */
    val capturing: Boolean get() = session?.live == true

    // ---- reference art -----------------------------------------------------

    /**
     * Every brawler there is (the site's list, kept on the phone), plus any
     * the battle log named: on the reader's thread, since the list may need
     * fetching the first time.
     */
    private fun roster(): List<Int> {
        if (Brawlers.stale(context)) runCatching { Brawlers.fetch(context) }
        val all = runCatching { Brawlers.all(context).map { it.id } }.getOrDefault(emptyList())
        val played = runCatching { Battles.meta(context).brawlers.keys.toList() }.getOrDefault(emptyList())
        return all + played
    }

    private val extraRoster = java.util.Collections.synchronizedSet(HashSet<Int>())

    /** Brawler ids the page knows (a brawler newer than the app's list). */
    /** A screen-sharing session is live: the reader is looking at the screen. */
    val capturing: Boolean get() = session?.live == true

    /** Map names to match the plate against (drawn on the art thread: it takes a few milliseconds). */
    fun setMaps(json: String) {
        prep.post { runCatching { vision.setMaps(json) }.onFailure { Log.w(TAG, "maps failed", it) } }
    }

    fun addRoster(ids: List<Int>) {
        if (extraRoster.addAll(ids.filter { it in 16_000_000..16_999_999 })) prepareSoon()
    }

    private fun prepareSoon() {
        if (preparing) return
        preparing = true
        prep.post {
            val ids = (roster() + extraRoster.toList()).distinct()
            if (ids.isEmpty() || !vision.needsPrepare(ids)) {
                preparing = false
                return@post
            }
            main.post { if (session?.live == true) setStatus(Status.PREPARING) }
            runCatching {
                vision.prepare(ids) { p -> if (p % 10 == 0) main.post { pushStatus() } }
            }.onFailure { Log.w(TAG, "reference art failed", it) }
            preparing = false
            main.post { if (session?.live == true) setStatus(if (inDraft) Status.DRAFT else Status.WAITING) }
        }
    }

    // ---- reading -----------------------------------------------------------

    private fun startLoop() {
        if (running) return
        running = true
        setStatus(if (vision.ready) Status.WAITING else Status.PREPARING)
        main.removeCallbacks(tick)
        main.post(tick)
    }

    /** Where our windows are, taken on the main thread (views are not to be touched from the reader's). */
    private class Scene(val w: Int, val h: Int, val dpi: Int, val overlays: List<Rect>, val panel: Rect?)

    private fun scene(): Scene {
        val (w, h, dpi) = host.screen()
        return Scene(w, h, dpi, runCatching { host.overlays() }.getOrDefault(emptyList()), runCatching { host.panelRect() }.getOrNull())
    }

    @Volatile
    private var busy = false

    /** On the main thread: the scene now, then the read on the reader's thread; one read at a time. */
    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (!busy) {
                busy = true
                val scene = scene()
                work.post {
                    runCatching { readOnce(scene, force = false) }.onFailure { Log.w(TAG, "read failed", it) }
                    busy = false
                }
            }
            main.postDelayed(this, if (inDraft) TICK_DRAFT_MS else TICK_IDLE_MS)
        }
    }

    /** "Read now" from the panel: our windows out of the way for one fresh frame. */
    fun readNow() {
        if (session?.live != true) return
        val scene = scene()
        host.hideOverlays(true)
        main.postDelayed({
            work.post {
                runCatching { readOnce(scene, force = true, clear = true) }
                main.post { host.hideOverlays(false) }
            }
        }, 160L)
        // Back whatever happens to the read.
        main.postDelayed({ host.hideOverlays(false) }, 1500L)
    }

    private fun screenOn(): Boolean = context.getSystemService(PowerManager::class.java)?.isInteractive != false

    private fun readOnce(scene: Scene, force: Boolean, clear: Boolean = false) {
        val s = session ?: return
        if (!s.live || !s.visible || !screenOn() || !vision.ready) return
        val w = scene.w
        val now = SystemClock.elapsedRealtime()
        if (BuildConfig.BUILD_TYPE == "qa" && now - lastCounts > 10_000L) {
            lastCounts = now
            Log.i(TAG, "capture: ${s.counts()}, in draft $inDraft")
        }
        val image = s.latest { sampler ->
            val sig = signature(sampler)
            val same = !force && lastSig?.let { difference(it, sig) < SAME_FRAME } == true
            lastSig = sig
            !same || now - lastFull > REFRESH_MS
        } ?: run {
            // The same picture as the last look, and that look was the draft (or our
            // panel over it): the draft is still on screen. A still home screen
            // after a draft is not a draft.
            if (s.unchanged && inDraft && lastLookDraft) {
                lastDraftAt = now
                // Still for a second: what the last read saw is what is on screen,
                // which is the second look a slot waits for. Once per picture.
                val last = lastReading
                if (last != null && !lastConfirmed && now - lastFull >= STABLE_MS) {
                    lastConfirmed = true
                    apply(last, lastMine)
                }
            } else if (inDraft && now - lastDraftAt > DRAFT_GONE_MS) endDraft()
            return
        }
        lastFull = now
        // Our own windows in the frame: a slot is read only from the parts of it they do not cover.
        val scale = image.width.toFloat() / w.coerceAtLeast(1)
        val mine = if (clear) emptyList() else scene.overlays.map {
            DraftCore.Rect((it.left * scale).toInt(), (it.top * scale).toInt(), (it.right * scale).toInt(), (it.bottom * scale).toInt())
        }
        val reading = vision.read(image, mine)
        if (reading == null) {
            // Our own panel over the draft (the whole screen shared): the draft is
            // still on, only hidden from us. Closing the panel is not a new draft.
            val panelOver = scene.panel != null && overlaysInFrame != false
            lastLookDraft = inDraft && panelOver
            lastReading = null
            if (inDraft && panelOver) lastDraftAt = now
            else if (inDraft && now - lastDraftAt > DRAFT_GONE_MS) endDraft()
            return
        }
        lastLookDraft = true
        // A frame with our panel in it tells which kind of sharing this is.
        scene.panel?.let { panel ->
            val r = DraftCore.Rect(
                (panel.left * scale).toInt().coerceIn(0, image.width - 1),
                (panel.top * scale).toInt().coerceIn(0, image.height - 1),
                (panel.right * scale).toInt().coerceIn(1, image.width),
                (panel.bottom * scale).toInt().coerceIn(1, image.height),
            )
            if (r.width > 20 && r.height > 20) {
                // The panel is dark: dark where it stands means it is in the frame.
                // Taken as "not in the frame" only after three bright looks in a row,
                // since reading under the panel is the mistake that costs.
                // Only ever "yes": a panel still loading is white, and reading
                // under our own windows is the mistake that costs, so slots
                // under them are always skipped (Read now hides them for a look).
                if (DraftCore.darkFraction(image, r) >= 0.70f) overlaysInFrame = true
            }
        }
        if (!inDraft) {
            // Back after a short look away (the same draft): status says so again.
            if (now - lastDraftAt > NEW_DRAFT_GAP_MS) newDraft() else main.post { if (session?.live == true) setStatus(Status.DRAFT) }
        }
        inDraft = true
        lastDraftAt = now
        lastImage = image
        lastMine = mine
        lastReading = reading
        lastConfirmed = false
        apply(reading, mine)
        // The map still unknown because our panel stands on it: one quick look
        // without our windows (twice, so the two reads a map needs agree).
        if (!clear && reading.plateHidden && map == null && peeks < MAX_PEEKS && now - lastPeek > PEEK_GAP_MS) {
            peeks++
            lastPeek = now
            main.post { cleanLook() }
        }
    }

    /** Our windows out of the way for two fresh frames, then back. */
    private fun cleanLook() {
        if (session?.live != true || consentPending) return
        val scene = scene()
        host.hideOverlays(true)
        for (at in longArrayOf(180L, 380L)) {
            main.postDelayed({ work.post { runCatching { readOnce(scene, force = true, clear = true) } } }, at)
        }
        main.postDelayed({ work.post { main.post { host.hideOverlays(false) } } }, 400L)
        // Back whatever happens to the reads.
        main.postDelayed({ host.hideOverlays(false) }, 1500L)
    }

    private fun newDraft() {
        draft++
        for (slot in bans + allies + enemies) {
            slot.shown = null
            slot.pending = null
            slot.seen = 0
        }
        self = null
        mode = null
        map = null
        lastPlate = null
        peeks = 0
        emptyReads = 0
        main.post { setStatus(Status.DRAFT) }
    }

    private fun endDraft() {
        inDraft = false
        main.post { if (session?.live == true) setStatus(Status.WAITING) }
    }


    private var lastDiag: String? = null

    /** Test builds: each slot's read in the log when it changes (id % 1000, score/margin; E empty, U unknown, O dark). */
    private fun diag(reading: DraftVision.Reading, mine: List<DraftCore.Rect>) {
        if (BuildConfig.BUILD_TYPE != "qa") return
        fun one(m: DraftCore.Match) = when (m.status) {
            DraftCore.Status.RECOGNIZED -> "${(m.id ?: 0) % 1000}:${"%.2f".format(m.best)}/${"%.2f".format(m.margin)}"
            DraftCore.Status.EMPTY -> "E"
            DraftCore.Status.UNKNOWN -> "U${"%.2f".format(m.best)}"
            DraftCore.Status.OCCLUDED -> "O"
        }
        val line = listOf(reading.bans, reading.allies, reading.enemies).joinToString(" | ") { it.joinToString(",") { m -> one(m) } } +
            " self=${reading.self} ours=${mine.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }}"
        if (line != lastDiag) {
            lastDiag = line
            Log.i(TAG, "read $line")
        }
    }

    private fun apply(reading: DraftVision.Reading, mine: List<DraftCore.Rect>) {
        diag(reading, mine)
        var changed = false
        var hidden = false
        fun feed(slots: List<Slot>, matches: List<DraftCore.Match>) {
            for ((i, slot) in slots.withIndex()) {
                val m = matches.getOrNull(i) ?: continue
                // Every part of the slot under our own windows: not read this time.
                if (m.reason == DraftVision.UNDER_OURS) {
                    hidden = true
                    continue
                }
                when (m.status) {
                    DraftCore.Status.RECOGNIZED -> {
                        val id = m.id ?: continue
                        if (slot.pending == id) slot.seen++ else {
                            slot.pending = id
                            slot.seen = 1
                        }
                        val sure = m.best >= SURE_SCORE && m.margin >= SURE_MARGIN
                        if ((slot.seen >= 2 || sure) && slot.shown != id) {
                            slot.shown = id
                            changed = true
                        }
                    }
                    DraftCore.Status.EMPTY -> {
                        slot.pending = null
                        slot.seen = 0
                    }
                    // Dark in the game itself (a dialog, the game's own overlay): kept, not ours to uncover.
                    DraftCore.Status.OCCLUDED -> {}
                    DraftCore.Status.UNKNOWN -> {}
                }
            }
        }
        feed(bans, reading.bans)
        feed(allies, reading.allies)
        feed(enemies, reading.enemies)

        // Every pick empty twice while picks were shown: the next draft already began.
        val picksEmpty = (reading.allies + reading.enemies).all { it.status == DraftCore.Status.EMPTY }
        val anyShown = (allies + enemies).any { it.shown != null }
        if (picksEmpty && anyShown) {
            if (++emptyReads >= 2) {
                newDraft()
                changed = true
            }
        } else {
            emptyReads = 0
        }

        reading.self?.let { if (it != self) { self = it; changed = true } }
        // A map (and its mode) shows after two reads in a row agree, like a slot.
        // A look with our panel over the plate saw nothing there and changes nothing.
        if (!reading.plateHidden) {
            val plate = reading.map?.let { it to reading.mode }
            if (plate != null && plate.first != map) {
                if (plate == lastPlate) {
                    map = plate.first
                    plate.second?.let { mode = it }
                    changed = true
                }
            } else if (plate == null) {
                reading.mode?.let { if (it != mode && map == null) { mode = it; changed = true } }
            }
            lastPlate = plate
        }
        if (hidden != covered) {
            covered = hidden
            changed = true
        }
        if (changed) push()
    }

    // ---- the cheap look ----------------------------------------------------

    /**
     * Brightness on a coarse grid: the whole frame, and denser over the left
     * half, where the current screen has every row, card, ban and the plate.
     * Enough to see a pick land, read straight from the buffer without
     * copying the frame.
     */
    private fun signature(s: ScreenScan.Sampler): IntArray {
        val out = IntArray(32 * 16 + 32 * 24)
        var o = 0
        for (gy in 0 until 16) for (gx in 0 until 32) {
            val x = (gx + 0.5f) * s.width / 32
            val y = (gy + 0.5f) * s.height / 16
            out[o++] = luma(s.at(x.toInt(), y.toInt()))
        }
        for (gy in 0 until 24) for (gx in 0 until 32) {
            val x = (gx + 0.5f) * s.width * 0.5f / 32
            val y = (gy + 0.5f) * s.height / 24
            out[o++] = luma(s.at(x.toInt(), y.toInt()))
        }
        return out
    }

    private fun luma(p: Int): Int = (((p shr 16) and 0xFF) * 3 + ((p shr 8) and 0xFF) * 6 + (p and 0xFF)) / 10

    /**
     * How many grid points changed clearly. Not an average: one pick landing
     * moves a few dozen points a lot and the rest not at all, which an average
     * over the whole frame cannot tell from compression noise.
     */
    private fun difference(a: IntArray, b: IntArray): Int {
        if (a.size != b.size) return Int.MAX_VALUE
        var n = 0
        for (i in a.indices) if (kotlin.math.abs(a[i] - b[i]) > 24) n++
        return n
    }

    // ---- the panel ---------------------------------------------------------

    private fun ids(slots: List<Slot>) = JSONArray().apply { for (s in slots) put(s.shown ?: JSONObject.NULL) }

    private fun payload(): String = JSONObject()
        .put("v", 1)
        .put("run", run)
        .put("status", status.key)
        .put("draft", draft)
        .put("seq", ++seq)
        .put("bans", ids(bans))
        .put("allies", ids(allies))
        .put("enemies", ids(enemies))
        .put("self", self ?: JSONObject.NULL)
        .put("mode", mode ?: JSONObject.NULL)
        .put("map", map ?: JSONObject.NULL)
        .put("covered", covered)
        .put("progress", vision.progress)
        .put("app", false)
        .toString()

    private var lastSent: String? = null

    private fun push(force: Boolean = false) {
        // The same board again changes nothing for the page (seq aside).
        val json = payload()
        val body = json.replace(Regex("\"seq\":\\d+,"), "")
        if (!force && body == lastSent) return
        lastSent = body
        lastPayload = json
        // Test builds: every board in the log, for the emulator check.
        if (BuildConfig.BUILD_TYPE == "qa") Log.i(TAG, "payload $json")
        main.post { host.toPage(json) }
    }

    /** The page's hook is ready: what it should show now. */
    fun pageReady() {
        work.post { push(force = true) }
    }

    private fun pushStatus() = work.post { push() }

    private fun setStatus(next: Status) {
        val changed = status != next
        status = next
        if (changed) {
            host.onStatus(next)
            pushStatus()
        }
    }

    /** For the panel's switch: what it can offer. */
    fun info(): String = JSONObject()
        .put("supported", supported())
        .put("allowed", allowed(context))
        .put("on", wanted(context))
        .put("status", status.key)
        .put("progress", vision.progress)
        .toString()

    // ---- learning from the player ------------------------------------------

    /** The player set a slot the reader got wrong or could not read: learn this phone's pixels for it. */
    fun learn(draftId: Int, kind: String, index: Int, brawlerId: Int) {
        if (kind !in setOf("bans", "allies", "enemies") || brawlerId !in 16_000_000..16_999_999) return
        work.post {
            if (draftId != draft) return@post
            val image = lastImage ?: return@post
            val at = DraftLayout.locate(image)
            val slotThere = when (kind) {
                "bans" -> at.bans
                "allies" -> at.allies
                else -> at.enemies
            }.getOrNull(index) != null
            if (!slotThere) return@post
            if (vision.learn(image, kind, index, brawlerId, draftId.toLong(), lastMine)) {
                val slots = when (kind) {
                    "bans" -> bans
                    "allies" -> allies
                    else -> enemies
                }
                slots.getOrNull(index)?.let {
                    it.shown = brawlerId
                    it.pending = brawlerId
                    it.seen = 2
                }
            }
        }
    }

    /** The player picked the mode or map: the plate on screen is filed under it. */
    fun learnPlate(draftId: Int, modeKey: String?, mapName: String?) {
        work.post {
            if (draftId != draft) return@post
            val image = lastImage ?: return@post
            if (vision.learnPlate(image, modeKey, mapName)) {
                if (modeKey != null) mode = modeKey
                if (mapName != null) map = mapName
            }
        }
    }
}
