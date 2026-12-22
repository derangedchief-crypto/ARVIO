package tv.streamguide.app

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import tv.streamguide.app.TvStyle.dp

/** Bounded, recycled channel choices with the same focus treatment as Sports. */
internal class SportsChannelDialog(
    context: Context,
    eventTitle: String,
    private val channels: List<Channel>,
    private val onWatch: (Channel) -> Unit,
) : Dialog(context) {
    val channelList = ListView(context)

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(16), context.dp(20), context.dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF152531.toInt(), 0xFF0A111A.toInt())).apply {
                cornerRadius = context.dp(12).toFloat()
                setStroke(context.dp(1), 0xFF344B5C.toInt())
            }
        }
        content.addView(TvStyle.text(context, "WATCH EVENT", 10f, TvStyle.accent, true).apply {
            letterSpacing = .14f
        }, LinearLayout.LayoutParams(-1, context.dp(20)))
        content.addView(TvStyle.text(context, eventTitle, 18f, bold = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, context.dp(52)))
        content.addView(TvStyle.text(context,
            "${channels.size} available channels · Select to watch", 12f, TvStyle.muted),
            LinearLayout.LayoutParams(-1, context.dp(28)))
        channelList.apply {
            divider = null
            isVerticalScrollBarEnabled = true
            setPadding(0, context.dp(4), 0, context.dp(4))
            selector = TvStyle.shape(context, TvStyle.playing, 6).apply {
                setStroke(context.dp(1), TvStyle.accent)
            }
            adapter = object : BaseAdapter() {
                override fun getCount() = channels.size
                override fun getItem(position: Int) = channels[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val row = convertView as? LinearLayout ?: LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(context.dp(12), 0, context.dp(12), 0)
                        addView(TvStyle.text(context, "", 14f).apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                        addView(TvStyle.text(context, "", 11f, TvStyle.muted).apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                        layoutParams = android.widget.AbsListView.LayoutParams(-1, context.dp(56))
                    }
                    val channel = channels[position]
                    (row.getChildAt(0) as TextView).text = channel.name
                    (row.getChildAt(1) as TextView).text = channel.group.ifBlank { "Live channel" }
                    row.contentDescription = "Watch ${channel.name}"
                    return row
                }
            }
            setOnItemClickListener { _, _, position, _ ->
                dismiss()
                onWatch(channels[position])
            }
        }
        val availableHeight = context.resources.displayMetrics.heightPixels
        val listHeight = minOf(channels.size * context.dp(56) + context.dp(8),
            (availableHeight - context.dp(204)).coerceAtLeast(context.dp(56)),
            context.dp(336))
        content.addView(channelList, LinearLayout.LayoutParams(-1, listHeight))
        content.addView(TvStyle.button(context, "Back to Sports") { dismiss() }.apply {
            textSize = 12f
        }, LinearLayout.LayoutParams(-1, context.dp(44)))
        setContentView(content)
        window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setDimAmount(.65f)
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(minOf(context.dp(560),
            context.resources.displayMetrics.widthPixels - context.dp(32)), -2)
        channelList.requestFocus()
        channelList.setSelection(0)
    }
}
