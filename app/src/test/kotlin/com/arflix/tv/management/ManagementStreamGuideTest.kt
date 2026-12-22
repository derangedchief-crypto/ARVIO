package com.arflix.tv.management

import android.app.Application
import com.arflix.tv.data.repository.*
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import tv.streamguide.app.*
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class ManagementStreamGuideTest {
    @Test fun commandsReadAndMutateTheSameStoreAsStagingTvAndRejectStaleSnapshots() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val iptv = mockk<IptvRepository>()
        val profiles = mockk<ProfileManager>()
        val account = ManagementAccount("bridge-fixture","synthetic-password")
        val config = IptvConfig(m3uUrl="https://tv.extremeiptv.net/get.php?username=bridge-fixture&password=synthetic-password")
        var profile = "profile"
        every { profiles.getProfileIdSync() } answers { profile }
        every { iptv.managedTvBindingRevision() } returns 1L
        every { iptv.managedTvAllowed() } returns true
        coEvery { iptv.readManagedSources(any(),any()) } coAnswers {
            check(firstArg<String>() == profile && arg<(IptvConfig)->Boolean>(1)(config))
            config
        }
        val login = ProviderCredentials(account.username,account.password)
        val store = Repository(context,streamGuideScope(profile,account.username),XtreamClient(object : ProviderTransport {
            override fun get(uri: URI, limit: Int): ByteArray = when {
                "get_live_categories" in uri.toString() -> """[{"category_id":"1","category_name":"News"},{"category_id":"2","category_name":"Sport"}]"""
                "get_live_streams" in uri.toString() -> """[{"stream_id":1,"name":"News","category_id":"1"},{"stream_id":2,"name":"Sport","category_id":"2"}]"""
                else -> """{"user_info":{"auth":1,"status":"Active","username":"bridge-fixture","allowed_output_formats":["ts"]}}"""
            }.toByteArray()
        }))
        store.refreshManaged(login,false) { true }
        val bridge = ManagementStreamGuide(context,iptv,profiles)
        val before = bridge.categories(profile,account.scope)
        assertEquals(listOf("News","Sport"),before.sources.single().groups.map { it.name })
        assertTrue(bridge.categoriesUpdate(before,account.scope,ManagementStreamGuide.SOURCE) { state,source ->
            planManagedCategoryLayout(state,source,source.groups.reversed().map { it.key },listOf(source.groups.first().key),false)
        })
        assertEquals(listOf("News"),store.management.read().hidden)
        assertEquals(listOf("Sport","News"),store.management.read().order)
        assertFalse(bridge.categoriesUpdate(before,account.scope,ManagementStreamGuide.SOURCE) { state,source ->
            planManagedCategoryPatch(state,source,"reset_order",null)
        })
        val ids = store.saved(login)!!.channels.map { it.id }
        store.saveFavorites(setOf(ids.first()))
        val favourites = bridge.favourites(profile,account.scope,listOf(ManagedFavouriteKey("channel",ids.last())))
        assertEquals(listOf(ids.first()),favourites.channels)
        store.saveFavorites(ids.toSet()) // Local edit after remote preview.
        assertFalse(bridge.restore(favourites,account.scope,listOf(ManagedFavouriteKey("channel",ids.last())),"replace"))
        assertEquals(ids.toSet(),store.favorites())
        profile = "another-profile"
        assertTrue(runCatching { bridge.categories("profile",account.scope) }.isFailure)
        assertTrue(runCatching { bridge.categories(profile,"different-account") }.isFailure)
    }
}
