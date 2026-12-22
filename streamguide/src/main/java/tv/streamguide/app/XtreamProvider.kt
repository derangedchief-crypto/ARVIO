package tv.streamguide.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.FilterInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

class ProviderCredentials(val username: String, val password: String) {
    override fun toString() = "ProviderCredentials([redacted])"
}

class ProviderFailure(val userMessage: String, val httpStatus: Int? = null) : IOException(userMessage)

data class ProviderAccount(val username: String, val status: String, val expiresAt: Long?, val format: String)
data class ProviderLibrary(val account: ProviderAccount, val channels: List<Channel>)

object XtreamProvider {
    const val HOST = "tv.extremeiptv.net"
    const val BASE_URL = "https://tv.extremeiptv.net"
    const val DISPLAY_NAME = "Extreme IPTV"

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun api(credentials: ProviderCredentials, action: String? = null): URI {
        require(action == null || action in setOf("get_live_categories", "get_live_streams"))
        return URI("$BASE_URL/player_api.php?username=${encode(credentials.username)}&password=${encode(credentials.password)}" +
            (action?.let { "&action=$it" } ?: ""))
    }

    fun guide(credentials: ProviderCredentials): URI =
        URI("$BASE_URL/xmltv.php?username=${encode(credentials.username)}&password=${encode(credentials.password)}")

    fun stream(credentials: ProviderCredentials, id: Long, format: String): String {
        require(id > 0 && format in setOf("m3u8", "ts"))
        return "$BASE_URL/live/${encode(credentials.username)}/${encode(credentials.password)}/$id.$format"
    }

    fun permits(uri: URI): Boolean = uri.scheme == "https" && uri.host.equals(HOST, true) &&
        uri.port in listOf(-1, 443) && uri.userInfo == null && uri.fragment == null

    fun permitsStream(url: String): Boolean = runCatching {
        val uri = URI(url)
        permits(uri) && uri.rawPath.startsWith("/live/") && uri.query == null
    }.getOrDefault(false)
}

fun interface ProviderTransport {
    fun get(uri: URI, limit: Int): ByteArray
    fun loadGuide(uri: URI, channels: Set<String>): Guide =
        get(uri, 256 * 1024 * 1024).inputStream().use { XmlTvParser.parse(it, channelIds = channels, perChannelLimit = 48) }
}

class HttpsProviderTransport(
    private val connect: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) : ProviderTransport {
    override fun get(uri: URI, limit: Int): ByteArray = read(uri, limit) { it.readBytes() }

    override fun loadGuide(uri: URI, channels: Set<String>): Guide =
        read(uri, 256 * 1024 * 1024) { XmlTvParser.parse(it, channelIds = channels, perChannelLimit = 48) }

    private fun <T> read(uri: URI, limit: Int, consume: (InputStream) -> T): T {
        for (attempt in 0..2) {
            try {
                return readOnce(uri, limit, consume)
            } catch (error: IOException) {
                val transient = error is java.net.SocketTimeoutException ||
                    (error is ProviderFailure && error.httpStatus in setOf(502, 503, 504))
                if (!transient || attempt == 2) throw error
                pause(1000L * (attempt + 1))
            }
        }
        error("Unreachable")
    }

    private fun <T> readOnce(uri: URI, limit: Int, consume: (InputStream) -> T): T {
        var target = uri
        repeat(5) {
            if (!XtreamProvider.permits(target)) throw ProviderFailure("The provider redirected outside its configured HTTPS server.")
            val connection = connect(target)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 60000
            connection.setRequestProperty("User-Agent", "StreamGuide/0.3")
            connection.setRequestProperty("Accept-Encoding", "gzip")
            try {
                when (val code = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location")
                            ?: throw ProviderFailure("The provider returned an incomplete redirect.")
                        target = target.resolve(location)
                    }
                    401, 403 -> throw ProviderFailure("The provider rejected this login. Check your username, password, and account status.")
                    404 -> throw ProviderFailure("The Xtream Codes endpoint was not found at ${XtreamProvider.HOST} (HTTP 404). Contact your provider.")
                    in 200..299 -> return connection.inputStream.use { input ->
                        val buffered = input.buffered()
                        buffered.mark(2)
                        val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
                        buffered.reset()
                        val decoded = if (gzip) GZIPInputStream(buffered) else buffered
                        decoded.use { stream ->
                            val bounded = object : FilterInputStream(stream) {
                                var count = 0L
                                fun account(n: Int) {
                                    if (n > 0) count += n
                                    if (count > limit) throw ProviderFailure("The provider response exceeds the supported size.")
                                }
                                override fun read(): Int = `in`.read().also { if (it >= 0) account(1) }
                                override fun read(b: ByteArray, off: Int, len: Int): Int =
                                    `in`.read(b, off, len).also { account(it) }
                            }
                            consume(bounded)
                        }
                    }
                    else -> throw ProviderFailure("The provider returned HTTP $code. Please try again later.", code)
                }
            } finally { connection.disconnect() }
        }
        throw ProviderFailure("The provider returned too many redirects.")
    }
}

class XtreamClient(private val transport: ProviderTransport = HttpsProviderTransport()) {
    fun load(credentials: ProviderCredentials, now: Long = System.currentTimeMillis()): ProviderLibrary {
        if (credentials.username.isBlank() || credentials.password.isEmpty()) throw ProviderFailure("Enter your username and password.")
        val login = stage("Account login") { objectResponse(XtreamProvider.api(credentials)) }
        val user = login.optJSONObject("user_info") ?: throw ProviderFailure("The server did not return a valid Xtream Codes login response.")
        if (user.optString("auth") != "1") throw ProviderFailure("Incorrect username or password.")
        val status = user.optString("status")
        if (!status.equals("Active", true)) throw ProviderFailure("This provider account is not active.")
        val expiresAt = user.optString("exp_date").toLongOrNull()?.takeIf { it > 0 }?.let { seconds ->
            if (seconds > Long.MAX_VALUE / 1000) throw ProviderFailure("The provider returned an invalid expiry date.")
            seconds * 1000
        }
        if (expiresAt != null && expiresAt <= now) throw ProviderFailure("This provider account has expired.")
        val outputs = user.optJSONArray("allowed_output_formats")
        val formats = if (outputs == null) listOf("ts") else (0 until outputs.length()).map { outputs.optString(it) }
        val format = when {
            "ts" in formats -> "ts"
            "m3u8" in formats -> "m3u8"
            else -> throw ProviderFailure("The account does not allow a supported live stream format.")
        }
        val categories = stage("Channel groups") { arrayResponse(XtreamProvider.api(credentials, "get_live_categories")) }
        val names = (0 until categories.length()).mapNotNull { index ->
            categories.optJSONObject(index)?.let { category ->
                category.optString("category_id") to category.optString("category_name").ifBlank { "Ungrouped" }
            }
        }.toMap()
        val streams = stage("Live channel list") { arrayResponse(XtreamProvider.api(credentials, "get_live_streams")) }
        val channels = (0 until streams.length()).mapNotNull { index ->
            val stream = streams.optJSONObject(index) ?: return@mapNotNull null
            val id = stream.optString("stream_id").toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val type = stream.optString("stream_type")
            if (type.isNotBlank() && type != "live") return@mapNotNull null
            val epg = stream.optString("epg_channel_id").takeUnless { it == "null" }.orEmpty()
            val logo = stream.optString("stream_icon").takeUnless { it == "null" }.orEmpty()
            Channel(
                stream.optString("name").ifBlank { "Channel $id" },
                XtreamProvider.stream(credentials, id, format),
                names[stream.optString("category_id")] ?: "Ungrouped",
                epg,
                stream.optString("name"),
                logo,
                stream.optInt("num", 0).takeIf { it > 0 } ?: (index + 1),
            )
        }.distinctBy { it.id }
        return ProviderLibrary(ProviderAccount(credentials.username, status, expiresAt, format), channels)
    }

    fun guide(credentials: ProviderCredentials, channels: List<Channel>): Guide =
        transport.loadGuide(XtreamProvider.guide(credentials), channels.map { it.tvgId }.filter { it.isNotBlank() }.toSet())

    private fun <T> stage(name: String, work: () -> T): T = try {
        work()
    } catch (error: ProviderFailure) {
        if (error.httpStatus in setOf(502, 503, 504)) {
            throw ProviderFailure("$name: provider gateway timed out or is unavailable (HTTP ${error.httpStatus}) after retries. Try again shortly. This is not a password rejection.", error.httpStatus)
        }
        throw ProviderFailure("$name: ${error.userMessage}", error.httpStatus)
    } catch (_: java.net.SocketTimeoutException) {
        throw ProviderFailure("$name: the connection to the provider timed out after retries. Please try again.")
    }

    private fun objectResponse(uri: URI): JSONObject {
        val bytes = transport.get(uri, 16 * 1024 * 1024)
        return try { JSONObject(bytes.toString(Charsets.UTF_8)) }
        catch (_: org.json.JSONException) { throw ProviderFailure("The server returned a page instead of Xtream Codes account data.") }
    }

    private fun arrayResponse(uri: URI): JSONArray {
        val bytes = transport.get(uri, 32 * 1024 * 1024)
        return try { JSONArray(bytes.toString(Charsets.UTF_8)) }
        catch (_: org.json.JSONException) { throw ProviderFailure("The server returned an invalid Xtream Codes channel list.") }
    }
}
