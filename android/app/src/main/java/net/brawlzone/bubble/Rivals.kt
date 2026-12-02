package net.brawlzone.bubble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlin.math.ceil

/**
 * Three readings of the player's own Ranked games (2026-12-02, owner: "add
 * them all"), all from what the phone keeps (Tally, 30 days; EloLog):
 *
 *  - The nemesis: the enemy brawler that beats them most, which the bubble
 *    offers as "Your ban" while bans are open.
 *  - Their record on each map, with each brawler, which the bubble shows
 *    under the map it is drafting on.
 *  - The rank forecast: at this week's pace, the day the next rank comes.
 *
 * The bubble panel reads the first two from its storage, written before each
 * page load (Account.bootstrapScript), so nothing is sent anywhere.
 */
object Rivals {

    data class Nemesis(val id: Int, val lost: Int, val faced: Int)

    /** Fewest games against a brawler before it can be the nemesis. */
    private const val MIN_FACED = 4

    /** The enemy brawler that beat the player most: four games at least, lost 60% or more. */
    fun nemesis(games: List<Tally.Battle>): Nemesis? {
        val faced = HashMap<Int, Int>()
        val lost = HashMap<Int, Int>()
        for (g in games) {
            for (id in g.foes.toSet()) {
                faced[id] = (faced[id] ?: 0) + 1
                if (!g.win) lost[id] = (lost[id] ?: 0) + 1
            }
        }
        return faced.entries
            .filter { it.value >= MIN_FACED && (lost[it.key] ?: 0) * 10 >= it.value * 6 }
            .map { Nemesis(it.key, lost[it.key] ?: 0, it.value) }
            .maxWithOrNull(compareBy<Nemesis>({ it.lost }, { it.lost.toDouble() / it.faced }))
    }

    fun nemesis(context: Context, tag: String): Nemesis? = if (tag.isEmpty()) null else nemesis(Tally.battles(context, tag))

    /** The enemy brawler's name in the app's language (from the site's last answer), or null. */
    fun name(context: Context, id: Int): String? = Me.last(context)?.brawlerNames?.get(id)

    /**
     * What the bubble panel reads (components/bubble/panel-mine.ts):
     * { maps: { "Hard Rock Mine": { w, l, b: { "16000000": [w, l] } } }, ban: { id, lost, of } }.
     */
    fun panelJson(context: Context): String {
        val tag = Account.tag(context)
        val games = if (tag.isEmpty()) emptyList() else Tally.battles(context, tag)
        val maps = JSONObject()
        for ((key, list) in games.filter { it.mapKey != null }.groupBy { it.mapKey!! }) {
            val b = JSONObject()
            for ((bid, mine) in list.filter { it.bid > 0 }.groupBy { it.bid }) {
                val w = mine.count { it.win }
                b.put(bid.toString(), JSONArray().put(w).put(mine.size - w))
            }
            val w = list.count { it.win }
            maps.put(key, JSONObject().put("w", w).put("l", list.size - w).put("b", b))
        }
        val out = JSONObject().put("maps", maps)
        nemesis(games)?.let { out.put("ban", JSONObject().put("id", it.id).put("lost", it.lost).put("of", it.faced)) }
        return out.toString()
    }

    // ------------------------------------------------------------- forecast

    data class Forecast(val rank: String, val day: LocalDate)

    /**
     * When the next rank comes at this week's pace: the elo gained since the
     * first reading at least two days old within the last week, per day,
     * against the elo still to go. Null when the pace is flat or falling, or
     * the day is more than six weeks away.
     */
    fun forecast(context: Context, me: Me.Data?, season: Int?, now: Long = System.currentTimeMillis()): Forecast? {
        me ?: return null
        val toNext = me.toNext?.takeIf { it > 0 } ?: return null
        val next = me.next ?: return null
        val elo = me.elo ?: return null
        val points = EloLog.points(context, me.tag, season)
        val weekAgo = now - 7 * DAY_MS
        val from = points.firstOrNull { it.first >= weekAgo && now - it.first >= 2 * DAY_MS } ?: return null
        val days = (now - from.first).toDouble() / DAY_MS
        val pace = (elo - from.second) / days
        if (pace < 5) return null
        val need = ceil(toNext / pace).toLong().coerceAtLeast(1)
        if (need > 42) return null
        return Forecast(next, LocalDate.now(ZoneId.systemDefault()).plusDays(need))
    }

    /** "Friday" within the week, else "14 Dec", in the app's language. */
    fun dayLabel(context: Context, day: LocalDate): String {
        val locale = AppLang.locale(AppLang.current(context))
        val today = LocalDate.now()
        return when {
            day == today.plusDays(1) -> context.getString(R.string.forecast_tomorrow)
            day.isBefore(today.plusDays(7)) -> day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            else -> day.format(DateTimeFormatter.ofPattern("d MMM", locale))
        }
    }

    private const val DAY_MS = 24L * 60 * 60 * 1000
}
