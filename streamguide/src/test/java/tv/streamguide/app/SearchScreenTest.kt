package tv.streamguide.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchScreenTest {
    private class ImmediateExecutor : AbstractExecutorService() {
        private var stopped = false
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() { stopped = true }
        override fun shutdownNow(): MutableList<Runnable> { stopped = true; return mutableListOf() }
        override fun isShutdown() = stopped
        override fun isTerminated() = stopped
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = stopped
    }

    @Test fun physicalEnterWaitsForResultsAndFocusesWithoutPlaying() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val logos = LogoStore()
        val screen = SearchScreen(activity.get(), Repository(activity.get(), "keyboard-search"),
            logos, worker = ImmediateExecutor())
        activity.get().setContentView(screen)
        screen.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
        screen.layout(0, 0, 720, 1280)
        screen.submit(listOf(Channel("CNN", "https://example.test/live.ts")), Guide(emptyList()))
        var plays = 0
        screen.onChannel = { plays++ }
        screen.queryField.requestFocus()
        screen.queryField.setText("cnn")
        for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
            screen.dispatchKeyEvent(android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_ENTER))
        }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        assertEquals(listOf("cnn"), Repository(activity.get(), "keyboard-search").searches())
        screen.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
        screen.layout(0, 0, 720, 1280)
        assertEquals("CNN, No information", screen.findFocus()?.contentDescription)
        assertEquals(0, plays)
        screen.close()
        logos.close()
        activity.pause().stop().destroy()
    }

    @Test fun fullScreenSearchHasChannelCardsProgrammeMatchesAndPersistentHistory() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val repository = Repository(activity.get(), "search-test")
        val logos = LogoStore()
        val screen = SearchScreen(activity.get(), repository, logos, worker = ImmediateExecutor())
        activity.get().setContentView(screen)
        val channel = Channel("CNN", "https://example.test/live.ts", tvgId = "cnn")
        val now = System.currentTimeMillis()
        val programme = Programme("cnn", "CNN News", now - 1000, now + 3600000)
        var played: Channel? = null
        var selected: Programme? = null
        screen.onChannel = { played = it }
        screen.onProgramme = { _, item -> selected = item }
        screen.submit(listOf(channel), Guide(listOf(programme)))
        screen.queryField.setText("cnn")
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        val cards = descendants(screen).filter { it.contentDescription == "CNN, CNN News" }
        assertEquals(2, cards.size)
        cards[0].performClick()
        assertEquals(channel, played)
        cards[1].performClick()
        assertEquals(programme, selected)
        assertEquals(listOf("cnn"), Repository(activity.get(), "search-test").searches())
        screen.queryField.setText("not present")
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        assertFalse(descendants(screen).any { it.contentDescription == "CNN, CNN News" })
        screen.queryField.setText("cnn")
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        repeat(2) {
            screen.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
            screen.layout(0, 0, 1920, 1080)
        }
        val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(bitmap))
        java.io.File("build/visual-checks").mkdirs()
        java.io.File("build/visual-checks/search-1920x1080.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
        screen.close()
        logos.close()
        activity.pause().stop().destroy()
    }
}
