package net.brawlzone.bubble

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import net.brawlzone.bubble.Ui.below
import net.brawlzone.bubble.Ui.grow
import kotlin.math.roundToInt

/**
 * What the coach says (1.51): on a match's page, what could have been picked
 * and why; in Battle History's Coach view, what the last matches add up to.
 */
internal object CoachUi {

    private fun name(a: Activity, meta: Battles.Meta, id: Int) = BattleUi.brawler(a, meta, id)
    private fun names(a: Activity, meta: Battles.Meta, ids: List<Int>) = ids.joinToString(", ") { name(a, meta, it) }
    private fun share(a: Activity, points: Double) = BattleUi.percent(a, points / 100)

    /** A picture and a line of text, for the reasons. */
    private fun reason(a: Activity, icon: Int, text: CharSequence): View = Ui.row(a, 7).apply {
        gravity = Gravity.TOP
        addView(Ui.icon(a, icon, 17))
        addView(Ui.text(a, text, 13f, Ui.MUTED).grow())
    }

    /** One pick: who, why, and the draft's chance with it. */
    private fun option(a: Activity, meta: Battles.Meta, read: Coach.Read, p: Coach.Pick, record: BattleSums.Rate?): View = Ui.row(a, 11).apply {
        gravity = Gravity.TOP
        background = Ui.rounded(a, a.getColor(R.color.surface_2), 14, 2)
        val pad = Ui.px(a, 10)
        setPadding(pad, pad, pad, pad)
        addView(BattleUi.face(a, meta, p.id, 50, rim = BattleUi.WIN))
        addView(
            Ui.column(a, 4).apply {
                addView(Ui.text(a, name(a, meta, p.id), 16.5f, bold = true, lines = 1))
                if (p.map != null) addView(
                    reason(
                        a, R.drawable.fk_map,
                        read.pick.map?.let { a.getString(R.string.coach_map, share(a, p.map), name(a, meta, read.pick.id), share(a, it)) }
                            ?: a.getString(R.string.coach_map_only, share(a, p.map)),
                    ),
                )
                if (p.beats.isNotEmpty()) addView(reason(a, R.drawable.fk_fist, a.getString(R.string.coach_beats, names(a, meta, p.beats.map { it.id }))))
                if (p.mate != null) addView(reason(a, R.drawable.fk_club, a.getString(R.string.coach_with, name(a, meta, p.mate.id))))
                if (record != null && record.games >= 2) addView(reason(a, R.drawable.fk_podium, a.getString(R.string.battle_record) + " " + "${record.wins}–${record.games - record.wins}"))
            }.grow(),
        )
        addView(
            Ui.column(a).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(Ui.text(a, share(a, p.chance), 21f, BattleUi.WIN, bold = true, lines = 1).apply {
                    includeFontPadding = false
                    gravity = Gravity.END
                })
                addView(Ui.text(a, "+" + (p.chance.roundToInt() - read.chance.roundToInt()).coerceAtLeast(1), 12.5f, Ui.MUTED, bold = true, lines = 1).apply { gravity = Gravity.END })
            },
        )
    }

    /** The match page's card. [own]: the player's own match, so it can say "you". */
    fun card(a: Activity, meta: Battles.Meta, games: List<Battles.Game>, win: Boolean?, read: Coach.Read, sums: BattleSums.Sum, own: Boolean): View = Ui.card(a, 12).apply {
        addView(Ui.heading(a, R.drawable.pin_brain, a.getString(R.string.coach_title)))
        val share = read.chance.roundToInt()
        addView(BattleUi.duel(a, a.getString(R.string.battle_chance), share, 100 - share) { BattleUi.percent(a, it / 100.0) })
        val verdict = when {
            win == null || !own -> null
            win && share >= Coach.EVEN_TO -> R.string.last_v_draftWon
            win && share <= Coach.EVEN_FROM -> R.string.last_v_upset
            !win && share <= Coach.EVEN_FROM -> R.string.last_v_draftLost
            !win && share >= Coach.EVEN_TO -> R.string.last_v_playLost
            else -> R.string.last_v_even
        }
        if (verdict != null) addView(Ui.text(a, a.getString(verdict), 14f))

        if (read.better.isNotEmpty()) {
            addView(Ui.text(a, a.getString(if (own && win == false) R.string.coach_could else R.string.battle_better), 15.5f, bold = true))
            for (p in read.better) addView(option(a, meta, read, p, sums.brawlers[p.id]))
        } else if (own) {
            addView(
                Ui.row(a, 10).apply {
                    addView(BattleUi.face(a, meta, read.pick.id, 40, rim = BattleUi.WIN))
                    addView(Ui.text(a, a.getString(if (win == false) R.string.coach_best_lost else R.string.coach_best_won), 14f).grow())
                },
            )
        }

        if (read.hard != null) addView(pair(a, meta, read.hard.id, if (own) a.getString(R.string.battle_hard_match) else name(a, meta, read.hard.id), BattleUi.LOSE))
        if (read.ban != null && games.first().ranked) addView(
            Ui.row(a, 10).apply {
                addView(BattleUi.face(a, meta, read.ban.id, 40, banned = true))
                addView(
                    Ui.column(a).apply {
                        addView(Ui.text(a, a.getString(R.string.coach_ban), 12.5f, Ui.MUTED, lines = 1))
                        addView(Ui.text(a, name(a, meta, read.ban.id), 15f, bold = true, lines = 1))
                    }.grow(),
                )
            },
        )
        if (own && win == false) for ((icon, line) in fight(a, games)) addView(reason(a, icon, line))
    }

    private fun pair(a: Activity, meta: Battles.Meta, id: Int, label: String, color: Int): View = Ui.row(a, 10).apply {
        addView(BattleUi.face(a, meta, id, 40, rim = color))
        addView(
            Ui.column(a).apply {
                addView(Ui.text(a, label, 12.5f, Ui.MUTED, lines = 1))
                addView(Ui.text(a, name(a, meta, id), 15f, bold = true, lines = 1))
            }.grow(),
        )
    }

    /** What the scoreboard says about a lost match: the most deaths in it, the least damage on the team. */
    private fun fight(a: Activity, games: List<Battles.Game>): List<Pair<Int, String>> {
        val known = games.filter { it.scored }
        if (known.isEmpty()) return emptyList()
        // The same three players in every game of a set, by their place in the list.
        fun total(team: (Battles.Game) -> List<Battles.Player>, of: (Battles.Player) -> Int): List<Pair<Battles.Player, Int>> {
            val first = team(known.first())
            return first.map { p -> p to known.sumOf { g -> (team(g).firstOrNull { it.brawler == p.brawler && it.you == p.you }?.let(of) ?: 0).coerceAtLeast(0) } }
        }
        val out = mutableListOf<Pair<Int, String>>()
        val mine = total({ it.mine }, { it.deaths })
        val you = mine.firstOrNull { it.first.you } ?: return emptyList()
        val rest = mine.filter { !it.first.you }.map { it.second } + total({ it.foes }, { it.deaths }).map { it.second }
        if (you.second >= 3 * known.size && rest.all { it < you.second }) out += R.drawable.fk_dead to a.getString(R.string.coach_went_down, you.second)
        val damage = total({ it.mine }, { it.damage })
        val dealt = damage.first { it.first.you }.second
        val others = damage.filter { !it.first.you }.map { it.second }
        // Level with a team-mate is not a lesson: well under the lower of the two.
        if (others.isNotEmpty() && dealt * 10 < others.min() * 7) out += R.drawable.fk_boom to a.getString(R.string.coach_damage)
        return out
    }

    /** The best pick of a lost match, under its row in the list. */
    fun hint(a: Activity, meta: Battles.Meta, read: Coach.Read): View? {
        val best = read.better.firstOrNull() ?: return null
        return Ui.row(a, 6).apply {
            addView(Ui.icon(a, R.drawable.pin_brain, 18))
            addView(Ui.text(a, a.getString(R.string.battle_better), 12f, Ui.MUTED, lines = 1).apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
            addView(BattleUi.face(a, meta, best.id, 24, rim = BattleUi.WIN))
            addView(Ui.text(a, name(a, meta, best.id), 12.5f, bold = true, lines = 1))
        }
    }

    // --------------------------------------------------------- Battle History's Coach

    fun view(activity: MainActivity, list: LinearLayout, tag: String, m: BattleHistory.Model, reading: Boolean) {
        val matches = m.entries.filter { it.who.tag == tag }.map { it.match }
        val sum = Coach.sum(matches, m.reads[tag].orEmpty())
        val own = tag == Account.tag(activity)
        if (sum.rows.isEmpty()) {
            if (reading) list.addView(Ui.skeleton(activity, listOf(150, 220, 150)).below(14))
            else list.addView(
                Ui.card(activity, 8).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(Ui.icon(activity, R.drawable.pin_brain, 72))
                    addView(Ui.text(activity, activity.getString(R.string.coach_empty), 14.5f, Ui.MUTED).apply { gravity = Gravity.CENTER })
                }.below(14),
            )
            return
        }
        val record = BattleSums.of(matches.flatMap { it.games }).brawlers
        if (own) list.addView(StuckUi.link(activity, "coach").below(14))
        list.addView(drafts(activity, sum, own).below(14))

        if (sum.picks.isNotEmpty()) list.addView(
            Ui.card(activity, 0).apply {
                addView(Ui.heading(activity, R.drawable.pin_like, activity.getString(R.string.coach_pick_more)))
                for ((i, p) in sum.picks.withIndex()) {
                    if (i > 0) addView(Ui.line(activity))
                    val r = record[p.id]
                    addView(
                        line(activity, m.meta, p.id, activity.getString(R.string.coach_pick_times, p.times), p.maps.mapNotNull { BattleUi.map(m.meta, it) }.joinToString(", "), r),
                    )
                }
            }.below(12),
        )
        if (sum.drop.isNotEmpty()) list.addView(
            Ui.card(activity, 0).apply {
                addView(Ui.heading(activity, R.drawable.pin_sad, activity.getString(R.string.coach_drop)))
                for ((i, d) in sum.drop.withIndex()) {
                    if (i > 0) addView(Ui.line(activity))
                    val (id, r, instead) = d
                    addView(line(activity, m.meta, id, instead?.let { activity.getString(R.string.coach_try, name(activity, m.meta, it)) } ?: "", "", r))
                }
            }.below(12),
        )
        if (sum.bans.isNotEmpty()) list.addView(
            Ui.card(activity, 10).apply {
                addView(Ui.heading(activity, R.drawable.ic_banned, activity.getString(R.string.coach_bans)))
                addView(
                    Ui.row(activity, 6).apply {
                        gravity = Gravity.TOP
                        for (b in sum.bans) addView(
                            Ui.column(activity, 3).apply {
                                gravity = Gravity.CENTER_HORIZONTAL
                                addView(BattleUi.face(activity, m.meta, b.id, 50, banned = true))
                                addView(Ui.text(activity, name(activity, m.meta, b.id), 12.5f, bold = true, lines = 1).apply { gravity = Gravity.CENTER })
                                addView(Ui.text(activity, activity.getString(R.string.coach_ban_times, b.times), 11f, Ui.MUTED, lines = 2).apply { gravity = Gravity.CENTER })
                            }.grow(),
                        )
                        for (i in sum.bans.size until 3) addView(View(activity).grow())
                    },
                )
            }.below(12),
        )
        sum.deaths?.let { d ->
            list.addView(
                Ui.card(activity, 10).apply {
                    addView(Ui.heading(activity, R.drawable.fk_tank, activity.getString(R.string.coach_alive)))
                    addView(split(activity, R.drawable.fk_dead, "0–${d.most}", d.few))
                    addView(split(activity, R.drawable.fk_dead, "${d.most + 1}+", d.many))
                }.below(12),
            )
        }
        if (sum.worst.isNotEmpty()) {
            list.addView(Ui.text(activity, activity.getString(R.string.coach_worst), 17f, bold = true).below(18))
            for (r in sum.worst) list.addView(turned(activity, m, tag, r).below(8))
        }
        if (reading) list.addView(Ui.text(activity, activity.getString(R.string.coach_reading), 12.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }.below(14))
    }

    /** How often the draft was the better one, and what came of it. */
    private fun drafts(a: Activity, s: Coach.Sum, own: Boolean): View = Ui.card(a, 11).apply {
        addView(Ui.heading(a, R.drawable.fk_draft, a.getString(R.string.coach_drafts), if (Ui.room(a) < 360) null else a.getString(R.string.coach_matches, s.rows.size)))
        if (Ui.room(a) < 360) addView(Ui.text(a, a.getString(R.string.coach_matches, s.rows.size), 13f, Ui.MUTED))
        // Losses with the weaker draft against losses with a fair one: where the next win is.
        val weak = s.rows.count { it.match.win == false && it.read.chance < 48 }
        if (own && s.lost >= 5) {
            val text = if (weak * 2 >= s.lost) R.string.coach_draft_problem else if (weak * 3 <= s.lost) R.string.coach_play_problem else null
            if (text != null) addView(Ui.text(a, a.getString(text), 14.5f))
        }
        if (s.ahead.games > 0) addView(split(a, null, a.getString(R.string.coach_ahead), s.ahead))
        if (s.behind.games > 0) addView(split(a, null, a.getString(R.string.coach_behind), s.behind))
        val best = s.rows.count { it.read.better.isEmpty() }
        addView(split(a, null, a.getString(R.string.coach_right), BattleSums.Rate(s.rows.size, best), plain = true))
    }

    /** A name, its record as a bar and the share won. */
    private fun split(a: Activity, icon: Int?, label: String, r: BattleSums.Rate, plain: Boolean = false): View = Ui.row(a, 10).apply {
        if (icon != null) addView(Ui.icon(a, icon, 22))
        addView(
            Ui.column(a, 4).apply {
                addView(Ui.text(a, label, 14f, bold = true, lines = 2))
                addView(if (plain) Ui.bar(a, r.wins.toDouble() / maxOf(1, r.games), Ui.GOLD, 6) else Ui.winBar(a, r.wins, r.games, 6))
            }.grow(),
        )
        val rate = r.wins.toDouble() / maxOf(1, r.games)
        addView(
            Ui.column(a).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(Ui.px(a, 58), LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(Ui.text(a, BattleUi.percent(a, rate), 16f, if (plain) Ui.GOLD else if (rate >= 0.5) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1).apply { gravity = Gravity.END })
                addView(Ui.text(a, if (plain) "${r.wins}/${r.games}" else "${r.wins}–${r.games - r.wins}", 12f, Ui.MUTED, lines = 1).apply { gravity = Gravity.END })
            },
        )
    }

    private fun line(a: Activity, meta: Battles.Meta, id: Int, text: String, more: String, r: BattleSums.Rate?): View = Ui.row(a, 11).apply {
        minimumHeight = Ui.px(a, 64)
        addView(BattleUi.face(a, meta, id, 46))
        addView(
            Ui.column(a, 2).apply {
                addView(Ui.text(a, name(a, meta, id), 15.5f, bold = true, lines = 1))
                if (text.isNotEmpty()) addView(Ui.text(a, text, 12.5f, Ui.MUTED, lines = 2))
                if (more.isNotEmpty()) addView(reason(a, R.drawable.fk_map, more))
            }.grow(),
        )
        if (r != null && r.games > 0) addView(
            Ui.column(a).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(Ui.text(a, "${r.wins}–${r.games - r.wins}", 15.5f, if (r.wins * 2 >= r.games) BattleUi.WIN else BattleUi.LOSE, bold = true, lines = 1).apply { gravity = Gravity.END })
                addView(Ui.text(a, a.getString(R.string.battle_record), 10.5f, Ui.MUTED, lines = 1).apply { gravity = Gravity.END })
            },
        )
    }

    /** A lost match and the pick that would have changed it: a tap opens it. */
    private fun turned(activity: MainActivity, m: BattleHistory.Model, tag: String, r: Coach.Row): View = Ui.row(activity, 10).apply {
        setBackgroundResource(R.drawable.card_surface)
        val p = Ui.px(activity, 11)
        setPadding(p, p, p, p)
        isClickable = true
        isFocusable = true
        setOnClickListener { activity.openBattle(tag, r.match) }
        val best = r.read.better.first()
        addView(BattleUi.face(activity, m.meta, r.read.pick.id, 40, rim = BattleUi.LOSE))
        addView(Ui.icon(activity, R.drawable.ic_next, 15))
        addView(BattleUi.face(activity, m.meta, best.id, 40, rim = BattleUi.WIN))
        addView(
            Ui.column(activity, 1).apply {
                addView(Ui.text(activity, name(activity, m.meta, best.id), 14.5f, bold = true, lines = 1))
                addView(Ui.text(activity, listOfNotNull(BattleUi.map(m.meta, r.match.first.map), BattleUi.dayName(activity, BattleUi.day(r.match.first.at))).joinToString(" · "), 12f, Ui.MUTED, lines = 1))
            }.grow(),
        )
        addView(
            Ui.column(activity).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(Ui.text(activity, share(activity, best.chance), 17f, BattleUi.WIN, bold = true, lines = 1).apply { gravity = Gravity.END })
                addView(Ui.text(activity, share(activity, r.read.chance), 12f, Ui.MUTED, lines = 1).apply { gravity = Gravity.END })
            },
        )
    }
}
