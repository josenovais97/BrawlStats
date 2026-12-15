package net.brawlzone.bubble

/**
 * Players met before (2.0): someone in this match who was in an earlier one,
 * on either side, and how those went. Only from the games on the phone, and
 * plain enough to be tested.
 */
internal object Met {
    class Person(
        val tag: String,
        val name: String,
        val brawler: Int,
        /** Earlier matches on the player's side, and against them; wins are the player's. */
        val with: BattleSums.Rate,
        val against: BattleSums.Rate,
    ) {
        val times get() = with.games + against.games
    }

    /**
     * Everyone in [match] met in an earlier match of [all], the most met
     * first. A set counts once: three games against the same three people is
     * one meeting. [skip] are people who are not news: the squad.
     */
    fun of(all: List<Battles.Match>, match: Battles.Match, skip: Set<String>): List<Person> {
        val here = LinkedHashMap<String, Battles.Player>()
        for (g in match.games) for (p in g.all) if (!p.you && p.tag != null && p.tag !in skip) here.putIfAbsent(p.tag, p)
        if (here.isEmpty()) return emptyList()
        val with = HashMap<String, BattleSums.Rate>()
        val against = HashMap<String, BattleSums.Rate>()
        for (m in all) {
            if (m.first.at >= match.first.at || m.win == null) continue
            fun count(side: List<Battles.Player>, into: HashMap<String, BattleSums.Rate>) {
                for (tag in side.mapNotNull { it.tag }.distinct()) if (tag in here) into.getOrPut(tag) { BattleSums.Rate() }.apply {
                    games++
                    if (m.win == true) wins++
                }
            }
            count(m.first.mine.filter { !it.you }, with)
            // Showdown's other nine are not a team to have a record against.
            if (m.first.foes.size <= 5) count(m.first.foes, against)
        }
        return here.mapNotNull { (tag, p) ->
            val w = with[tag]
            val a = against[tag]
            if (w == null && a == null) null else Person(tag, p.name ?: "#$tag", p.brawler, w ?: BattleSums.Rate(), a ?: BattleSums.Rate())
        }.sortedByDescending { it.times }
    }
}
