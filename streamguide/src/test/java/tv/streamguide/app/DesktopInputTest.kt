package tv.streamguide.app

import android.app.Activity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "port-mdpi")
class DesktopInputTest {
    private fun layout(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 360, 800)
    }
    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    private fun press(view: View, code: Int) {
        view.dispatchKeyEvent(desktopKey(KeyEvent(KeyEvent.ACTION_DOWN, code)))
        view.dispatchKeyEvent(desktopKey(KeyEvent(KeyEvent.ACTION_UP, code)))
    }

    @Test fun mobileCategoryArrowsStayInStripAndDownReturnsToListings() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val screen = GuideScreen(activity.get(), mobileControls = true)
        activity.get().setContentView(screen)
        screen.keepCategoriesOpen = true
        screen.setGroups(listOf("Sports"))
        layout(screen)
        screen.showGroups()
        fun button(label: String) = descendants(screen).filterIsInstance<Button>().single { it.text == label }
        assertTrue(button("All Channels").hasFocus())
        press(screen, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(button("Favorite Channels").hasFocus())
        press(screen, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(button("All Channels").hasFocus())
        press(screen, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(screen.grid.hasFocus())
        press(screen, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(button("All Channels").hasFocus())
        assertTrue(button("All Channels").isShown)
        activity.pause().stop().destroy()
    }

    @Test fun pagingAndMouseWheelBrowseWithoutTuningThenKeypadEnterPlays() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val grid = EpgGridView(activity.get()).apply { mobileLayout = true }
        activity.get().setContentView(grid)
        layout(grid)
        val channels = (1..100).map { Channel("Channel $it", "https://example.test/$it") }
        grid.submit(channels, Guide(emptyList()), emptySet(), null)
        grid.requestFocus()
        var selected: Channel? = null
        var plays = 0
        grid.onActivate = { channel, _ -> selected = channel; plays++ }
        press(grid, KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals(0, plays)
        press(grid, KeyEvent.KEYCODE_NUMPAD_ENTER)
        assertTrue(channels.indexOf(selected) > 1)
        press(grid, KeyEvent.KEYCODE_PAGE_UP)
        press(grid, KeyEvent.KEYCODE_NUMPAD_ENTER)
        assertEquals(channels.first(), selected)
        val coordinates = MotionEvent.PointerCoords().apply { x = 100f; y = 100f; setAxisValue(MotionEvent.AXIS_VSCROLL, -3f) }
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_SCROLL, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }),
            arrayOf(coordinates), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        assertTrue(grid.onGenericMotionEvent(event))
        event.recycle()
        assertEquals(2, plays)
        press(grid, KeyEvent.KEYCODE_NUMPAD_ENTER)
        assertTrue(channels.indexOf(selected) >= 3)
        activity.pause().stop().destroy()
    }

    @Test fun desktopAliasesPreserveCancellationAndLeaveTextKeysAlone() {
        val escape = KeyEvent(10, 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE, 2,
            KeyEvent.META_SHIFT_ON, 3, 4, KeyEvent.FLAG_CANCELED, InputDevice.SOURCE_KEYBOARD)
        val back = desktopKey(escape)
        assertEquals(KeyEvent.KEYCODE_BACK, back.keyCode)
        assertEquals(escape.action, back.action)
        assertEquals(escape.repeatCount, back.repeatCount)
        assertEquals(escape.metaState, back.metaState)
        assertTrue(back.isCanceled)
        val letter = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)
        assertSame(letter, desktopKey(letter))
    }
}
