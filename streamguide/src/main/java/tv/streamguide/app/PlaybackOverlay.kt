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
    val guideButton = TvStyle.button(context, "TV Guide") { onGuide() }
    private val pauseButton = TvStyle.button(context, "Pause") { onPause() }
    private val favoriteButton = TvStyle.button(context, "Favorite") { onFavorite() }
    private val settingsButton = TvStyle.button(context, "Settings") { onSettings() }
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
            isFocusable = false
            isHorizontalScrollBarEnabled = false
            addView(actions)
        }, LayoutParams(-1, context.dp(48)))
        addView(message, LayoutParams(-1, context.dp(24)).apply { topMargin = context.dp(8) })
        setRecent(emptyList())
        icon(guideButton, "guide")
        icon(pauseButton, "pause")
        icon(favoriteButton, "favorite")
        icon(settingsButton, "settings")
    }

    fun setRecent(channels: List<Channel>) {
        actions.removeAllViews()
        listOf(guideButton, pauseButton, favoriteButton, settingsButton).forEach { addAction(it) }
        if (channels.isNotEmpty()) {
            actions.addView(android.view.View(context).apply { setBackgroundColor(TvStyle.line) },
                LayoutParams(context.dp(1), context.dp(24)).apply {
                    gravity = Gravity.CENTER_VERTICAL; marginStart = context.dp(4); marginEnd = context.dp(12)
                })
            actions.addView(TvStyle.text(context, "RECENT", 10f, TvStyle.muted).apply {
                letterSpacing = .1f
            }, LayoutParams(-2, -1).apply { marginEnd = context.dp(12) })
        }
        channels.take(8).forEach { item ->
            addAction(TvStyle.button(context, item.name) { onChannel(item) }, recent = true)
        }
        connectShelfNavigation(listOf((0 until actions.childCount).map(actions::getChildAt).filterIsInstance<Button>())) { null }
    }

    private fun addAction(button: Button, recent: Boolean = false) {
        button.gravity = Gravity.CENTER
        button.maxLines = 1
        button.textSize = 13f
        button.ellipsize = android.text.TextUtils.TruncateAt.END
        button.contentDescription = button.text
        button.setPadding(context.dp(16), 0, context.dp(16), 0)
        button.compoundDrawablePadding = context.dp(8)
        button.background = android.graphics.drawable.StateListDrawable().apply {
            fun shape(focused: Boolean) = TvStyle.shape(context,
                if (focused) 0xFF243E50.toInt() else if (recent) 0x66111D27 else 0xCC13212D.toInt(), 24).apply {
                setStroke(context.dp(1), if (focused) TvStyle.accent else 0x553D5260)
            }
            addState(intArrayOf(android.R.attr.state_focused), shape(true))
            addState(intArrayOf(android.R.attr.state_pressed), shape(true))
            addState(intArrayOf(), shape(false))
        }
        button.setTextColor(TvStyle.white)
        actions.addView(button, LayoutParams(if (recent) context.dp(164) else -2, -1).apply { marginEnd = context.dp(8) })
    }

    private fun icon(button: Button, name: String) {
        button.setCompoundDrawables(PlaybackControlIcon(name).apply {
            setBounds(0, 0, context.dp(18), context.dp(18))
        }, null, null, null)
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
        pauseButton.text = if (playing) "Pause" else "Play"
        pauseButton.contentDescription = pauseButton.text
        icon(pauseButton, if (playing) "pause" else "play")
        favoriteButton.text = if (saved) "Saved" else "Favorite"
        favoriteButton.contentDescription = favoriteButton.text
        icon(favoriteButton, if (saved) "saved" else "favorite")
        message.text = state
    }
}
