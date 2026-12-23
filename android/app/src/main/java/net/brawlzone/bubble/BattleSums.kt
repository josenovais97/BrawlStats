package net.brawlzone.bubble

/** What a list of games adds up to, for Battle History's Stats (1.50). Plain numbers, so it can be tested. */
internal object BattleSums {

    class Rate(var games: Int = 0, var wins: Int = 0, var fought: Int = 0, var kills: Int = 0, var deaths: Int = 0) {
        /** A draw counts for neither side, so it stays out of every rate. */
        fun add(g: Battles.Game) {
            if (g.win == null) return
            games++
            if (g.win == true) wins++
            val you = g.you ?: return
            if (!you.fought) return
            fought++
            kills += you.kills
            deaths += you.deaths
        }
    }

    class Sum {
        var games = 0
        var wins = 0
        var losses = 0
        var stars = 0
        var fought = 0
        var kills = 0
        var deaths = 0
        var deathless = 0
        var damage = 0L
        var healing = 0L
        val kd get() = kills.toDouble() / maxOf(1, deaths)
        val modes = LinkedHashMap<String, Rate>()
        val brawlers = LinkedHashMap<Int, Rate>()
        val maps = LinkedHashMap<String, Rate>()
        /** Enemy brawlers, with the games and wins against each. */
        val foes = HashMap<Int, Rate>()
        /** How many games each brawler was banned in, of [banGames] with bans. */
        val bans = HashMap<Int, Int>()
        var banGames = 0
        /** The brawlers the player banned themselves, with the games and wins of each. */
        val own = HashMap<Int, Rate>()
        /** Team-mates by tag: their games together, and the name last seen. */
        val mates = HashMap<String, Pair<Rate, String>>()
    }

    fun of(list: List<Battles.Game>): Sum = Sum().apply {
        for (g in list) {
            // A draw is a game, and neither a win nor a loss.
            games++
            if (g.win == true) wins++ else if (g.win == false) losses++
            val you = g.you ?: continue
            if (you.star) stars++
            if (you.fought) {
                fought++
                kills += you.kills
                deaths += you.deaths
                damage += maxOf(0, you.damage)
                healing += maxOf(0, you.healing)
                if (you.deaths == 0) deathless++
            }
            g.mode?.let { modes.getOrPut(it) { Rate() }.add(g) }
            g.map?.let { maps.getOrPut(it) { Rate() }.add(g) }
            if (you.brawler > 0) brawlers.getOrPut(you.brawler) { Rate() }.add(g)
            if (g.win == null) continue
            if (you.ban > 0) own.getOrPut(you.ban) { Rate() }.add(g)
            // Showdown's other nine are not "against you" the way a team of three is.
            if (g.foes.size <= 5) for (id in g.foes.map { it.brawler }.distinct()) if (id > 0) foes.getOrPut(id) { Rate() }.add(g)
            if (g.bans.isNotEmpty()) {
                banGames++
                for (id in g.bans.distinct()) bans[id] = (bans[id] ?: 0) + 1
            }
            for (p in g.mine) {
                if (p.you || p.tag == null || p.name == null) continue
                val rate = mates[p.tag]?.first ?: Rate()
                rate.add(g)
                // Newest first, so the first name seen is the current one.
                mates[p.tag] = rate to (mates[p.tag]?.second ?: p.name)
            }
        }
    }

    /**
     * A Supporter's all-time bests (1.53): over every game kept, the best day
     * (five games or more), the best brawler (fifteen games or more) and the
     * best map (ten games or more). The longest run of wins and the busiest
     * day are worked out too, but the free Records (Records.kt, My season)
     * already show those, so the card leaves them out. Draws neither make
     * nor break a run. Days in [zone].
     */
    class Records(
        val streak: Int,
        val streakEnd: Long?,
        val busiest: Pair<java.time.LocalDate, Rate>?,
        val bestDay: Pair<java.time.LocalDate, Rate>?,
        val bestBrawler: Pair<Int, Rate>?,
        val bestMap: Pair<String, Rate>?,
    ) {
        val any get() = bestDay != null || bestBrawler != null || bestMap != null
    }

    fun records(list: List<Battles.Game>, zone: java.time.ZoneId): Records {
        var run = 0
        var best = 0
        var bestEnd: Long? = null
        for (g in list.sortedBy { it.at }) {
            when (g.win) {
                true -> if (++run > best) {
                    best = run
                    bestEnd = g.at
                }
                false -> run = 0
                null -> Unit
            }
        }
        val days = LinkedHashMap<java.time.LocalDate, Rate>()
        for (g in list) days.getOrPut(java.time.Instant.ofEpochMilli(g.at).atZone(zone).toLocalDate()) { Rate() }.add(g)
        val rate = { r: Rate -> r.wins.toDouble() / maxOf(1, r.games) }
        val busiest = days.entries.filter { it.value.games >= 2 }.maxWithOrNull(compareBy({ it.value.games }, { it.key }))?.toPair()
        val bestDay = days.entries.filter { it.value.games >= 5 }.maxWithOrNull(compareBy({ rate(it.value) }, { it.value.games }, { it.key }))?.toPair()
        val brawlers = HashMap<Int, Rate>()
        for (g in list) g.you?.brawler?.takeIf { it > 0 }?.let { brawlers.getOrPut(it) { Rate() }.add(g) }
        val bestBrawler = brawlers.entries.filter { it.value.games >= 15 }.maxWithOrNull(compareBy({ rate(it.value) }, { it.value.games }))?.toPair()
        val maps = HashMap<String, Rate>()
        for (g in list) g.map?.let { maps.getOrPut(it) { Rate() }.add(g) }
        val bestMap = maps.entries.filter { it.value.games >= 10 }.maxWithOrNull(compareBy({ rate(it.value) }, { it.value.games }, { it.key }))?.toPair()
        return Records(best, bestEnd, busiest, bestDay, bestBrawler, bestMap)
    }
}
