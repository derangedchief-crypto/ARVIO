package tv.streamguide.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Executors

class LogoStore {
    private val cache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pending = mutableSetOf<String>()
    private val failed = mutableSetOf<String>()
    private val executor = Executors.newFixedThreadPool(2)
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false

    fun get(url: String, invalidate: () -> Unit): Bitmap? {
        if (url.isBlank() || closed) return null
        cache.get(url)?.let { return it }
        if (url in pending || url in failed) return null
        pending += url
        executor.execute {
            val bitmap = runCatching {
                var uri = URI(url)
                repeat(5) {
                    require(uri.scheme in listOf("http", "https"))
                    val connection = uri.toURL().openConnection() as HttpURLConnection
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    connection.instanceFollowRedirects = false
                    try {
                        if (connection.responseCode in listOf(301, 302, 303, 307, 308)) {
                            uri = uri.resolve(connection.getHeaderField("Location") ?: error("Redirect"))
                        } else {
                            require(connection.responseCode in 200..299)
                            val bytes = connection.inputStream.use { input ->
                                val buffer = java.io.ByteArrayOutputStream()
                                val chunk = ByteArray(8192)
                                while (true) {
                                    val count = input.read(chunk)
                                    if (count < 0) break
                                    require(buffer.size() + count <= 2 * 1024 * 1024)
                                    buffer.write(chunk, 0, count)
                                }
                                buffer.toByteArray()
                            }
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                            require(bounds.outWidth > 0 && bounds.outHeight > 0)
                            val options = BitmapFactory.Options().apply {
                                inSampleSize = maxOf(bounds.outWidth / 240, bounds.outHeight / 120, 1)
                            }
                            return@runCatching BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        }
                    } finally { connection.disconnect() }
                }
                null
            }.getOrNull()
            handler.post {
                pending -= url
                if (!closed) {
                    if (bitmap == null) failed += url else cache.put(url, bitmap)
                    invalidate()
                }
            }
        }
        return null
    }

    fun close() {
        closed = true
        executor.shutdownNow()
        handler.removeCallbacksAndMessages(null)
        cache.evictAll()
    }
    fun clearCache() { cache.evictAll(); failed.clear() }
}
