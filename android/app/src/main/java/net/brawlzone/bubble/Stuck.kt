package net.brawlzone.bubble

/**
 * "Why am I stuck?" (2.5): what costs the player Ranked matches, biggest
 * first. Everything is counted from the matches on the phone (Battles) and
 * the coach's answers about their drafts (Coach); a line is only here when
 * the player does clearly worse with it than in the rest of their matches.
 */
internal object Stuck {

    enum class Kind { BRAWLER, MAP, FOE, DRAFT, DEATHS, TILT }

    class Problem(
        val kind: Kind,
        /** The brawler (BRAWLER, FOE). */
        val id: Int = 0,
        /** The map (MAP). */
        val map: String? = null,
        val here: BattleSums.Rate,
        val rest: BattleSums.Rate,
        /** Brawlers that would do better (BRAWLER, DRAFT). */
        val better: List<Int> = emptyList(),
        /** The most deaths of a good game (DEATHS). */
        val most: Int = 0,
    ) {
        val rate get() = share(here)
        val other get() = share(rest)
        /** Matches this cost, a small count pulled towards none. */
        val cost get() = here.games * (other - rate) * here.games / (here.games + 4.0)
    }

    class Read(val all: BattleSums.Rate, val problems: List<Problem>)

    /** Matches before the report says anything. */
    const val MIN = 10
    /** How far back it looks. */
    const val LOOK = 120
    private const val MIN_HERE = 5
    private const val MIN_REST = 5
    private const val AT_MOST = 0.46
    private const val GAP = 0.08
    private const val EACH = 2
    /** Matches this close together are one sitting. */
    private const val SITTING_MS = 45 * 60 * 1000L

    fun share(r: BattleSums.Rate) = if (r.games == 0) 0.0 else r.wins.toDouble() / r.games

    private fun rate(list: List<Battles.Match>) = BattleSums.Rate(list.size, list.count { it.win == true })

    /** [matches] newest first. Plain arithmetic, so it can be tested. */
    fun read(matches: List<Battles.Match>, reads: Map<String, Coach.Read?>): Read {
        val list = matches.filter { it.first.ranked && it.win != null }.take(LOOK)
        val all = rate(list)
        if (list.size < MIN) return Read(all, emptyList())

        /** The group against everything else, or null when it is no problem. */
        fun split(group: List<Battles.Match>, make: (BattleSums.Rate, BattleSums.Rate) -> Problem): Problem? {
            val here = rate(group)
            val rest = BattleSums.Rate(all.games - here.games, all.wins - here.wins)
            if (here.games < MIN_HERE || rest.games < MIN_REST) return null
            return make(here, rest).takeIf { it.rate <= AT_MOST && it.other - it.rate >= GAP }
        }
        fun top(found: List<Problem?>) = found.filterNotNull().sortedByDescending { it.cost }.take(EACH)

        val sum = Coach.sum(list, reads)
        val own = list.groupBy { it.first.you?.brawler ?: 0 }.filterKeys { it != 0 }
        val strong = own.filterValues { it.size >= MIN_HERE }.mapValues { share(rate(it.value)) }.filterValues { it >= 0.5 }.entries.sortedByDescending { it.value }.map { it.key }
        val brawlers = top(own.map { (id, l) ->
            split(l) { h, r -> Problem(Kind.BRAWLER, id = id, here = h, rest = r, better = (listOfNotNull(sum.drop.firstOrNull { it.first == id }?.third) + strong).distinct().filter { it != id }.take(3)) }
        })
        val maps = top(list.filter { it.first.map != null }.groupBy { it.first.map!! }.map { (m, l) -> split(l) { h, r -> Problem(Kind.MAP, map = m, here = h, rest = r) } })
        val foes = top(list.flatMap { m -> m.first.foes.map { it.brawler }.filter { it != 0 }.distinct().map { it to m } }.groupBy({ it.first }, { it.second })
            .map { (id, l) -> split(l) { h, r -> Problem(Kind.FOE, id = id, here = h, rest = r) } })

        val weak = list.filter { m -> reads[m.first.t]?.let { it.chance <= Coach.EVEN_FROM } == true }
        val draft = split(weak) { h, r -> Problem(Kind.DRAFT, here = h, rest = r, better = sum.picks.map { it.id }.take(4)) }

        // Counted in games, as deaths are.
        val deaths = Coach.deaths(list.flatMap { it.games })?.let { Problem(Kind.DEATHS, here = it.many, rest = it.few, most = it.most) }?.takeIf { it.rate <= AT_MOST }

        val after = afterLosses(list)
        val tilt = split(after) { h, r -> Problem(Kind.TILT, here = h, rest = r) }

        return Read(all, (brawlers + maps + foes + listOfNotNull(draft, deaths, tilt)).sortedByDescending { it.cost })
    }

    /** The matches started right after two lost in a row, in one sitting. */
    private fun afterLosses(list: List<Battles.Match>): List<Battles.Match> {
        val old = list.asReversed()
        return old.filterIndexed { i, m ->
            i >= 2 && old[i - 1].win == false && old[i - 2].win == false &&
                m.first.at - old[i - 1].last.at <= SITTING_MS && old[i - 1].first.at - old[i - 2].last.at <= SITTING_MS
        }
    }
}
