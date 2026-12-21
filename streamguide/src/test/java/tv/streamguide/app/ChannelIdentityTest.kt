package tv.streamguide.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

class ChannelIdentityTest {
    @Test fun channelIdsRemainCompatibleWithSavedFavorites() {
        listOf(
            Channel("News", "https://example.test/1", tvgId = "news"),
            Channel("Émission", "https://example.test/é", tvgId = "日本"),
            Channel("No guide ID", "https://example.test/3"),
        ).forEach { channel ->
            val previousFormat = MessageDigest.getInstance("SHA-256")
                .digest("${channel.tvgId}\u0000${channel.url}".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            assertEquals(previousFormat, channel.id)
        }
    }
}
