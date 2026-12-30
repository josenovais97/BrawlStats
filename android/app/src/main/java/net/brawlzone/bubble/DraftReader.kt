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
        /** 2.7: Android ended the reading by itself. */
        fun onLost()
        /** 2.7: a video started ([on]) or ended. */
        fun onRecording(on: Boolean)
        /** 2.7: how a video ended: in the gallery, or not; null when there was no room to start. */
        fun onRecorded(saved: Boolean?)
        /** 2.5: the draft on the screen now, for the strip of picks in the game; null when it is gone. */
        fun onBoard(board: Board?)
    }

    /** The draft as the reader shows it, and where the game draws it (screen pixels). */
    data class Board(
        val draft: Int,
        val bans: List<Int>,
        /** The teammates' brawlers, and the player's own once it shows. */
        val allies: List<Int>,
        val mine: Int?,
        val enemies: List<Int>,
        val mode: String?,
        val map: String?,
        /** Bans being made, or picks; null when it cannot be told. */
        val banning: Boolean?,
        /** Who the bans not read for sure look like: never shown, only kept out of the picks. */
        val maybe: Set<Int>,
        /** The game's height, and its draft column's left and top. */
        val unit: Int,
        val left: Int,
        val top: Int,
    ) {
        val taken: Set<Int> get() = (bans + allies + enemies + listOfNotNull(mine)).toSet()
        /** Nobody the player can still pick. Their own choice may still change, so it stays open, unless it is banned. */
        val gone: Set<Int> get() = (bans + allies + enemies).toSet() + maybe
        /** The same question for the numbers: everything but the places. */
        fun asks(o: Board?): Boolean = o == null || draft != o.draft || taken != o.taken || mine != o.mine || maybe != o.maybe || mode != o.mode || map != o.map || banning != o.banning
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
        private const val KEY_MAPS = "maps"
        private const val KEY_STRIP = "strip"
        private const val KEY_OWN = "own"
        private const val KEY_RANK = "rank"
        private const val KEY_CHOSEN = "rank-chosen"
        private const val KEY_DRAFTS = "drafts"

        const val ACTION_GRANTED = "net.brawlzone.bubble.READER_GRANTED"
        const val ACTION_DENIED = "net.brawlzone.bubble.READER_DENIED"
        const val ACTION_TURN_ON = "net.brawlzone.bubble.READER_ON"
        const val ACTION_TURN_OFF = "net.brawlzone.bubble.READER_OFF"

        /** 2.6: turned on from a page of the app: the game opens once Android's question is answered yes. */
        @Volatile
        var playAfter = false

        /** Reading, or ready to: the app's button is then the game itself. */
        val live: Boolean get() = now == Status.PREPARING || now == Status.WAITING || now == Status.DRAFT

        /**
         * One tap from the app (2.6): starts the bubble, asks Android, opens the
         * game. Before, buyers had to find the Draft tab over the game first.
         */
        fun turnOn(activity: android.app.Activity, from: String) {
            if (!allowed(activity)) return
            Stats.event(activity, "app_reader_start", mapOf("from" to from, "live" to live))
            if (live && BubbleService.running) return Shortcuts.openGame(activity)
            if (!android.provider.Settings.canDrawOverlays(activity)) {
                OverlayAsk.open(activity) { turnOn(activity, from) }
                return
            }
            playAfter = true
            runCatching { activity.startForegroundService(Intent(activity, BubbleService::class.java).setAction(ACTION_TURN_ON)) }
                .onFailure { playAfter = false }
        }

        /** 2.7: off from the app's own page; until then only the Draft tab over the game could. */
        fun turnOff(context: Context) {
            prefs(context).edit().putBoolean(KEY_ON, false).apply()
            // With the bubble down there is no session to end.
            if (BubbleService.running) runCatching { context.startService(Intent(context, BubbleService::class.java).setAction(ACTION_TURN_OFF)) }
        }

        /** 2.7: starts a video from the app, the way turnOn starts the reader; or ends the one going. */
        fun record(activity: android.app.Activity, from: String) {
            if (!allowed(activity)) return
            Stats.event(activity, "app_record_tap", mapOf("from" to from, "on" to recordingNow))
            if (!recordingNow && !android.provider.Settings.canDrawOverlays(activity)) {
                OverlayAsk.open(activity) { record(activity, from) }
                return
            }
            playAfter = !recordingNow
            runCatching { activity.startForegroundService(Intent(activity, BubbleService::class.java).setAction(ACTION_RECORD)) }
                .onFailure { playAfter = false }
        }

        /** A video is being made now (2.7). */
        @Volatile
        var recordingNow = false
            private set

        const val ACTION_RECORD = "net.brawlzone.bubble.RECORD"
        /** On the consent screen: this session is for a video. On its answer: the whole screen is shared. */
        const val EXTRA_RECORD = "record"
        const val EXTRA_WHOLE = "whole"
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
        /** Empty this many looks in a row, and a teammate's row is empty again. */
        private const val GONE_READS = 3
        /** A first read this sure is shown without waiting for a second. */
        private const val SURE_SCORE = 0.85f
        private const val SURE_MARGIN = 0.30f
        /** Two sessions that die this fast: the phone will not let us capture. */
        private const val QUICK_LOSS_MS = 4000L
        private const val CONSENT_TIMEOUT_MS = 60_000L
        /** Clean looks for what our windows cover: at most this many a draft, this far apart. */
        private const val MAX_PEEKS = 4
        private const val PEEK_GAP_MS = 6_000L
        /** A clean look: how often it checks for a new frame, and the most it keeps our windows away. */
        private const val CLEAN_STEP_MS = 100L
        private const val CLEAN_MAX_MS = 1_600L
        /** No new frame this long after a clean read: the screen is still, that read is the second look. */
        private const val CLEAN_STILL_MS = 400L
        /** Our windows never seen in a frame (one app shared): frames this long after hiding are clean. */
        private const val CLEAN_TRUST_MS = 1_200L

        fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        /** Bubble Supporters (test builds: everyone). */
        private fun member(context: Context): Boolean = Supporter.active(context) || BuildConfig.BUILD_TYPE == "qa"

        /** Supporters only, with no free tries (owner, 2026-12-23). */
        fun allowed(context: Context): Boolean = supported() && member(context)

        /** 2.5: the strip of picks on the game's own draft screen. */
        fun strip(context: Context): Boolean = prefs(context).getBoolean(KEY_STRIP, true)

        fun setStrip(context: Context, on: Boolean) {
            prefs(context).edit().putBoolean(KEY_STRIP, on).apply()
            Stats.event(context, "app_reader_strip", mapOf("on" to on))
        }

        /** 2.5: picks only from the brawlers the player can field in Ranked. */
        fun ownOnly(context: Context): Boolean = prefs(context).getBoolean(KEY_OWN, true)

        fun setOwnOnly(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_OWN, on).apply()

        /**
         * The rank whose matches the picks and bans come from: the one chosen
         * on the reader's page or on the bar, else the player's own.
         */
        fun rank(context: Context): String = chosenRank(context) ?: ownRank(context) ?: "mythic"

        fun chosenRank(context: Context): String? = prefs(context).getString(KEY_CHOSEN, null)?.takeIf { it in MapGuide.RANKS }

        /** Null when the player has no tag here or no rank yet. */
        fun ownRank(context: Context): String? {
            val at = Me.last(context)?.rankIndex ?: return null
            return when { at < 0 -> null; at >= 18 -> "masters"; at >= 15 -> "legendary"; at >= 12 -> "mythic"; else -> "diamond" }
        }

        fun chooseRank(context: Context, slug: String?, from: String) {
            prefs(context).edit().putString(KEY_CHOSEN, slug).apply()
            Stats.event(context, "app_reader_rank", mapOf("rank" to (slug ?: "own"), "from" to from))
        }

        /** The panel's rank, sent every time it opens: a new one that is not the player's own was chosen there, and counts here too. */
        fun setRank(context: Context, slug: String) {
            val p = prefs(context)
            if (slug == p.getString(KEY_RANK, null)) return
            p.edit().putString(KEY_RANK, slug).apply()
            if (slug in MapGuide.RANKS && slug != ownRank(context)) p.edit().putString(KEY_CHOSEN, slug).apply()
        }

        /** Drafts read on this phone so far. */
        fun drafts(context: Context): Int = prefs(context).getInt(KEY_DRAFTS, 0)

        /** What the reader is doing now, for the app's own page about it; null while the bubble is not up. */
        @Volatile
        var now: Status? = null
            private set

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
        /** Who an unnamed read looks like, seen twice (DraftArt.guess). */
        var guess: Int? = null
        /** Looks in a row that saw nobody there. */
        var none = 0

        fun clear() {
            shown = null
            pending = null
            seen = 0
            guess = null
            none = 0
        }
    }

    private val bans = List(6) { Slot() }
    private val allies = List(3) { Slot() }
    private val enemies = List(3) { Slot() }
    private var self: Int? = null
    private var selfPending: Int? = null
    private var mode: String? = null
    private var map: String? = null
    private var lastPlate: Pair<String, String?>? = null
    /** Clean looks taken in this draft, and when the last one was. */
    private var peeks = 0
    private var lastPeek = 0L
    /** A slot under our own windows that is still empty: a clean look may name it. */
    private var waitingUnder = false
    /** A clean look is on: our windows are away and only its reads count. */
    @Volatile
    private var cleaning = false
    private var cleanRound = 0
    private var cleanGood = 0
    private var cleanGoodAt = 0L

    /** What one look at the screen came to. */
    private enum class Look { NONE, SAME, STALE, READ }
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

    // ---- the strip in the game, and what a session came to (2.5) ------------

    /** Where the game draws its draft, on the screen: height, left, top. */
    private var place: Triple<Int, Int, Int>? = null
    private var phase = DraftPhase()
    private var lastBoard: Board? = null
    /** Looks in a row without the draft: two and the strip goes, long before the draft is over. */
    private var away = 0
    private var sessionDrafts = 0
    /** This draft is in the counts. Not before something in it was read: the screens between the games of a match look like a draft with nothing in it. */
    private var counted = false
    private var sessionNamed = 0
    private var sessionMaps = 0
    /** The column's place in thousandths of the game's height: whether other phones are found where they should be. */
    private var sessionShift: Int? = null

    private fun showBoard() {
        val at = place
        val i = self
        // Nobody can play a banned brawler: one still standing in a row was only wished for.
        val banned = bans.mapNotNull { it.shown }.toSet()
        fun Slot.pick(): Int? = shown?.takeIf { it !in banned }
        val board = if (!running || !inDraft || at == null) null else Board(
            draft = draft,
            bans = bans.mapNotNull { it.shown },
            allies = allies.filterIndexed { n, _ -> n != i }.mapNotNull { it.pick() },
            mine = i?.let { allies.getOrNull(it)?.pick() },
            enemies = enemies.mapNotNull { it.pick() },
            mode = mode, map = map, banning = phase.banning,
            maybe = bans.mapNotNull { b -> b.guess.takeIf { b.shown == null } }.toSet(),
            unit = at.first, left = at.second, top = at.third,
        )
        if (board == lastBoard) return
        lastBoard = board
        main.post { host.onBoard(board) }
    }

    private fun hideBoard() {
        if (lastBoard == null) return
        lastBoard = null
        main.post { host.onBoard(null) }
    }

    private fun lookedAway() {
        if (++away == 2) hideBoard()
    }

    /** What a session came to, in counts only. */
    private fun report(why: String) = work.post {
        hideBoard()
        if (grantedAt == 0L) return@post
        val secs = (SystemClock.elapsedRealtime() - grantedAt) / 1000
        grantedAt = 0L
        Stats.event(
            context, "app_reader_end",
            mapOf("why" to why, "secs" to secs, "drafts" to sessionDrafts, "named" to sessionNamed, "maps" to sessionMaps, "shift" to (sessionShift ?: -1)),
        )
        sessionDrafts = 0
        sessionNamed = 0
        sessionMaps = 0
        sessionShift = null
    }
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

    /** The app's own button: a tap is a fresh try, whatever happened to earlier sessions. */
    fun turnOn() {
        quickLosses = 0
        setWanted(true)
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

    // ---- recording (2.7) ----------------------------------------------------

    /** Record, or stop: the bubble's menu, the notification and the app all come here. */
    fun toggleRecord() {
        val s = session
        // On its way: a second tap is the same wish.
        if (s?.starting == true) return
        if (s?.recording == true) {
            playAfter = false
            s.stopRecording()
            recordingEnded()
            return
        }
        if (!allowed(context) || consentPending) return
        if (!ScreenRecorder.hasRoom()) {
            playAfter = false
            host.onRecorded(null)
            return
        }
        // A session that shares one app only would leave the picks out of the video, and
        // one without the sound permission would be silent: both need a new question.
        if (s?.live == true && s.whole && ScreenRecorder.canHear(context)) {
            startRecording()
            return
        }
        quickLosses = 0
        askNow(record = true)
    }

    /** The test build's: the system's end of the session, without waiting for the system. */
    fun testLose() {
        session?.testLose()
    }

    private fun startRecording() {
        val s = session ?: return
        s.record(
            onStarted = { ok ->
                if (ok) {
                    recordingNow = true
                    Stats.event(context, "app_record_start", mapOf("sound" to ScreenRecorder.canHear(context)))
                    host.onRecording(true)
                } else {
                    host.onRecorded(false)
                }
            },
            onDone = { uri ->
                Stats.event(context, "app_record_end", mapOf("saved" to (uri != null)))
                // Broken off by itself (a full phone): the bubble still says it is recording.
                if (session?.recording != true) recordingEnded()
                host.onRecorded(uri != null)
            },
        )
    }

    private fun recordingEnded() {
        if (!recordingNow) return
        recordingNow = false
        host.onRecording(false)
    }

    /** Android's question, unless a session is up or the question is already showing. */
    fun askNow(record: Boolean = false) {
        if (!allowed(context) || (session?.live == true && !record) || consentPending) return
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
            context.startActivity(Intent(context, ReaderConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_RECORD, record))
        }.onFailure { Log.w(TAG, "consent screen did not start", it) }.isSuccess
        if (!ok) {
            consentPending = false
            host.hideOverlays(false)
            setStatus(if (session?.live == true) Status.WAITING else Status.STOPPED)
            return
        }
        main.removeCallbacks(noAnswer)
        main.postDelayed(noAnswer, CONSENT_TIMEOUT_MS)
    }

    /**
     * No answer came back. One timer, started over by every question: the
     * first question's used to run out during the second, and a video asked
     * for within a minute of the bubble's start was dropped without a word.
     */
    private val noAnswer = Runnable {
        if (consentPending) {
            consentPending = false
            host.hideOverlays(false)
            setStatus(if (session?.live == true) Status.WAITING else Status.STOPPED)
        }
    }

    /** The answer came back yes (ReaderConsentActivity, through the service). */
    fun onGranted(intent: Intent) {
        consentPending = false
        main.removeCallbacks(noAnswer)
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
        s.whole = intent.getBooleanExtra(EXTRA_WHOLE, false)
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
        // Asked for a video: the answer says so itself, however long it took.
        if (intent.getBooleanExtra(EXTRA_RECORD, false)) startRecording()
    }

    fun onDenied() {
        consentPending = false
        main.removeCallbacks(noAnswer)
        host.hideOverlays(false)
        setStatus(if (session?.live == true) Status.WAITING else Status.STOPPED)
    }

    private fun onLost(lost: ScreenScan) {
        val alive = SystemClock.elapsedRealtime() - grantedAt
        if (alive < QUICK_LOSS_MS) quickLosses++ else quickLosses = 0
        Log.i(TAG, "session ${lost.id} ended by the system after ${alive}ms")
        session = null
        running = false
        recordingEnded()
        report("system")
        host.foreground(false)
        setStatus(Status.STOPPED)
        host.onLost()
    }

    /** Ends the session on our side (turned off, the bubble closing). */
    fun stop(next: Status = Status.OFF) {
        running = false
        // The bubble closing takes the process with it: the file has to be closed first.
        session?.stopRecording(waitMs = 2_500)
        recordingEnded()
        session?.retire()
        val had = session != null
        session = null
        if (had) report(next.key)
        if (had) host.foreground(false)
        setStatus(next)
    }

    fun destroy() {
        stop(Status.OFF)
        now = null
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

    private var mapsJson: String? = null

    /**
     * Map names to match the plate against (drawn on the art thread: it takes
     * a few milliseconds). From the panel's Draft tab, and kept: before 2.5 a
     * bubble whose Draft tab had not been opened knew no maps at all.
     */
    fun setMaps(json: String) {
        prep.post {
            if (json == mapsJson) return@post
            runCatching { vision.setMaps(json) }.onFailure { Log.w(TAG, "maps failed", it) }.onSuccess {
                mapsJson = json
                prefs(context).edit().putString(KEY_MAPS, json).apply()
            }
        }
    }

    private var mapsReady = false

    /** On the art thread, once: the list of last time, or the site's Ranked maps. */
    private fun ensureMaps() {
        if (mapsReady) return
        mapsReady = true
        val kept = prefs(context).getString(KEY_MAPS, null)
        if (kept != null && mapsJson == null) {
            runCatching { vision.setMaps(kept) }.onSuccess { mapsJson = kept }.onFailure { Log.w(TAG, "kept maps failed", it) }
        }
        // The guide also has every map's name as the game writes it in other languages.
        val guide = MapGuide.fresh(context, rank(context) ?: "mythic") ?: return
        val (json, written) = DraftHelp.mapList(guide)
        runCatching { vision.setWritten(written) }.onFailure { Log.w(TAG, "map names failed", it) }
        // The page's own list stands when there is one.
        if (mapsJson != null) return
        runCatching { vision.setMaps(json) }.onSuccess { mapsJson = json }.onFailure { Log.w(TAG, "own maps failed", it) }
    }

    /** Brawler ids the page knows (a brawler newer than the app's list). */
    fun addRoster(ids: List<Int>) {
        if (extraRoster.addAll(ids.filter { it in 16_000_000..16_999_999 })) prepareSoon()
    }

    private fun prepareSoon() {
        if (preparing) return
        preparing = true
        prep.post {
            runCatching { ensureMaps() }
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

    /** "Read now" from the panel: a clean look, our windows away until frames without them are read. */
    fun readNow() {
        if (session?.live != true) return
        cleanLook()
    }

    private fun screenOn(): Boolean = context.getSystemService(PowerManager::class.java)?.isInteractive != false

    /**
     * One look. [clear]: our windows are away (a clean look), so nothing is
     * skipped as under them; [fresh] then says whether a frame was taken after
     * they went, and a frame it refuses is not read at all.
     */
    private fun readOnce(scene: Scene, force: Boolean, clear: Boolean = false, fresh: ((DraftCore.Image) -> Boolean)? = null): Look {
        // During a clean look only its own reads count: the frames are changing
        // under the windows' last known places, and the scene still lists them.
        if (cleaning && !clear) return Look.NONE
        val s = session ?: return Look.NONE
        if (!s.live || !s.visible || !screenOn() || !vision.ready) return Look.NONE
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
            if (s.unchanged && !lastLookDraft) lookedAway()
            if (s.unchanged && inDraft && lastLookDraft) {
                lastDraftAt = now
                // Still for a second: what the last read saw is what is on screen,
                // which is the second look a slot waits for. Once per picture.
                val last = lastReading
                if (!clear && last != null && !lastConfirmed && now - lastFull >= STABLE_MS) {
                    lastConfirmed = true
                    apply(last, lastMine)
                }
            } else if (inDraft && now - lastDraftAt > DRAFT_GONE_MS) endDraft()
            return if (s.unchanged) Look.SAME else Look.NONE
        }
        // A clean look's frame from before our windows went: not read, nothing learned from it.
        if (fresh != null && !fresh(image)) return Look.STALE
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
            if (!panelOver) lookedAway()
            if (inDraft && panelOver) lastDraftAt = now
            else if (inDraft && now - lastDraftAt > DRAFT_GONE_MS) endDraft()
            return Look.READ
        }
        lastLookDraft = true
        away = 0
        reading.layout.place?.let {
            place = Triple((it.unit / scale).toInt(), (it.left / scale).toInt(), (it.top / scale).toInt())
            sessionShift = ((it.left - reading.layout.content.left) * 1000 / it.unit).toInt()
        }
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
        // Something the draft needs is under our own windows and still unknown
        // (the map under the panel, a pick under the bubble): a clean look.
        if (!clear && (waitingUnder || (reading.plateHidden && map == null)) && peeks < MAX_PEEKS && now - lastPeek > PEEK_GAP_MS) {
            peeks++
            lastPeek = now
            main.post { cleanLook() }
        }
        return Look.READ
    }

    /**
     * Our windows out of the way until two frames without them are read, then
     * back (at most [CLEAN_MAX_MS]). The system can still deliver frames taken
     * before they went, so a frame counts only once every place our windows
     * stood has changed in it; when our windows never showed in the frames
     * (one app shared), frames after [CLEAN_TRUST_MS] count.
     */
    private fun cleanLook() {
        if (session?.live != true || consentPending || cleaning) return
        val scene = scene()
        val ref = lastImage
        val scale = ref?.let { it.width.toFloat() / scene.w.coerceAtLeast(1) } ?: 1f
        val places = scene.overlays.map {
            DraftCore.Rect((it.left * scale).toInt(), (it.top * scale).toInt(), (it.right * scale).toInt(), (it.bottom * scale).toInt())
        }
        val round = ++cleanRound
        cleaning = true
        val started = SystemClock.elapsedRealtime()
        work.post {
            cleanGood = 0
            cleanGoodAt = 0L
        }
        host.hideOverlays(true)

        fun finish() {
            if (cleanRound != round || !cleaning) return
            cleaning = false
            host.hideOverlays(false)
        }

        fun attempt() {
            if (cleanRound != round || !cleaning) return
            work.post {
                val now = SystemClock.elapsedRealtime()
                val look = runCatching {
                    readOnce(scene, force = true, clear = true) { image ->
                        ref == null || places.isEmpty() || places.all { moved(ref, image, it) } ||
                            (overlaysInFrame != true && now - started >= CLEAN_TRUST_MS)
                    }
                }.onFailure { Log.w(TAG, "clean read failed", it) }.getOrDefault(Look.NONE)
                when (look) {
                    Look.READ -> {
                        cleanGood++
                        cleanGoodAt = now
                    }
                    // Nothing new since a clean read: the screen is still, so that
                    // read is what is on screen, the second look slots and the map wait for.
                    Look.SAME -> if (cleanGood == 1 && now - cleanGoodAt >= CLEAN_STILL_MS) {
                        lastReading?.let {
                            lastConfirmed = true
                            apply(it, emptyList())
                            cleanGood++
                        }
                    }
                    else -> {}
                }
                val done = cleanGood >= 2 || now - started >= CLEAN_MAX_MS
                main.post { if (done) finish() else main.postDelayed({ attempt() }, CLEAN_STEP_MS) }
            }
        }

        main.postDelayed({ attempt() }, CLEAN_STEP_MS)
        // Back whatever happens to the reads.
        main.postDelayed({ finish() }, CLEAN_MAX_MS + 600L)
    }

    /** Whether the place [r] looks different in [b] than in [a]: a quarter of an 8x8 grid moved. */
    private fun moved(a: DraftCore.Image, b: DraftCore.Image, r: DraftCore.Rect): Boolean {
        if (a.width != b.width || a.height != b.height) return true
        val x0 = r.left.coerceIn(0, a.width - 1)
        val y0 = r.top.coerceIn(0, a.height - 1)
        val w = (r.right.coerceIn(x0 + 1, a.width) - x0)
        val h = (r.bottom.coerceIn(y0 + 1, a.height) - y0)
        var changed = 0
        for (gy in 0 until 8) for (gx in 0 until 8) {
            val x = x0 + ((gx + 0.5f) * w / 8).toInt()
            val y = y0 + ((gy + 0.5f) * h / 8).toInt()
            val pa = a.pixels[y * a.width + x]
            val pb = b.pixels[y * b.width + x]
            val d = maxOf(
                Math.abs(((pa shr 16) and 0xFF) - ((pb shr 16) and 0xFF)),
                Math.abs(((pa shr 8) and 0xFF) - ((pb shr 8) and 0xFF)),
                Math.abs((pa and 0xFF) - (pb and 0xFF)),
            )
            if (d > 40) changed++
        }
        return changed >= 16
    }

    private fun newDraft() {
        counted = false
        phase = DraftPhase()
        draft++
        ReaderLog.note(context, "draft $draft started")
        for (slot in bans + allies + enemies) slot.clear()
        self = null
        selfPending = null
        vision.setNickname(Me.last(context)?.name)
        mode = null
        map = null
        lastPlate = null
        peeks = 0
        waitingUnder = false
        emptyReads = 0
        main.post { setStatus(Status.DRAFT) }
    }

    private fun endDraft() {
        ReaderLog.note(context, "draft $draft ended")
        inDraft = false
        hideBoard()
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
            ReaderLog.note(context, "read $line map=${reading.map}")
        }
    }

    private fun apply(reading: DraftVision.Reading, mine: List<DraftCore.Rect>) {
        diag(reading, mine)
        var changed = false
        var hidden = false
        var waiting = false
        fun feed(kind: String, slots: List<Slot>, matches: List<DraftCore.Match>, rects: List<DraftCore.Rect>) {
            for ((i, slot) in slots.withIndex()) {
                val m = matches.getOrNull(i) ?: continue
                val under = rects.getOrNull(i)?.let { r -> mine.any { overlap(it, r) } } == true
                // Every part of the slot under our own windows: not read this time.
                if (m.reason == DraftVision.UNDER_OURS) {
                    hidden = true
                    if (slot.shown == null) waiting = true
                    continue
                }
                // Part of it under them and nothing named from the rest.
                if (under && slot.shown == null && m.status == DraftCore.Status.UNKNOWN) waiting = true
                when (m.status) {
                    DraftCore.Status.RECOGNIZED -> {
                        val id = m.id ?: continue
                        slot.none = 0
                        slot.guess = null
                        if (slot.pending == id && slot.seen > 0) slot.seen++ else {
                            slot.pending = id
                            slot.seen = 1
                        }
                        val sure = m.best >= SURE_SCORE && m.margin >= SURE_MARGIN
                        if ((slot.seen >= 2 || sure) && slot.shown != id) {
                            if (slot.shown == null) sessionNamed++
                            slot.shown = id
                            changed = true
                            ReaderLog.shown(
                                context, draft,
                                "$kind$i $id (${"%.2f".format(m.best)}/${"%.2f".format(m.margin)}${if (sure && slot.seen < 2) " sure" else ""}${if (mine.isEmpty()) "" else " ours"})",
                                lastImage, rects.getOrNull(i),
                            )
                        }
                    }
                    DraftCore.Status.EMPTY -> {
                        slot.pending = null
                        slot.seen = 0
                        // A teammate's wish taken back: the row is empty again, not still theirs.
                        if (kind == "ally" && slot.shown != null && ++slot.none >= GONE_READS) {
                            slot.clear()
                            changed = true
                        }
                    }
                    // Dark in the game itself (a dialog, the game's own overlay): kept, not ours to uncover.
                    DraftCore.Status.OCCLUDED -> {}
                    DraftCore.Status.UNKNOWN -> if (kind == "ban") {
                        val like = DraftArt.guess(m)
                        if (like != null && like == slot.pending && slot.shown == null) slot.guess = like
                        if (like != null && like != slot.pending) {
                            slot.pending = like
                            slot.seen = 0
                        }
                    }
                }
            }
        }
        feed("ban", bans, reading.bans, reading.layout.bans)
        feed("ally", allies, reading.allies, reading.layout.allies)
        feed("enemy", enemies, reading.enemies, reading.layout.enemies)
        waitingUnder = waiting

        // Every pick and every ban gone twice while some were shown: the next draft already began.
        // (Only the picks gone is teammates changing their minds.)
        val picksEmpty = (reading.allies + reading.enemies).all { it.id == null && (it.status == DraftCore.Status.EMPTY || DraftArt.guess(it) == null) && it.status != DraftCore.Status.OCCLUDED }
        val bansGone = reading.bans.all { it.id == null && DraftArt.guess(it) == null && it.status != DraftCore.Status.OCCLUDED }
        val anyShown = enemies.any { it.shown != null } || bans.any { it.shown != null }
        if (picksEmpty && bansGone && anyShown) {
            if (++emptyReads >= 2) {
                newDraft()
                changed = true
            }
        } else {
            emptyReads = 0
        }

        // The player's row does not change in a draft: a different one needs a second look.
        reading.self?.let { if (it != self && (self == null || selfPending == it)) { self = it; changed = true }; selfPending = it }
        phase.see(reading.layout.banning, SystemClock.elapsedRealtime(), enemies.any { it.shown != null })
        // A map (and its mode) shows after two reads in a row agree, like a slot.
        // A look with our panel over the plate saw nothing there and changes nothing.
        if (!reading.plateHidden) {
            val plate = reading.map?.let { it to reading.mode }
            if (plate != null && plate.first != map) {
                if (plate == lastPlate) {
                    if (map == null) sessionMaps++
                    map = plate.first
                    plate.second?.let { mode = it }
                    changed = true
                    ReaderLog.shown(context, draft, "map ${plate.first} ${plate.second}", lastImage, reading.layout.plateMap)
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
        if (!counted && (map != null || bans.any { it.shown != null } || enemies.any { it.shown != null })) {
            counted = true
            prefs(context).edit().putInt(KEY_DRAFTS, drafts(context) + 1).apply()
            sessionDrafts++
        }
        if (changed) push()
        showBoard()
    }

    private fun overlap(a: DraftCore.Rect, b: DraftCore.Rect): Boolean =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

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

    private fun ids(slots: List<Slot>, without: List<Int> = emptyList()) = JSONArray().apply { for (s in slots) put(s.shown?.takeIf { it !in without } ?: JSONObject.NULL) }

    private fun payload(): String = JSONObject()
        .put("v", 1)
        .put("run", run)
        .put("status", status.key)
        .put("draft", draft)
        .put("seq", ++seq)
        .put("bans", ids(bans))
        .put("allies", ids(allies, bans.mapNotNull { it.shown }))
        .put("enemies", ids(enemies, bans.mapNotNull { it.shown }))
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
        now = next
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
            val at = vision.located(image)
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
            runCatching { vision.learnPlate(image, modeKey, mapName) }
            // The player's word stands for this draft whether or not the plate could be learned.
            if (modeKey != null) mode = modeKey
            if (mapName != null) map = mapName
            push()
            showBoard()
        }
    }
}
