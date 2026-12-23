package tv.streamguide.app

import android.content.Context
import android.widget.ImageView
import coil.load
import coil.size.Scale
import tv.streamguide.app.TvStyle.dp

/** Each league response can replace the entire shelf while a badge is in flight.
 * Bind to the current ImageView so Coil cancels detached targets and redraws on delivery. */
internal class TeamBadgeView(context: Context, private val url: String, private val pixels: Int = context.dp(54),
                             private val loaded: () -> Unit = {}) : ImageView(context) {
    private val retry = Runnable { if (isAttachedToWindow) requestBadge(false) }

    init {
        scaleType = ScaleType.FIT_CENTER
        if (url.isNotBlank()) requestBadge(true)
    }

    private fun requestBadge(canRetry: Boolean) {
        load(url) {
            size(pixels)
            scale(Scale.FIT)
            allowRgb565(false)
            bitmapConfig(android.graphics.Bitmap.Config.ARGB_8888)
            listener(onSuccess = { _, _ -> loaded() }, onError = { _, _ ->
                if (canRetry && isAttachedToWindow) postDelayed(retry, 1000)
            })
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(retry)
        super.onDetachedFromWindow()
    }
}
