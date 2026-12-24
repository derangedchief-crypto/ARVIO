package com.arflix.tv.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** The SQLite file is valid only for the duration of the withSnapshot callback. */
internal data class ServerGuideSnapshot(val file: File, val hash: String, val fresh: Boolean)

/** Immutable, verified last-good server files survive refreshes and process restarts. */
internal class ServerGuideSnapshotCache(context: Context, client: OkHttpClient, private val url: String) {
    private val mutex = Mutex()
    private val directory = File(context.filesDir, "server_guide_snapshots")
    private val prefs = context.getSharedPreferences("server_guide_snapshot", Context.MODE_PRIVATE)
    private val http = client.newBuilder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build()
    private val hashPattern = Regex("[a-fA-F0-9]{64}")
    private var cleanedPendingFiles = false

    /** Recheck ownership while holding the same lock as downloads, readers and imports. */
    suspend fun retireUnused(onlyHomeSources: () -> Boolean) = mutex.withLock {
        if (!onlyHomeSources()) return@withLock
        directory.listFiles().orEmpty().filter { owned.matches(it.name) || it.name.startsWith("pending-guide-") }
            .forEach { if (it.extension == "gz") it.delete() else SQLiteDatabase.deleteDatabase(it) }
        prefs.edit().remove("hash").apply()
    }

    suspend fun <T> withSnapshot(progress: (IptvLoadProgress) -> Unit,
        accepted: (T) -> Boolean = { true }, use: suspend (ServerGuideSnapshot) -> T): T? =
        withContext(Dispatchers.IO) { mutex.withLock {
            directory.mkdirs()
            if (!cleanedPendingFiles) {
                // Only this singleton writes these temporary files. Any pending
                // files on its first use belong to an interrupted old process.
                directory.listFiles().orEmpty().filter { it.name.startsWith("pending-guide-") }
                    .forEach { SQLiteDatabase.deleteDatabase(it) }
                cleanedPendingFiles = true
            }
            val savedHash = prefs.getString("hash", null)?.takeIf { hashPattern.matches(it) }
            val candidates = directory.listFiles().orEmpty().filter { owned.matches(it.name) }
                .sortedWith(compareByDescending<File> { hashOf(it) == savedHash }.thenByDescending { it.lastModified() })
            progress(IptvLoadProgress("Checking server guide cache", 0))
            val manifest = try {
                http.newCall(Request.Builder().url(url.substringBeforeLast('/') + "/manifest").build()).execute().use { response ->
                    val body = response.body ?: return@use null
                    if (!response.isSuccessful) null else JsonParser.parseString(body.string()).asJsonObject.let { json ->
                        val hash = json.get("sha256")?.asString?.takeIf { hashPattern.matches(it) }?.lowercase()
                        if (hash == null) null else hash to (json.get("bytes")?.asLong ?: 0L)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            val staged = File.createTempFile("pending-guide-", ".sqlite", directory)
            try {
                val matching = candidates.firstOrNull {
                    (manifest == null || hashOf(it) == manifest.first) && prepare(it, staged)
                }
                if (matching != null) {
                    progress(IptvLoadProgress("Using saved guide cache", 55))
                    return@withLock useSaved(matching, staged, manifest != null, accepted, use)
                }
                val compressed = File.createTempFile("pending-guide-", ".gz", directory)
                try {
                    val hash = try {
                        download(compressed, manifest, progress).also {
                            check(prepare(compressed, staged)) { "Invalid server guide database" }
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        compressed.delete()
                        val previous = candidates.firstOrNull { prepare(it, staged) } ?: return@withLock null
                        progress(IptvLoadProgress("Update unavailable — using saved guide cache", 55))
                        return@withLock useSaved(previous, staged, false, accepted, use)
                    }
                    // Never accumulate rejected or interrupted versions alongside the last good guide.
                    val result = use(ServerGuideSnapshot(staged, hash, true))
                    currentCoroutineContext().ensureActive()
                    if (accepted(result)) {
                        val target = File(directory, "server-$hash.sqlite.gz")
                        if (compressed.renameTo(target)) retireOthers(target)
                    }
                    result
                } finally { compressed.delete() }
            } finally { SQLiteDatabase.deleteDatabase(staged) }
        } }

    private val owned = Regex("server-[a-fA-F0-9]{64}\\.sqlite(\\.gz)?")
    private fun hashOf(file: File) = file.name.removePrefix("server-").substringBefore('.').lowercase()

    private suspend fun download(compressed: File, manifest: Pair<String, Long>?,
        progress: (IptvLoadProgress) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        http.newCall(Request.Builder().url(url).header("Accept-Encoding", "identity").build()).execute().use { response ->
            check(response.isSuccessful) { "Server guide HTTP ${response.code}" }
            val body = requireNotNull(response.body) { "Server guide response was empty" }
            val total = body.contentLength().takeIf { it > 0 } ?: manifest?.second ?: 0L
            var bytes = 0L
            var lastReport = 0L
            var lastReportAt = 0L
            body.byteStream().use { input -> compressed.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    bytes += count
                    if ((bytes - lastReport >= 256 * 1024 && System.currentTimeMillis() - lastReportAt >= 250) || bytes == total) {
                        lastReport = bytes
                        lastReportAt = System.currentTimeMillis()
                        val percent = if (total > 0) (bytes * 45 / total).toInt().coerceAtMost(45) else 1
                        progress(IptvLoadProgress("Downloading server guide (${bytes / 1024} KB" +
                            (if (total > 0) "/${total / 1024} KB)" else ")"), percent))
                    }
                }
            } }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        check(manifest == null || manifest.first == hash) { "Server guide changed or download was incomplete" }
        return hash
    }

    private suspend fun prepare(file: File, staged: File): Boolean {
        if (file.extension == "sqlite") return validDatabase(file, integrity = true)
        return try {
            // New downloads were hashed during transfer. Check retained bytes during extraction.
            val digest = if (owned.matches(file.name)) MessageDigest.getInstance("SHA-256") else null
            file.inputStream().buffered().use { source ->
                val compressed = if (digest == null) source else DigestInputStream(source, digest)
                GZIPInputStream(compressed, 64 * 1024).use { input ->
                    staged.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            if (digest != null && digest.digest().joinToString("") { "%02x".format(it) } != hashOf(file)) return false
            validDatabase(staged, integrity = true)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }

    private suspend fun <T> useSaved(saved: File, staged: File, fresh: Boolean, accepted: (T) -> Boolean,
        use: suspend (ServerGuideSnapshot) -> T): T {
        val result = use(ServerGuideSnapshot(if (saved.extension == "gz") staged else saved, hashOf(saved), fresh))
        currentCoroutineContext().ensureActive()
        if (accepted(result)) retireOthers(saved)
        return result
    }

    private fun retireOthers(saved: File) {
        if (!prefs.edit().putString("hash", hashOf(saved)).commit()) return
        directory.listFiles().orEmpty().filter { it != saved && owned.matches(it.name) }.forEach {
            if (it.extension == "gz") it.delete() else SQLiteDatabase.deleteDatabase(it)
        }
    }

    private fun validDatabase(file: File, integrity: Boolean = false): Boolean = try {
        if (!file.isFile || file.length() == 0L) false else SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT channel_id, display_name FROM channels LIMIT 0", null).close()
            db.rawQuery("SELECT channel_id, start_ms, end_ms, title, description FROM programmes LIMIT 0", null).close()
            !integrity || db.rawQuery("PRAGMA quick_check(1)", null).use { it.moveToFirst() && it.getString(0) == "ok" }
        }
    } catch (_: Exception) { false }
}
