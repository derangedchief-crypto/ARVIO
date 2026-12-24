package com.arflix.tv.data.repository

import android.app.Application
import com.arflix.tv.data.model.IptvNowNext
import com.arflix.tv.data.model.IptvProgram
import com.arflix.tv.util.settingsDataStore
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import io.mockk.spyk
import io.mockk.every
import io.mockk.mockk
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class GuideOwnershipRetentionTest {
    @Test fun standardAccountRetiresOnlyTheDuplicateGuideAndKeepsHomeOffline() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("arvio_iptv_epg_index.db")
        val profile = mockk<ProfileManager>(relaxed = true)
        every { profile.getProfileIdSync() } returns "fixture"
        val preference = stringPreferencesKey("profile_fixture_iptv_favorite_channels")
        every { profile.profileStringKeyFor("fixture", "iptv_favorite_channels") } returns preference
        val access = primaryAccessFixture()
        val anchor = com.arflix.tv.access.ActivationAnchor("fixture", "password")
        every { access.isPrimary(any()) } answers { anchor.matches(firstArg()) }
        val base = "https://tv.extremeiptv.net"
        val login = "username=fixture&password=password"
        val list = IptvPlaylistEntry("list_1", "Primary", "$base/get.php?$login&type=m3u_plus", "$base/xmltv.php?$login")
        val config = IptvConfig(list.m3uUrl, list.epgUrl, listOf(list))
        val gate = IptvEpgPlaybackGate()
        val requests = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            requests.add("${url.queryParameter("action")}:${url.queryParameter("stream_id")}")
            throw java.io.IOException("offline")
        }.build()
        val repository = spyk(IptvRepository(context, client, profile, mockk(relaxed = true), gate, primaryAccess = access))
        every { repository.observeConfig() } returns flowOf(config)
        val type = IptvRepository::class.java
        val key = type.getDeclaredMethod("epgIndexKey", String::class.java, IptvConfig::class.java)
            .apply { isAccessible = true }.invoke(repository, "fixture", config) as String
        @Suppress("UNCHECKED_CAST")
        val index = (type.getDeclaredField("epgIndex\$delegate").apply { isAccessible = true }.get(repository) as Lazy<IptvEpgIndex>).value
        val now = System.currentTimeMillis()
        val show = IptvNowNext(now = IptvProgram("Saved", startUtcMillis = now - 1, endUtcMillis = now + 3_600_000))
        val archive = context.filesDir.resolve("server_guide_snapshots/server-${"a".repeat(64)}.sqlite")
        val live = context.noBackupFilesDir.resolve("streamguide-fixture.json")
        try {
            assertTrue(repository.usesHomeGuideOnly(config))
            assertFalse(repository.usesHomeGuideOnly(config.copy(epgUrl = "https://custom.test/feed.xml")))
            assertFalse(repository.usesHomeGuideOnly(config.copy(playlists = listOf(list, list.copy(id = "extra")))))
            archive.parentFile!!.mkdirs()
            archive.writeText("old duplicate")
            live.writeText("live schedule")
            index.mergeChannels(key, mapOf("fav" to show, "other" to show), now)
            repository.requestGuideRefresh().join()
            assertFalse(repository.guideRefreshState.value.failed)
            assertTrue(requests.isEmpty())
            context.settingsDataStore.edit { it[preference] = "broken" }
            repository.compactGuideStorage()
            assertEquals(2, index.countPrograms(key))
            context.settingsDataStore.edit { it[preference] = """["fav"]""" }
            gate.setPlaybackActive(true)
            repository.compactGuideStorage()
            assertEquals(2, index.countPrograms(key))
            gate.setPlaybackActive(false)
            repository.compactGuideStorage()
            repository.compactGuideStorage()
            assertEquals(1, index.countPrograms(key))
            assertEquals("Saved", index.loadWindow(key, setOf("fav"), now, now + 1000).getValue("fav").single().title)
            assertFalse(archive.exists())
            assertEquals("live schedule", live.readText())
            val channels = listOf("fav", "other").mapIndexed { i, id ->
                com.arflix.tv.data.model.IptvChannel(id, id, "$base/live/fixture/password/${10 + i}.ts",
                    "Group", xtreamStreamId = 10 + i)
            }
            type.getDeclaredField("cachedChannels").apply { isAccessible = true }.set(repository, channels)
            repository.requestGuideRefresh(force = true).join()
            assertEquals(setOf("get_short_epg:10"), requests.toSet())
            assertEquals(1, index.countPrograms(key))
        } finally {
            context.settingsDataStore.edit { it.remove(preference) }
            index.close()
            (type.getDeclaredField("backgroundEpgDispatcher").apply { isAccessible = true }.get(repository) as kotlinx.coroutines.ExecutorCoroutineDispatcher).close()
        }
    }

    @Test fun missingUpgradeMarkerAndEpgUrlChangeDoNotEraseExistingGuide() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("arvio_iptv_epg_index.db")
        context.getSharedPreferences("arvio_iptv_prefs", 0).edit().clear().commit()
        val profile = mockk<ProfileManager>(relaxed = true)
        every { profile.getProfileIdSync() } returns "fixture"
        val repository = IptvRepository(context, OkHttpClient(), profile, mockk(relaxed = true), IptvEpgPlaybackGate(),primaryAccess=primaryAccessFixture())
        val config = IptvConfig(m3uUrl = "https://provider.example.test/list.m3u", epgUrl = "https://guide.example.test/old.xml")
        val type = IptvRepository::class.java
        val keyMethod = type.getDeclaredMethod("epgIndexKey", String::class.java, IptvConfig::class.java).apply { isAccessible = true }
        val key = keyMethod.invoke(repository, "fixture", config) as String
        @Suppress("UNCHECKED_CAST")
        val index = (type.getDeclaredField("epgIndex\$delegate").apply { isAccessible = true }.get(repository) as Lazy<IptvEpgIndex>).value
        val ensure = type.getDeclaredMethod("ensureCacheOwnership", String::class.java, IptvConfig::class.java).apply { isAccessible = true }
        val now = System.currentTimeMillis()
        try {
            index.mergeChannels(key, mapOf("channel" to IptvNowNext(now = IptvProgram("Saved programme", startUtcMillis = now - 1, endUtcMillis = now + 3_600_000))), now)
            val generation = index.sourceState(key)!!.generation
            ensure.invoke(repository, "fixture", config)
            assertEquals("Saved programme", index.loadWindow(key, setOf("channel"), now, now + 3_600_000).getValue("channel").single().title)
            ensure.invoke(repository, "fixture", config.copy(epgUrl = "https://guide.example.test/new.xml"))
            assertEquals(generation, index.sourceState(key)!!.generation)
            assertEquals("Saved programme", index.loadWindow(key, setOf("channel"), now, now + 3_600_000).getValue("channel").single().title)
            assertEquals("stale", index.sourceState(key)!!.status)
            kotlinx.coroutines.runBlocking { repository.expireIptvResolverCachesKeepingGuide() }
            assertEquals("Saved programme", index.loadWindow(key, setOf("channel"), now, now + 3_600_000).getValue("channel").single().title)
        } finally {
            index.close()
            (type.getDeclaredField("backgroundEpgDispatcher").apply { isAccessible = true }.get(repository) as kotlinx.coroutines.ExecutorCoroutineDispatcher).close()
        }
    }
}
