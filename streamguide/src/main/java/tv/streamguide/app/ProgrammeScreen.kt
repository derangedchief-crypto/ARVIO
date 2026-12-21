package tv.streamguide.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import tv.streamguide.app.TvStyle.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProgrammeScreen(
    context: Context,
    channel: Channel,
    programme: Programme,
    artwork: TvArtwork,
    onWatch: () -> Unit,
    onSchedule: () -> Unit,
    onClose: () -> Unit,
) : FrameLayout(context) {
    init {
        setBackgroundColor(Color.BLACK)
        addView(TvArtView(context, artwork).apply {
            image = { artwork.programme(programme, channel) { invalidate() }.backdrop }
        }, LayoutParams(-1, -1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xF9000000.toInt(), 0xDA000000.toInt(), 0x44000000))
        }, LayoutParams(-1, -1))
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(20), context.dp(24), context.dp(20), context.dp(24))
        }
        addView(android.widget.ScrollView(context).apply { isFillViewport = true; addView(content) }, LayoutParams(-1, -1))
        content.addView(TvStyle.button(context, "‹  Back", onClose), LinearLayout.LayoutParams(context.dp(120), context.dp(48)))
        content.addView(TvStyle.text(context, programme.title, 32f).apply { maxLines = 2 },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(16); bottomMargin = context.dp(16) })
        val format = SimpleDateFormat("EEE, MMM d  •  h:mm a", Locale.getDefault())
        content.addView(TvStyle.text(context, "${format.format(Date(programme.start))}  •  ${channel.name}", 14f))
        content.addView(TvStyle.text(context, programme.category, 13f, TvStyle.accent))
        content.addView(TvStyle.text(context, programme.description.ifBlank { "No programme description available." }, 16f).apply {
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(20); bottomMargin = context.dp(20) })
        val buttons = LinearLayout(context)
        val watch = TvStyle.button(context, "Watch channel", onWatch)
        buttons.addView(watch, LinearLayout.LayoutParams(0, context.dp(52), 1f))
        buttons.addView(TvStyle.button(context, "Other times", onSchedule),
            LinearLayout.LayoutParams(0, context.dp(52), 1f))
        content.addView(buttons)
        watch.requestFocus()
    }
}
