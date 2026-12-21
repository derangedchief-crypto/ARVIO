package tv.streamguide.app

import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.Executors

data class ProgrammeArt(val backdrop: String = "", val poster: String = "")

/** Programme imagery is matched by title, never an unrelated promotional poster. */
class TvArtwork(private val metadata: ((String) -> String)? = null) {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(3)
    private val art = mutableMapOf<String, ProgrammeArt>()
    private val pending = mutableMapOf<String, MutableList<() -> Unit>>()
    private val images = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val failed = mutableSetOf<String>()
    private var closed = false
    private var channelBackgrounds = ChannelBackgrounds.bundled
    private var channelCatalogueLoaded = false
    @Volatile private var metadataUnavailable = false

    fun channelBackdrop(channel: Channel, changed: () -> Unit): String {
        if (!channelCatalogueLoaded && !closed) {
            enqueue("channel-backgrounds", changed) {
                val catalogue = runCatching {
                    ChannelBackgrounds.parse(readUrl(ChannelBackgrounds.manifestUrl, 512 * 1024).decodeToString())
                }.getOrNull()
                return@enqueue {
                    channelCatalogueLoaded = true
                    if (catalogue != null) channelBackgrounds = catalogue
                }
            }
        }
        return channelBackgrounds[ChannelBackgrounds.key(channel.name)].orEmpty()
    }

    fun programme(programme: Programme?, channel: Channel? = null, changed: () -> Unit): ProgrammeArt {
        if (programme == null) return ProgrammeArt()
        if (programme.artwork.isNotBlank()) return ProgrammeArt(programme.artwork, programme.artwork)
        val kind = ArtworkMatch.kind(programme, channel)
        if (kind == "factual") return ProgrammeArt()
        val title = java.text.Normalizer.normalize(programme.title, java.text.Normalizer.Form.NFKC)
            .replace(Regex("(?i)\\s+(new|live)\\s*$"), "")
            .replace(Regex("\\s*\\(\\d{4}\\)\\s*$"), "")
            .substringBefore(" : ").replace(Regex("(?i)\\s*[:–-]?\\s*Season\\s+\\d+.*$"), "")
            .replace(Regex("(?i)\\s*S\\d+\\s*E(?:p)?\\d+.*$"), "").trim()
        val key = "$kind:$title:${programme.description}"
        art[key]?.let { return it }
        if (metadata == null || title.length < 3 || closed) return ProgrammeArt()
        enqueue("title:$key", changed) {
            val result = runCatching {
                check(!metadataUnavailable)
                val items = JSONObject(requireNotNull(metadata).invoke(title)).getJSONArray("results")
                val match = (0 until items.length()).map { items.getJSONObject(it) }.firstOrNull {
                    ArtworkMatch.compatible(kind, it.optString("media_type"), programme.description, it.optString("overview")) &&
                        listOf("name", "title", "original_name", "original_title").any { field ->
                            normalize(it.optString(field)) == normalize(title)
                        }
                }
                fun image(field: String, size: String): String = match?.optString(field)?.takeIf { it.startsWith("/") }
                    ?.let { "https://image.tmdb.org/t/p/$size$it" }.orEmpty()
                ProgrammeArt(image("backdrop_path", "w1280"), image("poster_path", "w500"))
            }.getOrElse { metadataUnavailable = true; ProgrammeArt() }
            val resolved = if (result.backdrop.isNotBlank() || kind == "movie") result else runCatching {
                val show = JSONObject(readUrl("https://api.tvmaze.com/singlesearch/shows?q=${encode(title)}").decodeToString())
                require(normalize(show.getString("name")) == normalize(title))
                val images = org.json.JSONArray(readUrl("https://api.tvmaze.com/shows/${show.getLong("id")}/images").decodeToString())
                val backdrop = (0 until images.length()).map { images.getJSONObject(it) }
                    .filter { it.optString("type") == "background" }
                    .map { it.getJSONObject("resolutions").getJSONObject("original") }
                    .firstOrNull { it.optInt("width") >= it.optInt("height") }
                    ?.optString("url").orEmpty()
                ProgrammeArt(backdrop, result.poster.ifBlank { show.optJSONObject("image")?.optString("original").orEmpty() })
            }.getOrDefault(result)
            return@enqueue { art[key] = resolved }
        }
        return ProgrammeArt()
    }

    fun bitmap(url: String, changed: () -> Unit): Bitmap? {
        if (url.isBlank() || closed || url in failed) return null
        images.get(url)?.let { return it }
        enqueue("image:$url", changed) {
            val bitmap = runCatching {
                val bytes = readUrl(url, 8 * 1024 * 1024)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                require(bounds.outWidth > 0 && bounds.outHeight > 0)
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 1
                    while (bounds.outWidth / inSampleSize > 1280 || bounds.outHeight / inSampleSize > 720) {
                        inSampleSize *= 2
                    }
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }.getOrNull()
            return@enqueue { if (bitmap == null) failed.add(url) else images.put(url, bitmap); Unit }
        }
        return null
    }

    fun teamBackdrop(team: String, changed: () -> Unit): String {
        val key = "team:$team"
        art[key]?.let { return it.backdrop }
        if (closed || team.isBlank()) return ""
        enqueue(key, changed) {
            val result = runCatching {
                val data = JSONObject(readUrl("https://www.thesportsdb.com/api/v1/json/123/searchteams.php?t=${encode(team)}").decodeToString())
                val teams = data.optJSONArray("teams")
                val match = teams?.let { values ->
                    (0 until values.length()).map { values.getJSONObject(it) }.firstOrNull { candidate ->
                        listOf("strTeam", "strAlternate").any { field ->
                            candidate.optString(field).split(',').any { name -> normalize(name) == normalize(team) }
                        }
                    }
                }
                ProgrammeArt(match?.optString("strFanart1")?.takeIf { it.startsWith("https://") }.orEmpty(),
                    match?.optString("strBadge").orEmpty())
            }.getOrDefault(ProgrammeArt())
            return@enqueue { art[key] = result }
        }
        return ""
    }

    private fun enqueue(key: String, changed: () -> Unit, work: () -> (() -> Unit)) {
        pending[key]?.let { if (it.size < 20) it.add(changed); return }
        if (closed || pending.size >= 80) return
        pending[key] = mutableListOf(changed)
        worker.execute {
            val publish = work()
            handler.post {
                if (!closed) {
                    publish()
                    pending.remove(key)?.forEach { it() }
                }
            }
        }
    }

    fun close() {
        closed = true
        worker.shutdownNow()
        handler.removeCallbacksAndMessages(null)
        pending.clear()
        images.evictAll()
    }

    companion object {
        internal fun normalize(value: String) = value.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        internal fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
        internal fun readUrl(value: String, maximum: Int = 4 * 1024 * 1024): ByteArray {
            var uri = URI(value)
            repeat(5) {
                require(uri.scheme in listOf("http", "https"))
                val c = uri.toURL().openConnection() as HttpURLConnection
                c.useCaches = false
                c.connectTimeout = 8000
                c.readTimeout = 12000
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", "Mozilla/5.0 HubTV/1.0")
                try {
                    if (c.responseCode in 301..308) {
                        uri = uri.resolve(c.getHeaderField("Location") ?: error("Missing redirect"))
                    } else {
                        require(c.responseCode in 200..299)
                        return c.inputStream.use { input ->
                            val output = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(output.size() + count <= maximum)
                                output.write(buffer, 0, count)
                            }
                            output.toByteArray()
                        }
                    }
                } finally { c.disconnect() }
            }
            error("Too many redirects")
        }
    }
}

/** Reusable real-image view. Only applies cropping; it does not generate artwork. */
class TvArtView(context: Context, private val store: TvArtwork) : View(context) {
    var image: () -> String = { "" }
        set(value) { field = value; invalidate() }
    var fallback: String = ""
    var crop = true
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val url = image()
        val primary = store.bitmap(url) { invalidate() }
        val bitmap = primary ?: store.bitmap(fallback) { invalidate() } ?: return
        val scale = if (primary != null && crop && bitmap.width >= bitmap.height) maxOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            else minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        canvas.drawBitmap(bitmap, null, RectF((width-w)/2, (height-h)/2, (width+w)/2, (height+h)/2), paint)
    }
}
