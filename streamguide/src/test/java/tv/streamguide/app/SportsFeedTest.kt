package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SportsFeedTest {
    @Test fun matchesLargeLineupWithoutLosingTeamOrEpgResults() {
        val event = SportsEvent("large", "NBA", "Knicks at Cavaliers", 100000, "Live", true, false,
            listOf("New York Knicks", "Cleveland Cavaliers"), emptyList(), emptyList(), emptyList())
        val lineup = (1..30000).map { Channel("Channel $it", "https://example.test/$it", group = "General") }
        val dedicated = Channel("NBA | Cleveland Cavaliers", "https://example.test/team")
        val epg = lineup.last()
        val listings = Guide(listOf(Programme(epg.name, "Knicks vs Cavaliers", 100000, 200000)))
        val started = System.nanoTime()
        assertEquals(listOf(epg, dedicated), event.matchingChannels(lineup + dedicated, listings))
        println("30,001-channel sports match: ${(System.nanoTime() - started) / 1_000_000}ms")
    }
    @Test fun matchesTeamChannelsWithoutGuideAndAvoidsUnrelatedNames() {
        val event = SportsEvent("1", "NBA", "Knicks at Cavaliers", 100000, "Live", true, false,
            listOf("New York Knicks", "Cleveland Cavaliers"), emptyList(), emptyList(), emptyList())
        val full = Channel("US | New York Knicks HD", "https://example.test/1")
        val short = Channel("Cavaliers", "https://example.test/2", group = "NBA Teams")
        val unrelated = Channel("New York News", "https://example.test/3")
        val substring = Channel("KnicksExtra", "https://example.test/4", group = "NBA")
        val wrongSport = Channel("Cavaliers", "https://example.test/5", group = "College Football")
        assertEquals(listOf(full, short), event.matchingChannels(
            listOf(full, short, unrelated, substring, wrongSport), Guide(emptyList())))
    }

    @Test fun parsesRealFeedShapeAndSkipsIncompleteEvents() {
        val events = SportsFeed.parse("""
            {"events":[{"id":"game1","name":"New York Knicks at Cleveland Cavaliers",
             "date":"2026-12-22T00:00Z",
             "status":{"type":{"state":"pre","completed":false,"shortDetail":"7:00 PM"}},
             "competitions":[{"competitors":[
                {"team":{"displayName":"New York Knicks","logo":"https://example.test/ny.png"},"score":"0"},
                {"team":{"displayName":"Cleveland Cavaliers","logo":"https://example.test/cle.png"},"score":"0"}
             ],"broadcasts":[{"names":["ESPN"]}]}]}, {"id":"incomplete"}]}
        """.trimIndent(), "NBA")
        assertEquals(1, events.size)
        val event = events.single()
        assertFalse(event.live)
        assertFalse(event.finished)
        assertEquals(listOf("ESPN"), event.networks)
        assertEquals(2, event.badges.size)
        val correct = Channel("NBA 1", "https://example.test/1", tvgId = "one")
        val wrong = Channel("NBA 2", "https://example.test/2", tvgId = "two")
        val guide = Guide(listOf(
            Programme("one", "Cleveland Cavaliers vs New York Knicks", event.start, event.start + 7200000),
            Programme("two", "Knicks vs Cavaliers", event.start + 86400000, event.start + 93600000),
        ))
        assertEquals(listOf(correct), event.matchingChannels(listOf(correct, wrong), guide))
    }
}
