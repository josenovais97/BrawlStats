package net.brawlzone.bubble

/**
 * Ranked matches as the game plays them (1.49, owner 2026-12-09: "keep in
 * mind that mythic + the games are best of 3, its a session right?").
 *
 * From Mythic I up, a Ranked match is a best of three on one map with the
 * same brawler, and the battle log lists each game on its own. Measured on
 * the sampler's games (2026-12-09): the games of a set end 1.5 to 4 minutes
 * apart on the same map, and the next set starts on another map or after
 * the set is decided; below Mythic every game is a match of its own.
 *
 * So games are grouped in order: a game joins the set before it when that set
 * is not decided yet (neither side has two wins), it is on the same map, it
 * ended at most [GAP_MS] after the last one and the player was Mythic or up
 * (or the tier is unknown, as in rows kept before 1.49). Everything else
 * starts a new set; a single game below Mythic is a set of one.
 */
object Sets {

    /** Mythic I in the battle log's rank tiers (1 = Bronze I ... 22 = Pro). */
    const val MYTHIC = 13

    /** Longest wait between two games of one set: a long game plus the lobby. */
    const val GAP_MS = 7 * 60 * 1000L

    data class GameSet(val games: List<Tally.Battle>) {
        val wins get() = games.count { it.win }
        val losses get() = games.size - wins
        /** A best-of-three: more than one game, or one game at Mythic and up. */
        val bo3 get() = games.size > 1 || games.first().rk >= MYTHIC
        /** Decided: a single game below Mythic, or a side reached two wins. */
        val decided get() = !bo3 || wins >= 2 || losses >= 2
        val won get() = if (bo3) wins >= 2 else games.first().win
        val start get() = games.first().at
        val end get() = games.last().at
        val first get() = games.first()
        /** 2-0. */
        val sweep get() = bo3 && won && losses == 0
        /** Lost the first game, won the set. */
        val comeback get() = bo3 && won && !games.first().win
        /** Won the first game, lost the set. */
        val thrown get() = bo3 && decided && !won && games.first().win
        val star get() = games.any { it.star }
    }

    fun group(battles: List<Tally.Battle>): List<GameSet> = runs(battles.map { it to Row(it.at, it.win, it.rk, it.mapKey ?: it.map) }).map { GameSet(it) }

    /** What the rule reads of a game, whichever list it comes from (Tally, or 1.50's Battles). */
    data class Row(val at: Long, val win: Boolean, val tier: Int, val map: String?)

    /** The rule itself: the games of each set together, oldest first. */
    fun <T> runs(games: List<Pair<T, Row>>): List<List<T>> {
        val out = mutableListOf<MutableList<Pair<T, Row>>>()
        for (g in games.sortedBy { it.second.at }) {
            val open = out.lastOrNull()
            if (open != null && joins(open.map { it.second }, g.second)) open += g else out += mutableListOf(g)
        }
        return out.map { run -> run.map { it.first } }
    }

    private fun joins(open: List<Row>, b: Row): Boolean {
        val last = open.last()
        val wins = open.count { it.win }
        if (wins >= 2 || open.size - wins >= 2) return false
        if (b.tier in 1 until MYTHIC || last.tier in 1 until MYTHIC) return false
        if (b.at - last.at > GAP_MS || b.at < last.at) return false
        return b.map != null && b.map == last.map
    }

    /** Sets won and lost, sweeps, comebacks and the decider's record, over decided best-of-threes. */
    data class Summary(
        val sets: Int,
        val won: Int,
        val sweeps: Int,
        val comebacks: Int,
        val thrown: Int,
        val deciders: Int,
        val decidersWon: Int,
        val firstWon: Int,
        val firstWonThenSet: Int,
    )

    fun summary(sets: List<GameSet>): Summary {
        val bo3 = sets.filter { it.bo3 && it.decided }
        val deciders = bo3.filter { it.games.size == 3 }
        val firstWon = bo3.filter { it.first.win }
        return Summary(
            sets = bo3.size,
            won = bo3.count { it.won },
            sweeps = bo3.count { it.sweep },
            comebacks = bo3.count { it.comeback },
            thrown = bo3.count { it.thrown },
            deciders = deciders.size,
            decidersWon = deciders.count { it.won },
            firstWon = firstWon.size,
            firstWonThenSet = firstWon.count { it.won },
        )
    }

    /** Sessions: runs of games with less than [SessionRecap]'s 45 minutes between them. */
    fun sessions(battles: List<Tally.Battle>, gapMs: Long = 45 * 60 * 1000L): List<List<Tally.Battle>> {
        val out = mutableListOf<MutableList<Tally.Battle>>()
        for (b in battles.sortedBy { it.at }) {
            val open = out.lastOrNull()
            if (open != null && b.at - open.last().at <= gapMs) open += b else out += mutableListOf(b)
        }
        return out
    }
}
