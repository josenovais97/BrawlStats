package net.brawlzone.bubble

/**
 * Bans or picks, over one draft (2.5). The backdrop's colour says it in every
 * frame, but a frame can be caught in a flash, a dialog or before the first
 * turn, and one such look used to turn the bar from picks back to bans. A
 * draft goes one way: bans first, then picks, and never back.
 */
class DraftPhase {
    /** Bans being made, picks, or null while it cannot be told yet. */
    var banning: Boolean? = null
        private set
    private var bans = false
    private var over = false
    private var first = -1L
    private var last: Boolean? = null
    private var count = 0
    private var since = 0L

    /** One look: the backdrop's word ([ban], null when it has none), and whether an enemy's brawler is in. */
    fun see(ban: Boolean?, now: Long, enemyIn: Boolean): Boolean? {
        if (over) return banning
        if (first < 0) first = now
        if (enemyIn) return end()
        if (ban == null) {
            if (banning == null && now - first >= SETTLE_MS) banning = false
            return banning
        }
        if (ban != last) {
            last = ban
            count = 1
            since = now
        } else count++
        if (count < 2) return banning
        if (ban) {
            banning = true
            bans = true
        } else if (bans) {
            if (now - since >= SURE_MS) return end()
        } else if (now - since >= SETTLE_MS) {
            // A rank without bans, or the moment before the first one: picks, until bans are seen.
            banning = false
        }
        return banning
    }

    private fun end(): Boolean {
        over = true
        banning = false
        return false
    }

    companion object {
        /** Picks this long after bans, in two looks or more, and the bans are over. */
        const val SURE_MS = 800L
        const val SETTLE_MS = 2_000L
    }
}
