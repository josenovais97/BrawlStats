package net.brawlzone.bubble

/**
 * Why a pick is on the draft bar (2.6). Owner, 2026-12-24: "the reason under
 * pick, like safest pick, counters Gigi", and for the player's own good
 * brawlers: "suggest the better pick first and if the trophies one is also
 * somewhat good on that map suggest it saying you're good with this brawler".
 *
 * Trophies are not trusted on their own: the best pick by the numbers stays
 * first, and theirs only comes in second when it is close to it here. Plain
 * Kotlin, so the choice is tested without a phone.
 */
internal object PickWhy {
    enum class Kind { COUNTERS, SAFEST, FITS, MAP, YOURS }

    /** [who]: the brawler it names (COUNTERS, FITS), else 0. */
    data class Why(val kind: Kind, val who: Int = 0)

    /** One pick as the site answers it: [beats] the enemy it beats hardest, [fits] the team-mate it fits best, by [beatsBy] and [fitsBy]. */
    data class Option(
        val id: Int,
        val total: Double,
        val map: Double? = null,
        val beats: Int = 0,
        val beatsBy: Double = 0.0,
        val fits: Int = 0,
        val fitsBy: Double = 0.0,
    )

    /** A matchup worth naming: two points of win rate, after the site shrinks it by its sample. */
    const val EDGE = 0.02
    /** "Somewhat good on that map": no more than three points under the best pick... */
    const val CLOSE = 0.03
    /** ...and not a losing one. */
    const val FLOOR = 0.50
    /** How many of their most-trophy brawlers are looked at. */
    const val TOP = 5
    /** A map win rate worth naming: two points over even. */
    const val STRONG = 0.52

    /**
     * Whether a reason still holds once the board changed, before the new
     * numbers come: a counter needs that enemy still in, a fit that team-mate,
     * the safest pick an enemy side nobody has picked on yet. The bar drops the
     * others at once (owner: "the picks need to be always updating").
     */
    fun holds(why: Why?, enemies: Collection<Int>, allies: Collection<Int>): Boolean {
        if (why == null) return true
        return when (why.kind) {
            Kind.MAP, Kind.YOURS -> true
            Kind.COUNTERS -> why.who in enemies
            Kind.FITS -> why.who in allies
            Kind.SAFEST -> enemies.isEmpty()
        }
    }

    /**
     * The picks in the bar's order with their reasons. [shown]: best first, what
     * the bar would show; [all]: every pick still open that the player can
     * field, for theirs to come from beyond the first few; [best]: the
     * brawlers they have the most trophies with, most first; [safest]: the
     * site's safest first pick, while the enemy has shown nothing.
     *
     * A pick says a reason not said yet if it has one, so the bar tells more
     * than "Counters Gigi" five times. With nothing new, it says its first one
     * again: the pick does counter Gigi, and an empty space under the best pick
     * reads as if there were no reason (2026-12-24 emulator run).
     */
    fun choose(shown: List<Option>, all: List<Option>, best: List<Int>, safest: Int?, limit: Int): List<Pair<Option, Why?>> {
        val first = shown.firstOrNull() ?: return emptyList()
        val yours = best.firstNotNullOfOrNull { id ->
            all.firstOrNull { it.id == id }?.takeIf { it.total >= first.total - CLOSE && it.total >= FLOOR }
        }
        val order = (if (yours == null || yours.id == first.id) shown else listOf(first, yours) + shown.drop(1).filter { it.id != yours.id }).take(limit)
        val said = HashSet<Why>()
        return order.mapIndexed { i, o ->
            val theirs = yours != null && o.id == yours.id
            val options = listOfNotNull(
                // Brought in for being theirs: that is why it stands here.
                Why(Kind.YOURS).takeIf { theirs && i > 0 },
                Why(Kind.COUNTERS, o.beats).takeIf { o.beats != 0 && o.beatsBy >= EDGE },
                Why(Kind.SAFEST).takeIf { o.id == safest },
                Why(Kind.FITS, o.fits).takeIf { o.fits != 0 && o.fitsBy >= EDGE },
                // The best pick is theirs too: worth more than the map, which most picks share.
                Why(Kind.YOURS).takeIf { theirs && i == 0 },
                Why(Kind.MAP).takeIf { (o.map ?: 0.0) >= STRONG },
            )
            o to (options.firstOrNull { it !in said } ?: options.firstOrNull())?.also { said += it }
        }
    }
}
