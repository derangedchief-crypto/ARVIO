package tv.streamguide.app

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.widget.LinearLayout
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.SuccessResult
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TeamBadgeViewTest {
    @Test fun lateLogosReachReplacementCardsWithoutNavigation() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val context = activity.get()
        val row = LinearLayout(context)
        context.setContentView(row)
        val ready = CompletableDeferred<Unit>()
        val attempts = mutableMapOf<String, Int>()
        val loader = ImageLoader.Builder(context).components {
            add(Interceptor { chain ->
                val team = chain.request.data.toString()
                attempts[team] = attempts.getOrDefault(team, 0) + 1
                ready.await()
                if (team == "away" && attempts[team] == 1) throw java.io.IOException("Transient failure")
                SuccessResult(ColorDrawable(if (team == "home") Color.BLUE else Color.RED), chain.request, DataSource.NETWORK)
            })
        }.build()
        Coil.setImageLoader(loader)
        val main = shadowOf(Looper.getMainLooper())
        try {
            row.addView(TeamBadgeView(context, "home"))
            main.idle()
            assertEquals(1, attempts["home"])
            row.removeAllViews()
            val home = TeamBadgeView(context, "home")
            val away = TeamBadgeView(context, "away")
            row.addView(home)
            row.addView(away)
            main.idle()
            ready.complete(Unit)
            main.idleFor(Duration.ofSeconds(2))
            assertEquals(Color.BLUE, (home.drawable as ColorDrawable).color)
            assertEquals(Color.RED, (away.drawable as ColorDrawable).color)
            assertEquals(2, attempts["away"])
        } finally {
            activity.pause().stop().destroy()
            loader.shutdown()
            Coil.reset()
        }
    }
}
