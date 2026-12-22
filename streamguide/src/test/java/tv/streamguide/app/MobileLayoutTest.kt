package tv.streamguide.app

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "port-mdpi")
class MobileLayoutTest {
    private fun size(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 360, 800)
    }
    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Test fun portraitGuideKeepsSearchAndSettingsOnScreen() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = GuideScreen(activity, mobileControls = true)
        activity.setContentView(screen)
        size(screen)
        assertTrue(screen.grid.width > 300)
        for (label in listOf("Search channels", "Settings and sources")) {
            val button = descendants(screen).first { it.contentDescription == label }
            val bounds = android.graphics.Rect()
            assertTrue(button.getGlobalVisibleRect(bounds))
            assertTrue(bounds.right <= 360)
            assertTrue(bounds.height() >= 48)
        }
    }

    @Test fun portraitHomeNavigationRemainsScrollableAndClickable() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val logos = LogoStore()
        val screen = TvHomeScreen(activity, logos)
        activity.setContentView(screen)
        size(screen)
        var opened = false
        screen.onSports = { opened = true }
        val sports = descendants(screen).filterIsInstance<Button>().first { it.text == "Sports" }
        assertTrue(sports.height >= 48)
        sports.performClick()
        assertTrue(opened)
        assertTrue(descendants(screen).any { it is android.widget.HorizontalScrollView && it.width <= 360 })
        logos.close()
    }

    @Test fun categoriesFilterPortraitGuideWithAndWithoutVideoPreview() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = GuideScreen(activity, mobileControls = true)
        activity.setContentView(screen)
        screen.setGroups(listOf("CA: SPORTS", "USA: ENTERTAINMENT"))
        var selected: String? = null
        screen.onGroup = { selected = it }
        for (preview in listOf(false, true)) {
            screen.setPreviewActive(preview)
            size(screen)
            val button = descendants(screen).filterIsInstance<Button>()
                .single { it.contentDescription == "Open channel categories" }
            val bounds = android.graphics.Rect()
            assertTrue(button.getGlobalVisibleRect(bounds))
            assertTrue(bounds.left >= 0 && bounds.right <= 360)
            assertTrue(button.text.startsWith("☰ Categories"))
            button.performClick()
            size(screen)
            val category = descendants(screen).filterIsInstance<Button>().single { it.text == "CA: SPORTS" }
            assertTrue(category.isShown)
            category.performClick()
            assertEquals("CA: SPORTS", selected)
            assertTrue(category.isShown)
            val now = android.os.SystemClock.uptimeMillis()
            listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
                val event = android.view.MotionEvent.obtain(now, now, action, 350f, 400f, 0)
                screen.dispatchTouchEvent(event)
                event.recycle()
            }
            assertFalse(category.isShown)
            assertEquals(if (preview) View.VISIBLE else View.INVISIBLE, screen.previewSlot.visibility)
        }
    }

    @Test fun sidebarResizesGuideWithoutOverlapAcrossPhoneTabletAndTv() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        for ((width, height) in listOf(360 to 800, 800 to 360, 900 to 1000, 1920 to 1080)) {
            val screen = GuideScreen(activity.get(), mobileControls = width < 1920)
            activity.get().setContentView(screen)
            screen.setGroups(listOf("CA: SPORTS"))
            fun layout() {
                screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                screen.layout(0, 0, width, height)
            }
            layout()
            val fullWidth = screen.grid.width
            screen.showGroups()
            layout()
            val category = descendants(screen).filterIsInstance<Button>().single { it.text == "All Channels" }
            val categoryRect = android.graphics.Rect()
            val gridRect = android.graphics.Rect()
            assertTrue("Visible sidebar at $width x $height", category.getGlobalVisibleRect(categoryRect))
            assertTrue(screen.grid.getGlobalVisibleRect(gridRect))
            assertTrue("Categories must not cover listings at $width",
                if (width < 1920) categoryRect.bottom <= gridRect.top else categoryRect.right <= gridRect.left)
            assertTrue(gridRect.right <= width)
            if (width < 1920) assertEquals(fullWidth, screen.grid.width)
            else assertTrue(screen.grid.width < fullWidth)
            assertTrue(screen.grid.width >= width / 2)
            if (width < 1920) assertEquals(0, screen.previewSlot.left)
            else assertTrue("TV sidebar leaves a bounded inset", screen.previewSlot.left in 1..280)
            screen.closePanels()
            layout()
            assertEquals(fullWidth, screen.grid.width)
            assertEquals(0, screen.previewSlot.left)
        }
        activity.pause().stop().destroy()
    }
}
