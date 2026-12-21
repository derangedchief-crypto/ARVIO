package tv.streamguide.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*
import tv.streamguide.app.TvStyle.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlaybackOverlay(context: Context) : LinearLayout(context) {
    var onGuide: () -> Unit = {}
    var onPause: () -> Unit = {}
    var onFavorite: () -> Unit = {}
    var onSettings: () -> Unit = {}
    var onChannel: (Channel) -> Unit = {}
    private val title = TvStyle.text(context, "", 25f)
    private val subtitle = TvStyle.text(context, "", 14f, TvStyle.muted)
    private val channel = TvStyle.text(context, "", 15f, TvStyle.accent)
    private val actions = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progressTintList = android.content.res.ColorStateList.valueOf(TvStyle.accent)
    }
    val guideButton = TvStyle.button(context, "▦\nTV guide") { onGuide() }
    private val pauseButton = TvStyle.button(context, "Ⅱ\nPause") { onPause() }
    private val favoriteButton = TvStyle.button(context, "☆\nFavorite") { onFavorite() }
    private val settingsButton = TvStyle.button(context, "⚙\nSettings") { onSettings() }
    private val message = TvStyle.text(context, "", 12f, TvStyle.muted)

    init {
        orientation = VERTICAL
        setPadding(context.dp(46), context.dp(58), context.dp(46), context.dp(20))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.TRANSPARENT, Color.argb(215, 12, 16, 19), Color.argb(250, 12, 16, 19)))
        addView(channel, LayoutParams(-1, context.dp(24)))
        addView(title, LayoutParams(-1, context.dp(38)))
        addView(subtitle, LayoutParams(-1, context.dp(26)))
        addView(progress, LayoutParams(-1, context.dp(3)).apply { topMargin = context.dp(14); bottomMargin = context.dp(16) })
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(actions)
        }, LayoutParams(-1, context.dp(76)))
        addView(message, LayoutParams(-1, context.dp(24)).apply { topMargin = context.dp(8) })
        setRecent(emptyList())
    }

    fun setRecent(channels: List<Channel>) {
        actions.removeAllViews()
        listOf(guideButton, pauseButton, favoriteButton, settingsButton).forEach { addAction(it) }
        channels.take(8).forEach { item ->
            addAction(TvStyle.button(context, item.name) { onChannel(item) })
        }
    }

    private fun addAction(button: Button) {
        button.gravity = Gravity.CENTER
        button.maxLines = 2
        button.background = TvStyle.focusBackground(context, TvStyle.cell)
        actions.addView(button, LayoutParams(context.dp(110), -1).apply { marginEnd = context.dp(8) })
    }

    fun update(item: Channel, programme: Programme?, saved: Boolean, playing: Boolean, state: String) {
        channel.text = item.name
        title.text = programme?.title ?: item.name
        subtitle.text = programme?.let {
            val format = SimpleDateFormat("HH:mm", Locale.getDefault())
            "${format.format(Date(it.start))} – ${format.format(Date(it.end))}   •   ${(it.end - it.start) / 60000} min"
        } ?: item.group
        progress.progress = programme?.let {
            ((System.currentTimeMillis() - it.start).toDouble() / (it.end - it.start) * 1000).toInt().coerceIn(0, 1000)
        } ?: 0
        pauseButton.text = if (playing) "Ⅱ\nPause" else "▶\nPlay"
        favoriteButton.text = if (saved) "★\nSaved" else "☆\nFavorite"
        message.text = state
    }
}
