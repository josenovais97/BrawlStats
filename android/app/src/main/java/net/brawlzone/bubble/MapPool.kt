package net.brawlzone.bubble

/**
 * "Map check" (2.5): on which Ranked maps the player has somebody strong they
 * really play, and who to learn to fill the most of the others. Counted from
 * the map guide (MapGuide), what they can field (Owned) and their own Ranked
 * matches on the phone.
 */
internal object MapPool {

    enum class State {
        /** One of the map's best picks is a brawler they can field and play. */
        READY,
        /** They can field one, and do not play it. */
        OWNED,
        /** None of the best picks can be fielded. */
        NONE,
    }

    class Spot(val map: String, val state: State, /** The best picks here they can field, the played ones first. */ val fits: List<Int>)

    /** Somebody to learn, and the maps it adds after the ones before it. */
    class Learn(val id: Int, val maps: List<String>, /** They can field it already. */ val owned: Boolean)

    class Read(val spots: List<Spot>, val learn: List<Learn>, val played: Set<Int>) {
        val ready get() = spots.count { it.state == State.READY }
    }

    /** How far down a map's list still counts as strong there. */
    const val TOP = 8
    /** Matches with a brawler before it counts as one they play. */
    const val PLAYED = 5
    private const val STEPS = 4

    /** The brawlers with [PLAYED] Ranked matches or more. */
    fun played(matches: List<Battles.Match>): Set<Int> =
        matches.filter { it.first.ranked }.mapNotNull { it.first.you?.brawler?.takeIf { id -> id > 0 } }
            .groupingBy { it }.eachCount().filterValues { it >= PLAYED }.keys

    /** [maps]: each map's best picks, best first. Plain arithmetic, so it can be tested. */
    fun read(maps: List<Pair<String, List<Int>>>, played: Set<Int>, canPick: (Int) -> Boolean): Read {
        val best = maps.filter { it.second.isNotEmpty() }.map { it.first to it.second.take(TOP) }
        val spots = best.map { (map, ids) ->
            val fits = ids.filter(canPick).sortedBy { if (it in played) 0 else 1 }
            Spot(map, if (fits.isEmpty()) State.NONE else if (fits.first() in played) State.READY else State.OWNED, fits)
        }
        // One at a time, whoever adds the most maps; somebody they own before somebody to power up.
        val open = spots.filter { it.state != State.READY }.map { it.map }.toMutableSet()
        val learn = mutableListOf<Learn>()
        while (learn.size < STEPS && open.isNotEmpty()) {
            val left = best.filter { it.first in open }
            fun next(owned: Boolean): Pair<Int, List<String>>? = left.flatMap { it.second }.distinct()
                .filter { id -> canPick(id) == owned && learn.none { it.id == id } }
                .map { id -> id to left.filter { id in it.second }.map { it.first } }
                // As many maps: the one higher up their lists.
                .maxWithOrNull(compareBy({ it.second.size }, { (id, on) -> -left.filter { it.first in on }.sumOf { it.second.indexOf(id) } }))
            val own = next(true)
            val (id, on) = own ?: next(false) ?: break
            learn += Learn(id, on, own != null)
            open -= on.toSet()
        }
        return Read(spots, learn, played)
    }
}
