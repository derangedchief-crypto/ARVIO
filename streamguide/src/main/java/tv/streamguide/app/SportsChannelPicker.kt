package tv.streamguide.app

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView

internal class SportsChannelPicker(
    private val style: SportsStyle,
    val event: SportsEvent,
    val channels: List<Channel>,
    val choose: (Channel) -> Unit,
    private val dismiss: () -> Unit,
    guide: () -> Unit
) : FrameLayout(style.context) {
    private val sheet = style.row(true)
    private val list = style.row(true)
    private val openGuide = style.button("▦  Open TV Guide", 14, 0x1affffff, click = guide)
    private var startY = 0f
    private var dragging = false
    private var canDrag = false

    init {
        setBackgroundColor(0x76040811)
        setOnClickListener { dismiss() }
        with(style) {
            val edge = if (phone) 0 else px(16)
            val pad = px(if (phone) 19 else 21)
            sheet.apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                isClickable = true
                setPadding(pad, if (phone) px(10) else pad, pad, pad)
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xff1d2a41.toInt(), 0xff141924.toInt(), 0xff0d0f16.toInt())).apply {
                    val radius = px(21).toFloat()
                    cornerRadii = FloatArray(8) { if (phone && it >= 4) 0f else radius }
                    setStroke(1, 0x30ffffff)
                }
            }
            addView(sheet, LayoutParams(if (phone) -1 else px(358), if (phone) -2 else -1,
                if (phone) Gravity.BOTTOM else Gravity.END).apply { setMargins(edge, edge, edge, edge) })
            if (phone) sheet.put(View(context).apply { background = surface(0x50ffffff, 4) }, px(42), px(4))
            val header = row()
            header.put(label("Choose a channel", if (phone) 23 else 21, true).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }, 0, -1, 1f)
            header.put(button("×", 20, 0x20ffffff, click = dismiss).apply {
                contentDescription = "Close"
            }, px(36), px(36))
            sheet.put(header, -1, px(42), gap = if (phone) px(8) else 0)
            val summary = row()
            for (i in 0..1) summary.put(badge(event, i, 40), px(40), px(40), gap = if (i == 1) -px(7) else 0)
            val info = row(true).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
            info.put(label(event.shortNames.take(2).joinToString(" vs "), 15, true))
            val live = row()
            if (event.live) live.put(liveTag())
            val score = if (event.live || event.finished) event.scores.take(2).joinToString(" – ") else event.league
            live.put(label("$score  ·  ${event.whenLabel()}", 12, color = muted), gap = if (event.live) px(6) else 0)
            info.put(live, gap = px(4))
            summary.put(info, 0, -1, 1f, px(11))
            sheet.put(summary, -1, px(54), gap = px(8))
            sheet.put(View(context).apply { setBackgroundColor(0x25ffffff) }, -1, 1, gap = px(12))
            val count = when (channels.size) {
                0 -> "No matching channels. Check the TV Guide."
                1 -> "1 matching channel"
                else -> "${channels.size} matching channels"
            }
            sheet.put(label(count, 13, color = muted).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }, -1, px(40))
            val scrolling = ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
            }
            channels.forEach { channel ->
                val entry = row().apply {
                    isFocusable = true
                    contentDescription = channel.name
                    setPadding(px(12), 0, px(12), 0)
                    background = focus(0x12ffffff, 13)
                    setOnClickListener {
                        dismiss()
                        choose(channel)
                    }
                }
                val initials = label(channel.name.take(4).uppercase(), 12, true)
                val icon = FrameLayout(context).apply {
                    addView(initials, LayoutParams(-1, -1))
                    if (channel.logo.isNotBlank()) {
                        val image = TeamBadgeView(context, channel.logo, px(63)) { initials.visibility = GONE }
                        addView(image, LayoutParams(-1, -1))
                    }
                }
                entry.put(icon, px(52), px(42))
                val details = row(true).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
                details.put(label(channel.name, 16, true).apply { gravity = Gravity.START; maxLines = 2 })
                if (channel.group.isNotBlank() && channel.group != "Ungrouped") {
                    details.put(label(channel.group, 12, color = muted), gap = px(3))
                }
                entry.put(details, 0, -1, 1f, px(12))
                val play = label("▶", 13).apply { background = surface(0x22ffffff, 22) }
                entry.put(play, px(30), px(30), gap = px(5))
                entry.setOnFocusChangeListener { _, focused -> play.background = surface(if (focused) red else 0x22ffffff, 22) }
                list.put(entry, -1, px(if (phone) 72 else 68), gap = if (list.childCount == 0) 0 else px(9))
            }
            sheet.put(scrolling, -1, if (phone) -2 else 0, 1f)
            sheet.put(openGuide, px(173), px(42), gap = px(15))
            if (!phone) sheet.put(label("OK  Watch full screen    ·    Back  Sports", 12, color = muted), -1, gap = px(16))
        }
    }

    fun focusFirst() {
        (list.getChildAt(0) ?: openGuide).requestFocus()
        if (style.phone) sheet.translationY = style.px(70).toFloat()
        else sheet.translationX = style.px(60).toFloat()
        sheet.animate().translationX(0f).translationY(0f).setDuration(180).start()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (!style.phone) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = event.y
                canDrag = startY in sheet.top.toFloat()..(sheet.top + style.px(128)).toFloat()
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (canDrag && event.y - startY > style.px(10)) dragging = true
        }
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> sheet.translationY = (event.y - startY).coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                if (event.actionMasked == MotionEvent.ACTION_UP && event.y - startY > style.px(64)) dismiss()
                else sheet.animate().translationY(0f).setDuration(150).start()
            }
        }
        return true
    }
}
