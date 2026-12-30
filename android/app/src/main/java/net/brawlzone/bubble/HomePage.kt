package net.brawlzone.bubble

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import java.text.NumberFormat

/**
 * Home (1.50, owner 2026-12-10: "home page is kinda all over the place,
 * maybe don't show the today and last games in there").
 *
 * Twelve cards in a column became five things: where you stand (the rank),
 * Play, a grid of what there is to do today (the daily challenge, the
 * giveaway, the Bubble Pass, a free reward), the best picks in Ranked right
 * now, and the squad. Today's numbers and the last games live in Battle
 * History; what the player's own games say stays below.
 */
internal object HomePage {
    /** The mode whose picks are open on Home; null is every mode. */
    var mode: String? = null
    /** The player's card is on its way. */
    var asking = false
    /** The map guide is being asked for. */
    var readingMaps = false
}

/** The rank, and the way to everything behind it. */
internal fun MainActivity.paintHomeHero(me: Me.Data?, tag: String) {
    val box = findViewById<LinearLayout>(R.id.home_hero)
    box.removeAllViews()
    if (tag.isEmpty() || me?.rank == null) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val card = Rating.last(this, tag)?.takeIf { it.ready }
    refreshCard(tag)
    box.addView(
        rankHero(me, card = card).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                SeasonPages.page = SeasonPages.RANK
                selectTab(Tabs.SEASON)
                paintSeasonPages()
            }
        },
    )
    gameType(box)
}

/**
 * The rank on its own colour (Home and Season's Rank page): the badge, the
 * name, the elo, how far the next one is and when it comes at this pace, with
 * the season's most played brawler beside it.
 */
internal fun MainActivity.rankHero(me: Me.Data, badgeSize: Int = 64, card: Rating.Data? = null): FrameLayout {
    val fmt = NumberFormat.getIntegerInstance(BattleUi.locale(this))
    val (frame, body) = Ui.hero(this, Ui.rankColor(me.rankIndex))
    frame.minimumHeight = Ui.px(this, if (card != null) 190 else 172)
    if (card != null) heroCard(frame, card) else Ui.heroArt(this, frame, SeasonData.last(this, SeasonPages.NOW)?.hero, 168)
    body.addView(
        Ui.row(this, 12).apply {
            val tight = Ui.room(this@rankHero) < 350
            val badge = Ui.image(this@rankHero, if (tight) 44 else badgeSize, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            addView(badge)
            Ui.load(this@rankHero, badge, me.rankIcon)
            addView(
                Ui.column(this@rankHero).apply {
                    addView(Ui.text(this@rankHero, me.rank ?: "", if (tight) 18f else 22f, bold = true, lines = 2).apply { includeFontPadding = false })
                    me.elo?.let { addView(Ui.text(this@rankHero, getString(R.string.widget_elo, fmt.format(it)), 15f, 0xFFFFE6A8.toInt(), bold = true, lines = 1)) }
                }.grow(),
            )
        },
    )
    body.addView(
        Ui.row(this, 8).apply {
            below(4)
            addView(Ui.bar(this@rankHero, me.share ?: 1.0, Ui.GOLD, 12).apply { layoutParams = LinearLayout.LayoutParams(0, Ui.px(this@rankHero, 12), 1f) })
            if (me.next != null) {
                val next = Ui.image(this@rankHero, 30, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                addView(next)
                Ui.load(this@rankHero, next, Ranks.badge(me.rankIndex + 1))
            }
        },
    )
    body.addView(Ui.text(this, toNextRank(me), 14f, bold = true, lines = 2))
    Rivals.forecast(this, me, Alerts.last(this)?.season?.number)?.let {
        body.addView(Ui.text(this, Icons.plain(getString(R.string.forecast_line, it.rank, Rivals.dayLabel(this, it.day))), 12.5f, 0xFFE4EAFF.toInt(), lines = 2))
    }
    return frame
}

/** The player's own card, asked for again when the one on the phone is half an hour old. */
private fun MainActivity.refreshCard(tag: String) {
    if (HomePage.asking || !Rating.stale(this, tag)) return
    HomePage.asking = true
    val app = applicationContext
    Thread {
        val before = Rating.last(app, tag)
        val got = runCatching { Rating.fetch(app, tag) }.getOrNull()
        runOnUiThread {
            HomePage.asking = false
            if (got != null && got != before && !isFinishing && !isDestroyed) paintHomeHero(Me.last(this), Account.tag(this))
        }
    }.start()
}

/**
 * The Player Card at the side of Home's rank (2.0), where the season's
 * brawler stood. Face down and knocking until it has been opened once.
 */
private fun MainActivity.heroCard(frame: FrameLayout, card: Rating.Data) {
    val room = Ui.room(this)
    val wide = if (room < 340) 92 else if (room < 380) 106 else 118
    val opened = Rating.opened(this, card.tag)
    val view = PlayerCardView(this, compact = true).apply {
        show(this@heroCard, card, Rating.finish(this@heroCard, card))
        faceUp = opened
        alive = true
        rotation = 4f
        tilt(0.25f, 0.15f)
        isClickable = true
        isFocusable = true
        contentDescription = getString(R.string.card_title)
        setOnClickListener { PlayerCardActivity.open(this@heroCard, card.tag, "home") }
    }
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        clipChildren = false
        addView(view, LinearLayout.LayoutParams(Ui.px(this@heroCard, wide), Ui.px(this@heroCard, wide * PlayerCardView.H / PlayerCardView.W)))
    }
    frame.addView(
        box, 0,
        FrameLayout.LayoutParams(Ui.px(this, wide + 20), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = Ui.px(this@heroCard, 4) },
    )
    (frame.getChildAt(frame.childCount - 1) as? LinearLayout)?.let {
        it.setPaddingRelative(it.paddingStart, it.paddingTop, Ui.px(this, wide + 24), it.paddingBottom)
        // The words are above the card in the frame: without this their empty side took the card's taps.
        it.isClickable = false
    }
    if (opened) return
    val knock = android.animation.ObjectAnimator.ofFloat(view, View.ROTATION, 4f, 10f, -3f, 8f, 1f, 4f).apply {
        duration = 800
        startDelay = 900
        repeatCount = 3
    }
    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = knock.start()
        override fun onViewDetachedFromWindow(v: View) = knock.cancel()
    })
}

/** "≈4 wins to Mythic II". */
internal fun MainActivity.toNextRank(me: Me.Data): String = when {
    me.next == null -> getString(R.string.widget_rank_top)
    me.winsToNext != null && me.winsToNext >= 2 -> getString(R.string.widget_rank_wins, me.winsToNext, me.next)
    me.toNext != null -> getString(R.string.widget_rank_elo_to, NumberFormat.getIntegerInstance(BattleUi.locale(this)).format(me.toNext), me.next)
    else -> ""
}

/** What there is to do today: four tiles, two to a row. */
internal fun MainActivity.paintHomeTiles() {
    val box = findViewById<LinearLayout>(R.id.home_tiles)
    if (Giveaway.stale(this)) {
        val app = applicationContext
        Thread {
            if (runCatching { Giveaway.fetch(app) }.getOrDefault(false)) runOnUiThread {
                if (!isFinishing && !isDestroyed) paintHomeTiles()
            }
        }.start()
    }
    val tiles = mutableListOf<HomeTile>()

    val done = Daily.results(this)
    val left = Daily.MODES.size - done.size
    val streak = Daily.streak(this)
    tiles += HomeTile(
        getString(R.string.daily_title),
        if (left == 0) getString(R.string.home_daily_done) else getString(R.string.home_daily_left, left),
        R.drawable.fk_daily, 0xFF1F6FB8.toInt(), lit = left > 0,
        badge = if (streak > 0) streak.toString() else null,
    ) { selectTab(Tabs.DAILY) }

    Giveaway.last(this)?.takeIf { it.live || it.winners.isNotEmpty() || it.past.any { p -> p.second.isNotEmpty() } }?.let { g ->
        tiles += HomeTile(
            getString(R.string.giveaway_title),
            when {
                // 1.53: Supporters are in every draw by themselves.
                g.live && Supporter.active(this) -> g.next?.let { getString(R.string.giveaway_in_next, Giveaway.until(this, it)) } ?: getString(R.string.giveaway_in)
                g.live -> g.next?.let { getString(R.string.giveaway_next, Giveaway.until(this, it)) } ?: getString(R.string.giveaway_enter)
                else -> getString(R.string.giveaway_see)
            },
            R.drawable.fk_starrdrop, 0xFF6B2FB3.toInt(), lit = g.live, url = g.art.takeIf { g.live },
        ) {
            Stats.event(this, "app_giveaway_open", mapOf("live" to g.live))
            selectTab(Tabs.GIVEAWAY)
        }
    }

    Pass.week(this)?.let { week ->
        tiles += HomeTile(
            Ui.sentence(this, getString(R.string.pass_caption)),
            if (week.left == 0) getString(R.string.pass_card_done, week.tier) else getString(R.string.pass_card_tier, week.tier, week.left),
            R.drawable.fk_quest, 0xFF4A3BB0.toInt(),
            share = if (week.tier >= Pass.TIERS) 1.0 else week.xpInTier.toDouble() / Pass.XP_PER_TIER,
        ) { startActivity(Intent(this, PassActivity::class.java)) }
    }

    Alerts.last(this)?.rewards?.firstOrNull()?.let { r ->
        tiles += HomeTile(
            getString(R.string.widget_small_name), r.name,
            R.drawable.fk_gift, 0xFF9A5A12.toInt(),
        ) {
            Stats.event(this, "app_home_reward")
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url))) }
        }
    }
    // 2.1: a draft against the app (Outdraft). 2.2: this week's five maps once there is a tag to keep the points under.
    tiles += if (Account.tag(this).isNotEmpty()) HomeTile(
        getString(R.string.wk_title), WeeklyUi.line(this),
        R.drawable.fk_draft, 0xFFB0324A.toInt(), lit = !WeeklyUi.done(this),
    ) { WeeklyActivity.open(this, "home") } else HomeTile(
        getString(R.string.od_title),
        Outdraft.best(this).let { if (it > 0) "${getString(R.string.od_best)}: $it" else getString(R.string.od_sub) },
        R.drawable.fk_draft, 0xFFB0324A.toInt(), lit = Outdraft.played(this) == 0,
    ) { OutdraftActivity.open(this, "home") }
    // 2.6: the draft reader had a page only Settings led to.
    if (DraftReader.supported()) tiles += HomeTile(
        getString(R.string.reader_title), getString(R.string.reader_row),
        R.drawable.fk_target, 0xFF17705F.toInt(),
    ) { ReaderActivity.open(this, "home") }
    // 2.7: the player's numbers over the game, free for everyone.
    tiles += HomeTile(
        getString(R.string.bar_title), "${getString(R.string.season_page_rank)}, ${getString(R.string.day_today)}, ${getString(R.string.kd)}",
        R.drawable.fk_podium, 0xFF1C6A8A.toInt(), lit = !GameBar.seen(this),
    ) { BarActivity.open(this, "home") }
    // 2.7: with the reader comes recording, a Supporter's.
    if (DraftReader.supported() && DraftReader.allowed(this)) tiles += HomeTile(
        getString(R.string.record_title), getString(if (DraftReader.recordingNow) R.string.record_stop else R.string.record_start),
        R.drawable.fk_eyes, 0xFFA3303F.toInt(), lit = DraftReader.recordingNow,
    ) { DraftReader.record(this, "home") }
    box.removeAllViews()
    box.addView(homeGrid(tiles))
    gameType(box)
}

/** The best brawlers in Ranked right now, for every mode or one of them. */
internal fun MainActivity.paintHomePicks() {
    val box = findViewById<LinearLayout>(R.id.home_picks)
    box.removeAllViews()
    val data = Alerts.last(this)
    val modes = data?.modes.orEmpty().filter { it.top.size >= 3 }
    val open = modes.firstOrNull { it.key == HomePage.mode }
    val top = (open?.top ?: data?.metaAll).orEmpty().take(5)
    if (top.size < 3) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    box.addView(
        Ui.card(this, 12).apply {
            addView(Ui.heading(this@paintHomePicks, R.drawable.ic_ranked, Ui.sentence(this@paintHomePicks, getString(R.string.widget_meta_label)), getString(R.string.tab_builds)) { selectTab(Tabs.BUILDS) })
            if (modes.isNotEmpty()) addView(
                Ui.strip(this@paintHomePicks, 8) {
                    addView(Ui.chip(this@paintHomePicks, getString(R.string.battles_all), open == null) { pickMode(null) })
                    for (m in modes) addView(
                        FrameLayout(this@paintHomePicks).apply {
                            val on = m.key == open?.key
                            background = Ui.rounded(this@paintHomePicks, if (on) Ui.GOLD else getColor(R.color.surface_2), 12)
                            layoutParams = LinearLayout.LayoutParams(Ui.px(this@paintHomePicks, 48), Ui.px(this@paintHomePicks, 44))
                            contentDescription = m.label
                            isClickable = true
                            isFocusable = true
                            isSelected = on
                            setOnClickListener { pickMode(m.key) }
                            val icon = Ui.image(this@paintHomePicks, 28, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                            addView(icon, FrameLayout.LayoutParams(Ui.px(this@paintHomePicks, 28), Ui.px(this@paintHomePicks, 28), Gravity.CENTER))
                            Ui.load(this@paintHomePicks, icon, m.icon)
                        },
                    )
                },
            )
            addView(
                Ui.row(this@paintHomePicks, 6).apply {
                    gravity = Gravity.TOP
                    for (p in top) addView(
                        Ui.column(this@paintHomePicks, 3).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            isClickable = true
                            isFocusable = true
                            setOnClickListener { webTabs.openBuild(p.brawlerId) }
                            val face = Ui.image(this@paintHomePicks, 54, 13)
                            face.background = Ui.rounded(this@paintHomePicks, getColor(R.color.surface_3), 13, 2, if (p.tier == "S") Ui.GOLD else Ui.OUTLINE)
                            addView(face)
                            Ui.load(this@paintHomePicks, face, p.imageUrl)
                            addView(Ui.text(this@paintHomePicks, p.name, 11.5f, BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                            addView(Ui.text(this@paintHomePicks, if (p.winRate > 1) "${Math.round(p.winRate)}%" else BattleUi.percent(this@paintHomePicks, p.winRate), 12.5f, BattleUi.WIN, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                        }.grow(),
                    )
                },
            )
            homeMaps(open?.key)?.let {
                addView(Ui.caption(this@paintHomePicks, getString(R.string.home_maps)))
                addView(it)
            }
            addView(
                Ui.row(this@paintHomePicks, 8).apply {
                    addView(Ui.button(this@paintHomePicks, getString(R.string.mapguide_all), gold = false) { MapsActivity.open(this@paintHomePicks, "home") }.grow())
                    if (Account.tag(this@paintHomePicks).isNotEmpty()) addView(Ui.button(this@paintHomePicks, getString(R.string.pool_title), gold = false) { PoolActivity.open(this@paintHomePicks, "home") }.grow())
                },
            )
        },
    )
    gameType(box)
}

/**
 * The mode's Ranked maps, each with its three best picks (2.6): a draft is on
 * one map, and the list above is over all of them. With every mode open, the
 * maps the player was on last. A tap opens the map in the guide.
 */
private fun MainActivity.homeMaps(mode: String?): View? {
    val rank = DraftReader.rank(this)
    if (MapGuide.stale(this, rank) && !HomePage.readingMaps) {
        HomePage.readingMaps = true
        val app = applicationContext
        val had = MapGuide.last(this, rank)
        Thread {
            val got = runCatching { MapGuide.fetch(app, rank) }.getOrNull()
            runOnUiThread {
                // Still stale without an answer: the next open of the app asks again, not the next paint.
                if (got != null && got !== had) {
                    HomePage.readingMaps = false
                    if (!isFinishing && !isDestroyed) paintHomePicks()
                }
            }
        }.start()
    }
    val guide = MapGuide.last(this, rank) ?: return null
    val maps = if (mode != null) guide.maps.filter { it.mode == mode }
    else Tally.battles(this, Account.tag(this)).sortedByDescending { it.at }.mapNotNull { it.mapKey }.distinct().mapNotNull { guide.map(it) }.distinct().take(6)
    if (maps.isEmpty()) return null
    return Ui.strip(this, 8) {
        for (m in maps) addView(
            Ui.column(this@homeMaps, 6).apply {
                layoutParams = LinearLayout.LayoutParams(Ui.px(this@homeMaps, 138), LinearLayout.LayoutParams.WRAP_CONTENT)
                background = Ui.rounded(this@homeMaps, getColor(R.color.surface_2), 14)
                val p = Ui.px(this@homeMaps, 9)
                setPadding(p, p, p, p)
                isClickable = true
                isFocusable = true
                contentDescription = m.name
                setOnClickListener {
                    Stats.event(this@homeMaps, "app_home_map", mapOf("map" to m.key))
                    MapsActivity.open(this@homeMaps, "home_map", m.key)
                }
                addView(Ui.text(this@homeMaps, m.name, 13f, bold = true, lines = 1))
                addView(
                    Ui.row(this@homeMaps, 5).apply {
                        for (pick in m.picks.take(3)) addView(
                            Ui.image(this@homeMaps, 36, 9).also { Ui.load(this@homeMaps, it, guide.brawlers[pick.id]?.icon) },
                        )
                    },
                )
            },
        )
    }
}

private fun MainActivity.pickMode(key: String?) {
    HomePage.mode = key
    Stats.event(this, "app_home_mode", mapOf("mode" to (key ?: "all")))
    paintHomePicks()
}

/** The squad at a glance: who plays now, whose week is going well. A tap opens the friend. */
internal fun MainActivity.paintHomeSquad(tag: String) {
    val box = findViewById<LinearLayout>(R.id.home_squad)
    box.removeAllViews()
    if (tag.isEmpty()) {
        box.visibility = View.GONE
        return
    }
    box.visibility = View.VISIBLE
    val friends = Friends.ladder(this).filter { !it.you }
    if (friends.isEmpty()) {
        box.addView(
            Ui.card(this, 10).apply {
                addView(Ui.heading(this@paintHomeSquad, R.drawable.fk_club, getString(R.string.squad_title)))
                addView(Ui.text(this@paintHomeSquad, getString(R.string.home_squad_body), 13.5f, Ui.MUTED))
                addView(Ui.button(this@paintHomeSquad, getString(R.string.friends_add), gold = false) { selectTab(Tabs.SQUAD) })
            },
        )
        gameType(box)
        return
    }
    box.addView(
        Ui.card(this, 10).apply {
            addView(Ui.heading(this@paintHomeSquad, R.drawable.fk_club, getString(R.string.tab_squad), getString(R.string.widget_rewards_link)) { selectTab(Tabs.SQUAD) })
            addView(
                Ui.strip(this@paintHomeSquad, 10) {
                    // Whoever is on comes first.
                    for (row in friends.sortedByDescending { Online.playingNow(this@paintHomeSquad, it.data.tag) }) addView(friendTile(row))
                },
            )
        },
    )
    gameType(box)
}

private fun MainActivity.friendTile(row: Friends.Row): View = Ui.column(this, 3).apply {
    val d = row.data
    val on = Online.playingNow(this@friendTile, d.tag)
    layoutParams = LinearLayout.LayoutParams(Ui.px(this@friendTile, 92), LinearLayout.LayoutParams.WRAP_CONTENT)
    gravity = Gravity.CENTER_HORIZONTAL
    background = Ui.rounded(this@friendTile, getColor(R.color.surface_2), 14, 2, if (on) BattleUi.WIN else Ui.OUTLINE)
    setPadding(Ui.px(this@friendTile, 6), Ui.px(this@friendTile, 9), Ui.px(this@friendTile, 6), Ui.px(this@friendTile, 9))
    isClickable = true
    isFocusable = true
    setOnClickListener { friendSheet(row) }
    addView(Rings.portrait(this@friendTile, d.iconUrl, Rings.shown(d.supporter, d.ring), 46, 13))
    addView(Ui.text(this@friendTile, d.name, 12.5f, if (d.supporter) Supporter.GOLD else BattleUi.INK, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
    val mark = FriendMarks.mark(this@friendTile, d.tag)
    val line = when {
        on -> getString(R.string.online_now).removePrefix("● ")
        mark.isNotEmpty() -> mark
        row.weekWins + row.weekLosses > 0 -> "${row.weekWins}–${row.weekLosses}"
        else -> d.rank ?: "–"
    }
    addView(Ui.text(this@friendTile, line, 11.5f, if (on) BattleUi.WIN else Ui.MUTED, bold = on || mark.isNotEmpty(), lines = 1).apply { gravity = Gravity.CENTER })
}
