package tv.streamguide.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvHomeScreenTest {
    @Test fun channelsCanBeWatchedBeforeGuideArrivesAndThenShowCurrentTitles() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val logos = LogoStore()
        val home = TvHomeScreen(activity.get(), logos)
        activity.get().setContentView(home)
        val channel = Channel("CA | CP24", "https://example.test/news", tvgId = "news")
        val items = listOf(channel, Channel("UK | BBC", "https://example.test/other"))
        fun cards() = arrayListOf<View>().also { home.findViewsWithText(it, "CA | CP24,", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }
        var watched: Channel? = null
        home.onWatch = { watched = it }
        home.submit(items, Guide(emptyList()), emptySet(), emptyList(), loadingGuide = true)
        cards().single().performClick()
        assertEquals(channel, watched)
        val now = System.currentTimeMillis()
        home.submit(items, Guide(listOf(Programme("news", "Morning News", now - 1000, now + 60000))), setOf(items.last().id), emptyList())
        assertEquals("CA | CP24, Morning News", cards().single().contentDescription)
        home.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        home.layout(0, 0, 1920, 1080)
        val card = cards().single() as ViewGroup
        val viewport = generateSequence(card.parent) { it.parent }.filterIsInstance<android.widget.ScrollView>().first()
        val bounds = android.graphics.Rect(0, 0, card.width, card.height)
        viewport.offsetDescendantRectToMyCoords(card, bounds)
        assertTrue(card.getChildAt(0).height > 0)
        assertTrue("On Now $bounds outside ${viewport.height}", bounds.top >= 0 && bounds.bottom <= viewport.height)
        logos.close()
        activity.pause().stop().destroy()
    }

    @Test fun largeOnNowSelectionIsQueuedAndStaleResultsCannotReplaceNewLineup() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val logos = LogoStore()
        val tasks = java.util.ArrayDeque<Runnable>()
        val home = TvHomeScreen(activity.get(), logos,
            lineupExecutor = java.util.concurrent.Executor { tasks.add(it) })
        activity.get().setContentView(home)
        val now = System.currentTimeMillis()
        val channel = Channel("CA | CP24", "https://example.test/cp24", group = "CA NEWS", tvgId = "cp24")
        val lineup = List(30000) { Channel("Other $it", "https://example.test/$it") } + channel
        val guide = Guide(listOf(Programme("cp24", "Live news", now - 60000, now + 3600000)))
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        home.submit(lineup, guide, emptySet(), emptyList())
        assertEquals(1, tasks.size)
        assertFalse(descendants(home).any { it.contentDescription == "CA | CP24, Live news" })
        tasks.remove().run()
        assertTrue(descendants(home).any { it.contentDescription == "CA | CP24, Live news" })
        home.submit(lineup, guide, emptySet(), emptyList())
        assertEquals("Unchanged lineup must not repeat the scan", 0, tasks.size)
        home.submit(lineup.toList(), guide, emptySet(), emptyList())
        home.submit(emptyList(), Guide(emptyList()), emptySet(), emptyList())
        tasks.remove().run()
        tasks.remove().run()
        assertFalse(descendants(home).any { it.contentDescription == "CA | CP24, Live news" })
        logos.close()
        activity.pause().stop().destroy()
    }

    @Test fun savedOnNowAppearsBeforeWorkerRunsAndHomeReceivesInitialFocus() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val logos = LogoStore()
        val tasks = java.util.ArrayDeque<Runnable>()
        val channel = Channel("CA | CP24", "https://example.test/cp24", group = "CA NEWS", tvgId = "cp24")
        val now = System.currentTimeMillis()
        val repository = Repository(activity.get(), "instant-on-now")
        repository.saveOnNow(listOf(channel.id))
        val home = TvHomeScreen(activity.get(), logos,
            lineupExecutor = java.util.concurrent.Executor { tasks.add(it) },
            initialOnNowIds = Repository(activity.get(), "instant-on-now").onNowIds())
        activity.get().setContentView(home)
        activity.visible()
        home.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        home.layout(0, 0, 1920, 1080)
        home.submit(listOf(channel), Guide(listOf(Programme("cp24", "Live news", now - 1000, now + 60000))),
            emptySet(), emptyList())
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        assertEquals(1, tasks.size)
        assertTrue("Saved channels appear without waiting for selection", descendants(home).any {
            it.contentDescription == "CA | CP24, Live news"
        })
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val tabs = descendants(home).filterIsInstance<Button>()
        assertTrue(tabs.single { it.text == "Home" }.hasFocus())
        assertFalse(tabs.single { it.text == "Hub" }.hasFocus())
        logos.close()
        activity.pause().stop().destroy()
    }

    @Test fun shelvesNavigateAndRenderAtTvAndPhoneSizes() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val logos = LogoStore()
        val channels = DemoLibrary.channels().map { it.copy(logo = "") }
        val now = System.currentTimeMillis()
        val logo = android.graphics.drawable.BitmapDrawable(activity.get().resources,
            android.graphics.BitmapFactory.decodeFile("../app/src/main/res/drawable-nodpi/arvio_loading_logo.webp"))
        val home = TvHomeScreen(activity.get(), logos, logo)
        activity.get().setContentView(home)
        home.submit(channels, DemoLibrary.guide(channels, now), setOf(channels.first().id), listOf(channels.first().id))
        var openedGuide = false
        var watched: Channel? = null
        home.onGuide = { openedGuide = true }
        home.onWatch = { watched = it }
        fun descendants(view: View): List<View> = listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        descendants(home).filterIsInstance<Button>().first { it.text == "TV Guide" }.performClick()
        assertTrue(openedGuide)
        var returnedToHub = false
        home.onHub = { returnedToHub = true }
        val tabs = descendants(home).filterIsInstance<Button>()
        assertTrue(tabs.indexOfFirst { it.text == "Hub" } < tabs.indexOfFirst { it.text == "Home" })
        tabs.first { it.text == "Hub" }.performClick()
        assertTrue(returnedToHub)
        val labels = descendants(home).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        assertTrue(labels.indexOf("Favorites") >= 0)
        assertTrue(labels.indexOf("Favorites") < labels.indexOf("On Now"))
        descendants(home).first { it.contentDescription?.startsWith("${channels.first().name},") == true }.performClick()
        assertEquals(channels.first(), watched)
        descendants(home).filterIsInstance<Button>().first { it.text == "Library" }.performClick()
        assertTrue(descendants(home).filterIsInstance<android.widget.TextView>().any { it.text == "Favorites" })
        descendants(home).filterIsInstance<Button>().first { it.text == "Home" }.performClick()
        for ((name, size) in listOf("tv-home" to (1920 to 1080), "tv-home-compact" to (1280 to 720))) {
            home.measure(View.MeasureSpec.makeMeasureSpec(size.first, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.second, View.MeasureSpec.EXACTLY))
            home.layout(0, 0, size.first, size.second)
            val bitmap = Bitmap.createBitmap(size.first, size.second, Bitmap.Config.ARGB_8888)
            home.draw(Canvas(bitmap))
            File("build/visual-checks").mkdirs()
            File("build/visual-checks/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        logos.close()
        activity.pause().stop().destroy()
    }
}
