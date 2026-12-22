package tv.streamguide.app

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShelfNavigationTest {
    @Test fun onePressMovesToOffscreenCardsAndAcrossUnevenRowsWithoutFocusingContainers() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val context = activity.get()
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val header = Button(context).apply { text = "Home"; isFocusableInTouchMode = true }
        content.addView(header)
        val shelves = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ScrollView(context).apply {
            isFocusable = false
            addView(shelves)
        }, LinearLayout.LayoutParams(320, 160))
        val rows = listOf(5, 2).map { count ->
            val row = LinearLayout(context)
            val cards = List(count) {
                Button(context).apply {
                    text = "Card $it"
                    isFocusableInTouchMode = true
                    row.addView(this, LinearLayout.LayoutParams(180, 120))
                }
            }
            shelves.addView(HorizontalScrollView(context).apply {
                isFocusable = false
                addView(row)
            }, LinearLayout.LayoutParams(320, 140))
            cards
        }
        connectShelfNavigation(rows) { header }
        context.setContentView(content)
        activity.visible()
        content.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY))
        content.layout(0, 0, 320, 240)
        fun press(code: Int) {
            val focused = requireNotNull(content.findFocus())
            focused.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            content.findFocus()?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        rows[0][0].requestFocus()
        for (i in 1..4) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue("Each press must select the next card, even offscreen", rows[0][i].hasFocus())
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(rows[1][1].hasFocus())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Bottom edge must not focus the scroll container", rows[1][1].hasFocus())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(rows[0][1].hasFocus())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(header.hasFocus())
        activity.pause().stop().destroy()
    }
}
