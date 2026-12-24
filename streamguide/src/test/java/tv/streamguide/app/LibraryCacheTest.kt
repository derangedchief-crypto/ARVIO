package tv.streamguide.app

import android.app.Activity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URI
import java.util.zip.GZIPInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryCacheTest {
    private val login = ProviderCredentials("cache-fixture", "private-password")

    @Test fun warmAndProcessRestartReuseMetadataWithoutProviderRequests() {
        LibraryCache.clearMemory()
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        var requests = 0
        var guideRequests = 0
        var channelsShown = false
        val transport = object : ProviderTransport {
            override fun get(uri: URI, limit: Int): ByteArray {
                requests++
                return when {
                    "get_live_categories" in uri.toString() -> """[{"category_id":"1","category_name":"News"}]"""
                    "get_live_streams" in uri.toString() -> """[{"stream_id":7,"name":"Fixture","category_id":"1","epg_channel_id":"fixture"}]"""
                    else -> """{"user_info":{"auth":1,"status":"Active","username":"cache-fixture","allowed_output_formats":["ts"]}}"""
                }.toByteArray()
            }
            override fun loadGuide(uri: URI, channels: Set<String>): Guide {
                assertTrue("Channels must be shown before XMLTV starts", channelsShown)
                guideRequests++
                val now = System.currentTimeMillis()
                return Guide(listOf(Programme("fixture", "Programme", now - 1000, now + 3600000)))
            }
        }
        fun repo() = Repository(activity.get(), "cache-test", XtreamClient(transport))
        repo().signIn(login) { channelsShown = it.channels.isNotEmpty() }
        assertEquals(3, requests)
        assertEquals(1, guideRequests)
        assertEquals(1, repo().cached(login)?.channels?.size)
        repo().signIn(login)
        LibraryCache.clearMemory() // Simulate losing the process, keep app-private disk.
        val restored = repo().signIn(login)
        assertEquals(3, requests)
        assertEquals(1, guideRequests)
        assertEquals("Programme", restored.guide.now(restored.channels.single(), System.currentTimeMillis())?.title)
        val file = activity.get().noBackupFilesDir.listFiles()!!.single { it.name.startsWith("streamguide-") }
        val json = GZIPInputStream(file.inputStream()).bufferedReader().use { it.readText() }
        assertFalse(json.contains(login.password))
        assertFalse(json.contains("/live/"))
        val rotated = repo().signIn(ProviderCredentials(login.username, "new-password"))
        assertTrue(rotated.channels.single().url.contains("/new-password/"))
        val refresh = repo()
        refresh.signIn(login)
        refresh.refresh()
        assertEquals(6, requests)
        assertEquals(2, guideRequests)
        refresh.signOut()
        assertNull(repo().cached(login))
        assertFalse(file.exists())
        activity.pause().stop().destroy()
    }

    @Test fun legacyGuideCompactsOnOfflineReadAndSurvivesAnotherRestart() {
        LibraryCache.clearMemory()
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val cache = LibraryCache(activity.get(), "upgrade")
        val channel = Channel("News", XtreamProvider.stream(login, 7, "ts"), tvgId = "news")
        val programmes = List(1000) { Programme("news", "News $it", it * 60000L, (it + 1) * 60000L, "Evening news bulletin") }
        cache.save(login, CachedLibrary(ProviderSession(ProviderAccount(login.username, "Active", null, "ts"),
            listOf(channel), Guide(programmes), null), 123))
        val file = activity.get().noBackupFilesDir.listFiles()!!.single { it.name.startsWith("streamguide-") }
        val plain = GZIPInputStream(file.inputStream()).use { it.readBytes() }
        file.writeBytes(plain)
        LibraryCache.clearMemory()
        assertNull(cache.load(ProviderCredentials("another", "password")))
        assertArrayEquals(plain, file.readBytes())
        assertEquals(123L, cache.load(login)!!.loadedAt)
        assertTrue(file.length() < plain.size / 2)
        LibraryCache.clearMemory()
        assertEquals(programmes, cache.load(login)!!.session.guide.cachedProgrammes().toList())
        activity.pause().stop().destroy()
    }

    @Test fun cacheIsAccountScopedAndPreservesGuideAliases() {
        LibraryCache.clearMemory()
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val cache = LibraryCache(activity.get(), "aliases")
        val channel = Channel("Alias Name", XtreamProvider.stream(login, 7, "ts"))
        val now = System.currentTimeMillis()
        val session = ProviderSession(ProviderAccount(login.username, "Active", null, "ts"),
            listOf(channel), Guide(listOf(Programme("epg-id", "Alias show", now - 1000, now + 10000,
                artwork = "https://example.test/banner.jpg", category = "Sports")),
                mapOf("alias name" to "epg-id")), null)
        cache.save(login, CachedLibrary(session, now))
        LibraryCache.clearMemory()
        assertNull(cache.load(ProviderCredentials("another-user", "password")))
        val restored = cache.load(login)!!.session
        assertEquals("Alias show", restored.guide.now(restored.channels.single(), now)?.title)
        assertEquals("https://example.test/banner.jpg", restored.guide.now(restored.channels.single(), now)?.artwork)
        assertEquals("Sports", restored.guide.now(restored.channels.single(), now)?.category)
        assertNull(LibraryCache(activity.get(), "other-profile").load(login))
        activity.pause().stop().destroy()
    }

    @Test fun staleLibraryIsDeliveredBeforeAnOfflineRefreshFails() {
        LibraryCache.clearMemory()
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val channel = Channel("Cached channel", XtreamProvider.stream(login, 7, "ts"), tvgId = "fixture")
        val session = ProviderSession(ProviderAccount(login.username, "Active", null, "ts"),
            listOf(channel), Guide(emptyList()), null)
        LibraryCache(activity.get(), "offline").save(login, CachedLibrary(session, 0))
        var shown = false
        val repository = Repository(activity.get(), "offline", XtreamClient(ProviderTransport { _, _ ->
            assertTrue("Saved data should already be visible", shown)
            throw java.io.IOException("offline")
        }))
        assertTrue(runCatching {
            repository.signIn(login) { shown = it.channels.single().name == "Cached channel" }
        }.isFailure)
        assertTrue(shown)
        assertEquals("Cached channel", repository.cached(login)?.channels?.single()?.name)
        activity.pause().stop().destroy()
    }
}
