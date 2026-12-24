package tv.streamguide.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.FrameLayout
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.SuccessResult
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SportsLayoutTest {
    private val fixture = System.getenv("HUB_SPORTS_FIXTURES")
    private fun game(id: String, state: String, a: String, b: String, x: Int, y: Int): String {
        fun team(name: String, score: Int, side: String): String {
            val (city, short, img) = name.split("/")
            return """{"homeAway":"$side","score":"$score","team":{"location":"$city","displayName":"$city $short",
                "shortDisplayName":"$short","logo":"$img","color":"174b9b"}}"""
        }
        val status = if (state == "in") "4th · 02:16" else "Final"
        return """{"id":"$id","date":"${Instant.now()}","name":"$a at $b",
            "status":{"type":{"shortDetail":"$status","state":"$state","completed":${state == "post"}}},
            "competitions":[{"competitors":[${team(b,y,"home")},${team(a,x,"away")}],"broadcasts":[{"names":["NBC"]}]}]}"""
    }

    @Test fun liveSelectionSurvivesRotationAndPickerOffersOnlyMatchedChannels() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val context = activity.get()
        val loader = ImageLoader.Builder(context).components {
            add(Interceptor { chain ->
                val bitmap = fixture?.let { BitmapFactory.decodeFile("$it/${chain.request.data}.png") }
                    ?: Bitmap.createBitmap(20,20,Bitmap.Config.ARGB_8888)
                SuccessResult(BitmapDrawable(context.resources, bitmap), chain.request, DataSource.MEMORY_CACHE)
            })
        }.build()
        Coil.setImageLoader(loader)
        val art = TvArtwork()
        val games = listOf(
            game("1", "in", "Dallas/Mavericks/dal", "Golden State/Warriors/gs", 108, 104),
            game("2", "pre", "Boston/Celtics/bos", "Los Angeles/Lakers/lal", 0, 0),
            game("3", "pre", "Dallas/Mavericks/dal", "Boston/Celtics/bos", 0, 0),
            game("4", "pre", "Golden State/Warriors/gs", "Los Angeles/Lakers/lal", 0, 0),
            game("5", "post", "Los Angeles/Lakers/lal", "Boston/Celtics/bos", 116, 121)
        )
        val sports = SportsScreen(context, art) { league ->
            if (league == "basketball/nba") """{"events":[${games.joinToString()}]}""" else """{"events":[]}"""
        }
        val channels = listOf("NBC", "KFAA-TV", "MavsTV").map { Channel(it, "https://example.test/$it", "Sports") }
        var chosen: Channel? = null
        var current: SportsEvent? = null
        sports.onEvent = { event ->
            current = event
            sports.showPicker(event, channels) { chosen = it }
        }
        val main = shadowOf(Looper.getMainLooper())
        fun measure(w: Int, h: Int) {
            sports.layoutParams = FrameLayout.LayoutParams(w, h)
            repeat(2) {
                main.idle()
                sports.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                sports.layout(0, 0, w, h)
            }
            assertEquals(w, sports.width)
            assertEquals(h, sports.height)
            main.idleFor(java.time.Duration.ofMillis(250))
        }
        fun capture(name: String) {
            if (fixture == null) return
            val image = Bitmap.createBitmap(sports.width,sports.height,Bitmap.Config.ARGB_8888)
            sports.draw(Canvas(image))
            File(fixture, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
        fun descendants(v: View): List<View> = listOf(v) + if (v is ViewGroup)
            (0 until v.childCount).flatMap { descendants(v.getChildAt(it)) } else emptyList()
        try {
            if (fixture != null) sports.logo = BitmapDrawable(context.resources, BitmapFactory.decodeFile("$fixture/hub_wordmark.webp"))
            context.setContentView(FrameLayout(context).apply { addView(sports, FrameLayout.LayoutParams(1920,1080)) })
            val deadline = System.nanoTime() + 5_000_000_000L
            do {
                main.idle()
                Thread.yield()
            } while (sports.findViewWithTag<View>("watch") == null && System.nanoTime() < deadline)
            measure(1920,1080)
            fun press(code: Int) {
                val target = requireNotNull(sports.findFocus())
                target.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                sports.findFocus()?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
            val dates = sports.findViewWithTag<View>("Live & upcoming")
            assertTrue(dates.requestFocusFromTouch())
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            val live = requireNotNull(sports.findFocus())
            assertTrue(live.contentDescription.toString().contains("Mavericks"))
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertNotSame(live, sports.findFocus())
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSame(live, sports.findFocus())
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertTrue(dates.hasFocus())
            press(KeyEvent.KEYCODE_DPAD_UP)
            val watch = sports.findViewWithTag<TextView>("watch")
            assertTrue(watch.hasFocus())
            assertTrue(watch.requestFocusFromTouch())
            capture("android-tv")
            watch.performClick()
            assertEquals(listOf("Mavericks", "Warriors"), current!!.shortNames)
            assertEquals(listOf("108", "104"), current!!.scores)
            measure(1920,1080)
            capture("android-tv-picker")
            measure(780,1688)
            capture("android-phone-picker")
            val picker = descendants(sports).filterIsInstance<SportsChannelPicker>().single()
            assertEquals(780, picker.getChildAt(0).width)
            assertTrue(picker.getChildAt(0).top > 0)
            descendants(picker).single { it.contentDescription == "KFAA-TV" }.performClick()
            assertEquals(channels[1], chosen)
            assertFalse(sports.dismissPicker())
            measure(780,1688)
            capture("android-phone")
            sports.showPicker(current!!, emptyList()) { fail("No channel should be playable") }
            assertTrue(descendants(sports).filterIsInstance<TextView>().any { it.text.startsWith("No matching channels") })
            assertTrue(sports.dismissPicker())
        } finally {
            sports.close()
            art.close()
            activity.pause().stop().destroy()
            loader.shutdown()
            Coil.reset()
        }
    }
}
