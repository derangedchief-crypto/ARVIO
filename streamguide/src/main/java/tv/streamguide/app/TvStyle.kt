package tv.streamguide.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.TextView

object TvStyle {
    val background = Color.rgb(27, 36, 42)
    val rail = Color.rgb(29, 34, 39)
    val cell = Color.rgb(33, 43, 49)
    val playing = Color.rgb(72, 80, 85)
    val muted = Color.rgb(154, 161, 169)
    val accent = Color.rgb(157, 195, 246)
    val white = Color.rgb(240, 242, 244)
    val ink = Color.rgb(20, 23, 27)

    fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
    fun Context.dp(value: Int): Int = dp(value.toFloat())

    fun shape(context: Context, color: Int, radius: Int = 4) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = context.dp(radius).toFloat()
    }

    fun focusBackground(context: Context, normal: Int = Color.TRANSPARENT) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(context, white))
        addState(intArrayOf(android.R.attr.state_pressed), shape(context, white))
        addState(intArrayOf(android.R.attr.state_selected), shape(context, playing))
        addState(intArrayOf(), shape(context, normal))
    }

    fun text(context: Context, label: String, size: Float, color: Int = white, bold: Boolean = false) =
        TextView(context).apply {
            text = label
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun button(context: Context, label: String, action: () -> Unit) = Button(context).apply {
        text = label
        textSize = 14f
        isAllCaps = false
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(context.dp(12), 0, context.dp(12), 0)
        minimumWidth = 0
        minWidth = 0
        minimumHeight = 0
        minHeight = 0
        background = focusBackground(context)
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(ink, ink, white),
        ))
        setOnClickListener { action() }
    }
}
