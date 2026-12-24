package tv.streamguide.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import tv.streamguide.app.TvStyle.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** TV landing page: live backdrop, floating navigation and provider-backed shelves. */
class TvHomeScreen(
    context: Context,
    private val logos: LogoStore,
    brandLogo: android.graphics.drawable.Drawable? = null,
    private val artwork: TvArtwork? = null,
    private val lineupExecutor: java.util.concurrent.Executor = java.util.concurrent.Executor { it.run() },
    private val initialOnNowIds: List<String> = emptyList(),
    private val saveOnNow: (List<String>) -> Unit = {},
) : FrameLayout(context) {
    val backdrop = FrameLayout(context)
    private val lastFrame = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        contentDescription = "Last watched channel"
    }
    fun setLastFrame(bitmap: Bitmap?) {
        if (bitmap == null) lastFrame.setImageDrawable(null) else lastFrame.setImageBitmap(bitmap)
        defaultLogo.visibility = if (bitmap == null) VISIBLE else GONE
        requestLayout()
    }
    var onSports: () -> Unit = {}
    var onGuide: () -> Unit = {}
    var onHub: () -> Unit = {}
    var onSearch: () -> Unit = {}
    var onSettings: () -> Unit = {}
    var onWatch: (Channel) -> Unit = {}
    private val shelves = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val shelfCards = mutableListOf<List<View>>()
    private val title = TvStyle.text(context, "Your live TV starts here", 30f)
    private val channelName = TvStyle.text(context, "LIVE TV", 12f)
    private val description = TvStyle.text(context, "Loading your channels and programme guide…", 14f)
    private val time = TvStyle.text(context, "", 12f)
    private val clock = TvStyle.text(context, "", 12f)
    private val nav = LinearLayout(context)
    private val content = LinearLayout(context)
    private val header = LinearLayout(context)
    private val details = LinearLayout(context)
    private val defaultLogo = ImageView(context).apply {
        setImageResource(R.drawable.xtremfinity_home)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = "ExFinity — Entertainment Without Limits"
    }
    private val hero = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            val narrow = w < context.dp(568)
            val branded = defaultLogo.visibility == VISIBLE
            val logoHeight = if (narrow && branded) (h * .44f).toInt() else h
            defaultLogo.layoutParams = LayoutParams(if (narrow) w else w / 2, logoHeight,
                if (narrow) Gravity.TOP else Gravity.RIGHT or Gravity.CENTER_VERTICAL)
            details.layoutParams = LayoutParams(if (branded && !narrow) w / 2 else w,
                if (branded && narrow) h - logoHeight else h).apply {
                topMargin = if (branded && narrow) logoHeight else 0
            }
            description.layoutParams.width = -1
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
    private lateinit var shelfScroll: ScrollView
    private var channels = emptyList<Channel>()
    private var guide = Guide(emptyList())
    private var favorites = emptySet<String>()
    private var history = emptyList<String>()
    private var selected: Channel? = null
    private var userSelected = false
    private val onNowChannels = OnNowChannels()
    private var onNowItems = emptyList<Channel>()
    @Volatile private var lineupGeneration = 0
    private var selectingLineup = false
    private var selectionMinute = -1L
    private var wasLoadingGuide = false
    private var needsInitialFocus = true
    private var section = "Home"

    init {
        setBackgroundColor(Color.BLACK)
        addView(backdrop, LayoutParams(-1, -1))
        addView(lastFrame, LayoutParams(-1, -1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xED000000.toInt(), 0x99000000.toInt(), 0x22000000))
        }, LayoutParams(-1, -1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.BLACK, 0xED000000.toInt(), Color.TRANSPARENT))
        }, LayoutParams(-1, -1))

        content.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(32), context.dp(18), context.dp(32), 0)
        }
        addView(content, LayoutParams(-1, -1))
        header.gravity = Gravity.CENTER_VERTICAL
        header.addView(ImageView(context).apply {
            setImageDrawable(brandLogo)
            contentDescription = "Extreme Hub"
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = false
            isFocusable = false
        }, LinearLayout.LayoutParams(context.dp(90), context.dp(38)))
        header.addView(Space(context), LinearLayout.LayoutParams(0, 1, 1f))
        nav.gravity = Gravity.CENTER
        nav.background = TvStyle.shape(context, 0x880E1B24.toInt(), 28)
        nav.setPadding(context.dp(4), context.dp(3), context.dp(4), context.dp(3))
        fun tab(label: String, accessibility: String = label, action: () -> Unit) {
            nav.addView(TvStyle.button(context, label, action).apply {
                contentDescription = accessibility
                textSize = 12f
                gravity = Gravity.CENTER
                background = focusShape(24)
                setTextColor(Color.WHITE)
                isSelected = label == "Home"
                isFocusableInTouchMode = true
            }, LinearLayout.LayoutParams(-2, context.dp(36)))
        }
        tab("Hub", "Return to Hub") { onHub() }
        tab("Home") { section = "Home"; renderShelves(); selectTab("Home") }
        tab("TV Guide") { onGuide() }
        tab("Library") { section = "Library"; renderShelves(); selectTab("Library") }
        tab("Sports") { onSports() }
        tab("⌕", "Search channels") { onSearch() }
        tab("⚙", "TV settings") { onSettings() }
        header.addView(HorizontalScrollView(context).apply {
            isFocusable = false
            isHorizontalScrollBarEnabled = false
            addView(nav)
        }, LinearLayout.LayoutParams(-2, -1))
        header.addView(Space(context), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(clock)
        content.addView(header, LinearLayout.LayoutParams(-1, context.dp(46)))

        details.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(4), context.dp(20), 0, context.dp(12))
        }
        details.addView(channelName)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        details.addView(title)
        description.maxLines = 3
        description.gravity = Gravity.TOP
        description.ellipsize = android.text.TextUtils.TruncateAt.END
        details.addView(description, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(4) })
        details.addView(time)
        details.addView(Space(context), LinearLayout.LayoutParams(1, 0, 1f))
        hero.addView(details)
        hero.addView(defaultLogo)
        content.addView(hero, LinearLayout.LayoutParams(-1, 0, 1f))
        shelfScroll = ScrollView(context).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = false
            addView(shelves)
        }
        content.addView(shelfScroll, LinearLayout.LayoutParams(-1, context.dp(228)))
        content.addView(TvStyle.text(context, "Programme images: TMDB / TVmaze", 9f, TvStyle.muted),
            LinearLayout.LayoutParams(-1, context.dp(16)))
        refreshClock()
        renderShelves()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = View.MeasureSpec.getSize(widthMeasureSpec)
        val height = View.MeasureSpec.getSize(heightMeasureSpec)
        val narrow = width < context.dp(600)
        content.setPadding(context.dp(if (narrow) 16 else 32), context.dp(12), context.dp(if (narrow) 16 else 32), 0)
        header.orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        header.layoutParams.height = context.dp(if (narrow) 102 else 46)
        header.getChildAt(1).visibility = if (narrow) GONE else VISIBLE
        header.getChildAt(3).visibility = if (narrow) GONE else VISIBLE
        clock.visibility = if (narrow) GONE else VISIBLE
        header.getChildAt(2).layoutParams = LinearLayout.LayoutParams(if (narrow) -1 else -2, context.dp(if (narrow) 54 else 44))
        for (i in 0 until nav.childCount) nav.getChildAt(i).layoutParams.height = context.dp(if (narrow) 48 else 36)
        description.layoutParams.width = if (narrow) -1 else (width * .52f).toInt()
        description.maxLines = if (narrow) 2 else 3
        details.setPadding(context.dp(4), context.dp(if (narrow) 8 else 20), 0, context.dp(8))
        // Fit Favorites and On Now together when possible, including empty shelves.
        val available = height - header.layoutParams.height - context.dp(28)
        val budget = (available - context.dp(if (narrow) 244 else 166)).coerceAtLeast(context.dp(180))
        val twoRows = shelves.getChildAt(1) is HorizontalScrollView && shelves.getChildAt(3) is HorizontalScrollView
        val rowHeight = if (twoRows && budget >= context.dp(288)) {
            minOf(context.dp(154), budget / 2 - context.dp(26))
        } else context.dp(154)
        var used = 0
        for (index in 1 until shelves.childCount step 2) {
            val shelf = shelves.getChildAt(index)
            if (shelf is HorizontalScrollView) shelf.layoutParams.height = rowHeight
            val next = used + shelves.getChildAt(index - 1).layoutParams.height + shelf.layoutParams.height
            if (next > budget) break
            used = next
        }
        shelfScroll.layoutParams.height = used
        val compact = height < context.dp(440)
        title.textSize = if (compact || narrow) 23f else 30f
        description.textSize = if (compact) 12f else 14f
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun focusShape(radius: Int) = StateListDrawable().apply {
        fun shape(color: Int, border: Boolean = false) = TvStyle.shape(context, color, radius).apply {
            if (border) setStroke(context.dp(2), Color.WHITE)
        }
        addState(intArrayOf(android.R.attr.state_focused), shape(0x665F7280, true))
        addState(intArrayOf(android.R.attr.state_pressed), shape(0x665F7280, true))
        addState(intArrayOf(android.R.attr.state_selected), shape(0x665F7280))
        addState(intArrayOf(), shape(Color.TRANSPARENT))
    }

    private fun selectTab(label: String) {
        for (i in 0 until nav.childCount) {
            (nav.getChildAt(i) as? Button)?.let { it.isSelected = it.text == label }
        }
    }

    fun submit(items: List<Channel>, listings: Guide, saved: Set<String>, recent: List<String>, loadingGuide: Boolean = false) {
        val now = System.currentTimeMillis()
        val needsSelection = channels !== items || guide !== listings ||
            selectionMinute != now / 60_000 || wasLoadingGuide != loadingGuide
        if (items !== channels) {
            val ids = onNowItems.map { it.id }.ifEmpty { initialOnNowIds }
            val wanted = ids.toHashSet()
            val available = if (wanted.isEmpty()) emptyMap() else items.filter { it.id in wanted }.associateBy { it.id }
            onNowItems = ids.mapNotNull { available[it] }
        }
        channels = items
        guide = listings
        favorites = saved.toSet()
        history = recent.toList()
        if (needsSelection) {
            selectionMinute = now / 60_000
            wasLoadingGuide = loadingGuide
            val generation = ++lineupGeneration
            selectingLineup = items.isNotEmpty()
            lineupExecutor.execute {
                if (generation != lineupGeneration) return@execute
                val selectedItems = onNowChannels.select(items, listings, now, loadingGuide)
                val apply = Runnable {
                    if (generation == lineupGeneration) {
                        selectingLineup = false
                        if (selectedItems.isNotEmpty() || listings.count > 0 || items.isEmpty()) onNowItems = selectedItems
                        if (selectedItems.isNotEmpty()) saveOnNow(selectedItems.map { it.id })
                        renderShelves()
                        if (!userSelected) onNowItems.firstOrNull()?.let(::highlight)
                    }
                }
                if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) apply.run()
                else post(apply)
            }
        }
        renderShelves()
        (selected?.let { old -> channels.firstOrNull { it.id == old.id && guide.now(it, System.currentTimeMillis()) != null } } ?: onNow().firstOrNull()
            ?: channels.firstOrNull())?.let(::highlight)
    }

    fun focusNavigation() { nav.getChildAt(1).requestFocus() }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (needsInitialFocus && isShown && right > left && bottom > top) {
            needsInitialFocus = !nav.getChildAt(1).requestFocus()
        }
    }

    fun refreshClock() {
        clock.text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
        selected?.let(::highlight)
    }

    private fun highlight(channel: Channel) {
        selected = channel
        val programme = guide.now(channel, System.currentTimeMillis())
        channelName.text = "Watch on  ${channel.name}"
        title.text = programme?.title ?: channel.name
        description.text = programme?.description?.takeIf { it.isNotBlank() }
            ?: "Watch ${channel.name} live. Browse TV Guide for the full schedule."
        time.text = programme?.let {
            "Started at ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it.start))}"
        } ?: "Live now"
    }

    private fun renderShelves() {
        val focusedTag = shelves.findFocus()?.tag
        shelfCards.clear()
        shelves.removeAllViews()
        when (section) {
            "Library" -> {
                shelf("Favorites", channels.filter { it.id in favorites })
                shelf("History", history.mapNotNull { id -> channels.firstOrNull { it.id == id } })
            }
            "Sports" -> shelf("Live sports channels", channels.filter {
                it.group.contains("sport", true) || it.name.contains("sport", true) ||
                    it.name.contains("ESPN", true) || it.name.contains("TSN", true)
            })
            else -> {
                val recent = history.mapNotNull { id -> channels.firstOrNull { it.id == id } }
                shelf("Favorites", channels.filter { it.id in favorites })
                shelf("On Now", onNow())
                if (recent.isNotEmpty()) shelf("Recently watched", recent)
            }
        }
        connectShelfNavigation(shelfCards) { nav.getChildAt(if (section == "Library") 3 else 1) }
        if (focusedTag != null) shelves.findViewWithTag<View>(focusedTag)?.requestFocus()
    }

    private fun onNow(): List<Channel> =
        onNowItems

    private fun shelf(label: String, items: List<Channel>) {
        shelves.addView(TvStyle.text(context, label, 14f), LinearLayout.LayoutParams(-1, context.dp(26)))
        if (items.isEmpty()) {
            shelves.addView(TvStyle.text(context,
                if (channels.isEmpty() || (label == "On Now" && selectingLineup)) "Loading channels…" else "No channels here yet.", 13f, TvStyle.muted),
                LinearLayout.LayoutParams(-1, context.dp(70)))
            return
        }
        val row = LinearLayout(context)
        val cards = mutableListOf<View>()
        items.take(40).forEach { channel ->
            val programme = guide.now(channel, System.currentTimeMillis())
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
                background = focusShape(5)
                isFocusable = true
                isClickable = true
                contentDescription = "${channel.name}, ${programme?.title ?: "Live now"}"
                tag = "$label:${channel.id}"
                setOnFocusChangeListener { _, focused -> if (focused) { userSelected = true; highlight(channel) } }
                setOnClickListener { userSelected = true; highlight(channel); onWatch(channel) }
            }
            val image = if (artwork != null) TvArtView(context, artwork).apply {
                fallback = channel.logo
                image = {
                    artwork.programme(programme, channel) {
                        invalidate()
                        if (!userSelected && selected == null) {
                            highlight(channel)
                        }
                    }.let { it.backdrop.ifBlank { it.poster } }
                }
                setBackgroundColor(0xFF111820.toInt())
            } else object : View(context) {
                private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(canvas: android.graphics.Canvas) {
                    super.onDraw(canvas)
                    val bitmap = logos.get(channel.logo) { invalidate() }
                    if (bitmap != null) {
                        val scale = minOf(width * .65f / bitmap.width, height * .8f / bitmap.height)
                        val w = bitmap.width * scale
                        val h = bitmap.height * scale
                        canvas.drawBitmap(bitmap, null, android.graphics.RectF((width-w)/2, (height-h)/2, (width+w)/2, (height+h)/2), paint)
                    } else {
                        paint.color = Color.WHITE
                        paint.textSize = context.dp(16).toFloat()
                        paint.textAlign = android.graphics.Paint.Align.CENTER
                        canvas.drawText(channel.name.take(20), width / 2f, height / 2f + context.dp(5), paint)
                    }
                }
            }.apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.rgb(39, 56, 65), Color.rgb(25, 29, 33)))
            }
            card.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
            card.addView(TvStyle.text(context, programme?.title ?: channel.name, 13f).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            card.addView(TvStyle.text(context, channel.name, 11f, TvStyle.muted).apply { maxLines = 1 })
            row.addView(card, LinearLayout.LayoutParams(context.dp(190), -1).apply {
                rightMargin = context.dp(8)
                bottomMargin = context.dp(4)
            })
            cards.add(card)
        }
        shelfCards.add(cards)
        shelves.addView(HorizontalScrollView(context).apply {
            isFocusable = false
            isHorizontalScrollBarEnabled = false
            addView(row, FrameLayout.LayoutParams(-2, -1))
        }, LinearLayout.LayoutParams(-1, context.dp(154)))
    }
}
