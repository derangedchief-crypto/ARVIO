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
