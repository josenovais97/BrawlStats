package net.brawlzone.bubble

/**
 * Why a pick is on the draft bar (2.6). Owner, 2026-12-24: "the reason under
 * pick, like safest pick, counters Gigi", and for the brawlers the player is
 * good with: "suggest the better pick first and if [theirs] is also somewhat
 * good on that map suggest it". Then: "trophies mean close to nothing", so
 * being good with a brawler is the player's own Ranked record with it, from the
 * games the phone keeps ("You win 7 of 10").
 *
 * The best pick by the numbers stays first; theirs only comes in second when
 * it is close to it here. The same games name the enemy brawler that beats the
 * player on the bans ([bans]), and the brawler they are about to lock gets a
 * word of its own ([check], owner: "Love it"). Plain Kotlin, so all of it is
 * tested without a phone.
 */
internal object PickWhy {
    enum class Kind { COUNTERS, SAFEST, FITS, MAP, YOURS, GOOD, COUNTERED, WEAK, BEATS_YOU }

    /**
     * [who]: the brawler it names (COUNTERS, FITS, COUNTERED), else 0. [count]
     * of [of]: the player's own games, won with it (YOURS) or lost against it
     * (BEATS_YOU).
     */
    data class Why(val kind: Kind, val who: Int = 0, val count: Int = 0, val of: Int = 0)

    /**
     * One pick as the site answers it: [beats] the enemy it beats hardest and
     * [fits] the team-mate it fits best, by [beatsBy] and [fitsBy]; [losesTo]
     * the enemy that beats it hardest, by [losesBy] (below zero).
     */
    data class Option(
        val id: Int,
        val total: Double,
        val map: Double? = null,
        val beats: Int = 0,
        val beatsBy: Double = 0.0,
        val fits: Int = 0,
        val fitsBy: Double = 0.0,
        val losesTo: Int = 0,
        val losesBy: Double = 0.0,
    )

    /** The player's Ranked games with a brawler, or against one: [won] of [played]. */
    data class Record(val won: Int, val played: Int) {
        val rate get() = if (played == 0) 0.0 else won.toDouble() / played
        /** For putting records in order: twenty games at even ahead of it, so 5 of 5 (60%) does not outrank 21 of 30 (62%). */
        val sure get() = (won + 10.0) / (played + 20.0)
    }

    /** One of the player's Ranked games: the brawler they played, who they played against, and whether they won. */
    data class Played(val brawler: Int, val foes: List<Int>, val won: Boolean)

    /** A matchup worth naming: two points of win rate, after the site shrinks it by its sample. */
    const val EDGE = 0.02
    /** "Somewhat good on that map": no more than three points under the best pick... */
    const val CLOSE = 0.03
    /** ...and not a losing one. */
    const val FLOOR = 0.50
    /** A map win rate worth naming: two points over even. */
    const val STRONG = 0.52
    /** "Good pick": no more than two points under the best one. */
    const val NEAR = 0.02
    /** A map win rate to warn about: two points under even. */
    const val WEAK = 0.48
    /** Games before a record says anything... */
    const val GAMES = 5
    /** ...and how it has to have gone: won 60% of them with it, or lost 60% of them against it. */
    const val GOOD_RATE = 0.60

    fun good(r: Record?): Boolean = r != null && r.played >= GAMES && r.rate >= GOOD_RATE
    fun bad(r: Record?): Boolean = r != null && r.played >= GAMES && r.rate <= 1 - GOOD_RATE

    private fun yours(r: Record?): Why? = r?.takeIf { good(it) }?.let { Why(Kind.YOURS, count = it.won, of = it.played) }

    /** Their games, as records with each brawler they played and against each brawler they met. */
    fun records(games: List<Played>): Pair<Map<Int, Record>, Map<Int, Record>> {
        fun tally(pairs: List<Pair<Int, Boolean>>) = pairs.groupBy({ it.first }, { it.second }).mapValues { (_, won) -> Record(won.count { it }, won.size) }
        val with = tally(games.filter { it.brawler > 0 }.map { it.brawler to it.won })
        val against = tally(games.flatMap { g -> g.foes.filter { it > 0 }.distinct().map { it to g.won } })
        return with to against
    }

    /**
     * Whether a reason still holds once the board changed, before the new
     * numbers come: a counter needs that enemy still in, a fit that team-mate,
     * the safest pick an enemy side nobody has picked on yet. The bar drops the
     * others at once (owner: "the picks need to be always updating").
     */
    fun holds(why: Why?, enemies: Collection<Int>, allies: Collection<Int>): Boolean {
        if (why == null) return true
        return when (why.kind) {
            Kind.MAP, Kind.YOURS, Kind.GOOD, Kind.WEAK, Kind.BEATS_YOU -> true
            Kind.COUNTERS, Kind.COUNTERED -> why.who in enemies
            Kind.FITS -> why.who in allies
            Kind.SAFEST -> enemies.isEmpty()
        }
    }

    /**
     * The picks in the bar's order with their reasons. [shown]: best first, what
     * the bar would show; [all]: every pick still open that the player can
     * field, for theirs to come from beyond the first few; [records]: the
     * player's games with each brawler; [safest]: the site's safest first pick,
     * while the enemy has shown nothing.
     *
     * A pick says a reason not said yet if it has one, so the bar tells more
     * than "Counters Gigi" five times. With nothing new, it says its first one
     * again: the pick does counter Gigi, and an empty space under the best pick
     * reads as if there were no reason.
     */
    fun choose(shown: List<Option>, all: List<Option>, records: Map<Int, Record>, safest: Int?, limit: Int): List<Pair<Option, Why?>> {
        val first = shown.firstOrNull() ?: return emptyList()
        val theirs = records.entries.filter { good(it.value) }.sortedByDescending { it.value.sure }.map { it.key }
        val brought = theirs.firstNotNullOfOrNull { id ->
            all.firstOrNull { it.id == id }?.takeIf { it.total >= first.total - CLOSE && it.total >= FLOOR }
        }
        val order = (if (brought == null || brought.id == first.id) shown else listOf(first, brought) + shown.drop(1).filter { it.id != brought.id }).take(limit)
        val said = HashSet<Why>()
        return order.mapIndexed { i, o ->
            val record = yours(records[o.id])
            val options = listOfNotNull(
                // Brought in for being theirs: that is why it stands here.
                record.takeIf { brought != null && o.id == brought.id && i > 0 },
                Why(Kind.COUNTERS, o.beats).takeIf { o.beats != 0 && o.beatsBy >= EDGE },
                Why(Kind.SAFEST).takeIf { o.id == safest },
                Why(Kind.FITS, o.fits).takeIf { o.fits != 0 && o.fitsBy >= EDGE },
                // Their own record with it: worth more than the map, which most picks share.
                record,
                Why(Kind.MAP).takeIf { (o.map ?: 0.0) >= STRONG },
            )
            o to (options.firstOrNull { it !in said } ?: options.firstOrNull())?.also { said += it }
        }
    }

    /**
     * A word under the brawler the player is about to lock ([own], with the best
     * pick's number here [best]): their record with it when it is good and the
     * pick is close to the best; "Good pick" near the best; else who counters
     * it, or a weak map. Null when there is nothing worth saying.
     */
    fun check(own: Option?, best: Double?, record: Record?): Why? {
        own ?: return null
        yours(record)?.takeIf { best == null || own.total >= best - CLOSE }?.let { return it }
        if (best == null || own.total >= best - NEAR) return Why(Kind.GOOD)
        return warn(own)
    }

    /** Only the warnings of [check]: who counters it, or a weak map. For a brawler whose number here is not comparable to the bar's. */
    fun warn(own: Option?): Why? {
        own ?: return null
        if (own.losesTo != 0 && own.losesBy <= -EDGE) return Why(Kind.COUNTERED, own.losesTo)
        val map = own.map
        if (map != null && map < WEAK) return Why(Kind.WEAK)
        return null
    }

    /**
     * The bans with the player's own among them: the enemy brawler they lose to
     * most ([against], their games against each), second after the map's best
     * ban, with their record against it ("Beats you 6 of 8"). [map]: the map's
     * bans, best first, with their numbers; [open]: whether a brawler can still
     * be banned. One of the map's own keeps its number; one from beyond them has
     * none (null).
     */
    fun bans(map: List<Pair<Int, Double>>, against: Map<Int, Record>, open: (Int) -> Boolean): List<Triple<Int, Double?, Why?>> {
        val worst = against.entries.filter { bad(it.value) && open(it.key) }.minByOrNull { it.value.sure }
        val plain = map.map { Triple<Int, Double?, Why?>(it.first, it.second, null) }
        worst ?: return plain
        val why = Why(Kind.BEATS_YOU, count = worst.value.played - worst.value.won, of = worst.value.played)
        val at = map.indexOfFirst { it.first == worst.key }
        if (at >= 0) return plain.mapIndexed { i, b -> if (i == at) b.copy(third = why) else b }
        return plain.take(1) + Triple(worst.key, null, why) + plain.drop(1)
    }
}
