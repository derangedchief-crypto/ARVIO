package tv.streamguide.app

import android.app.Activity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GuideManagementTest {
    private val login = ProviderCredentials("managed-fixture", "synthetic-password")

    @Test fun websiteAndTvShareFavoritesAndRejectStaleWritesAcrossProfiles() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val scope = streamGuideScope("profile-one", login.username)
        val tv = Repository(activity.get(), scope)
        val website = GuideManagement(activity.get(), scope)
        val before = website.read()
        tv.saveFavorites(setOf("local-channel"))
        assertFalse(website.update(before, favorites = listOf("stale-restore")))
        val current = website.read()
        assertTrue(website.update(current, favorites = current.favorites + "restored-channel", hidden = listOf("News")))
        assertEquals(setOf("local-channel","restored-channel"), tv.favorites())
        assertTrue(GuideManagement(activity.get(), streamGuideScope("profile-two", login.username)).read().favorites.isEmpty())
        assertTrue(GuideManagement(activity.get(), streamGuideScope("profile-one", "another-account")).read().hidden.isEmpty())
        activity.pause().stop().destroy()
    }

    @Test fun hiddenCategoriesStayOutOfEveryRenderedListAndOrderingUsesProviderFallback() {
        fun channel(name: String, id: Long, group: String) = Channel(name, XtreamProvider.stream(login,id,"ts"), group, number = id.toInt())
        val lineup = listOf(channel("Zulu",4,"News"),channel("Alpha",2,"News"),channel("Sport",3,"Sports"),channel("Private",1,"Hidden"))
        val choices = GuideChoices(listOf("Hidden"),listOf("Sports","News"),emptyList())
        assertEquals(listOf("Sport","Zulu","Alpha"),managedGuideChannels(lineup,choices,"provider").map { it.name })
        assertEquals(listOf("Sport","Alpha","Zulu"),managedGuideChannels(lineup,choices,"name").map { it.name })
        assertEquals(listOf("Sport","Alpha","Zulu"),managedGuideChannels(lineup,choices,"number").map { it.name })
        val numbered = lineup.map { it.copy(number = if (it.name == "Zulu") 1 else 10) }
        assertEquals(listOf("Sport","Zulu","Alpha"),managedGuideChannels(numbered,choices,"number").map { it.name })
    }

    @Test fun refreshesUseTheTvCacheAndFailedGuideImportPreservesSavedListings() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        var guides = 0
        var fail = false
        val transport = object : ProviderTransport {
            override fun get(uri: URI, limit: Int): ByteArray = when {
                "get_live_categories" in uri.toString() -> """[{"category_id":"1","category_name":"News"}]"""
                "get_live_streams" in uri.toString() -> """[{"stream_id":7,"name":"News","category_id":"1","epg_channel_id":"news"}]"""
                else -> """{"user_info":{"auth":1,"status":"Active","username":"managed-fixture","allowed_output_formats":["ts"]}}"""
            }.toByteArray()
            override fun loadGuide(uri: URI, channels: Set<String>): Guide {
                guides++
                check(!fail)
                return Guide(listOf(Programme("news","Saved show",0,Long.MAX_VALUE)))
            }
        }
        val repo = Repository(activity.get(),"managed-refresh",XtreamClient(transport))
        repo.refreshManaged(login,false) { true }
        assertEquals(0,guides)
        assertEquals(1,repo.saved(login)!!.channels.size)
        repo.refreshManaged(login,true) { true }
        assertEquals(1,guides)
        fail = true
        assertTrue(runCatching { repo.refreshManaged(login,true) { true } }.isFailure)
        assertEquals("Saved show",repo.saved(login)!!.guide.now(repo.saved(login)!!.channels.single(),1)?.title)
        assertTrue(runCatching { repo.refreshManaged(login,false) { false } }.isFailure)
        activity.pause().stop().destroy()
    }

    @Test fun configuredStartupBufferDoesNotChangeRebufferPolicy() {
        assertFalse(guideStartBufferReady(4_999_999,5,false))
        assertTrue(guideStartBufferReady(5_000_000,5,false))
        assertTrue(guideStartBufferReady(0,0,false))
        assertTrue(guideStartBufferReady(1,10,true))
    }
}
