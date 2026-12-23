package tv.streamguide.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Button
import android.os.SystemClock
import org.robolectric.Shadows
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideUiTest {
    private val now = Instant.parse("2026-12-20T20:15:00Z").toEpochMilli()

    @Test fun focusedLongChannelNameScrollsWithoutTuningAndOtherRowsStayStill() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        activity.windowFocusChanged(true)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val grid = EpgGridView(activity.get())
        activity.get().setContentView(grid)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        grid.clock = { now }
        grid.submit(listOf(
            Channel("A very long selected channel name with regional information", "https://example.test/1"),
            Channel("Another very long unselected channel name", "https://example.test/2"),
        ), Guide(emptyList()), emptySet(), null)
        size(grid, 1920, 1080)
        grid.requestFocus()
        assertTrue("Grid focus", grid.hasFocus())
        assertTrue("Window focus", grid.hasWindowFocus())
        var plays = 0
        grid.onActivate = { _, _ -> plays++ }
        fun capture(): Bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).also { grid.draw(Canvas(it)) }
        val before = capture()
        SystemClock.sleep(2000)
        val after = capture()
        val scale = activity.get().resources.displayMetrics.density
        fun row(bitmap: Bitmap, index: Int): Bitmap = Bitmap.createBitmap(bitmap,
            (107 * scale).toInt(), ((33 + 39 * index) * scale).toInt(),
            (80 * scale).toInt(), (32 * scale).toInt())
        assertFalse("Focused channel name should move", row(before, 0).sameAs(row(after, 0)))
        assertTrue("Other channel names must stay still", row(before, 1).sameAs(row(after, 1)))
        assertEquals(0, plays)
        press(grid, KeyEvent.KEYCODE_DPAD_DOWN)
        val changed = capture()
        SystemClock.sleep(2000)
        val changedAfter = capture()
        assertTrue(row(changed, 0).sameAs(row(changedAfter, 0)))
        assertFalse(row(changed, 1).sameAs(row(changedAfter, 1)))
        activity.pause().stop().destroy()
    }

    @Test fun touchHoldOffersChannelActionsOnceAndDraggingOrCancelingDoesNot() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val grid = EpgGridView(activity.get())
        activity.get().setContentView(grid)
        val channels = (1..30).map { Channel("Channel $it", "https://example.test/$it") }
        grid.submit(channels, Guide(emptyList()), emptySet(), null)
        size(grid, 720, 1280)
        var holds = 0
        var plays = 0
        grid.onLongPress = { assertEquals(channels.first(), it); holds++ }
        grid.onActivate = { _, _ -> plays++ }
        fun touch(action: Int, x: Float = 40f, y: Float = 100f) {
            val time = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            grid.onTouchEvent(event)
            event.recycle()
        }
        fun waitForHold() = Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(
            java.time.Duration.ofMillis(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 1))
        touch(MotionEvent.ACTION_DOWN)
        waitForHold()
        waitForHold()
        touch(MotionEvent.ACTION_UP)
        assertEquals(1, holds)
        assertEquals(0, plays)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_UP)
        assertEquals(1, plays)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_MOVE, y = 180f)
        waitForHold()
        touch(MotionEvent.ACTION_UP, y = 180f)
        assertEquals(1, holds)
        assertEquals(1, plays)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_CANCEL)
        waitForHold()
        assertEquals(1, holds)
        activity.pause().stop().destroy()
    }

    @Test fun holdingOkFavoritesOnceWithoutPlayingAndShortOkStillPlays() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val grid = EpgGridView(controller.get())
        controller.get().setContentView(grid)
        val channel = DemoLibrary.channels().first()
        grid.submit(listOf(channel), Guide(emptyList()), emptySet(), null)
        var toggles = 0
        var plays = 0
        grid.onFavorite = { assertEquals(channel, it); toggles++ }
        grid.onActivate = { _, _ -> plays++ }
        grid.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(0, plays)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(
            java.time.Duration.ofMillis(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 1))
        repeat(3) { grid.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent(0, 1000, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, it + 1)) }
        grid.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(1, toggles)
        assertEquals(0, plays)
        press(grid, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, plays)
        assertEquals(1, toggles)
        grid.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(1, plays)
        controller.pause().stop().destroy()
    }

    @Test fun captureActualHubNavigationStates() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val logo = android.graphics.drawable.BitmapDrawable(activity.resources,
            android.graphics.BitmapFactory.decodeFile("../app/src/main/res/drawable-nodpi/arvio_loading_logo.webp"))
        val screen = GuideScreen(activity, mobileControls = false, brandLogo = logo)
        activity.setContentView(screen)
        val channels = DemoLibrary.channels()
        val guide = DemoLibrary.guide(channels, now)
        screen.grid.clock = { now }
        screen.grid.onHighlight = { channel, programme -> screen.showProgramme(channel, programme, false, now) }
        screen.setGroups(channels.map { it.group }.distinct())
        screen.grid.goToNow()
        screen.grid.submit(channels, guide, emptySet(), null)
        fun save(name: String) {
            size(screen, 1920, 1080)
            val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
            screen.draw(Canvas(bitmap))
            File("build/visual-checks").mkdirs()
            File("build/visual-checks/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        screen.closePanels()
        save("hub-collapsed")
        screen.showGroups()
        save("hub-categories")
        screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        save("hub-expanded")
        val categories = listOf("CA: ENTERTAINMENT", "USA: ENTERTAINMENT", "CA: NEWS", "USA: NEWS",
            "CA: SPORTS", "USA: SPORTS", "CA: FRENCH", "USA: ENTERTAINMENT WEST",
            "USA: DOCUMENTARIES", "USA: MOVIE CHANNELS", "USA: LIFE / REALITY TV")
        screen.keepCategoriesOpen = true
        screen.setGroups(categories)
        screen.setFilter("group:USA: DOCUMENTARIES", "USA: DOCUMENTARIES", channels.size)
        screen.showGroups()
        size(screen, 1920, 1080)
        val category = screen.findFocus() as Button
        assertEquals("USA: DOCUMENTARIES", category.text.toString())
        assertEquals(68, category.height) // 34dp at xhdpi
        (category.parent.parent as android.widget.ScrollView).fullScroll(View.FOCUS_DOWN)
        category.requestFocus()
        save("hub-documentaries")
        screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(screen.grid.hasFocus())
        assertTrue(category.isShown)
        controller.pause().stop().destroy()
    }

    @Test fun tvGuideHasOneSearchAndAccessibleGuideViewMenu() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        Shadows.shadowOf(activity.packageManager).setSystemFeature("android.hardware.touchscreen", true)
        Shadows.shadowOf(activity.packageManager).setSystemFeature("android.software.leanback", true)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val screen = GuideScreen(activity, brandLogo = android.graphics.drawable.ColorDrawable(Color.BLUE))
        activity.setContentView(screen)
        size(screen, 1920, 1080)
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        val views = descendants(screen)
        assertEquals(0, views.count { it.contentDescription == "Open channel categories" })
        assertFalse(views.single { it.contentDescription == "TV guide" }.isFocusable)
        assertEquals(1, views.count { it.contentDescription == "Search channels" })
        assertFalse(views.any { it.contentDescription == "Return to TV Guide" })
        assertFalse(views.filterIsInstance<android.widget.TextView>().any { it.text == "StreamGuide" || it.text == "Search" })
        val branding = views.filterIsInstance<android.widget.ImageView>().filter { it.contentDescription == "Extreme Hub" }
        assertEquals(1, branding.size)
        assertNotNull(branding.single().drawable)
        assertFalse(branding.single().isFocusable)
        assertFalse(branding.single().isClickable)
        val home = views.filterIsInstance<Button>().single { it.contentDescription == "Home — TV home" }
        screen.closePanels()
        assertFalse(home.isShown)
        screen.showGroups()
        size(screen, 1920, 1080)
        assertTrue("Categories should leave at least three quarters for guide content",
            (home.parent as View).width <= screen.width / 4)
        assertTrue(home.isShown)
        assertTrue(screen.backFromPanels())
        assertFalse(home.isShown)
        assertTrue(screen.grid.hasFocus())
        val settings = views.filterIsInstance<Button>().single { it.contentDescription == "Settings and sources" }
        var openedSettings = false
        screen.onSources = { openedSettings = true }
        settings.performClick()
        assertTrue(openedSettings)
        controller.pause().stop().destroy()
    }

    @Test fun touchDragMovesRowsBeforeReleaseAndDoesNotTune() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val grid = EpgGridView(controller.get())
        controller.get().setContentView(grid)
        val channels = (0..49).map { Channel("Channel $it", "https://example.test/$it") }
        var activated: Channel? = null
        grid.onActivate = { channel, _ -> activated = channel }
        grid.submit(channels, Guide(emptyList()), emptySet(), null)
        size(grid, 1920, 700)
        fun touch(action: Int, y: Float, time: Long) {
            val event = MotionEvent.obtain(0, time, action, 300f, y, 0)
            grid.onTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, 500f, 0)
        touch(MotionEvent.ACTION_MOVE, 344f, 100)
        assertNull(activated)
        touch(MotionEvent.ACTION_CANCEL, 344f, 110)
        touch(MotionEvent.ACTION_DOWN, 90f, 200)
        touch(MotionEvent.ACTION_UP, 90f, 210)
        assertEquals(channels[2], activated)
        controller.pause().stop().destroy()
    }

    @Test fun flingContinuesAndTouchStopsItWithoutSelectingChannel() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val grid = EpgGridView(controller.get())
        controller.get().setContentView(grid)
        val channels = (0..99).map { Channel("Channel $it", "https://example.test/$it") }
        var activated: Channel? = null
        grid.onActivate = { channel, _ -> activated = channel }
        grid.submit(channels, Guide(emptyList()), emptySet(), null)
        size(grid, 1920, 700)
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int, y: Float, time: Long) {
            val event = MotionEvent.obtain(start, start + time, action, 300f, y, 0)
            grid.onTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, 500f, 0)
        touch(MotionEvent.ACTION_MOVE, 420f, 20)
        touch(MotionEvent.ACTION_MOVE, 344f, 40)
        touch(MotionEvent.ACTION_UP, 344f, 45)
        SystemClock.sleep(150)
        grid.computeScroll()
        touch(MotionEvent.ACTION_DOWN, 90f, 200)
        touch(MotionEvent.ACTION_UP, 90f, 210)
        assertNull(activated)
        touch(MotionEvent.ACTION_DOWN, 90f, 250)
        touch(MotionEvent.ACTION_UP, 90f, 260)
        assertNotNull(activated)
        assertTrue(channels.indexOf(activated) > 2)
        controller.pause().stop().destroy()
    }

    @Test fun phoneMenuIsReachableWithoutRemoteAndCanClose() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        Shadows.shadowOf(activity.packageManager).setSystemFeature("android.hardware.touchscreen", true)
        val screen = GuideScreen(activity, mobileControls = true)
        activity.setContentView(screen)
        size(screen, 1280, 720)
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        val menu = descendants(screen).filterIsInstance<Button>()
            .first { it.contentDescription == "Open channel categories" }
        assertTrue(menu.isShown)
        assertTrue(menu.performClick())
        size(screen, 1280, 720)
        val settings = descendants(screen).first { it.contentDescription == "Guide settings" }
        assertTrue(settings.isShown)
        assertFalse(menu.isShown)
        screen.backFromPanels()
        size(screen, 1280, 720)
        assertTrue(descendants(screen).first { it.contentDescription == "Settings and sources" }.isShown)
        assertEquals(1280 - (16 * activity.resources.displayMetrics.density).toInt(), screen.grid.width)
        controller.pause().stop().destroy()
    }

    @Test fun groupsOpenFromLeftAndBackRestoresFullWidthGuide() {
        val controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        controller.setup()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val screen = GuideScreen(activity)
        activity.setContentView(screen)
        screen.grid.submit(DemoLibrary.channels(), Guide(emptyList()), emptySet(), null)
        screen.grid.goToNow()
        size(screen, 1920, 1080)
        screen.grid.requestFocus()
        val collapsedWidth = 1920 - (60 * activity.resources.displayMetrics.density).toInt()
        assertEquals(collapsedWidth, screen.grid.width)
        press(screen.grid, KeyEvent.KEYCODE_DPAD_LEFT)
        size(screen, 1920, 1080)
        assertTrue(screen.grid.width < 1920)
        assertFalse(screen.grid.hasFocus())
        assertTrue(screen.backFromPanels())
        size(screen, 1920, 1080)
        assertEquals(collapsedWidth, screen.grid.width)
        assertTrue(screen.grid.hasFocus())
        assertFalse(screen.backFromPanels())
        controller.pause().stop().destroy()
    }

    @Test fun pinnedCategoriesStayVisibleWhileBrowsingAndSettingRestoresCollapse() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val screen = GuideScreen(activity.get())
        activity.get().setContentView(screen)
        val repository = Repository(activity.get(), "pinned-sidebar")
        assertTrue(repository.keepCategoriesOpen)
        screen.keepCategoriesOpen = repository.keepCategoriesOpen
        screen.grid.submit(DemoLibrary.channels(), Guide(emptyList()), emptySet(), null)
        size(screen, 1920, 1080)
        val pinnedWidth = screen.grid.width
        screen.showGroups()
        screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        size(screen, 1920, 1080)
        assertTrue(screen.grid.hasFocus())
        assertEquals(pinnedWidth, screen.grid.width)
        assertFalse("Back from listings must not be trapped by the pinned sidebar", screen.backFromPanels())
        repository.keepCategoriesOpen = false
        assertFalse(Repository(activity.get(), "pinned-sidebar").keepCategoriesOpen)
        screen.keepCategoriesOpen = repository.keepCategoriesOpen
        size(screen, 1920, 1080)
        assertTrue(screen.grid.width > pinnedWidth)
        screen.showGroups()
        assertTrue(screen.backFromPanels())
        assertFalse(screen.backFromPanels())
        activity.pause().stop().destroy()
    }

    @Test fun selectingCategoriesKeepsSidebarOpenUntilRightReturnsToListings() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val screen = GuideScreen(controller.get())
        controller.get().setContentView(screen)
        val channels = listOf(
            Channel("News channel", "https://example.test/news", group = "News", tvgId = "news"),
            Channel("Sports channel", "https://example.test/sports", group = "Sports", tvgId = "sports"),
        )
        val programmes = channels.map { Programme(it.tvgId, "${it.group} programme", now - 60000, now + 3600000) }
        val guide = Guide(programmes)
        screen.grid.clock = { now }
        screen.grid.goToNow()
        var highlighted: Pair<Channel, Programme?>? = null
        screen.grid.onHighlight = { channel, programme -> highlighted = channel to programme }
        screen.onGroup = { group ->
            val filtered = channels.filter { group == null || it.group == group }
            screen.setFilter(group?.let { "group:$it" } ?: "all", group ?: "All channels", filtered.size)
            screen.grid.submit(filtered, guide, emptySet(), null)
        }
        screen.setGroups(listOf("News", "Sports"))
        screen.showGroups()
        size(screen, 1920, 1080)
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        channels.forEachIndexed { index, channel ->
            screen.showGroups()
            size(screen, 1920, 1080)
            val category = descendants(screen).filterIsInstance<Button>().single { it.text == channel.group }
            category.requestFocus()
            category.performClick()
            size(screen, 1920, 1080)
            assertTrue(category.isShown)
            assertTrue(category.hasFocus())
            assertTrue(category.isSelected)
            assertTrue(screen.grid.width < 1920)
            assertEquals(channel to programmes[index], highlighted)
        }
        screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
        size(screen, 1920, 1080)
        assertTrue(screen.grid.hasFocus())
        assertEquals(1920 - (60 * controller.get().resources.displayMetrics.density).toInt(), screen.grid.width)
        assertFalse(screen.backFromPanels())
        assertEquals(channels.last() to programmes.last(), highlighted)
        controller.pause().stop().destroy()
    }

    @Test fun twoLeftPressesReachHomeInTheNavigationRail() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val screen = GuideScreen(controller.get())
        controller.get().setContentView(screen)
        screen.grid.submit(DemoLibrary.channels(), Guide(emptyList()), emptySet(), null)
        screen.grid.goToNow()
        size(screen, 1920, 1080)
        screen.grid.requestFocus()
        press(screen.grid, KeyEvent.KEYCODE_DPAD_LEFT)
        size(screen, 1920, 1080)
        screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        val home = descendants(screen).single { it.contentDescription == "Home — TV home" }
        assertTrue(home.isShown)
        var returned = false
        screen.onHome = { returned = true }
        home.performClick()
        assertTrue(returned)
        controller.pause().stop().destroy()
    }

    @Test fun remoteNavigationHighlightsWithoutTuningAndRendersGuide() {
        val controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        controller.setup()
        val screen = GuideScreen(activity, mobileControls = false)
        activity.setContentView(screen)
        val channels = DemoLibrary.channels()
        val guide = DemoLibrary.guide(channels, now)
        var highlighted: Channel? = null
        var activated: Channel? = null
        var exitLeft = false
        screen.grid.clock = { now }
        screen.grid.onHighlight = { channel, programme ->
            highlighted = channel
            screen.showProgramme(channel, programme, channel == channels[1], now)
        }
        screen.grid.onActivate = { channel, _ -> activated = channel }
        screen.grid.onExitLeft = { exitLeft = true }
        screen.setGroups(channels.map { it.group }.distinct().sorted())
        screen.setFilter("all", "All channels", channels.size)
        screen.grid.goToNow()
        screen.grid.submit(channels, guide, setOf(channels[1].id), channels[1].id)
        screen.refreshClock(now)
        screen.status.text = "DEMO GUIDE • Sample listings; all demo channels play the same public test video."
        size(screen, 1920, 1080)
        screen.grid.requestFocus()
        press(screen.grid, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(channels[1], highlighted)
        assertNull(activated)
        press(screen.grid, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(channels[1], activated)
        capture(screen, "guide-1920x1080.png", 1920, 1080)
        val start = screen.grid.windowStart
        repeat(8) { press(screen.grid, KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue(screen.grid.windowStart > start)
        screen.grid.goToNow()
        repeat(3) { press(screen.grid, KeyEvent.KEYCODE_DPAD_LEFT) }
        assertTrue(exitLeft)
        controller.pause().stop().destroy()
    }

    @Test fun smallerTvLayoutAndEmptyStateRender() {
        val controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        controller.setup()
        val screen = GuideScreen(activity, mobileControls = false)
        activity.setContentView(screen)
        screen.grid.clock = { now }
        screen.grid.goToNow()
        screen.refreshClock(now)
        screen.grid.submit(emptyList(), Guide(emptyList()), emptySet(), null)
        size(screen, 1280, 720)
        assertTrue(screen.grid.height > 200)
        assertEquals(720, screen.previewSlot.height)
        assertTrue(screen.previewSlot.width > 100)
        capture(screen, "empty-1280x720.png", 1280, 720)
        controller.pause().stop().destroy()
    }

    @Test fun playbackOverlayActionsAndRender() {
        val controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        controller.setup()
        val frame = FrameLayout(activity).apply { setBackgroundColor(Color.rgb(19, 27, 35)) }
        val overlay = PlaybackOverlay(activity)
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        activity.setContentView(frame)
        val channels = DemoLibrary.channels()
        overlay.setRecent(channels.drop(1))
        var openedGuide = false
        overlay.onGuide = { openedGuide = true }
        overlay.update(channels[0], DemoLibrary.guide(channels, now).now(channels[0], now), false, true, "Host-rendered UI • video playback not exercised")
        size(frame, 1920, 1080)
        overlay.guideButton.requestFocus()
        capture(frame, "playback-overlay-1920x1080.png", 1920, 1080)
        overlay.guideButton.performClick()
        assertTrue(openedGuide)
        controller.visible()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        size(frame, 1920, 1080)
        assertTrue(overlay.guideButton.requestFocusFromTouch())
        size(frame, 1920, 1080)
        for (label in listOf("Pause", "Favorite", "Settings", channels[1].name)) {
            requireNotNull(frame.findFocus()).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            assertEquals(label, (frame.findFocus() as Button).text.toString())
        }
        overlay.update(channels[0], null, true, false, "")
        assertTrue(frame.findViewsWithTextForTest("Play"))
        assertTrue(frame.findViewsWithTextForTest("Saved"))
        controller.pause().stop().destroy()
    }

    private fun View.findViewsWithTextForTest(label: String): Boolean {
        val matches = ArrayList<View>()
        findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT)
        return matches.any { it is Button && it.text == label && it.contentDescription == label }
    }

    private fun press(view: View, key: Int) {
        view.onKeyDown(key, KeyEvent(KeyEvent.ACTION_DOWN, key))
        view.onKeyUp(key, KeyEvent(KeyEvent.ACTION_UP, key))
    }

    private fun size(view: View, width: Int, height: Int) {
        repeat(2) {
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
        }
    }

    private fun capture(view: View, name: String, width: Int, height: Int) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val directory = File("build/visual-checks").apply { mkdirs() }
        File(directory, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // TV refresh baselines are separate from the original integration design.
        val referenceFolder = "tv-visual-refresh"
        if (System.getenv("UPDATE_HUB_SCREENSHOTS") == "1") {
            val target = File("src/test/resources/$referenceFolder/$name")
            target.parentFile?.mkdirs()
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            return
        }
        val reference = requireNotNull(javaClass.getResourceAsStream("/$referenceFolder/$name")).use {
            android.graphics.BitmapFactory.decodeStream(it)
        }
        assertTrue("StreamGuide visual parity changed: $name", bitmap.sameAs(reference))
        reference.recycle()
        bitmap.recycle()
    }
}
