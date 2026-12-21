package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChannelBackgroundsTest {
    @Test fun catalogueMatchesQualityFeedsButNeverOtherChannelsOrLogos() {
        val catalogue = ChannelBackgrounds.parse(File("../artwork/channel-backgrounds.json").readText())
        assertEquals(ChannelBackgrounds.cp24, catalogue[ChannelBackgrounds.key("CA | CP24 HD")])
        assertNull(catalogue[ChannelBackgrounds.key("CP42")])
        assertNull(catalogue[ChannelBackgrounds.key("CP24 EXTRA")])
        assertTrue(catalogue.values.none { it.contains("logo", true) })
    }
}
