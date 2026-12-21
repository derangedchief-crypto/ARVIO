package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test

class OnNowChannelsTest {
    @Test fun mixesPopularNetworksWithoutInternationalOrDuplicateQualityFeeds() {
        val names = listOf("CA | TSN 1 HD", "CA | TSN 1 FHD", "CA | CP24", "CA | CTV",
            "USA | ESPN", "USA | CNN", "USA | NBC", "CA | ATN", "UK | BBC", "CA | Unknown")
        val channels = names.map { Channel(it, it, tvgId = it) } +
            Channel("MX | HISTORY", "mx", group = "USA: ENTERTAINMENT", tvgId = "mx")
        val guide = Guide(channels.map { Programme(it.tvgId, "Current programme", 0, 100) })
        val result = OnNowChannels(1).select(channels, guide, 50)
        assertEquals(6, result.size)
        assertTrue(result.any { it.name.contains("CP24") })
        assertEquals(1, result.count { it.name.contains("TSN") })
        assertFalse(result.any { it.name.contains("ATN") || it.name.contains("BBC") || it.name.contains("Unknown") })
        // Identical programme titles across networks must not erase the channel mix.
        assertTrue(result.take(3).any { it.name.contains("TSN") || it.name.contains("ESPN") })
        assertTrue(result.take(3).any { it.name.contains("CP24") || it.name.contains("CNN") })
        assertTrue(result.take(3).any { it.name.contains("CTV") || it.name.contains("NBC") })
    }

    @Test fun changesBetweenSeedsButStaysStableWithinAVisitAndRequiresCurrentListings() {
        val channels = (1..20).map { Channel("CA | TSN $it", "$it", tvgId = "$it") }
        val guide = Guide(channels.map { Programme(it.tvgId, "Game ${it.tvgId}", 0, 100) })
        val selector = OnNowChannels(1)
        val first = selector.select(channels, guide, 50)
        assertEquals(first, selector.select(channels, guide, 50))
        assertNotEquals(first, OnNowChannels(2).select(channels, guide, 50))
        assertTrue(selector.select(channels, guide, 101).isEmpty())
        assertTrue(selector.select(channels, Guide(emptyList()), 50).isEmpty())
    }
}
