package tv.streamguide.app

import android.app.Activity
import android.view.KeyEvent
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

    private class Fixture(private val extraChannel: Boolean = false) : ProviderTransport {
        var guideRequests = 0
        val requests = mutableListOf<URI>()
        override fun get(uri: URI, limit: Int): ByteArray {
            requests += uri
            return when {
                "get_live_categories" in uri.toString() -> """[{"category_id":"1","category_name":"News"}]"""
                "get_live_streams" in uri.toString() && extraChannel ->
                    """[{"stream_id":7,"name":"Fixture","category_id":"1","epg_channel_id":"fixture"},{"stream_id":42,"name":"News 42","category_id":"1","epg_channel_id":"fixture"}]"""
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

    @Test fun favouriteOpensOnceInFullscreenAndBackHighlightsTheSelectedChannel() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val fullscreen = mutableListOf<Boolean>()
        val events = mutableListOf<String>()
        val controller = StreamGuideController(
            activity.get(), credentials, "hub-favourite", { true }, {}, {},
            initialChannelId = "xtream:42",
            initialStreamUrl = XtreamProvider.stream(credentials, 42, "m3u8"),
            onFullscreenChanged = { fullscreen += it }, onPlaybackEvent = { events += it },
            providerClient = XtreamClient(Fixture(extraChannel = true)), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val guide = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        val player = descendants(controller.view).filterIsInstance<PlayerView>().single().player!!
        assertEquals(listOf(true), fullscreen)
        assertEquals(1, events.count { it == "tune" })
        assertEquals("42.ts", player.currentMediaItem?.localConfiguration?.uri?.lastPathSegment)
        controller.onBackPressed()
        assertEquals(listOf(true, false), fullscreen)
        assertEquals(View.VISIBLE, guide.visibility)
        var selected: Channel? = null
        guide.grid.onHighlight = { c, _ -> selected = c }
        guide.grid.goToNow()
        assertEquals("News 42", selected?.name)
        controller.close()
        activity.pause().stop().destroy()
    }

    @Test fun remoteLayoutAndFavouriteChangesReachTheMountedStagingTvScreen() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val scope = streamGuideScope("managed-profile", credentials.username)
        val controller = StreamGuideController(activity.get(),credentials,scope,{true},{},{},
            providerClient=XtreamClient(Fixture()),executor=ImmediateExecutor())
        activity.get().setContentView(controller.view)
        val main = shadowOf(android.os.Looper.getMainLooper())
        main.idle()
        val guide = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        val store = GuideManagement(activity.get(),scope)
        fun hasNews() = descendants(guide).filterIsInstance<android.widget.Button>().any { it.text == "News" }
        assertTrue(hasNews())
        assertTrue(store.update(store.read(),hidden=listOf("News")))
        main.idle()
        assertFalse(hasNews())
        val channel = Repository(activity.get(),scope).saved(credentials)!!.channels.single()
        assertTrue(store.update(store.read(),hidden=emptyList(),favorites=listOf(channel.id)))
        main.idle()
        assertTrue(hasNews())
        guide.grid.goToNow()
        assertTrue(descendants(guide).filterIsInstance<android.widget.TextView>().any { it.text.toString().startsWith("★") })
        controller.updateHostSettings("name",5,mapOf("default_audio_language" to "French","default_subtitle" to "English"))
        val player = descendants(controller.view).filterIsInstance<PlayerView>().single().player!!
        assertEquals(listOf("fr"),player.trackSelectionParameters.preferredAudioLanguages)
        assertEquals(listOf("en"),player.trackSelectionParameters.preferredTextLanguages)
        controller.close()
        assertTrue(store.update(store.read(),hidden=listOf("News")))
        main.idle() // A closed view is no longer an observer and cannot restart its executor/player.
        activity.pause().stop().destroy()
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
        screen.grid.onExitLeft()
        descendants(screen).filterIsInstance<android.widget.Button>().single { it.text == "News" }.performClick()
        assertEquals(media, player.currentMediaItem)
        assertTrue(player.playWhenReady)
        assertSame(screen.previewSlot, video.parent)
        screen.onSearch()
        assertTrue(descendants(controller.view).any { it is SearchScreen })
        controller.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
        controller.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE))
        assertFalse(descendants(controller.view).any { it is SearchScreen })
        assertEquals(View.VISIBLE, screen.visibility)
        assertEquals(media, player.currentMediaItem)
        controller.onBackPressed()
        assertEquals("Guide Back must keep the current media item", media, player.currentMediaItem)
        assertTrue(player.playWhenReady)
        assertEquals(View.GONE, screen.visibility)
        assertEquals(View.GONE, home.visibility)
        assertTrue(descendants(controller.view).any { it is PlaybackOverlay })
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

    @Test fun sportsPlaybackReturnsToSameSportsScreenAndGuideIsExplicit() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val matchTasks = java.util.ArrayDeque<Runnable>()
        val matchingExecutor = object : AbstractExecutorService() {
            private var stopped = false
            override fun execute(command: Runnable) { matchTasks.add(command) }
            override fun shutdown() { stopped = true }
            override fun shutdownNow(): MutableList<Runnable> { stopped = true; return mutableListOf() }
            override fun isShutdown() = stopped
            override fun isTerminated() = stopped
            override fun awaitTermination(timeout: Long, unit: TimeUnit) = stopped
        }
        val controller = StreamGuideController(
            activity.get(), credentials, "sports-back", { true }, {}, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
            sportsScreenFactory = { ctx, art -> SportsScreen(ctx, art) { """{"events":[]}""" } },
            sportsMatcher = matchingExecutor,
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val home = descendants(controller.view).filterIsInstance<TvHomeScreen>().single()
        home.onSports()
        val sports = descendants(controller.view).filterIsInstance<SportsScreen>().single()
        val player = descendants(controller.view).filterIsInstance<PlayerView>().single().player!!
        val event = SportsEvent("1", "NBA", "Fixture vs Other", System.currentTimeMillis(),
            "Live", true, false, listOf("Fixture", "Other"), emptyList(), emptyList(), emptyList())
        sports.onPreviewEvent(event)
        assertEquals("Matching must be queued, not run on the UI thread", 1, matchTasks.size)
        matchTasks.remove().run()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        fun watch() {
            sports.onEvent(event)
            assertTrue("Cached event must not scan the lineup again", matchTasks.isEmpty())
            assertFalse(descendants(controller.view).any { it is SportsChannelPicker })
        }
        watch()
        assertEquals(1, player.mediaItemCount)
        assertEquals(View.GONE, sports.visibility)
        controller.onBackPressed()
        assertEquals(0, player.mediaItemCount)
        assertSame(sports, descendants(controller.view).filterIsInstance<SportsScreen>().single())
        assertEquals(View.VISIBLE, sports.visibility)
        assertEquals(View.GONE, home.visibility)
        watch()
        descendants(controller.view).filterIsInstance<PlaybackOverlay>().single().onGuide()
        assertEquals(1, player.mediaItemCount)
        assertTrue(player.playWhenReady)
        assertFalse(descendants(controller.view).any { it is SportsScreen })
        assertEquals(View.VISIBLE, descendants(controller.view).filterIsInstance<GuideScreen>().single().visibility)
        controller.close()
        activity.pause().stop().destroy()
    }

    @Test fun sportsPickerBackCancelsAndSelectionTunesTheChosenManagedChannel() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val controller = StreamGuideController(
            activity.get(), credentials, "sports-picker", { true }, {}, {},
            providerClient = XtreamClient(Fixture(extraChannel = true)), executor = ImmediateExecutor(),
            sportsScreenFactory = { ctx, art -> SportsScreen(ctx, art) { """{"events":[]}""" } },
            sportsMatcher = ImmediateExecutor()
        )
        activity.get().setContentView(controller.view)
        val main = shadowOf(android.os.Looper.getMainLooper())
        main.idle()
        descendants(controller.view).filterIsInstance<TvHomeScreen>().single().onSports()
        main.idle()
        val sports = descendants(controller.view).filterIsInstance<SportsScreen>().single()
        val player = descendants(controller.view).filterIsInstance<PlayerView>().single().player!!
        val event = SportsEvent("2", "NBA", "Fixture vs News 42", System.currentTimeMillis(),
            "Live", true, false, listOf("Fixture", "News 42"), emptyList(), emptyList(), emptyList())
        fun picker() = descendants(controller.view).filterIsInstance<SportsChannelPicker>().single()
        sports.onEvent(event)
        main.idle()
        assertEquals(2, picker().channels.size)
        controller.onBackPressed()
        assertEquals(0, player.mediaItemCount)
        assertTrue(sports.isShown)
        assertFalse(descendants(sports).any { it is SportsChannelPicker })
        sports.onEvent(event)
        descendants(picker()).single { it.contentDescription == "News 42" }.performClick()
        assertEquals("42.ts", player.currentMediaItem?.localConfiguration?.uri?.lastPathSegment)
        assertEquals(View.GONE, sports.visibility)
        controller.onBackPressed()
        assertTrue(sports.isShown)
        controller.close()
        activity.pause().stop().destroy()
    }

    @Test fun holdOkOffersFavoriteWithoutStartingPlayback() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val controller = StreamGuideController(
            activity.get(), credentials, "hold-favorite", { true }, {}, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val home = descendants(controller.view).filterIsInstance<TvHomeScreen>().single()
        home.onGuide()
        val grid = descendants(controller.view).filterIsInstance<GuideScreen>().single().grid
        val player = descendants(controller.view).filterIsInstance<PlayerView>().single().player!!
        grid.goToNow()
        grid.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_CENTER,
            android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        descendants(dialog.window!!.decorView).filterIsInstance<android.widget.Button>()
            .single { it.text == "Add to favorites" }.performClick()
        assertEquals(0, player.mediaItemCount)
        assertEquals(1, Repository(activity.get(), "hold-favorite").favorites().size)
        controller.close()
        activity.pause().stop().destroy()
    }

    @Test fun lastFrameIsClearedByGuideChannelChangeAndLeavingTv() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val controller = StreamGuideController(
            activity.get(), credentials, "last-frame", { true }, {}, {},
            providerClient = XtreamClient(Fixture()), executor = ImmediateExecutor(),
        )
        activity.get().setContentView(controller.view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val home = descendants(controller.view).filterIsInstance<TvHomeScreen>().single()
        val image = descendants(home).filterIsInstance<android.widget.ImageView>()
            .single { it.contentDescription == "Last watched channel" }
        val logo = descendants(home).filterIsInstance<android.widget.ImageView>()
            .single { it.contentDescription == "ExFinity — Entertainment Without Limits" }
        assertEquals(View.VISIBLE, logo.visibility)
        assertEquals(android.widget.ImageView.ScaleType.FIT_CENTER, logo.scaleType)
        val bitmap = android.graphics.Bitmap.createBitmap(960, 540, android.graphics.Bitmap.Config.ARGB_8888)
        home.setLastFrame(bitmap)
        assertEquals(View.GONE, logo.visibility)
        assertSame(bitmap, (image.drawable as android.graphics.drawable.BitmapDrawable).bitmap)
        home.onGuide()
        assertNull(image.drawable)
        assertEquals(View.VISIBLE, logo.visibility)
        home.setLastFrame(bitmap)
        val guide = descendants(controller.view).filterIsInstance<GuideScreen>().single()
        guide.grid.goToNow()
        guide.onFullscreen()
        assertNull(image.drawable)
        assertTrue(descendants(controller.view).filterIsInstance<PlayerView>().single().videoSurfaceView is android.view.TextureView)
        home.setLastFrame(bitmap)
        controller.onBackPressed()
        assertSame("Back through Guide must preserve the frame for Home", bitmap,
            (image.drawable as android.graphics.drawable.BitmapDrawable).bitmap)
        controller.onBackPressed()
        assertEquals(View.VISIBLE, home.visibility)
        assertSame(bitmap, (image.drawable as android.graphics.drawable.BitmapDrawable).bitmap)
        home.onGuide()
        assertNull(image.drawable)
        home.setLastFrame(bitmap)
        controller.close()
        assertNull(image.drawable)
        bitmap.recycle()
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

    @Test fun homeLogoIsDecorativeAndBackReturnsToHubWithoutConfirmation() {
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
        assertFalse(home.isFocusable)
        assertFalse(home.isClickable)
        assertFalse(home.performClick())
        assertEquals(0, exits)
        controller.onBackPressed()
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
