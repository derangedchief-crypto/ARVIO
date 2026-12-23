package tv.streamguide.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

internal fun LinearLayout.put(child: View, width: Int = -2, height: Int = -2, weight: Float = 0f, gap: Int = 0) {
    addView(child, LinearLayout.LayoutParams(width, height, weight).apply {
        if (orientation == LinearLayout.HORIZONTAL) marginStart = gap else topMargin = gap
    })
}

internal val SportsEvent.localStart get() = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault())

internal fun SportsEvent.whenLabel(): String {
    if (live || finished) return status.ifBlank { if (live) "Live" else "Final" }
    val start = localStart
    val pattern = if (start.toLocalDate() == LocalDate.now()) "h:mm a" else "MMM d · h:mm a"
    return start.format(DateTimeFormatter.ofPattern(pattern))
}

internal class SportsStyle(val context: Context, val phone: Boolean, private val unit: Float) {
    val muted = 0xffc0c6d3.toInt()
    val red = 0xffe20c22.toInt()
    fun px(value: Int) = (value * unit).roundToInt()
    fun row(vertical: Boolean = false) = LinearLayout(context).apply {
        orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }
    fun label(value: String, size: Int, bold: Boolean = false, color: Int = Color.WHITE) =
        TvStyle.text(context, value, size.toFloat(), color, bold).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

    fun surface(fill: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        cornerRadius = px(radius).toFloat()
        setColor(fill)
        if (stroke != 0) setStroke(px(2).coerceAtLeast(2), stroke)
    }

    fun focus(fill: Int, radius: Int, selected: Int = 0x40374255, highlight: Int = 0xff28354a.toInt()) =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), surface(highlight, radius, Color.WHITE))
            addState(intArrayOf(android.R.attr.state_pressed), surface(highlight, radius))
            addState(intArrayOf(android.R.attr.state_selected), surface(selected, radius))
            addState(intArrayOf(), surface(fill, radius))
        }

    fun button(title: String, size: Int = 14, fill: Int = Color.TRANSPARENT, primary: Boolean = false,
               click: () -> Unit) = label(title, size, true).apply {
        isFocusable = true
        setOnClickListener { click() }
        background = focus(if (primary) Color.WHITE else fill, 32, highlight = if (primary) red else 0xff313b50.toInt())
        if (primary) {
            setTextColor(Color.BLACK)
            setOnFocusChangeListener { _, focused -> setTextColor(if (focused) Color.WHITE else Color.BLACK) }
        }
        setPadding(px(9), 0, px(9), 0)
    }

    fun liveTag() = label("●  LIVE", 10, true).apply {
        background = surface(red, 5)
        setPadding(px(7), px(3), px(7), px(3))
    }

    fun badge(event: SportsEvent, index: Int, size: Int): View {
        val url = event.badges.getOrNull(index).orEmpty()
        val name = event.teams.getOrNull(index).orEmpty()
        if (url.isBlank()) return label(name.take(2).uppercase(), 11, true).apply {
            background = surface(0x35ffffff, size)
        }
        return TeamBadgeView(context, url, px(size)).apply { contentDescription = name }
    }
}
