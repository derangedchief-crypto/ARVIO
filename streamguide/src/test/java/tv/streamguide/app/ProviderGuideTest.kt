package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.SequenceInputStream
import java.util.Collections

class ProviderGuideTest {
    @Test fun largeGuideStreamsAndKeepsOnlyRequestedChannels() {
        val programme = """<programme channel="wanted" start="20261220230000 +0000" stop="20261221000000 +0000"><title>Live news</title><desc>${"x".repeat(1024 * 1024)}</desc></programme>"""
        val parts = sequence {
            yield(ByteArrayInputStream("<tv>".toByteArray()))
            repeat(66) { yield(ByteArrayInputStream(programme.toByteArray())) }
            yield(ByteArrayInputStream("""<programme channel="other" start="20261220230000 +0000" stop="20261221000000 +0000"><title>Other</title></programme></tv>""".toByteArray()))
        }
        val input = SequenceInputStream(Collections.enumeration(parts.asIterable().toList()))
        val now = XmlTvParser.timestamp("20261220233000 +0000")!!
        val guide = input.use { XmlTvParser.parse(it, now, setOf("wanted"), 48) }
        assertEquals(48, guide.count)
        assertEquals("Live news", guide.now(Channel("News", "", tvgId = "wanted"), now)?.title)
        assertEquals(4000, guide.now(Channel("News", "", tvgId = "wanted"), now)?.description?.length)
        assertNull(guide.now(Channel("Other", "", tvgId = "other"), now))
    }
}
