package tv.streamguide.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.VelocityTracker
import android.widget.OverScroller
import tv.streamguide.app.TvStyle.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class EpgGridView(context: Context) : View(context) {
    var onHighlight: (Channel, Programme?) -> Unit = { _, _ -> }
    var onActivate: (Channel, Programme?) -> Unit = { _, _ -> }
    var onFavorite: (Channel) -> Unit = {}
    var onLongPress: (Channel) -> Unit = { onFavorite(it) }
    var onExitLeft: () -> Unit = {}
    var onExitUp: () -> Unit = {}
    var logos: LogoStore? = null
    var clock: () -> Long = System::currentTimeMillis
    private var channels = emptyList<Channel>()
    private var guide = Guide(emptyList())
    private var favorites = emptySet<String>()
    private var playingId: String? = null
    private var heldChannel: Channel? = null
    private var heldKey: Int? = null
    private var favoriteHandled = false
    private val holdOk = Runnable {
        heldChannel?.let {
            favoriteHandled = true
            onLongPress(it)
        }
    }
    private var firstRow = 0
    private var selectedRow = 0
    private var selectedTime = clock()
    var windowStart = Timeline.floor(clock())
        private set
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
    private val headerHeight get() = context.dp(30).toFloat()
    var mobileLayout = false
    private val narrow get() = mobileLayout || width < context.dp(540)
    private val rowHeight get() = context.dp(if (narrow) { if (width > context.dp(540)) 52 else 64 } else 39).toFloat()
    private val labelWidth get() = if (narrow) width * .34f else minOf(context.dp(200).toFloat(), width * .25f)
    private val windowDuration get() = if (narrow) Timeline.HALF_HOUR else Timeline.WINDOW
    private val programmeWidth get() = (width - labelWidth).coerceAtLeast(1f)
    private val visibleRows get() = ((height - headerHeight) / rowHeight).toInt().coerceAtLeast(1)
    private var touchStartY = 0f
    private var touchStartX = 0f
    private var lastTouchY = 0f
    private var lastTouchX = 0f
    private var rowOffset = 0f
    private var dragAxis = 0
    private var stoppedFling = false
    private var velocity: VelocityTracker? = null
    private val scroller = OverScroller(context)
    private val touchConfig = ViewConfiguration.get(context)
    private var touchChannel: Channel? = null
    private var touchHoldHandled = false
    private val holdTouch = Runnable {
        val channel = touchChannel
        if (channel != null && dragAxis == 0 && !stoppedFling) {
            touchHoldHandled = true
            touchChannel = null
            selectedRow = channels.indexOfFirst { it.id == channel.id }.coerceAtLeast(0)
            selectedTime = if (touchStartX < labelWidth) clock() else
                windowStart + ((touchStartX - labelWidth) / programmeWidth * windowDuration).toLong()
            requestFocus()
            notifyHighlight()
            invalidate()
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onLongPress(channel)
        }
    }
    private var marqueeChannel: String? = null
    private var marqueeStarted = android.os.SystemClock.uptimeMillis()
    private fun resetMarquee() {
        marqueeStarted = android.os.SystemClock.uptimeMillis()
    }
    private fun cancelTouchHold() {
        removeCallbacks(holdTouch)
        touchChannel = null
    }
    private val scrollPosition get() = firstRow * rowHeight + rowOffset
    private val maxScroll get() = (channels.size * rowHeight - (height - headerHeight)).coerceAtLeast(0f)

    private fun scrollToPosition(position: Float) {
        val value = position.coerceIn(0f, maxScroll)
        firstRow = (value / rowHeight).toInt()
        rowOffset = value - firstRow * rowHeight
        invalidate()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollToPosition(scroller.currY.toFloat())
            postInvalidateOnAnimation()
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
        setBackgroundColor(Color.TRANSPARENT)
        contentDescription = "Programme guide. Use arrows to browse and OK to play."
    }

    fun submit(items: List<Channel>, data: Guide, saved: Set<String>, playing: String?) {
        if (touchChannel != null) touchHoldHandled = true
        cancelTouchHold()
        val previous = channels.getOrNull(selectedRow)?.id
        channels = items
        guide = data
        favorites = saved
        playingId = playing
        selectedRow = if (previous == null) 0 else items.indexOfFirst { it.id == previous }.coerceAtLeast(0)
        firstRow = firstRow.coerceAtMost((channels.size - visibleRows).coerceAtLeast(0))
        ensureVisible()
        notifyHighlight()
        invalidate()
    }

    fun refresh() {
        if (selectedTime < clock() && windowStart + windowDuration < clock()) goToNow()
        invalidate()
    }

    fun goToNow() {
        windowStart = Timeline.floor(clock())
        selectedTime = clock()
        notifyHighlight()
        invalidate()
    }

    fun selectChannel(id: String) {
        val index = channels.indexOfFirst { it.id == id }
        if (index >= 0) {
            selectedRow = index
            selectedTime = clock()
            windowStart = Timeline.floor(clock())
            ensureVisible()
            notifyHighlight()
            invalidate()
        }
    }

    private fun cells(channel: Channel) = Timeline.cells(
        guide.schedule(channel, windowStart), windowStart, windowStart + windowDuration,
    )

    private fun activeCell(channel: Channel): GuideCell =
        cells(channel).firstOrNull { selectedTime >= it.start && selectedTime < it.end }
            ?: cells(channel).first()

    private fun notifyHighlight() {
        channels.getOrNull(selectedRow)?.let { channel ->
            if (marqueeChannel != channel.id) {
                marqueeChannel = channel.id
                resetMarquee()
            }
            val programme = activeCell(channel).programme
            contentDescription = "${channel.name}, ${programme?.title ?: "No programme information"}"
            onHighlight(channel, programme)
        }
    }

    private fun ensureVisible() {
        scroller.abortAnimation()
        rowOffset = 0f
        if (selectedRow < firstRow) firstRow = selectedRow
        if (selectedRow >= firstRow + visibleRows) firstRow = selectedRow - visibleRows + 1
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        resetMarquee()
        ensureVisible()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        if (!gainFocus) { cancelHold(); cancelTouchHold() }
        resetMarquee()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus) notifyHighlight()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = clock()
        text(canvas, dateFormat.format(Date(now)), context.dp(16).toFloat(), headerHeight * .68f, 14f, TvStyle.white, labelWidth - context.dp(24))
        canvas.save()
        canvas.clipRect(labelWidth, 0f, width.toFloat(), height.toFloat())
        for (slot in 0..(if (narrow) 2 else 6)) {
            val time = windowStart + slot * Timeline.HALF_HOUR
            val x = xFor(time)
            text(canvas, timeFormat.format(Date(time)), x + context.dp(5), headerHeight * .63f, 12f, TvStyle.muted, programmeWidth / (if (narrow) 2 else 6))
        }
        canvas.restore()
        paint.color = Color.rgb(48, 53, 58)
        canvas.drawRect(0f, headerHeight - 1, width.toFloat(), headerHeight, paint)
        if (channels.isEmpty()) {
            val available = height - headerHeight
            val firstBaseline = headerHeight + minOf(context.dp(36).toFloat(), available * .5f)
            text(canvas, "No channels to show", context.dp(16).toFloat(), firstBaseline, 16f, TvStyle.white, width - context.dp(30).toFloat())
            if (available >= context.dp(66)) {
                text(canvas, "Try refreshing your provider in Settings.", context.dp(16).toFloat(),
                    firstBaseline + context.dp(24), 12f, TvStyle.muted, width - context.dp(30).toFloat())
            }
            return
        }
        canvas.save()
        canvas.clipRect(0f, headerHeight, width.toFloat(), height.toFloat())
        for (index in firstRow until minOf(channels.size, firstRow + visibleRows + 2)) {
            val channel = channels[index]
            val top = headerHeight + (index - firstRow) * rowHeight - rowOffset + context.dp(3)
            if (top >= height) break
            val bottom = top + rowHeight - context.dp(3)
            val isPlaying = channel.id == playingId
            val color = if (isPlaying) TvStyle.accent else TvStyle.white
            if (!narrow) {
            text(canvas, "${index + 1}", context.dp(16).toFloat(), top + rowHeight * .58f, 14f, color, context.dp(34).toFloat())
            val logoBounds = RectF(context.dp(59).toFloat(), top + context.dp(2), context.dp(89).toFloat(), bottom - context.dp(2))
            paint.color = TvStyle.rail
            canvas.drawRoundRect(logoBounds, context.dp(4).toFloat(), context.dp(4).toFloat(), paint)
            val logo = logos?.get(channel.logo) { invalidate() }
            if (logo != null) {
                val scale = minOf((logoBounds.width() - context.dp(8)) / logo.width, (logoBounds.height() - context.dp(8)) / logo.height)
                val w = logo.width * scale
                val h = logo.height * scale
                canvas.drawBitmap(logo, null, RectF(logoBounds.centerX() - w / 2, logoBounds.centerY() - h / 2,
                    logoBounds.centerX() + w / 2, logoBounds.centerY() + h / 2), paint)
            } else {
                val initials = channel.name.split(' ').filter { it.isNotBlank() }.take(3).map { it.first() }.joinToString("").uppercase()
                text(canvas, initials, logoBounds.left + context.dp(8), top + rowHeight * .58f, 13f, color, logoBounds.width() - context.dp(12))
            }
            }
            channelName(canvas, (if (channel.id in favorites) "★ " else "") + channel.name,
                context.dp(if (narrow) 6 else 107).toFloat(), top + rowHeight * .58f,
                if (narrow) 12f else 14f, color, labelWidth - context.dp(if (narrow) 12 else 115),
                index == selectedRow && hasFocus() && isShown && hasWindowFocus())
            canvas.save()
            canvas.clipRect(labelWidth, headerHeight, width.toFloat(), height.toFloat())
            for (cell in cells(channel)) {
                val left = xFor(cell.start) + context.dp(2)
                val right = xFor(cell.end) - context.dp(1)
                if (right <= left) continue
                val focused = index == selectedRow && selectedTime >= cell.start && selectedTime < cell.end
                paint.color = when {
                    focused && hasFocus() -> TvStyle.accent
                    focused || isPlaying -> TvStyle.playing
                    else -> TvStyle.cell
                }
                canvas.drawRect(left, top, right, bottom, paint)
                paint.color = TvStyle.line
                canvas.drawLine(left, bottom, right, bottom, paint)
                val titleColor = if (focused && hasFocus()) TvStyle.ink else if (cell.programme == null) TvStyle.muted else TvStyle.white
                val cellTitle = cell.programme?.title ?: "No information"
                if (narrow) {
                    val textLeft = maxOf(left, labelWidth) + context.dp(8)
                    val textWidth = (minOf(right, width.toFloat()) - textLeft - context.dp(8)).toInt()
                    if (textWidth > 0) {
                        val titlePaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.color = titleColor; textSize = context.dp(13).toFloat()
                        }
                        val layout = android.text.StaticLayout.Builder.obtain(cellTitle, 0, cellTitle.length, titlePaint, textWidth)
                            .setMaxLines(2).setEllipsize(android.text.TextUtils.TruncateAt.END)
                            .setIncludePad(false).build()
                        canvas.save()
                        canvas.translate(textLeft, top + (bottom - top - layout.height) / 2)
                        layout.draw(canvas)
                        canvas.restore()
                    }
                } else text(canvas, cellTitle, left + context.dp(10), top + rowHeight * .58f, 13f,
                    titleColor, right - left - context.dp(18))
            }
            canvas.restore()
        }
        canvas.restore()
        if (now >= windowStart && now < windowStart + windowDuration) {
            paint.color = TvStyle.accent
            paint.strokeWidth = context.dp(1).toFloat()
            val x = xFor(now)
            canvas.drawLine(x, headerHeight, x, height.toFloat(), paint)
            canvas.drawCircle(x, headerHeight, context.dp(2).toFloat(), paint)
        }
        if (channels.size > visibleRows) {
            paint.color = Color.rgb(81, 88, 95)
            val track = height - headerHeight
            val length = (visibleRows.toFloat() / channels.size * track).coerceAtLeast(context.dp(12).toFloat())
            val top = headerHeight + firstRow.toFloat() / channels.size * track
            canvas.drawRect(width - context.dp(2).toFloat(), top, width.toFloat(), (top + length).coerceAtMost(height.toFloat()), paint)
        }
    }

    private fun xFor(time: Long): Float = labelWidth + (time - windowStart).toFloat() / windowDuration * programmeWidth

    private fun channelName(canvas: Canvas, value: String, x: Float, y: Float,
        size: Float, color: Int, max: Float, selected: Boolean) {
        if (max <= 0) return
        paint.textSize = context.dp(size).toFloat()
        paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val overflow = paint.measureText(value) - max
        if (!selected || overflow <= 0) {
            text(canvas, value, x, y, size, color, max)
            return
        }
        val travel = overflow / context.dp(30).toFloat() * 1000
        val elapsed = (android.os.SystemClock.uptimeMillis() - marqueeStarted) % (travel.toLong() + 1800)
        val offset = ((elapsed - 900).coerceAtLeast(0) / travel).coerceAtMost(1f) * overflow
        paint.color = color
        canvas.save()
        canvas.clipRect(x, y + paint.fontMetrics.top, x + max, y + paint.fontMetrics.bottom)
        canvas.drawText(value, x - offset, y, paint)
        canvas.restore()
        postInvalidateDelayed(32)
    }

    private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, max: Float) {
        if (max <= 0) return
        paint.color = color
        paint.textSize = context.dp(size).toFloat()
        paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val count = paint.breakText(value, true, max, null)
        val label = if (count < value.length) value.take((count - 1).coerceAtLeast(0)) + "…" else value
        canvas.drawText(label, x, y, paint)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) cancelHold()
        scroller.abortAnimation()
        if (selectedRow < firstRow || selectedRow >= firstRow + visibleRows) {
            selectedRow = firstRow.coerceAtMost(channels.lastIndex).coerceAtLeast(0)
        }
        val channel = channels.getOrNull(selectedRow)
        if (channel == null) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { onExitLeft(); return true }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { onExitUp(); return true }
            return super.onKeyDown(keyCode, event)
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (selectedRow > 0) selectedRow-- else { onExitUp(); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> selectedRow = (selectedRow + 1).coerceAtMost(channels.lastIndex)
            KeyEvent.KEYCODE_PAGE_UP -> selectedRow = (selectedRow - visibleRows.coerceAtLeast(1)).coerceAtLeast(0)
            KeyEvent.KEYCODE_PAGE_DOWN -> selectedRow = (selectedRow + visibleRows.coerceAtLeast(1)).coerceAtMost(channels.lastIndex)
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                val active = activeCell(channel)
                if (active.start <= clock() && active.end > clock()) {
                    onExitLeft()
                    return true
                }
                if (active.start <= windowStart) {
                    if (windowStart <= Timeline.floor(clock())) { onExitLeft(); return true }
                    windowStart -= windowDuration
                    selectedTime = windowStart + windowDuration - 1
                } else selectedTime = active.start - 1
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val active = activeCell(channel)
                if (active.end >= windowStart + windowDuration) {
                    if (windowStart >= Timeline.floor(clock()) + 7 * 86400000L) return true
                    windowStart += windowDuration
                }
                selectedTime = active.end
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.repeatCount == 0 && heldKey == null) {
                    heldKey = keyCode
                    heldChannel = channel
                    favoriteHandled = false
                    postDelayed(holdOk, ViewConfiguration.getLongPressTimeout().toLong())
                }
                return true
            }
            KeyEvent.KEYCODE_BOOKMARK -> { onFavorite(channel); return true }
            else -> return super.onKeyDown(keyCode, event)
        }
        ensureVisible()
        notifyHighlight()
        invalidate()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            val channel = heldChannel
            val activate = heldKey == keyCode && !favoriteHandled && !event.isCanceled
            cancelHold()
            if (activate && channel != null) onActivate(channel, activeCell(channel).programme)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun cancelHold() {
        removeCallbacks(holdOk)
        heldKey = null
        heldChannel = null
        favoriteHandled = false
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL &&
            event.isFromSource(android.view.InputDevice.SOURCE_CLASS_POINTER)) {
            val vertical = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            val horizontal = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
            if (vertical != 0f || horizontal != 0f) {
                cancelHold()
                cancelTouchHold()
                scroller.abortAnimation()
                scrollToPosition(scrollPosition - vertical * rowHeight)
                if (horizontal != 0f) {
                    windowStart = (windowStart + (horizontal * windowDuration / 3).toLong())
                        .coerceIn(Timeline.floor(clock()), Timeline.floor(clock()) + 7 * 86400000L)
                    selectedTime = windowStart
                }
                requestFocus()
                selectedRow = selectedRow.coerceIn(firstRow, (firstRow + visibleRows - 1)
                    .coerceAtLeast(firstRow)).coerceAtMost(channels.lastIndex).coerceAtLeast(0)
                notifyHighlight()
                invalidate()
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelTouchHold()
                touchHoldHandled = false
                stoppedFling = !scroller.isFinished
                scroller.abortAnimation()
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
                dragAxis = 0
                touchStartY = event.y
                touchStartX = event.x
                lastTouchY = event.y
                lastTouchX = event.x
                val index = firstRow + ((event.y - headerHeight + rowOffset) / rowHeight).toInt()
                if (!stoppedFling && event.y >= headerHeight && index in channels.indices) {
                    touchChannel = channels[index]
                    postDelayed(holdTouch, ViewConfiguration.getLongPressTimeout().toLong())
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                val dx = event.x - touchStartX
                val dy = event.y - touchStartY
                if (dragAxis == 0 && maxOf(abs(dx), abs(dy)) > touchConfig.scaledTouchSlop) {
                    cancelTouchHold()
                    dragAxis = if (abs(dy) >= abs(dx)) 1 else 2
                }
                if (dragAxis == 1) scrollToPosition(scrollPosition + lastTouchY - event.y)
                if (dragAxis == 2) {
                    windowStart = (windowStart + ((lastTouchX - event.x) / programmeWidth * windowDuration).toLong())
                        .coerceIn(Timeline.floor(clock()), Timeline.floor(clock()) + 7 * 86400000L)
                    selectedTime = windowStart
                    invalidate()
                }
                lastTouchY = event.y
                lastTouchX = event.x
                return true
            }
            MotionEvent.ACTION_UP -> {
                cancelTouchHold()
                velocity?.addMovement(event)
                if (dragAxis == 1) {
                    velocity?.computeCurrentVelocity(1000, touchConfig.scaledMaximumFlingVelocity.toFloat())
                    val speed = -(velocity?.yVelocity ?: 0f)
                    if (abs(speed) >= touchConfig.scaledMinimumFlingVelocity) {
                        scroller.fling(0, scrollPosition.toInt(), 0, speed.toInt(), 0, 0, 0, maxScroll.toInt())
                        postInvalidateOnAnimation()
                    }
                } else if (dragAxis == 0 && !stoppedFling && !touchHoldHandled) {
                    val index = firstRow + ((event.y - headerHeight + rowOffset) / rowHeight).toInt()
                    if (event.y >= headerHeight && index in channels.indices) {
                        selectedRow = index
                        selectedTime = if (event.x < labelWidth) clock() else
                            windowStart + ((event.x - labelWidth) / programmeWidth * windowDuration).toLong()
                        requestFocus()
                        notifyHighlight()
                        invalidate()
                        performClick()
                        onActivate(channels[index], activeCell(channels[index]).programme)
                    }
                }
                velocity?.recycle()
                velocity = null
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouchHold()
                touchHoldHandled = true
                velocity?.recycle()
                velocity = null
                dragAxis = 0
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelTouchHold()
                touchHoldHandled = true
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDetachedFromWindow() {
        cancelHold()
        cancelTouchHold()
        scroller.abortAnimation()
        velocity?.recycle()
        velocity = null
        super.onDetachedFromWindow()
    }
}
