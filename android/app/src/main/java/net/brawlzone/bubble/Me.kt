package net.brawlzone.bubble

import android.content.Context
import org.json.JSONObject

/**
 * The player's own Ranked standing (1.40), from `/api/bubble/me`: the
 * "My rank" widget, the rank-up notification and the Sunday recap. Fetched by
 * the hourly check only when a player tag is set, and kept for the widget.
 */
object Me {

    /** `mode` is the game's mode key (1.42, for the squad feed); null from an older site answer. */
    /** 1.45 adds the brawler's id (its face), the map, and the player's kills, deaths and damage (-1: the log had none). */
    data class Game(
        val time: String,
        val win: Boolean,
        val star: Boolean,
        val brawler: String?,
        val mode: String? = null,
        val kills: Int = -1,
        val deaths: Int = -1,
        val damage: Int = -1,
        val bid: Int = 0,
        val map: String? = null,
        /** 2026-12-02: the other team's brawler ids (Rivals: the nemesis). */
        val foes: List<Int> = emptyList(),
        /** 2026-12-02: the map's English name, as the bubble panel keys maps. */
        val mapKey: String? = null,
        /** 1.49: the player's rank tier then (1-22, 0 unknown): Mythic I (13) and up plays best-of-three sets. */
        val rk: Int = 0,
    )

    data class Data(
        val tag: String,
        val name: String,
        val iconUrl: String?,
        val elo: Int?,
        val rank: String?,
        val rankIndex: Int,
        val rankIcon: String?,
        val next: String?,
        val toNext: Int?,
        val share: Double?,
        val winsToNext: Int?,
        val games: Int,
        val wins: Int,
        val losses: Int,
        val stars: Int,
        val list: List<Game>,
        /** 1.42: each mode key's name in the app's language. */
        val modes: Map<String, String> = emptyMap(),
        /** 1.45: brawler faces by id and mode art by key, for the games listed. */
        val icons: Map<Int, String> = emptyMap(),
        val modeIcons: Map<String, String> = emptyMap(),
        /** 1.47: the player shows a Bubble Supporter badge (friends' apps draw a gold name). */
        val supporter: Boolean = false,
        /** 1.51: the ring that Supporter wears (Rings), or null. */
        val ring: String? = null,
        /** 1.47 (2026-12-02): brawlzone.net profile views, this week and the week before. */
        val views: Views? = null,
        /** 2026-12-02: a Supporter's short profile link, brawlzone.net/u/name. */
        val link: String? = null,
        /** 2026-12-02: kudos visitors gave the profile, this week and in all. */
        val kudos: Kudos? = null,
        /** 2026-12-02: every brawler in the games listed, by id, in the app's language. */
        val brawlerNames: Map<Int, String> = emptyMap(),
        /** 2.3: straight wins to reach each rank (0-21), null where the site cannot tell, for the season goal. */
        val winsTo: List<Int?> = emptyList(),
        /** 2.3: every rank's name (0-21) in the app's language, for the season goal picker. */
        val rankNames: List<String?> = emptyList(),
    )

    data class Kudos(val week: Int, val total: Int)

    data class Views(val week: Int, val previous: Int)

    private const val KEY = "me"

    fun url(context: Context, tag: String) =
        "${Http.SITE}/api/bubble/me?tag=$tag&lang=${AppLang.current(context)}"

    /** Off the main thread. Null without a tag or when the lookup fails. */
    fun fetch(context: Context): Data? {
        val tag = Account.tag(context)
        if (tag.isEmpty()) return null
        val body = runCatching { Http.text(url(context, tag)) }.getOrNull() ?: return null
        val data = runCatching { parse(body) }.getOrNull() ?: return null
        Alerts.prefs(context).edit().putString(KEY, body).apply()
        return data
    }

    /** The last answer, for the current tag only. */
    fun last(context: Context): Data? {
        val body = Alerts.prefs(context).getString(KEY, null) ?: return null
        val data = runCatching { parse(body) }.getOrNull() ?: return null
        return data.takeIf { it.tag == Account.tag(context) }
    }

    /** One game of a site answer (`/api/bubble/me` and `/api/bubble/review` list them alike). */
    fun game(g: JSONObject) = Game(
        time = g.optString("t"),
        win = g.optBoolean("win"),
        star = g.optBoolean("star"),
        brawler = g.optString("brawler").takeIf { it.isNotEmpty() && it != "null" },
        mode = g.optString("mode").takeIf { it.isNotEmpty() && it != "null" },
        kills = g.optInt("k", -1),
        deaths = g.optInt("d", -1),
        damage = g.optInt("dmg", -1),
        bid = g.optInt("bid", 0),
        map = g.optString("map").takeIf { it.isNotEmpty() && it != "null" },
        foes = g.optJSONArray("foes")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 } }.orEmpty(),
        mapKey = g.optString("mk").takeIf { it.isNotEmpty() && it != "null" },
        rk = if (g.isNull("rk")) 0 else g.optInt("rk", 0),
    )

    fun parse(body: String): Data {
        val j = JSONObject(body)
        val recent = j.optJSONObject("recent")
        val list = j.optJSONArray("games")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val g = a.optJSONObject(i) ?: return@mapNotNull null
                game(g)
            }
        }.orEmpty()
        fun optInt(key: String): Int? = if (j.isNull(key) || !j.has(key)) null else j.optInt(key)
        fun optStr(key: String): String? = if (j.isNull(key)) null else j.optString(key).takeIf { it.isNotEmpty() }
        return Data(
            tag = j.optString("tag"),
            name = j.optString("name"),
            iconUrl = optStr("iconUrl"),
            elo = optInt("elo"),
            rank = optStr("rank"),
            rankIndex = j.optInt("rankIndex", -1),
            rankIcon = optStr("rankIcon"),
            next = optStr("next"),
            toNext = optInt("toNext"),
            share = if (j.isNull("share")) null else j.optDouble("share"),
            winsToNext = optInt("winsToNext"),
            games = recent?.optInt("games") ?: 0,
            wins = recent?.optInt("wins") ?: 0,
            losses = recent?.optInt("losses") ?: 0,
            stars = recent?.optInt("stars") ?: 0,
            list = list,
            modes = j.optJSONObject("modes")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty(),
            icons = j.optJSONObject("icons")?.let { o ->
                o.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { id -> id to o.optString(k) } }
                    .filter { it.second.startsWith("https://") }.toMap()
            }.orEmpty(),
            modeIcons = j.optJSONObject("modeIcons")?.let { o ->
                o.keys().asSequence().associateWith { o.optString(it) }.filterValues { it.startsWith("https://") }
            }.orEmpty(),
            supporter = j.optBoolean("supporter"),
            ring = if (j.isNull("ring")) null else j.optString("ring").takeIf { it.isNotEmpty() },
            views = j.optJSONObject("views")?.let { Views(it.optInt("week"), it.optInt("previous")) },
            link = j.optString("link").takeIf { it.startsWith("https://") },
            kudos = j.optJSONObject("kudos")?.let { Kudos(it.optInt("week"), it.optInt("total")) },
            brawlerNames = j.optJSONObject("bnames")?.let { o ->
                o.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { id -> id to o.optString(k) } }.filter { it.second.isNotEmpty() }.toMap()
            }.orEmpty(),
            winsTo = j.optJSONArray("winsTo")?.let { a -> (0 until a.length()).map { i -> if (a.isNull(i)) null else a.optInt(i) } }.orEmpty(),
            rankNames = j.optJSONArray("rankNames")?.let { a ->
                (0 until a.length()).map { i -> if (a.isNull(i)) null else a.optString(i).takeIf { it.isNotEmpty() } }
            }.orEmpty(),
        )
    }
}
