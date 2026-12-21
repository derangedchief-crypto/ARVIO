package tv.streamguide.app

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.URI
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class HubIntegrationTest {
    private val credentials = ProviderCredentials("fixture", "not-a-real-password")

    private class Fixture : ProviderTransport {
        var guideRequests = 0
        val requests = mutableListOf<URI>()
        override fun get(uri: URI, limit: Int): ByteArray {
            requests += uri
            return when {
                "get_live_categories" in uri.toString() -> """[{"category_id":"1","category_name":"News"}]"""
                "get_live_streams" in uri.toString() -> """[{"stream_id":7,"name":"Fixture","category_id":"1","epg_channel_id":"fixture"}]"""
                else -> """{"user_info":{"auth":1,"status":"Active","username":"fixture","allowed_output_formats":["ts"]}}"""
            }.toByteArray()
        }
        override fun loadGuide(uri: URI, channels: Set<String>): Guide {
            guideRequests++
            assertEquals(setOf("fixture"), channels)
            val now = System.currentTimeMillis()
            return Guide(listOf(Programme("fixture", "Fixture programme", now - 1000, now + 3600000)))
        }
    }

    private class ImmediateExecutor : AbstractExecutorService() {
        private var stopped = false
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() { stopped = true }
        override fun shutdownNow(): MutableList<Runnable> { stopped = true; return mutableListOf() }
        override fun isShutdown() = stopped
        override fun isTerminated() = stopped
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = stopped
    }

    @Test fun hubCredentialsLoadStreamGuideChannelsAndEpgWithoutLoginAndReleaseOnExit() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val fixture = Fixture()
        val worker = ImmediateExecutor()
        var allowed = true
        var exited = false
        val controller = StreamGuideController(
            activity.get(), credentials, "integration", { allowed }, { exited = true }, {},
            providerClient = XtreamClient(fixture), executor = worker,
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(3, fixture.requests.size)
        assertEquals(1, fixture.guideRequests)
        val screen = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        var channel: Channel? = null
        var programme: Programme? = null
        screen.grid.onHighlight = { c, p -> channel = c; programme = p }
        screen.grid.goToNow()
        assertEquals("Fixture", channel?.name)
        assertEquals("Fixture programme", programme?.title)
        assertFalse(descendants(controller.view).any { it is android.widget.EditText })
        val playerView = descendants(controller.view).filterIsInstance<PlayerView>().single()
        assertNotNull(playerView.player)
        allowed = false
        controller.revoke()
        assertTrue(exited)
        assertNull(playerView.player)
        assertTrue(worker.isShutdown)
        controller.onStart() // A delayed lifecycle event must not restart released playback.
        controller.close()
        activity.pause().stop().destroy()
    }

    @Test fun deniedActivationCannotFetchOrPlayAndRepeatedTvEntriesReleaseTheirPlayers() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val fixture = Fixture()
        repeat(3) {
            val controller = StreamGuideController(
                activity.get(), credentials, "denied", { false }, {}, {},
                providerClient = XtreamClient(fixture), executor = ImmediateExecutor(),
            )
            activity.get().setContentView(controller.view)
            val playerView = descendants(controller.view).filterIsInstance<PlayerView>().single()
            controller.close()
            assertNull(playerView.player)
        }
        assertTrue(fixture.requests.isEmpty())
        assertEquals(0, fixture.guideRequests)
        activity.pause().stop().destroy()
    }

    @Test fun backStopsPlaybackButGuideKeepsTheSameMediaItemPlaying() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val controller = StreamGuideController(
            activity.get(), credentials, "back-playback", { true }, {}, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val screen = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        val home = descendants(controller.view).filterIsInstance<TvHomeScreen>().single()
        val video = descendants(controller.view).filterIsInstance<PlayerView>().single()
        val player = requireNotNull(video.player)
        screen.grid.goToNow()
        screen.onFullscreen()
        assertEquals(1, player.mediaItemCount)
        assertTrue(player.playWhenReady)
        val media = player.currentMediaItem
        descendants(controller.view).filterIsInstance<PlaybackOverlay>().single().guideButton.performClick()
        assertEquals(View.VISIBLE, screen.visibility)
        assertEquals(View.GONE, home.visibility)
        assertSame(screen.previewSlot, video.parent)
        assertEquals(View.VISIBLE, video.visibility)
        assertEquals(View.VISIBLE, screen.previewSlot.visibility)
        assertEquals(media, player.currentMediaItem)
        assertTrue(player.playWhenReady)
        descendants(screen).single { it.contentDescription == "Open channel categories" }.performClick()
        descendants(screen).filterIsInstance<android.widget.Button>().single { it.text == "News" }.performClick()
        assertEquals(media, player.currentMediaItem)
        assertTrue(player.playWhenReady)
        assertSame(screen.previewSlot, video.parent)
        controller.onBackPressed()
        assertEquals(0, player.mediaItemCount)
        assertFalse(player.playWhenReady)
        assertEquals(View.GONE, video.visibility)
        controller.onStop()
        controller.onStart()
        assertFalse(player.playWhenReady)
        screen.grid.goToNow()
        screen.onFullscreen()
        assertEquals(1, player.mediaItemCount)
        controller.onBackPressed()
        assertEquals(0, player.mediaItemCount)
        assertFalse(player.playWhenReady)
        assertFalse(descendants(controller.view).any { it is PlaybackOverlay })
        controller.close()
        activity.pause().stop().destroy()
    }

    @Test fun preferencesAreScopedAndHostFilesAreNotDeleted() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val context = activity.get()
        val sentinel = java.io.File(context.filesDir, "guide.xml").apply { writeText("host-owned") }
        val first = Repository(context, "profile-a")
        first.saveFavorites(setOf("channel"))
        first.lastChannel = "channel"
        val other = Repository(context, "profile-b")
        assertTrue(other.favorites().isEmpty())
        assertEquals("", other.lastChannel)
        val reopened = Repository(context, "profile-a")
        assertEquals(setOf("channel"), reopened.favorites())
        assertEquals("channel", reopened.lastChannel)
        assertEquals("host-owned", sentinel.readText())
        activity.pause().stop().destroy()
    }

    @Test fun homeLogoReturnsToHubAndReleasesPlayerWithoutConfirmation() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        shadowOf(activity.get().packageManager).setSystemFeature("android.hardware.touchscreen", true)
        var exits = 0
        val controller = StreamGuideController(
            activity.get(), credentials, "home", { true }, { exits++ }, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val landing = descendants(controller.view).filterIsInstance<TvHomeScreen>().single()
        val home = descendants(landing).single {
            it.contentDescription == "Extreme Hub"
        }
        assertTrue(home.isShown)
        val playerView = descendants(controller.view).filterIsInstance<PlayerView>().single()
        home.performClick()
        assertEquals(1, exits)
        assertNull(playerView.player)
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
        controller.onBackPressed()
        assertEquals(1, exits)
        activity.pause().stop().destroy()
    }

    @Test fun backClosesPanelsThenReturnsDirectlyToHubWithoutDialog() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        var exits = 0
        val controller = StreamGuideController(
            activity.get(), credentials, "back", { true }, { exits++ }, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val screen = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        descendants(controller.view).filterIsInstance<TvHomeScreen>().single().onGuide()
        screen.showGroups()
        controller.onBackPressed()
        assertEquals(0, exits)
        // An orphan release must not navigate away.
        controller.view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK))
        assertEquals(0, exits)
        controller.view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK))
        controller.view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK))
        assertEquals(0, exits)
        assertTrue(descendants(controller.view).filterIsInstance<TvHomeScreen>().single().isShown)
        controller.onBackPressed()
        assertEquals(1, exits)
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
        activity.pause().stop().destroy()
    }

    @Test fun backFromFullscreenReturnsToGuideBeforeHub() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        var exits = 0
        val controller = StreamGuideController(
            activity.get(), credentials, "fullscreen-back", { true }, { exits++ }, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val screen = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        descendants(controller.view).filterIsInstance<TvHomeScreen>().single().onGuide()
        val playerView = descendants(controller.view).filterIsInstance<PlayerView>().single()
        // A queued item is enough to exercise presentation; no network playback.
        playerView.player!!.setMediaItem(androidx.media3.common.MediaItem.fromUri("https://example.test/fixture.ts"))
        screen.onFullscreen()
        assertEquals(View.GONE, screen.visibility)
        controller.onBackPressed()
        assertEquals(View.VISIBLE, screen.visibility)
        assertEquals(0, exits)
        controller.onBackPressed()
        assertEquals(0, exits)
        assertTrue(descendants(controller.view).filterIsInstance<TvHomeScreen>().single().isShown)
        controller.onBackPressed()
        assertEquals(1, exits)
        assertNull(playerView.player)
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
        activity.pause().stop().destroy()
    }

    @Test fun backFromSearchReturnsToGuideBeforeHub() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        var exits = 0
        val controller = StreamGuideController(
            activity.get(), credentials, "search-back", { true }, { exits++ }, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val screen = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        screen.onSearch()
        assertEquals(1, descendants(controller.view).filterIsInstance<SearchScreen>().count())
        controller.onBackPressed()
        assertEquals(0, descendants(controller.view).filterIsInstance<SearchScreen>().count())
        assertEquals(0, exits)
        controller.onBackPressed()
        assertEquals(1, exits)
        activity.pause().stop().destroy()
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
