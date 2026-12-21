package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ParsersTest {
    @Test fun playlistPreservesQuotedMetadataAndResolvesRelativeUrls() {
        val playlist = M3uParser.parse(
            "\uFEFF#EXTM3U x-tvg-url=\"guide.xml\"\r\n" +
                "#EXTINF:-1 tvg-id=\"news.uk\" tvg-name=\"News\" group-title=\"News, World\",News, HD\r\n" +
                "streams/news.m3u8\r\n#EXTINF:-1,Other\r\n#EXTGRP:Movies\r\nhttps://media.example/film.ts\r\n",
            "https://example.com/library/list.m3u",
        )
        assertEquals("https://example.com/library/guide.xml", playlist.guideUrl)
        assertEquals(2, playlist.channels.size)
        assertEquals("News, HD", playlist.channels[0].name)
        assertEquals("News, World", playlist.channels[0].group)
        assertEquals("https://example.com/library/streams/news.m3u8", playlist.channels[0].url)
        assertEquals("Movies", playlist.channels[1].group)
    }

    @Test fun playlistSkipsUnsupportedEntriesAndDeduplicatesWithoutLeakingMetadata() {
        val playlist = M3uParser.parse("""
            #EXTM3U
            #EXTINF:-1 tvg-id='bad' group-title='Wrong',Bad
            file:///etc/passwd
            https://example.com/live
            https://example.com/live
            #EXTINF:-1 tvg-id='next',Next
            rtsp://example.com:554/live
        """.trimIndent())
        assertEquals(2, playlist.channels.size)
        assertEquals("Ungrouped", playlist.channels[0].group)
        assertEquals("", playlist.channels[0].tvgId)
        assertEquals("next", playlist.channels[1].tvgId)
        assertEquals(playlist.channels[0].id, playlist.channels[0].copy(name = "Renamed").id)
    }

    @Test fun xmltvHandlesOffsetsAliasesAndProgrammeBoundaries() {
        val now = Instant.parse("2026-12-20T12:30:00Z").toEpochMilli()
        val guide = XmlTvParser.parse("""
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="news.id"><display-name>News HD</display-name></channel>
              <programme channel="news.id" start="20261220120000 +0100" stop="20261220130000 +0100"><title>Expired</title></programme>
              <programme channel="news.id" start="20261220130000 +0100" stop="20261220140000 +0100"><title>News &amp; Weather</title><desc>Headlines</desc></programme>
              <programme channel="news.id" start="20261220140000 +0100" stop="20261220150000 +0100"><title>Next</title></programme>
              <programme channel="news.id" start="invalid" stop="20261220160000 +0100"><title>Broken</title></programme>
            </tv>
        """.trimIndent().byteInputStream(), now)
        val channel = Channel("News HD", "https://example.com/live")
        assertEquals(2, guide.count)
        assertEquals("News & Weather", guide.now(channel, now)?.title)
        assertEquals("Headlines", guide.now(channel, now)?.description)
        assertEquals("Next", guide.now(channel, Instant.parse("2026-12-20T13:00:00Z").toEpochMilli())?.title)
        assertNull(guide.now(channel.copy(name = "Unknown"), now))
    }

    @Test fun timestampsDefaultToUtcAndRejectInvalidDates() {
        assertEquals(Instant.parse("2026-12-20T00:00:00Z").toEpochMilli(), XmlTvParser.timestamp("20261220"))
        assertEquals(Instant.parse("2026-12-20T12:30:00Z").toEpochMilli(), XmlTvParser.timestamp("20261220180000 +0530"))
        assertNull(XmlTvParser.timestamp("not a date"))
        assertNull(XmlTvParser.timestamp("20260230000000 +0000"))
        assertNull(XmlTvParser.timestamp(null))
    }

    @Test(expected = IllegalArgumentException::class)
    fun guideRejectsHtmlErrorPages() {
        XmlTvParser.parse("<html><body>Unavailable</body></html>".byteInputStream())
    }
}
