package net.brawlzone.bubble

import android.widget.LinearLayout

/**
 * Where the ad card goes (2.1, Ads.placeCard): in Games under the fourth
 * match, on Season's Rank page under the elo line, and on its Stats page under
 * the first two cards. Nowhere on a page with less than that on it, and on
 * every other tab the banner is back. Called whenever one of them is drawn.
 */
internal fun MainActivity.paintAdCard() {
    var box: LinearLayout? = null
    var at = -1
    when (tab) {
        Tabs.FEED -> if (BattleHistory.view == BattleHistory.LIST) {
            box = findViewById(R.id.feed_page_list)
            at = BattleHistory.adAt
        }
        Tabs.SEASON -> when (SeasonPages.page) {
            SeasonPages.RANK -> if (SeasonPages.which == SeasonPages.NOW) {
                box = findViewById(R.id.rank_page)
                at = RankPage.adAt
            }
            SeasonPages.STATS -> {
                box = findViewById(R.id.season_stats_page)
                at = if (SeasonData.last(this, SeasonPages.which)?.mine != null && (box?.childCount ?: 0) > 2) 2 else -1
            }
        }
    }
    Ads.placeCard(this, box.takeIf { at >= 0 }, at)
}
