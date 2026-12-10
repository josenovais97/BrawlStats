package net.brawlzone.bubble

/**
 * The 22 Ranked ranks (1.50): where each starts and its badge on the site.
 * A tier is 1-22 as the battle log counts them; an index is 0-21, as the
 * site's answers do (Me.rankIndex, Season peaks).
 */
internal object Ranks {

    /** Where each rank starts (lib/ranked-elo RANK_ELO_FLOORS on the site). */
    val FLOORS = intArrayOf(
        0, 250, 500, 750, 1000, 1250, 1500, 2000, 2500, 3000, 3500, 4000, 4500,
        5000, 5500, 6000, 6750, 7500, 8250, 9250, 10250, 11250,
    )

    /** The badges are files named by what is in them, so an address never changes what it shows. */
    private val ART = arrayOf(
        "6d046048", "3f05f471", "d923eb70", "a6f5a697", "cce1de7b", "d4e03c54", "27238847", "8850061e",
        "0975762f", "2de45e9e", "f3b329cb", "55deb6e1", "25fcfcc3", "44f03d3a", "388daa20", "41eaf444",
        "241c3db5", "f0b65973", "bc38fff4", "1b97042e", "7fc25f72", "a4ecaeca",
    )

    fun index(elo: Int): Int = FLOORS.indexOfLast { it <= elo }.coerceAtLeast(0)

    fun badge(index: Int): String? = ART.getOrNull(index)?.let { "${Http.SITE}/fankit/rank/${index + 1}-$it.webp" }

    /** The rank's own light colour, for lines and labels on dark. */
    fun color(index: Int): Int = when {
        index >= 21 -> 0xFFFFD75E.toInt() // Pro
        index >= 18 -> 0xFFFFA23D.toInt() // Masters
        index >= 15 -> 0xFFFF5C6C.toInt() // Legendary
        index >= 12 -> 0xFFC77DFF.toInt() // Mythic
        index >= 9 -> 0xFF5CC3FF.toInt() // Diamond
        index >= 6 -> 0xFFFFC53D.toInt() // Gold
        index >= 3 -> 0xFFB9C6E6.toInt() // Silver
        else -> 0xFFD6925A.toInt() // Bronze
    }
}
