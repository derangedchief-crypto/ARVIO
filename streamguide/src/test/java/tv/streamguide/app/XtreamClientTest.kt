package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XtreamClientTest {
    private val login = ProviderCredentials("test user", "a/b&c")

    @Test fun mapsProviderCategoriesAndIgnoresExternalStreamAddresses() {
        val requests = mutableListOf<URI>()
        val client = XtreamClient { uri, _ ->
            requests += uri
            when {
                uri.query.contains("get_live_categories") -> """[{"category_id":"1","category_name":"News"}]"""
                uri.query.contains("get_live_streams") -> """[{"stream_id":7,"name":"Test News","category_id":"1","epg_channel_id":"news","direct_source":"https://other.invalid/video"}]"""
                else -> """{"user_info":{"auth":1,"status":"Active","exp_date":null,"allowed_output_formats":["ts","m3u8"]},"server_info":{"url":"other.invalid"}}"""
            }.toByteArray()
        }
        val result = client.load(login)
        assertEquals("News", result.channels.single().group)
        assertEquals("news", result.channels.single().tvgId)
        assertEquals("https://tv.extremeiptv.net/live/test%20user/a%2Fb%26c/7.ts", result.channels.single().url)
        assertTrue(requests.all { XtreamProvider.permits(it) })
        assertEquals(3, requests.size)
    }

    @Test fun rejectsInactiveExpiredAndInvalidLoginsBeforeFetchingChannels() {
        listOf(
            """{"auth":0,"status":"Active"}""",
            """{"auth":1,"status":"Disabled"}""",
            """{"auth":1,"status":"Active","exp_date":"1"}""",
        ).forEach { user ->
            var calls = 0
            val client = XtreamClient { _, _ -> calls++; """{"user_info":$user}""".toByteArray() }
            assertThrows(ProviderFailure::class.java) { client.load(login) }
            assertEquals(1, calls)
        }
    }

    @Test fun htmlResponseIsReportedWithoutExposingCredentials() {
        val client = XtreamClient { _, _ -> "<html>Operations dashboard</html>".toByteArray() }
        val error = assertThrows(ProviderFailure::class.java) { client.load(login) }
        assertFalse(error.message!!.contains(login.password))
        assertFalse(login.toString().contains(login.password))
    }

    @Test fun configuredOriginRejectsAlternateHostsPortsAndDowngrades() {
        listOf("http://tv.extremeiptv.net/player_api.php", "https://elsewhere.invalid/",
            "https://tv.extremeiptv.net:8443/", "https://user@tv.extremeiptv.net/").forEach {
            assertFalse(XtreamProvider.permits(URI(it)))
        }
        assertTrue(XtreamProvider.permits(XtreamProvider.guide(login)))
        assertFalse(XtreamProvider.permitsStream("https://elsewhere.invalid/live/1.ts"))
    }
}
