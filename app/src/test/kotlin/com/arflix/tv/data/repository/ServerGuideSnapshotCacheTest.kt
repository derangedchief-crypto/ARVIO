package com.arflix.tv.data.repository

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class ServerGuideSnapshotCacheTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val directory get() = File(context.filesDir, "server_guide_snapshots")
    private fun archive(hash: String) = File(directory, "server-$hash.sqlite.gz")
    private fun payload(title: String): ByteArray {
        val file = File.createTempFile("server-cache-fixture", ".sqlite", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("CREATE TABLE channels(channel_id TEXT, display_name TEXT)")
                db.execSQL("CREATE TABLE programmes(channel_id TEXT,start_ms INTEGER,end_ms INTEGER,title TEXT,description TEXT)")
                db.execSQL("INSERT INTO channels VALUES('c1','News')")
                db.execSQL("INSERT INTO programmes VALUES('c1',1,2,?,NULL)", arrayOf(title))
            }
            return ByteArrayOutputStream().also { output -> GZIPOutputStream(output).use { it.write(file.readBytes()) } }.toByteArray()
        } finally { SQLiteDatabase.deleteDatabase(file) }
    }
    private fun read(snapshot: ServerGuideSnapshot): String = SQLiteDatabase.openDatabase(snapshot.file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("SELECT title FROM programmes", null).use { it.moveToFirst(); it.getString(0) }
    }

    @Test fun unchangedManifestReusesVerifiedFileAcrossCacheInstances() = runBlocking {
        fixture { cache, client, state ->
            assertEquals("Old guide", cache.withSnapshot({}) { read(it) })
            val recreated = ServerGuideSnapshotCache(context, client, "https://cache.example.test/epg/full.sqlite.gz")
            assertEquals("Old guide", recreated.withSnapshot({}) { assertTrue(it.fresh); read(it) })
            assertEquals(1, state.downloads)
            assertEquals(2, state.manifests)
        }
    }
    @Test fun offlineRefreshKeepsLastGoodSnapshotWithoutAnotherDownload() = runBlocking {
        fixture { cache, _, state ->
            val original = cache.withSnapshot({}) { it }
            state.offline = true
            val saved = cache.withSnapshot({}) { assertEquals("Old guide", read(it)); it }
            assertNotNull(saved)
            assertFalse(saved!!.fresh)
            assertEquals(original!!.hash, saved.hash)
            assertArrayEquals(state.payload, archive(saved.hash).readBytes())
            assertFalse(saved.file.exists())
            assertEquals(1, state.downloads)
        }
    }
    @Test fun unchangedGuideRetiresLegacyExtraCopiesAfterSuccessfulUse() = runBlocking {
        fixture { cache, _, state ->
            val legacy = File(directory, "server-${"a".repeat(64)}.sqlite")
            val active = cache.withSnapshot({}) { it }!!
            java.util.zip.GZIPInputStream(archive(active.hash).inputStream()).use { legacy.writeBytes(it.readBytes()) }
            cache.withSnapshot({}) { assertTrue(legacy.exists()); read(it) }
            assertFalse(legacy.exists())
            assertTrue(archive(active.hash).exists())
            assertEquals(1, state.downloads)
        }
    }
    @Test fun validButMismatchedRetainedArchiveIsRedownloaded() = runBlocking {
        fixture { cache, _, state ->
            val hash = cache.withSnapshot({}) { it.hash }!!
            archive(hash).writeBytes(payload("Wrong guide"))
            assertEquals("Old guide", cache.withSnapshot({}) { read(it) })
            assertEquals(2, state.downloads)
            assertArrayEquals(state.payload, archive(hash).readBytes())
        }
    }
    @Test fun corruptNewDownloadCannotReplaceLastGoodSnapshot() = runBlocking {
        fixture { cache, _, state ->
            val original = cache.withSnapshot({}) { it }
            state.payload = payload("New guide")
            state.corrupt = true
            val saved = cache.withSnapshot({}) { assertEquals("Old guide", read(it)); it }
            assertEquals(original!!.hash, saved!!.hash)
            assertFalse(saved.fresh)
            assertEquals(2, state.downloads)
        }
    }
    @Test fun validNewSnapshotIsPromotedOnlyAfterValidation() = runBlocking {
        fixture { cache, _, state ->
            val original = cache.withSnapshot({}) { it }
            state.payload = payload("New guide")
            val updated = cache.withSnapshot({}) {
                assertTrue("Old guide must survive until import finishes", archive(original!!.hash).isFile)
                assertEquals("New guide", read(it))
                it
            }
            assertTrue(updated!!.fresh)
            assertFalse(archive(original!!.hash).exists())
            assertNotEquals(original.hash, updated.hash)
        }
    }
    @Test fun failedImportKeepsPreviousVerifiedSnapshotOffline() = runBlocking {
        fixture { cache, _, state ->
            cache.withSnapshot({}) { assertEquals("Old guide", read(it)) }
            state.payload = payload("New guide")
            try {
                cache.withSnapshot({}) { error("Import failed") }
                fail("Import must fail")
            } catch (_: IllegalStateException) { }
            state.offline = true
            val previous = cache.withSnapshot({}) { assertEquals("Old guide", read(it)); it }!!
            assertFalse(previous.fresh)
            assertEquals(2, state.downloads)
        }
    }
    @Test fun rejectedEmptyImportKeepsOldGuideAndAcceptedRetryRemovesIt() = runBlocking {
        fixture { cache, client, state ->
            val old = cache.withSnapshot({}) { it }!!
            state.payload = payload("New guide")
            cache.withSnapshot({}, accepted = { false }) { read(it) }
            assertTrue(archive(old.hash).exists())
            assertEquals(1, directory.listFiles()!!.size)
            val recreated = ServerGuideSnapshotCache(context, client, "https://cache.example.test/epg/full.sqlite.gz")
            assertEquals("New guide", recreated.withSnapshot({}) { read(it) })
            assertFalse(archive(old.hash).exists())
            assertEquals(1, directory.listFiles()!!.count { it.extension == "gz" })
        }
    }
    @Test fun legacyUncompressedGuideSurvivesOfflineUntilAcceptedReplacement() = runBlocking {
        fixture { cache, _, state ->
            directory.mkdirs()
            val legacy = File(directory, "server-${"b".repeat(64)}.sqlite")
            java.util.zip.GZIPInputStream(state.payload.inputStream()).use { legacy.writeBytes(it.readBytes()) }
            state.offline = true
            assertEquals("Old guide", cache.withSnapshot({}) { read(it) })
            assertTrue(legacy.exists())
            state.offline = false
            state.payload = payload("Replacement")
            assertEquals("Replacement", cache.withSnapshot({}) { read(it) })
            assertFalse(legacy.exists())
            assertArrayEquals(state.payload, directory.listFiles()!!.single().readBytes())
        }
    }
    private class State(var payload: ByteArray) {
        var downloads = 0; var manifests = 0; var offline = false; var corrupt = false
    }
    private suspend fun fixture(block: suspend (ServerGuideSnapshotCache, OkHttpClient, State) -> Unit) {
        context.getSharedPreferences("server_guide_snapshot", 0).edit().clear().commit()
        val directory = File(context.filesDir, "server_guide_snapshots")
        directory.listFiles().orEmpty().forEach { SQLiteDatabase.deleteDatabase(it) }
        val state = State(payload("Old guide"))
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val manifest = chain.request().url.encodedPath.endsWith("/manifest")
            val body = if (manifest) {
                state.manifests++
                val hash = MessageDigest.getInstance("SHA-256").digest(state.payload).joinToString("") { "%02x".format(it) }
                "{\"sha256\":\"$hash\",\"bytes\":${state.payload.size}}".toByteArray()
            } else { state.downloads++; if (state.corrupt) byteArrayOf(1, 2, 3) else state.payload }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("Fixture")
                .code(if (state.offline) 503 else 200).body(body.toResponseBody()).build()
        }.build()
        block(ServerGuideSnapshotCache(context, client, "https://cache.example.test/epg/full.sqlite.gz"), client, state)
        assertTrue(directory.listFiles().orEmpty().none { it.name.startsWith("pending-guide-") })
    }
}
