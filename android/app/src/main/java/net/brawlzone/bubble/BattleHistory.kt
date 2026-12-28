package net.brawlzone.bubble

import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow

/**
 * Battle History (1.50; the Games tab of 1.49, owner 2026-12-10: "change it
 * to Battle History where you can see your games, as well your friends and
 * also the details and stats on those games ... this is the best feature, so
 * needs to be really nice!").
 *
 * Whose games (everyone, you, one friend) by their faces, which kind (Ranked,
 * trophies, one mode), then either the matches, session by session, or what
 * they add up to. A match opens on its own page (BattleActivity) with both
 * teams, the bans and the scoreboard.
 *
 * Everything is read from the phone's own store (Battles), so the tab opens
 * with what it has and the newest games slide in behind.
 */
internal object BattleHistory {
    const val ANY = 0
    const val RANKED = 1
    const val TROPHIES = 2

    /** Whose games: a friend's tag, [EVERYONE], or null for the player, whose page it is (owner, 2026-12-10). */
    var who: String? = null
    const val EVERYONE = "*"
    /** Ranked, trophies or both, once picked; null opens on Ranked, or on everything for someone who has none. */
    var kind: Int? = null
    /** One mode of those, or null for all of them. */
    var mode: String? = null
    /**
     * One brawler of the player's (1.53): a tap on a brawler in Stats shows the
     * whole tab for it, the matches, maps, teammates, rivals and the coach.
     */
    var brawler: Int? = null
    /** One day (2.0): a tap on the calendar shows the tab for it. */
    var day: java.time.LocalDate? = null
    /** What the page shows: the matches, what they add up to, or the coach (1.51). */
    var view = LIST
    /** One map picked in Stats (2.6): the whole tab for it, as for a brawler. */
    var map: String? = null
    /** The open part of Stats (2.6): it was one page of thirteen cards. */
    var part = OVER
    const val OVER = 0
    const val BRAWLERS = 1
    const val MAPS = 2
    const val RIVALS = 3
    /** How many days back Stats counts; 0 is every game kept. */
    var days = 0
    /** Tables of Stats opened to their full length, by title. */
    val full = HashSet<Int>()
    const val LIST = 0
    const val STATS = 1
    const val COACH = 2
    /** Matches on screen; "Show more" adds to it. */
    var shown = PAGE
    /** The ad card's place in the list (2.1, paintAdCard): under this many matches; -1 while there are fewer. */
    const val AD_AFTER = 4
    var adAt = -1
    const val PAGE = 25

    /** The site did not answer the last look and there is nothing kept. */
    var failed = false
    var loading = false
    /** Coach requests on their way. */
    val reading = java.util.concurrent.atomic.AtomicInteger()
    /** The newest matches the coach reads. */
    const val COACHED = 36

    /** Whose coach: the person picked, or the player. */
    fun coached(context: android.content.Context): String = who?.takeIf { it != EVERYONE } ?: Account.tag(context)

    class Person(val tag: String, val name: String, val icon: String?, val you: Boolean, val gold: Boolean, val ring: Rings.Ring? = null)

    class Entry(val who: Person, val match: Battles.Match)

    /** One player's matches with less than 45 minutes between them. */
    class Session(val who: Person, val matches: List<Battles.Match>) {
        val games = matches.flatMap { it.games }
        val start get() = matches.last().first.at
        val end get() = matches.first().last.at
    }

    class Model(val people: List<Person>, val modes: List<String>, val sessions: List<Session>, val entries: List<Entry>, val meta: Battles.Meta, val empty: Boolean, val reads: Map<String, Map<String, Coach.Read?>>, val kind: Int)

    fun people(context: android.content.Context): List<Person> {
        val out = mutableListOf<Person>()
        val mine = Account.tag(context)
        if (mine.isNotEmpty()) {
            val me = Me.last(context)
            out += Person(mine, me?.name ?: "#$mine", me?.iconUrl, true, Supporter.badgeShown(context), Rings.own(context))
        }
        for (tag in Friends.tags(context)) {
            val d = Friends.last(context, tag) ?: continue
            out += Person(tag, d.name, d.iconUrl, false, d.supporter, Rings.shown(d.supporter, d.ring))
        }
        return out
    }

    /** Off the main thread: files are read and a few hundred games sorted. */
    fun model(context: android.content.Context): Model {
        val people = people(context)
        if (who != null && who != EVERYONE && people.none { it.tag == who }) who = null
        val meta = Battles.meta(context)
        val picked = people.filter { who == EVERYONE || if (who == null) it.you else it.tag == who }
        val all = picked.map { it to Battles.of(context, it.tag) }
        val any = all.any { it.second.isNotEmpty() }
        val kind = kind ?: if (all.any { (_, games) -> games.any { it.ranked } }) RANKED else ANY
        val some = all.map { (p, games) -> p to games.filter { kind == ANY || (kind == RANKED) == it.ranked } }
        val seen = HashMap<String, Int>()
        for ((_, games) in some) for (g in games) g.mode?.let { seen[it] = (seen[it] ?: 0) + 1 }
        // A mode these games do not have would leave an empty page and no chip to take it off.
        if (mode !in seen) mode = null
        val one = brawler
        val date = day
        // The same for a map: another mode or another player may not have it.
        if (map != null && some.none { (_, games) -> games.any { it.map == map && (mode == null || it.mode == mode) } }) map = null
        val place = map
        val entries = some.flatMap { (p, games) ->
            Battles.matches(games.filter { (mode == null || it.mode == mode) && (one == null || it.you?.brawler == one) && (place == null || it.map == place) && (date == null || BattleUi.day(it.at) == date) }).map { Entry(p, it) }
        }.toMutableList()
        entries.sortByDescending { it.match.last.at }
        return Model(people, seen.entries.sortedByDescending { it.value }.map { it.key }.take(10), sessions(entries), entries, meta, !any, picked.associate { it.tag to Coach.of(context, it.tag) }, kind)
    }

    private fun sessions(entries: List<Entry>): List<Session> {
        val out = mutableListOf<Session>()
        for ((tag, list) in entries.groupBy { it.who.tag }) {
            if (tag.isEmpty()) continue
            var run = mutableListOf<Entry>()
            fun close() {
                if (run.isNotEmpty()) out += Session(run.first().who, run.map { it.match })
                run = mutableListOf()
            }
            for (e in list) {
                val later = run.lastOrNull()
                if (later != null && (later.match.first.at - e.match.last.at > 45 * 60 * 1000L || BattleUi.day(later.match.last.at) != BattleUi.day(e.match.last.at))) close()
                run += e
            }
            close()
        }
        return out.sortedByDescending { it.end }
    }
}

/** Draws the tab from what the phone has, then asks the site when that is a minute old (or with [ask]). */
internal fun MainActivity.paintBattles(list: LinearLayout, ask: Boolean = false, done: () -> Unit = {}) {
    if (Account.tag(this).isEmpty()) {
        list.removeAllViews()
        done()
        return
    }
    if (list.childCount == 0) list.addView(Ui.skeleton(this, listOf(64, 96, 180, 180)))
    val app = applicationContext
    Thread {
        val fetch = (ask || Battles.stale(app)) && !BattleHistory.loading
        if (fetch) BattleHistory.loading = true
        val m = runCatching { BattleHistory.model(app) }.getOrNull()
        runOnUiThread { if (m != null && !isFinishing && !isDestroyed) drawBattles(list, m) }
        if (fetch) {
            val got = runCatching { Battles.fetch(app) }.getOrDefault(false)
            BattleHistory.loading = false
            BattleHistory.failed = !got
        }
        // 1.53: a Supporter's archive from the site (Kept), a few pages a look.
        val restored = runCatching { Kept.restore(app) }.getOrDefault(false)
        val next = if (fetch || restored) runCatching { BattleHistory.model(app) }.getOrNull() else null
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (next != null) drawBattles(list, next)
            done()
        }
        (next ?: m)?.let { readCoach(list, it) }
    }.start()
}

/**
 * The coach's answers for the matches on screen: the newest lost ones in the
 * list, or everything the Coach view adds up, a dozen at a time on its own
 * thread. Each answer is kept, so a match is asked about once.
 */
private fun MainActivity.readCoach(list: LinearLayout, m: BattleHistory.Model) {
    if (BattleHistory.view == BattleHistory.STATS) return
    val app = applicationContext
    val tag = BattleHistory.coached(app)
    val all = m.entries.filter { it.who.tag == tag && Coach.can(it.match.first) }.map { it.match }
    val wanted = if (BattleHistory.view == BattleHistory.COACH) all.take(BattleHistory.COACHED) else all.filter { it.win == false }.take(12)
    fun unread(reads: Map<String, Coach.Read?>) = wanted.any { it.first.t !in reads }
    if (!unread(m.reads[tag].orEmpty())) return
    BattleHistory.reading.incrementAndGet()
    Thread {
        var more = true
        while (more) {
            val got = runCatching { Coach.ask(app, tag, wanted) }.getOrDefault(false)
            more = got && unread(Coach.of(app, tag))
            if (!more) BattleHistory.reading.decrementAndGet()
            // Nothing came back: only the Coach view has a waiting card to take down.
            if (!got && BattleHistory.view != BattleHistory.COACH) break
            val now = runCatching { BattleHistory.model(app) }.getOrNull() ?: continue
            runOnUiThread { if (!isFinishing && !isDestroyed) drawBattles(list, now) }
        }
    }.start()
}

/** Where each sideways strip was before the tab is drawn again, by its place in the list. */
private fun strips(list: LinearLayout): List<Int> =
    (0 until list.childCount).map { list.getChildAt(it) }.filterIsInstance<android.widget.HorizontalScrollView>().map { it.scrollX }

private fun restoreStrips(list: LinearLayout, at: List<Int>) {
    val now = (0 until list.childCount).map { list.getChildAt(it) }.filterIsInstance<android.widget.HorizontalScrollView>()
    for ((i, v) in now.withIndex()) at.getOrNull(i)?.takeIf { it != 0 }?.let { x -> v.post { v.scrollTo(x, 0) } }
}

private fun MainActivity.drawBattles(list: LinearLayout, m: BattleHistory.Model) {
    val strips = strips(list)
    list.removeAllViews()
    BattleHistory.adAt = -1
    fun again() {
        BattleHistory.shown = BattleHistory.PAGE
        paintBattles(list)
    }
    // Whose: a face each, the player first, then everyone together.
    if (m.people.size > 1) list.addView(
        Ui.strip(this, 12, 20) {
            fun everyone() = addView(person(getString(R.string.feed_all), null, BattleHistory.who == BattleHistory.EVERYONE, false) {
                BattleHistory.who = BattleHistory.EVERYONE
                again()
            })
            if (m.people.none { it.you }) everyone()
            for (p in m.people) {
                addView(person(if (p.you) getString(R.string.you) else p.name, p.icon, if (p.you) BattleHistory.who == null else BattleHistory.who == p.tag, p.gold, p.ring) {
                    BattleHistory.who = if (p.you) null else p.tag
                    Stats.event(this@drawBattles, "app_battles_who", mapOf("you" to p.you))
                    again()
                })
                if (p.you) everyone()
            }
        }.bleed(this),
    )
    // Which: all of Ranked, the trophy games or both, then one mode of them.
    list.addView(
        Ui.strip(this, 8, 20) {
            for ((k, label) in listOf(BattleHistory.RANKED to R.string.battles_ranked, BattleHistory.TROPHIES to R.string.menu_trophies, BattleHistory.ANY to R.string.battles_all)) {
                addView(Ui.chip(this@drawBattles, getString(label), m.kind == k) {
                    BattleHistory.kind = k
                    // All of them: until 1.51 a mode picked before stayed on underneath.
                    BattleHistory.mode = null
                    Stats.event(this@drawBattles, "app_battles_kind", mapOf("kind" to k))
                    again()
                })
            }
            for (key in m.modes) addView(modeChip(m.meta, key) { again() })
        }.bleed(this).below(12),
    )
    // Matches, or what they add up to.
    list.addView(
        Ui.row(this).apply {
            background = Ui.rounded(this@drawBattles, Ui.TRACK, 14)
            val p = Ui.px(this@drawBattles, 4)
            setPadding(p, p, p, p)
            for ((v, label) in listOf(BattleHistory.LIST to R.string.battles_list, BattleHistory.STATS to R.string.season_page_stats, BattleHistory.COACH to R.string.coach_title)) addView(
                Ui.text(this@drawBattles, getString(label), 15f, if (BattleHistory.view == v) getColor(R.color.brand_ink) else BattleUi.INK, bold = true, lines = 1).apply {
                    gravity = Gravity.CENTER
                    minHeight = Ui.px(this@drawBattles, 40)
                    if (BattleHistory.view == v) background = Ui.rounded(this@drawBattles, Ui.GOLD, 11, 0)
                    isSelected = BattleHistory.view == v
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (BattleHistory.view != v) {
                            BattleHistory.view = v
                            Stats.event(this@drawBattles, "app_battles_view", mapOf("stats" to (v == BattleHistory.STATS), "coach" to (v == BattleHistory.COACH)))
                            readCoach(list, m)
                            drawBattles(list, m)
                        }
                    }
                }.grow(),
            )
        }.below(12),
    )

    // 1.53: one brawler picked in Stats, and the way back to all of them.
    BattleHistory.brawler?.let { id ->
        list.addView(
            Ui.row(this, 10).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(this@drawBattles, 0x33FFC53D, 14, 2, Ui.GOLD)
                val p = Ui.px(this@drawBattles, 8)
                setPadding(p, p, Ui.px(this@drawBattles, 12), p)
                addView(BattleUi.face(this@drawBattles, m.meta, id, 36))
                addView(Ui.text(this@drawBattles, BattleUi.brawler(this@drawBattles, m.meta, id), 16f, Ui.GOLD, bold = true, lines = 1).grow())
                addView(Ui.icon(this@drawBattles, R.drawable.ic_close, 22, BattleUi.INK))
                contentDescription = getString(R.string.battles_all_brawlers)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    BattleHistory.brawler = null
                    again()
                }
            }.below(10),
        )
    }

    // 2.6: one map picked in Stats.
    BattleHistory.map?.let { key ->
        list.addView(
            Ui.row(this, 10).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(this@drawBattles, 0x33FFC53D, 14, 2, Ui.GOLD)
                val p = Ui.px(this@drawBattles, 8)
                setPadding(p, p, Ui.px(this@drawBattles, 12), p)
                val art = Ui.image(this@drawBattles, 36, 9)
                addView(art)
                Ui.load(this@drawBattles, art, m.meta.maps[key]?.icon)
                addView(Ui.text(this@drawBattles, BattleUi.map(m.meta, key) ?: key, 16f, Ui.GOLD, bold = true, lines = 1).grow())
                addView(Ui.icon(this@drawBattles, R.drawable.ic_close, 22, BattleUi.INK))
                contentDescription = getString(R.string.battles_all)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    BattleHistory.map = null
                    again()
                }
            }.below(10),
        )
    }

    // 2.0: one day picked in the calendar.
    BattleHistory.day?.let { day ->
        list.addView(
            Ui.row(this, 10).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(this@drawBattles, 0x33FFC53D, 14, 2, Ui.GOLD)
                val p = Ui.px(this@drawBattles, 8)
                setPadding(Ui.px(this@drawBattles, 12), p, Ui.px(this@drawBattles, 12), p)
                minimumHeight = Ui.px(this@drawBattles, 50)
                addView(Ui.icon(this@drawBattles, R.drawable.fk_calendar, 28))
                addView(Ui.text(this@drawBattles, BattleUi.dayName(this@drawBattles, day), 16f, Ui.GOLD, bold = true, lines = 1).grow())
                addView(Ui.icon(this@drawBattles, R.drawable.ic_close, 22, BattleUi.INK))
                contentDescription = getString(R.string.battles_all)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    BattleHistory.day = null
                    again()
                }
            }.below(10),
        )
    }

    if (m.entries.isEmpty()) {
        if (m.empty && BattleHistory.loading) list.addView(Ui.skeleton(this, listOf(96, 180, 180)).below(14))
        else list.addView(
            Ui.card(this, 8).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(Ui.icon(this@drawBattles, R.drawable.fk_battles, 72))
                addView(Ui.text(this@drawBattles, getString(if (m.empty && BattleHistory.failed) R.string.panel_retry else R.string.battles_empty), 14.5f, Ui.MUTED).apply { gravity = Gravity.CENTER })
                if (m.empty && BattleHistory.failed) {
                    isClickable = true
                    setOnClickListener { paintBattles(list, ask = true) }
                }
            }.below(14),
        )
        gameType(list)
        paintAdCard()
        return
    }
    when (BattleHistory.view) {
        BattleHistory.STATS -> battleStats(list, m)
        BattleHistory.COACH -> CoachUi.view(this, list, BattleHistory.coached(this), m, BattleHistory.reading.get() > 0)
        else -> battleList(list, m)
    }
    gameType(list)
    paintAdCard()
}

/**
 * Every game kept (1.53, Kept), on the player's own games: how many the site
 * keeps and since when, for a Supporter; for everyone else, what they lose
 * and a tap to the Supporter page.
 */
private fun MainActivity.keptLine(): View? {
    if (!Ads.SOLD || BattleHistory.who != null) return null
    val on = Supporter.active(this)
    val n = Kept.count(this)
    val since = Kept.since(this)
    val text = when {
        !on -> getString(R.string.kept_locked)
        n > 0 && since != null -> {
            val locale = AppLang.locale(AppLang.current(this))
            val day = java.time.Instant.ofEpochMilli(since).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale))
            getString(R.string.kept_since, BattleUi.whole(this, n), day)
        }
        else -> getString(R.string.kept_on)
    }
    return Ui.row(this, 10).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.rounded(this@keptLine, Ui.TRACK, 14)
        val p = Ui.px(this@keptLine, 12)
        setPadding(p, p * 2 / 3, p, p * 2 / 3)
        addView(Ui.icon(this@keptLine, if (on) R.drawable.fk_crown else R.drawable.ic_lock, 22, if (on) null else Ui.GOLD))
        addView(Ui.text(this@keptLine, text, 13.5f, if (on) Ui.GOLD else Ui.MUTED, bold = on).grow())
        if (!on) {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Stats.event(this@keptLine, "app_kept_offer")
                supporterOffer("kept_games", getString(R.string.kept_offer))
            }
        }
    }
}

/** The strip reaches past the page's own margins, so it does not look cut off. */
private fun View.bleed(activity: MainActivity): View = apply {
    (layoutParams as LinearLayout.LayoutParams).apply {
        marginStart = -Ui.px(activity, 20)
        marginEnd = -Ui.px(activity, 20)
    }
}

private fun MainActivity.person(name: String, icon: String?, on: Boolean, gold: Boolean, ring: Rings.Ring? = null, onTap: () -> Unit): View = Ui.column(this, 4).apply {
    layoutParams = LinearLayout.LayoutParams(Ui.px(this@person, 62), LinearLayout.LayoutParams.WRAP_CONTENT)
    gravity = Gravity.CENTER_HORIZONTAL
    isClickable = true
    isFocusable = true
    isSelected = on
    contentDescription = name
    setOnClickListener { onTap() }
    addView(
        FrameLayout(this@person).apply {
            background = Ui.rounded(this@person, if (on) Ui.GOLD else getColor(R.color.border), 18, 2)
            layoutParams = LinearLayout.LayoutParams(Ui.px(this@person, 56), Ui.px(this@person, 56))
            val p = Ui.px(this@person, 4)
            setPadding(p, p, p, p)
            if (icon != null && ring != null) {
                // 1.51: their ring is the frame; a gold plate behind it says who is picked.
                background = if (on) Ui.rounded(this@person, 0x66FFC53D, 18, 2, Ui.GOLD) else null
                setPadding(0, 0, 0, 0)
                addView(Rings.portrait(this@person, icon, ring, 50, 14).apply { layoutParams = FrameLayout.LayoutParams(layoutParams.width, layoutParams.height, Gravity.CENTER) })
            } else if (icon == null) {
                background = Ui.rounded(this@person, if (on) Ui.GOLD else getColor(R.color.surface_2), 18, 2)
                addView(Ui.icon(this@person, R.drawable.fk_club, 34), FrameLayout.LayoutParams(Ui.px(this@person, 34), Ui.px(this@person, 34), Gravity.CENTER))
            } else {
                val face = Ui.image(this@person, 48, 14)
                addView(face, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                Ui.load(this@person, face, icon)
            }
        },
    )
    addView(Ui.text(this@person, name, 11.5f, if (on || gold) Ui.GOLD else Ui.MUTED, bold = on, lines = 1).apply { gravity = Gravity.CENTER })
    alpha = if (on) 1f else 0.82f
}

private fun MainActivity.modeChip(meta: Battles.Meta, key: String, again: () -> Unit): View {
    val on = BattleHistory.mode == key
    return FrameLayout(this).apply {
        background = Ui.rounded(this@modeChip, if (on) Ui.GOLD else getColor(R.color.surface_2), 12)
        layoutParams = LinearLayout.LayoutParams(Ui.px(this@modeChip, 48), Ui.px(this@modeChip, 44))
        isClickable = true
        isFocusable = true
        isSelected = on
        contentDescription = BattleUi.mode(this@modeChip, meta, key)
        val icon = Ui.image(this@modeChip, 28, 0).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
        addView(icon, FrameLayout.LayoutParams(Ui.px(this@modeChip, 28), Ui.px(this@modeChip, 28), Gravity.CENTER))
        Ui.load(this@modeChip, icon, BattleUi.modeIcon(this@modeChip, meta, key))
        setOnClickListener {
            BattleHistory.mode = if (on) null else key
            Stats.event(this@modeChip, "app_battles_mode", mapOf("mode" to key))
            again()
        }
    }
}

// ---------------------------------------------------------------- the matches

private fun MainActivity.battleList(list: LinearLayout, m: BattleHistory.Model) {
    val games = m.entries.take(60).flatMap { it.match.games }.sortedByDescending { it.at }.take(20)
    list.addView(formCard(m, games).below(14))
    // 2.2: the newest loss of the player's own, straight into its redraft (owner 2026-12-16: "wheres the redraft?").
    m.entries.firstOrNull { it.who.you && it.match.win == false && Coach.can(it.match.first) }?.let { e ->
        val g = e.match.first
        val face = BattleUi.face(this, m.meta, g.you?.brawler ?: 0, 46, rim = BattleUi.LOSE)
        val title = listOfNotNull(getString(R.string.rd_title), BattleUi.map(m.meta, g.map)).joinToString(" · ")
        list.addView(RedraftUi.card(this, e.who.tag, g, face, title, "battles").below(12))
    }
    var left = BattleHistory.shown
    var rows = 0
    var day: java.time.LocalDate? = null
    for (s in m.sessions) {
        if (left <= 0) break
        val d = BattleUi.day(s.end)
        if (d != day) {
            day = d
            val that = m.sessions.filter { BattleUi.day(it.end) == d }
            val won = that.flatMap { it.games }
            list.addView(
                Ui.row(this).apply {
                    addView(Ui.text(this@battleList, BattleUi.dayName(this@battleList, d), 18f, bold = true, lines = 1).grow())
                    // 1.53: one session that day already shows the same record under it.
                    if (that.size > 1) addView(Ui.text(this@battleList, "${won.count { it.win == true }}–${won.count { it.win == false }}", 15f, Ui.MUTED, bold = true))
                }.below(20),
            )
        }
        list.addView(sessionHead(s, m.people.size > 1 && BattleHistory.who == BattleHistory.EVERYONE).below(10))
        for (match in s.matches) {
            if (left-- <= 0) break
            val read = if (match.win == false) m.reads[s.who.tag]?.get(match.first.t) else null
            list.addView(matchRow(s.who, match, m.meta, read).below(8))
            if (++rows == BattleHistory.AD_AFTER) BattleHistory.adAt = list.childCount
        }
    }
    if (m.entries.size > BattleHistory.shown) list.addView(
        Ui.button(this, getString(R.string.battles_more), gold = false) {
            BattleHistory.shown += BattleHistory.PAGE
            drawBattles(list, m)
        }.below(14),
    ) else keptLine()?.let { list.addView(it.below(16)) }
}

/** How it is going: the record, the win rate and K/D of these games, and the last twenty as blocks. */
private fun MainActivity.formCard(m: BattleHistory.Model, last: List<Battles.Game>): View = Ui.card(this, 10).apply {
    val games = m.entries.flatMap { it.match.games }
    val wins = games.count { it.win == true }
    val losses = games.count { it.win == false }
    val mine = games.mapNotNull { it.you }.filter { it.fought }
    addView(
        Ui.row(this@formCard, 12).apply {
            addView(
                Ui.column(this@formCard).apply {
                    addView(Ui.text(this@formCard, "$wins–$losses", 30f, if (wins >= losses) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1).apply { includeFontPadding = false })
                    addView(Ui.text(this@formCard, if (wins + losses > 0) getString(R.string.battles_won, BattleUi.percent(this@formCard, wins.toDouble() / (wins + losses))) else "", 12.5f, Ui.MUTED, lines = 1))
                }.grow(),
            )
            addView(
                Ui.column(this@formCard, 4).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    if (mine.isNotEmpty()) {
                        val k = mine.sumOf { it.kills }
                        val d = mine.sumOf { it.deaths }
                        addView(BattleUi.stat(this@formCard, R.drawable.fk_fist, getString(R.string.kd) + " " + Combat.ratio(k.toDouble() / maxOf(1, d)), 14.5f, if (k >= d) BattleUi.WIN else BattleUi.LOSE))
                    }
                    addView(BattleUi.stat(this@formCard, R.drawable.ic_star, BattleUi.whole(this@formCard, games.count { it.you?.star == true }), 14.5f, Ui.GOLD))
                },
            )
        },
    )
    if (last.size >= 3) addView(BattleUi.form(this@formCard, last.reversed().map { it.win }))
}

/** Who played, from when to when, the record and the elo it moved. */
private fun MainActivity.sessionHead(s: BattleHistory.Session, face: Boolean): View = Ui.row(this, 9).apply {
    if (face) {
        val icon = Ui.image(this@sessionHead, 30, 9)
        addView(icon)
        Ui.load(this@sessionHead, icon, s.who.icon)
    }
    val wins = s.games.count { it.win == true }
    val losses = s.games.count { it.win == false }
    addView(
        Ui.column(this@sessionHead).apply {
            if (face) addView(Ui.text(this@sessionHead, if (s.who.you) getString(R.string.you) else s.who.name, 14.5f, if (s.who.you || s.who.gold) Ui.GOLD else BattleUi.INK, bold = true, lines = 1))
            val span = if (s.games.size == 1) BattleUi.clock(this@sessionHead, s.start) else "${BattleUi.clock(this@sessionHead, s.start)} – ${BattleUi.clock(this@sessionHead, s.end)}"
            addView(Ui.text(this@sessionHead, span, 12.5f, Ui.MUTED, lines = 1))
        }.grow(),
    )
    val elo = if (s.games.any { it.ranked }) EloLog.moved(this@sessionHead, s.who.tag, s.start, s.end) else null
    val trophies = s.games.mapNotNull { it.trophies }.sum()
    if (elo != null && elo != 0) addView(BattleUi.stat(this@sessionHead, R.drawable.ic_ranked, BattleUi.signed(elo), 13.5f, if (elo > 0) BattleUi.WIN else BattleUi.LOSE))
    if (trophies != 0) addView(BattleUi.stat(this@sessionHead, R.drawable.ic_trophy, BattleUi.signed(trophies), 13.5f, if (trophies > 0) BattleUi.WIN else BattleUi.LOSE))
    addView(Ui.winBar(this@sessionHead, wins, wins + losses, 7).apply { layoutParams = LinearLayout.LayoutParams(Ui.px(this@sessionHead, 46), Ui.px(this@sessionHead, 7)) })
    addView(Ui.text(this@sessionHead, "$wins–$losses", 14.5f, BattleUi.INK, bold = true, lines = 1))
}

/** One match: the brawler, the map, who it was against, the score and the player's numbers. */
internal fun MainActivity.matchRow(who: BattleHistory.Person, m: Battles.Match, meta: Battles.Meta, read: Coach.Read? = null): View = FrameLayout(this).apply {
    val color = BattleUi.color(m.win)
    background = BattleUi.lit(this@matchRow, color)
    clipToOutline = true
    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    isClickable = true
    isFocusable = true
    setOnClickListener { openBattle(who.tag, m) }
    val g = m.first
    val column = Ui.column(this@matchRow)
    addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    column.addView(
        Ui.row(this@matchRow, 11).apply {
            setPaddingRelative(Ui.px(this@matchRow, 14), Ui.px(this@matchRow, 11), Ui.px(this@matchRow, 13), Ui.px(this@matchRow, 11))
            clipChildren = false
            addView(BattleUi.face(this@matchRow, meta, g.you?.brawler ?: 0, 52, m.star, color))
            addView(
                Ui.column(this@matchRow, 4).apply {
                    addView(Ui.text(this@matchRow, BattleUi.map(meta, g.map) ?: BattleUi.mode(this@matchRow, meta, g.mode) ?: "–", 15.5f, bold = true, lines = 1))
                    addView(
                        Ui.row(this@matchRow, 5).apply {
                            BattleUi.modeIcon(this@matchRow, meta, g.mode)?.let { url ->
                                val icon = Ui.image(this@matchRow, 15, 0).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
                                addView(icon)
                                Ui.load(this@matchRow, icon, url)
                            }
                            val line = listOfNotNull(BattleUi.mode(this@matchRow, meta, g.mode), m.seconds.takeIf { it > 0 }?.let { BattleUi.length(it) }).joinToString(" · ")
                            addView(Ui.text(this@matchRow, line, 12.5f, Ui.MUTED, lines = 1).grow())
                        },
                    )
                    if (g.foes.isNotEmpty()) addView(
                        Ui.row(this@matchRow, 3).apply {
                            addView(Ui.text(this@matchRow, "VS", 10.5f, Ui.MUTED, bold = true).apply { setPadding(0, 0, Ui.px(this@matchRow, 3), 0) })
                            for (p in g.foes.take(5)) addView(BattleUi.face(this@matchRow, meta, p.brawler, 24))
                            if (g.foes.size > 5) addView(Ui.text(this@matchRow, "+${g.foes.size - 5}", 11f, Ui.MUTED))
                        },
                    )
                }.grow(),
            )
            addView(
                Ui.column(this@matchRow, 3).apply {
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    val score = if (m.games.size > 1 || (m.set && !m.decided)) "${m.wins}–${m.losses}" else if (g.place > 0) "#${g.place}" else null
                    if (score != null) addView(Ui.text(this@matchRow, score, 21f, color, bold = true, lines = 1).apply {
                        includeFontPadding = false
                        gravity = Gravity.END
                    })
                    addView(Ui.text(this@matchRow, if (m.win == null && m.set) getString(R.string.battles_unfinished) else BattleUi.word(this@matchRow, m.win), if (score == null) 14f else 11f, color, bold = true, lines = 1).apply { gravity = Gravity.END })
                    if (m.fought.isNotEmpty()) addView(
                        Ui.row(this@matchRow, 8).apply {
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            addView(BattleUi.stat(this@matchRow, R.drawable.fk_fist, m.kills.toString()))
                            addView(BattleUi.stat(this@matchRow, R.drawable.fk_dead, m.deaths.toString()))
                        },
                    )
                    if (m.damage > 0) addView(BattleUi.stat(this@matchRow, R.drawable.fk_boom, Combat.short(m.damage), 12.5f, Ui.MUTED))
                    else g.trophies?.let { addView(BattleUi.stat(this@matchRow, R.drawable.ic_trophy, BattleUi.signed(it), 12.5f, if (it >= 0) BattleUi.WIN else BattleUi.LOSE)) }
                },
            )
        },
    )
    // 1.51: what the coach would have picked, under a lost match.
    read?.let { CoachUi.hint(this@matchRow, meta, it) }?.let { hint ->
        column.addView(Ui.line(this@matchRow))
        column.addView(hint.apply { setPaddingRelative(Ui.px(this@matchRow, 16), Ui.px(this@matchRow, 6), Ui.px(this@matchRow, 13), Ui.px(this@matchRow, 7)) })
    }
    addView(
        View(this@matchRow).apply { setBackgroundColor(color) },
        FrameLayout.LayoutParams(Ui.px(this@matchRow, 5), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START),
    )
}

internal fun MainActivity.openBattle(tag: String, m: Battles.Match) {
    Stats.event(this, "app_battle_open", mapOf("ranked" to m.first.ranked, "you" to (tag == Account.tag(this))))
    startActivity(
        Intent(this, BattleActivity::class.java)
            .putExtra(BattleActivity.TAG, tag)
            .putExtra(BattleActivity.GAMES, m.games.map { it.t }.toTypedArray()),
    )
}

// ------------------------------------------------------------------ the stats

/** One of the four parts of the stats (2.6), over the days picked. */
private fun MainActivity.battleStats(list: LinearLayout, m: BattleHistory.Model) {
    // A part with one row left in it is no part: the brawler or the map is already picked.
    val parts = listOfNotNull(
        BattleHistory.OVER to R.string.stats_overview,
        (BattleHistory.BRAWLERS to R.string.season_page_brawlers).takeIf { BattleHistory.brawler == null },
        (BattleHistory.MAPS to R.string.battles_maps).takeIf { BattleHistory.map == null },
        BattleHistory.RIVALS to R.string.stats_rivals,
    )
    if (parts.none { it.first == BattleHistory.part }) BattleHistory.part = BattleHistory.OVER
    list.addView(
        Ui.row(this).apply {
            for ((part, label) in parts) addView(
                pageTab(getString(label), BattleHistory.part == part) {
                    if (BattleHistory.part != part) {
                        BattleHistory.part = part
                        Stats.event(this@battleStats, "app_stats_part", mapOf("part" to part))
                        drawBattles(list, m)
                    }
                }.grow(),
            )
        }.below(10),
    )
    // One day from the calendar is already a period.
    if (BattleHistory.day == null) list.addView(
        Ui.row(this, 8).apply {
            for ((days, label) in listOf(0 to R.string.battles_all, 30 to R.string.period_month, 7 to R.string.period_week)) addView(
                Ui.chip(this@battleStats, getString(label), BattleHistory.days == days) {
                    if (BattleHistory.days != days) {
                        BattleHistory.days = days
                        Stats.event(this@battleStats, "app_stats_days", mapOf("days" to days))
                        drawBattles(list, m)
                    }
                }.grow(),
            )
        }.below(10),
    )
    val every = m.entries.flatMap { it.match.games }
    val from = if (BattleHistory.day == null && BattleHistory.days > 0) System.currentTimeMillis() - BattleHistory.days * 24L * 60 * 60 * 1000 else 0L
    val entries = if (from == 0L) m.entries else m.entries.filter { it.match.last.at >= from }
    if (entries.isEmpty()) {
        list.addView(Ui.card(this).apply { addView(Ui.text(this@battleStats, getString(R.string.battles_empty), 14.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }) }.below(12))
        return
    }
    val sum = BattleSums.of(entries.flatMap { it.match.games })
    when (BattleHistory.part) {
        BattleHistory.BRAWLERS -> statsBrawlers(list, m, sum)
        BattleHistory.MAPS -> statsMaps(list, m, sum)
        BattleHistory.RIVALS -> statsRivals(list, m, sum)
        else -> statsOver(list, m, entries, sum, every)
    }
}

/** What the games add up to, the form, the days and the bests. */
private fun MainActivity.statsOver(list: LinearLayout, m: BattleHistory.Model, entries: List<BattleHistory.Entry>, sum: BattleSums.Sum, every: List<Battles.Game>) {
    val one = { n: Double -> Combat.one(n) }

    // What they add up to.
    val decided = sum.wins + sum.losses
    val tiles = mutableListOf(
        BattleUi.tile(this, R.drawable.fk_battles, BattleUi.whole(this, sum.games), Ui.sentence(this, getString(R.string.stat_games))),
        BattleUi.tile(this, R.drawable.ic_trophy, if (decided > 0) BattleUi.percent(this, sum.wins.toDouble() / decided) else "–", getString(R.string.squad_rate), if (sum.wins * 2 >= decided) BattleUi.WIN else BattleUi.LOSE),
        BattleUi.tile(this, R.drawable.ic_star, BattleUi.whole(this, sum.stars), getString(R.string.stat_star), Ui.GOLD),
    )
    if (sum.fought > 0) {
        tiles += BattleUi.tile(this, R.drawable.fk_target, Combat.ratio(sum.kd), getString(R.string.kd), if (sum.kd >= 1) BattleUi.WIN else BattleUi.LOSE)
        tiles += BattleUi.tile(this, R.drawable.fk_fist, one(sum.kills.toDouble() / sum.fought), getString(R.string.stat_kills))
        tiles += BattleUi.tile(this, R.drawable.fk_dead, one(sum.deaths.toDouble() / sum.fought), getString(R.string.stat_deaths))
        tiles += BattleUi.tile(this, R.drawable.fk_boom, Combat.short((sum.damage / sum.fought).toInt()), getString(R.string.stat_damage_game))
        tiles += BattleUi.tile(this, R.drawable.fk_heal, Combat.short((sum.healing / sum.fought).toInt()), getString(R.string.stat_healing_game))
        tiles += BattleUi.tile(this, R.drawable.fk_tank, BattleUi.percent(this, sum.deathless.toDouble() / sum.fought), getString(R.string.stat_deathless))
    }
    list.addView(BattleUi.tiles(this, tiles).below(14))
    if (BattleHistory.day == null && BattleHistory.who != BattleHistory.EVERYONE) {
        FormUi.card(this, entries.map { it.match })?.let { list.addView(it.below(12)) }
        calendar(list, every)
    }

    // The best single games: a tap opens them.
    val best = listOf(
        Triple(R.string.record_kills, R.drawable.fk_fist, entries.flatMap { e -> e.match.games.map { Triple(e, it, it.you?.kills ?: -1) } }.maxByOrNull { it.third }),
        Triple(R.string.record_damage, R.drawable.fk_boom, entries.flatMap { e -> e.match.games.map { Triple(e, it, it.you?.damage ?: -1) } }.maxByOrNull { it.third }),
    ).filter { (it.third?.third ?: 0) > 0 }
    if (best.isNotEmpty()) list.addView(
        Ui.row(this, 8).apply {
            for ((label, icon, hit) in best) {
                val (e, g, n) = hit!!
                addView(
                    Ui.row(this@statsOver, 9).apply {
                        setBackgroundResource(R.drawable.card_surface)
                        val p = Ui.px(this@statsOver, 11)
                        setPadding(p, p, p, p)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { openBattle(e.who.tag, e.match) }
                        addView(BattleUi.face(this@statsOver, m.meta, g.you?.brawler ?: 0, 42))
                        addView(
                            Ui.column(this@statsOver).apply {
                                addView(Ui.text(this@statsOver, getString(label), 11.5f, Ui.MUTED, lines = 1))
                                addView(BattleUi.stat(this@statsOver, icon, if (n >= 1000) Combat.short(n) else n.toString(), 18f, Ui.GOLD))
                            }.grow(),
                        )
                    }.grow(),
                )
            }
        }.below(10),
    )

    // All-time bests stand on every game, so only where every game is counted.
    if (Ads.SOLD && BattleHistory.who == null && BattleHistory.days == 0) recordsCard(list, m, every)
    keptLine()?.let { list.addView(it.below(12)) }
}

/** Every brawler played; a tap shows the whole tab for that brawler (1.53). */
private fun MainActivity.statsBrawlers(list: LinearLayout, m: BattleHistory.Model, sum: BattleSums.Sum) {
    table(list, R.string.season_page_brawlers, R.string.battles_brawler_hint, sum.brawlers, m, { BattleUi.faceUrl(m.meta, it) }, { BattleUi.brawler(this, m.meta, it) }, round = true) { id ->
        BattleHistory.brawler = id
        BattleHistory.part = BattleHistory.OVER
        Stats.event(this, "app_battles_brawler")
        openPicked(list)
    }
}

/** The modes, and every map played; a tap shows the whole tab for that map (2.6). */
private fun MainActivity.statsMaps(list: LinearLayout, m: BattleHistory.Model, sum: BattleSums.Sum) {
    table(list, R.string.battles_maps, R.string.battles_map_hint, sum.maps, m, { m.meta.maps[it]?.icon }, { BattleUi.map(m.meta, it) ?: "–" }, round = true) { key ->
        BattleHistory.map = key
        BattleHistory.part = if (BattleHistory.brawler == null) BattleHistory.BRAWLERS else BattleHistory.OVER
        Stats.event(this, "app_battles_map")
        openPicked(list)
    }
    if (sum.modes.size > 1) table(list, R.string.by_mode, null, sum.modes, m, { BattleUi.modeIcon(this, m.meta, it) }, { BattleUi.mode(this, m.meta, it) ?: "–" }, round = false)
}

private fun MainActivity.openPicked(list: LinearLayout) {
    BattleHistory.shown = BattleHistory.PAGE
    (findViewById<View>(R.id.scroll_feed) as? android.widget.ScrollView)?.smoothScrollTo(0, 0)
    paintBattles(list)
}

/** Enemies, bans and team-mates. */
private fun MainActivity.statsRivals(list: LinearLayout, m: BattleHistory.Model, sum: BattleSums.Sum) {
    val before = list.childCount
    // Who it goes wrong against, and who it does not.
    val met = sum.foes.filter { it.value.games >= 4 }
    if (met.size >= 4) {
        val sorted = met.entries.sortedBy { it.value.wins.toDouble() / it.value.games }
        val half = minOf(5, sorted.size / 2)
        facesCard(list, R.string.battles_hard, R.drawable.pin_angry, m.meta, sorted.take(half).map { Triple(it.key, BattleUi.percent(this, it.value.wins.toDouble() / it.value.games), it.value.wins * 2 >= it.value.games) })
        facesCard(list, R.string.battles_easy, R.drawable.pin_lol, m.meta, sorted.takeLast(half).reversed().map { Triple(it.key, BattleUi.percent(this, it.value.wins.toDouble() / it.value.games), it.value.wins * 2 >= it.value.games) })
    }
    if (sum.banGames >= 3) facesCard(
        list, R.string.battles_bans, R.drawable.ic_banned, m.meta,
        sum.bans.entries.sortedByDescending { it.value }.take(6).map { Triple(it.key, BattleUi.percent(this, it.value.toDouble() / sum.banGames), null) },
        banned = true,
    )

    // 2.5: what the player's own bans came to.
    val own = sum.own.entries.filter { it.value.games >= 4 }.sortedByDescending { it.value.games }.take(5)
    if (own.size >= 2) facesCard(
        list, R.string.battles_own_bans, R.drawable.ic_banned, m.meta,
        own.map { Triple(it.key, BattleUi.percent(this, it.value.wins.toDouble() / it.value.games), it.value.wins * 2 >= it.value.games) },
        banned = true,
    )

    // The people on the team more than once.
    val mates = sum.mates.entries.filter { it.value.first.games >= 2 }.sortedByDescending { it.value.first.games }.take(6)
    if (mates.isNotEmpty()) list.addView(
        Ui.card(this, 2).apply {
            addView(Ui.heading(this@statsRivals, R.drawable.fk_club, getString(R.string.battles_mates)))
            for ((tag, v) in mates) addView(
                Ui.row(this@statsRivals, 10).apply {
                    minimumHeight = Ui.px(this@statsRivals, 44)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { webTabs.openProfile(tag) }
                    addView(Ui.text(this@statsRivals, v.second, 15f, bold = true, lines = 1).grow())
                    addView(Ui.text(this@statsRivals, getString(R.string.games_n, v.first.games), 12.5f, Ui.MUTED))
                    rate(v.first)
                },
            )
        }.below(12),
    )
    if (list.childCount == before) list.addView(Ui.card(this).apply { addView(Ui.text(this@statsRivals, getString(R.string.season_few_games), 14.5f, Ui.MUTED)) }.below(12))
}

/** Every day played (2.0, HeatView): the last hundred days, or all a Supporter has kept. A tap opens the day. */
private fun MainActivity.calendar(list: LinearLayout, games: List<Battles.Game>) {
    val days = HeatView.days(games)
    if (days.size < 2) return
    val today = java.time.LocalDate.now()
    val shown = today.minusWeeks(HeatView.WEEKS - 1L)
    val first = minOf(days.keys.min(), shown)
    val card = Ui.card(this, 10)
    card.addView(Ui.heading(this, R.drawable.fk_calendar, getString(R.string.year_days, days.size)))
    val strip = android.widget.HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
    }
    card.addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    // The card's width less its padding and the page's, shared by fifteen weeks.
    val cell = (resources.displayMetrics.widthPixels - Ui.px(this, 40 + 28)) / HeatView.WEEKS.toFloat()
    strip.addView(
        HeatView(this, days, first, today, cell) { day ->
            Stats.event(this, "app_battles_day")
            BattleHistory.day = day
            BattleHistory.view = BattleHistory.LIST
            BattleHistory.shown = BattleHistory.PAGE
            (findViewById<View>(R.id.scroll_feed) as? android.widget.ScrollView)?.smoothScrollTo(0, 0)
            paintBattles(list)
        },
    )
    strip.post { strip.fullScroll(if (strip.layoutDirection == View.LAYOUT_DIRECTION_RTL) View.FOCUS_LEFT else View.FOCUS_RIGHT) }
    val best = days.entries.filter { it.value.games >= 4 }.maxWithOrNull(compareBy({ it.value.wins - (it.value.games - it.value.wins) }, { it.key }))
    card.addView(
        Ui.text(
            this,
            if (best != null && best.value.wins * 2 > best.value.games) getString(R.string.heat_best, HeatView.dayName(this, best.key), "${best.value.wins}–${best.value.games - best.value.wins}") else getString(R.string.heat_tap),
            13f, Ui.MUTED, lines = 2,
        ),
    )
    list.addView(card.below(12))
}

/**
 * All-time bests (1.53), a Supporter perk: over every game kept, the best
 * day, brawler and map (BattleSums.records). Everyone else sees the same card
 * with the numbers hidden, and a tap to the Supporter page.
 */
private fun MainActivity.recordsCard(list: LinearLayout, m: BattleHistory.Model, games: List<Battles.Game>) {
    val on = Supporter.active(this)
    val r = BattleSums.records(games, java.time.ZoneId.systemDefault())
    if (on && !r.any) return
    val locale = AppLang.locale(AppLang.current(this))
    val dayFormat = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale)
    fun line(rate: BattleSums.Rate) = "${rate.wins}–${rate.games - rate.wins}"
    val rows = listOf(
        Triple(R.drawable.fk_podium, getString(R.string.records_best_day), r.bestDay?.let { (d, rate) -> "${d.format(dayFormat)} · ${line(rate)}" }),
        Triple(R.drawable.fk_map, r.bestMap?.let { getString(R.string.records_best_map, BattleUi.map(m.meta, it.first) ?: it.first) } ?: getString(R.string.records_best_map, "…"),
            r.bestMap?.let { (_, rate) -> "${BattleUi.percent(this, rate.wins.toDouble() / rate.games)} · ${line(rate)}" }),
    )
    list.addView(
        Ui.card(this, 2).apply {
            addView(Ui.heading(this@recordsCard, R.drawable.fk_crown, getString(R.string.records_title)))
            for ((icon, label, value) in rows) {
                if (on && value == null) continue
                addView(
                    Ui.row(this@recordsCard, 10).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = Ui.px(this@recordsCard, 40)
                        addView(Ui.icon(this@recordsCard, icon, 26))
                        addView(Ui.text(this@recordsCard, label, 14f, Ui.MUTED, lines = 1).grow())
                        addView(Ui.text(this@recordsCard, if (on) value!! else "• • •", 14.5f, Ui.GOLD, bold = true, lines = 1))
                    },
                )
            }
            val best = r.bestBrawler
            if (on && best != null) addView(
                Ui.row(this@recordsCard, 10).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = Ui.px(this@recordsCard, 44)
                    addView(BattleUi.face(this@recordsCard, m.meta, best.first, 30))
                    addView(Ui.text(this@recordsCard, getString(R.string.records_best_brawler, BattleUi.brawler(this@recordsCard, m.meta, best.first)), 14f, Ui.MUTED, lines = 1).grow())
                    addView(Ui.text(this@recordsCard, "${BattleUi.percent(this@recordsCard, best.second.wins.toDouble() / best.second.games)} · ${line(best.second)}", 14.5f, Ui.GOLD, bold = true, lines = 1))
                },
            )
            if (!on) {
                addView(Ui.text(this@recordsCard, getString(R.string.records_locked), 13f, Ui.MUTED).below(4))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    Stats.event(this@recordsCard, "app_records_offer")
                    supporterOffer("records", getString(R.string.records_offer))
                }
            }
        }.below(12),
    )
}

private fun LinearLayout.rate(r: BattleSums.Rate) {
    val share = if (r.games > 0) r.wins.toDouble() / r.games else 0.0
    addView(
        Ui.text(context, BattleUi.percent(context, share), 15.5f, if (share >= 0.5) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1).apply {
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(Ui.px(context, 54), LinearLayout.LayoutParams.WRAP_CONTENT)
        },
    )
}

/** Rows of a table before "Show all". */
private const val ROWS = 8

/** Games, record bar, K/D and win rate for each mode, brawler or map, most played first. */
private fun <K> MainActivity.table(list: LinearLayout, title: Int, hint: Int?, rows: Map<K, BattleSums.Rate>, m: BattleHistory.Model, icon: (K) -> String?, name: (K) -> String, round: Boolean, onTap: ((K) -> Unit)? = null) {
    val sorted = rows.entries.filter { it.value.games > 0 }.sortedByDescending { it.value.games }
    if (sorted.isEmpty()) return
    val shown = if (title in BattleHistory.full || sorted.size <= ROWS + 1) sorted else sorted.take(ROWS)
    list.addView(
        Ui.card(this, 0).apply {
            addView(Ui.text(this@table, getString(title), 17f, bold = true).apply { setPadding(0, 0, 0, Ui.px(this@table, 4)) })
            if (hint != null) addView(Ui.text(this@table, getString(hint), 12.5f, Ui.MUTED).apply { setPadding(0, 0, 0, Ui.px(this@table, 4)) })
            for ((i, e) in shown.withIndex()) {
                if (i > 0) addView(Ui.line(this@table))
                addView(
                    Ui.row(this@table, 10).apply {
                        minimumHeight = Ui.px(this@table, if (round) 54 else 48)
                        if (onTap != null) {
                            isClickable = true
                            isFocusable = true
                            setBackgroundResource(android.R.drawable.list_selector_background)
                            setOnClickListener { onTap(e.key) }
                        }
                        icon(e.key)?.let { url ->
                            val view = Ui.image(this@table, if (round) 38 else 24, if (round) 10 else 0).apply { if (!round) scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
                            addView(view)
                            Ui.load(this@table, view, url)
                        }
                        addView(
                            Ui.column(this@table, 4).apply {
                                addView(Ui.text(this@table, name(e.key), 14.5f, bold = true, lines = 1))
                                addView(Ui.winBar(this@table, e.value.wins, e.value.games, 6))
                            }.grow(),
                        )
                        addView(
                            Ui.column(this@table).apply {
                                gravity = Gravity.END
                                layoutParams = LinearLayout.LayoutParams(Ui.px(this@table, 62), LinearLayout.LayoutParams.WRAP_CONTENT)
                                addView(Ui.text(this@table, "${e.value.wins}–${e.value.games - e.value.wins}", 13f, Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.END })
                                if (e.value.fought > 0) addView(Ui.text(this@table, getString(R.string.kd) + " " + Combat.ratio(e.value.kills.toDouble() / maxOf(1, e.value.deaths)), 11.5f, Ui.MUTED, lines = 1).apply { gravity = Gravity.END })
                            },
                        )
                        rate(e.value)
                    },
                )
            }
            if (shown.size < sorted.size) addView(
                Ui.button(this@table, getString(R.string.show_all, sorted.size), gold = false) {
                    BattleHistory.full += title
                    drawBattles(list, m)
                }.below(8),
            )
        }.below(12),
    )
}

/** Faces in a row with a number under each. */
private fun MainActivity.facesCard(list: LinearLayout, title: Int, icon: Int, meta: Battles.Meta, rows: List<Triple<Int, String, Boolean?>>, banned: Boolean = false) {
    if (rows.isEmpty()) return
    list.addView(
        Ui.card(this, 10).apply {
            addView(Ui.heading(this@facesCard, icon, getString(title)))
            addView(
                Ui.row(this@facesCard, 6).apply {
                    for ((id, value, good) in rows) addView(
                        Ui.column(this@facesCard, 4).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            addView(BattleUi.face(this@facesCard, meta, id, 46, banned = banned))
                            addView(Ui.text(this@facesCard, value, 13f, if (good == null) BattleUi.INK else if (good) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                        }.grow(),
                    )
                    for (i in rows.size until 5) addView(View(this@facesCard).grow())
                },
            )
        }.below(12),
    )
}
