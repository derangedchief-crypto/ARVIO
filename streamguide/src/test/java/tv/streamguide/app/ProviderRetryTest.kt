package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI
import java.net.SocketTimeoutException

class ProviderRetryTest {
    private val uri = URI("https://tv.extremeiptv.net/player_api.php")

    private class Response(private val code: Int, private val timeout: Boolean = false) : HttpURLConnection(
        java.net.URL("https://tv.extremeiptv.net/player_api.php"),
    ) {
        var closed = false
        override fun connect() {}
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode(): Int {
            if (timeout) throw SocketTimeoutException()
            return code
        }
        override fun getInputStream() = "{}".byteInputStream()
    }

    @Test fun temporary504RecoversAndClosesEachConnection() {
        val responses = listOf(Response(504), Response(503), Response(200))
        var calls = 0
        val delays = mutableListOf<Long>()
        val transport = HttpsProviderTransport({ responses[calls++] }, { delays += it })
        assertEquals("{}", String(transport.get(uri, 100)))
        assertEquals(3, calls)
        assertEquals(listOf(1000L, 2000L), delays)
        assertTrue(responses.all { it.closed })
    }

    @Test fun persistent504StopsAfterThreeRequests() {
        var calls = 0
        val transport = HttpsProviderTransport({ calls++; Response(504) }, {})
        val error = assertThrows(ProviderFailure::class.java) { transport.get(uri, 100) }
        assertEquals(504, error.httpStatus)
        assertEquals(3, calls)
    }

    @Test fun rejectedCredentialsAreNotRetried() {
        var calls = 0
        val transport = HttpsProviderTransport({ calls++; Response(401) }, {})
        assertThrows(ProviderFailure::class.java) { transport.get(uri, 100) }
        assertEquals(1, calls)
    }

    @Test fun socketTimeoutRecovers() {
        var calls = 0
        val transport = HttpsProviderTransport({ calls++; Response(200, timeout = calls == 1) }, {})
        assertEquals("{}", String(transport.get(uri, 100)))
        assertEquals(2, calls)
    }
}
