package tv.streamguide.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.KeyEvent
import android.widget.*
import tv.streamguide.app.TvStyle.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GuideScreen(
    context: Context,
    private val mobileControls: Boolean = context.packageManager.hasSystemFeature("android.hardware.touchscreen") &&
        !context.packageManager.hasSystemFeature("android.software.leanback") &&
        !context.packageManager.hasSystemFeature("android.hardware.type.television") &&
        context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK !=
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION,
    brandLogo: android.graphics.drawable.Drawable? = null,
) : LinearLayout(context) {
    private val railButtons = mutableListOf<Triple<Button, String, String>>()
    private var railExpanded = false
    var onHome: () -> Unit = {}
    var onSources: () -> Unit = {}
    var onSearch: () -> Unit = {}
    var onGroup: (String?) -> Unit = {}
    var onFavorites: () -> Unit = {}
    var onHistory: () -> Unit = {}
    var onFullscreen: () -> Unit = {}
    val previewSlot = FrameLayout(context)
    val grid = EpgGridView(context)
    val status = TvStyle.text(context, XtreamProvider.HOST, 11f, TvStyle.muted)
    private val groups = LinearLayout(context).apply { orientation = VERTICAL }
    private val main = LinearLayout(context).apply { orientation = VERTICAL }
    private lateinit var rail: LinearLayout
    private lateinit var sidebar: LinearLayout
    private val top = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val title = TvStyle.text(context, "Your TV, in one place.", 23f)
    private val programmeTime = TvStyle.text(context, "", 13f, TvStyle.muted)
    private val description = TvStyle.text(context, "Choose a channel from your provider guide.", 13f, TvStyle.muted)
    private val channelLabel = TvStyle.text(context, "", 11f, TvStyle.accent)
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progressTintList = android.content.res.ColorStateList.valueOf(TvStyle.accent)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(TvStyle.playing)
    }
    private val groupButtons = mutableMapOf<String, Button>()
    private var activeGroup = "all"
    private val previewHint = TvStyle.text(context, "Select a channel to watch", 14f, TvStyle.muted).apply { gravity = Gravity.CENTER }
    private val filterLabel = TvStyle.text(context, "All channels", 15f, TvStyle.white)
    private val countLabel = TvStyle.text(context, "0 channels", 11f, TvStyle.muted)
    private val topParams = LayoutParams(-1, context.dp(186))
    private val frameParams = LayoutParams(context.dp(320), -1)

    init {
        orientation = HORIZONTAL
        setBackgroundColor(TvStyle.background)
        rail = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(TvStyle.rail)
            setPadding(context.dp(5), context.dp(16), context.dp(5), context.dp(12))
        }
        addView(rail, LayoutParams(context.dp(52), -1))
        rail.addView(ImageView(context).apply {
            setImageDrawable(brandLogo?.constantState?.newDrawable() ?: brandLogo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Extreme Hub"
        }, LayoutParams(-1, context.dp(44)))
        rail.addView(Space(context), LayoutParams(1, 0, 1f))
        fun railButton(symbol: String, name: String, action: () -> Unit): Button {
            val button = TvStyle.button(context, symbol, action).apply {
                contentDescription = name
                isFocusable = true
                isFocusableInTouchMode = true
                textSize = 23f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 0)
            }
            val label = when (name) {
                "Search channels" -> "Search"
                "TV guide" -> "TV"
                "Settings and sources" -> "Settings"
                else -> name.substringBefore(" —")
            }
            railButtons += Triple(button, symbol, label)
            button.setOnFocusChangeListener { _, focused -> if (focused) expandRail(true) }
            rail.addView(button, LayoutParams(-1, context.dp(46)).apply { bottomMargin = context.dp(5) })
            return button
        }
        railButton("⌂", "Home — return to Hub") { onHome() }
        railButton("⌕", "Search channels") { onSearch() }
        railButton("▣", "TV guide") { grid.requestFocus(); grid.goToNow() }.isSelected = true
        railButton("☆", "Favorites") { onFavorites() }
        railButton("◷", "History") { onHistory() }
        rail.addView(Space(context), LayoutParams(1, 0, 1f))
        railButton("⚙", "Settings and sources") { onSources() }

        sidebar = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.dp(12), context.dp(22), context.dp(12), context.dp(14))
        }
        addView(sidebar, LayoutParams(context.dp(180), -1))
        sidebar.addView(TvStyle.text(context, "YOUR PLAYLIST", 10f, TvStyle.muted).apply {
            letterSpacing = .08f
            setPadding(context.dp(8), 0, 0, 0)
        }, LayoutParams(-1, context.dp(32)))
        sidebar.addView(ScrollView(context).apply {
            isFillViewport = true
            addView(groups)
        }, LayoutParams(-1, 0, 1f))

        main.setPadding(0, context.dp(12), 0, 0)
        addView(main, LayoutParams(0, -1, 1f))
        if (mobileControls) {
            val touchBar = LinearLayout(context).apply { orientation = HORIZONTAL }
            touchBar.addView(TvStyle.button(context, "☰ Menu") {
                if (sidebar.visibility == View.VISIBLE) closePanels()
                else {
                    rail.visibility = View.VISIBLE
                    showGroups()
                }
            }.apply { contentDescription = "Open or close navigation menu" }, LayoutParams(context.dp(116), -1))
            main.addView(touchBar, LayoutParams(-1, context.dp(48)))
        }
        previewSlot.background = TvStyle.shape(context, Color.BLACK, 5)
        previewSlot.addView(previewHint, FrameLayout.LayoutParams(-1, -1))
        previewSlot.isFocusable = true
        previewSlot.background = TvStyle.focusBackground(context, Color.BLACK)
        previewSlot.contentDescription = "Video preview. Press OK for full screen."
        previewSlot.setOnClickListener { onFullscreen() }
        previewSlot.clipToOutline = true
        frameParams.leftMargin = context.dp(16)
        top.addView(previewSlot, frameParams)
        val details = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.dp(22), context.dp(4), context.dp(24), 0)
        }
        top.addView(details, LayoutParams(0, -1, 1f))
        title.maxLines = 2
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        details.addView(title, LayoutParams(-1, -2))
        details.addView(programmeTime, LayoutParams(-1, context.dp(28)))
        progress.visibility = View.GONE
        details.addView(progress, LayoutParams(-1, context.dp(3)))
        description.maxLines = 4
        description.ellipsize = android.text.TextUtils.TruncateAt.END
        details.addView(description, LayoutParams(-1, 0, 1f))
        details.addView(channelLabel, LayoutParams(-1, context.dp(24)))
        main.addView(top, topParams)
        val section = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        section.addView(filterLabel, LayoutParams(0, -1, 1f))
        section.addView(countLabel)
        section.visibility = View.GONE
        main.addView(section, LayoutParams(-1, context.dp(40)))
        main.addView(grid, LayoutParams(-1, 0, 1f).apply { topMargin = context.dp(12) })
        status.visibility = View.GONE
        main.addView(status, LayoutParams(-1, context.dp(26)))
        rail.visibility = View.VISIBLE
        sidebar.visibility = View.GONE
        grid.onExitLeft = { showGroups() }
        grid.setOnFocusChangeListener { _, focused ->
            if (focused) {
                expandRail(false)
                sidebar.visibility = View.GONE
            }
        }
        grid.onExitUp = { previewSlot.requestFocus() }
        setGroups(emptyList())
        expandRail(false)
        refreshClock()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = View.MeasureSpec.getSize(widthMeasureSpec)
        val h = View.MeasureSpec.getSize(heightMeasureSpec)
        val compact = w < context.dp(800)
        val previewWidth = (w / 3).coerceAtMost(context.dp(320))
        frameParams.width = previewWidth
        val previewHeight = (previewWidth * 9 / 16).coerceAtMost((h * .36f).toInt())
        if (topParams.height != previewHeight) {
            topParams.height = previewHeight
            top.layoutParams = topParams
        }
        title.textSize = if (compact) 18f else 20f
        title.maxLines = 1
        description.textSize = 14f
        description.maxLines = 6
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setGroups(names: List<String>) {
        groups.removeAllViews()
        groupButtons.clear()
        fun item(key: String, label: String, callback: () -> Unit) {
            val view = TvStyle.button(context, label) { callback() }.apply {
                isFocusableInTouchMode = true
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            groupButtons[key] = view
            groups.addView(view, LayoutParams(-1, context.dp(39)).apply { bottomMargin = context.dp(2) })
        }
        item("all", "All channels") { onGroup(null) }
        item("favorites", "Favorites") { onFavorites() }
        item("history", "History") { onHistory() }
        groups.addView(Space(context), LayoutParams(1, context.dp(14)))
        names.forEach { name -> item("group:$name", name) { onGroup(name) } }
        groupButtons[activeGroup]?.isSelected = true
    }

    fun setFilter(key: String, label: String, count: Int) {
        activeGroup = key
        filterLabel.text = label
        countLabel.text = "$count channels"
        groupButtons.forEach { (id, view) -> view.isSelected = id == key }
    }

    fun showProgramme(channel: Channel, programme: Programme?, saved: Boolean, now: Long = System.currentTimeMillis()) {
        title.text = programme?.title ?: channel.name
        programmeTime.text = programme?.let {
            val format = SimpleDateFormat("HH:mm", Locale.getDefault())
            "${format.format(Date(it.start))} – ${format.format(Date(it.end))}   •   ${(it.end - it.start) / 60000} min"
        } ?: "No programme information"
        progress.progress = programme?.let {
            ((now - it.start).toDouble() / (it.end - it.start) * 1000).toInt().coerceIn(0, 1000)
        } ?: 0
        description.text = programme?.description?.ifBlank { "No programme description available." }
            ?: "No guide information supplied by your provider. Try Refresh in Settings."
        channelLabel.text = (if (saved) "★  " else "") + channel.name + "  •  " + channel.group
    }

    fun setPreviewActive(active: Boolean) { previewHint.visibility = if (active) View.GONE else View.VISIBLE }

    fun closePanels() {
        expandRail(false)
        sidebar.visibility = View.GONE
        grid.requestFocus()
    }

    fun showGroups() {
        expandRail(false)
        sidebar.visibility = View.VISIBLE
        (groupButtons[activeGroup] ?: groupButtons["all"])?.requestFocus()
    }

    fun backFromPanels(): Boolean {
        if (railExpanded) {
            expandRail(false)
            showGroups()
            return true
        }
        if (sidebar.visibility == View.VISIBLE) {
            closePanels()
            return true
        }
        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && rail.hasFocus() &&
            event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) {
            val index = railButtons.indexOfFirst { it.first.hasFocus() }
            val next = (index + if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1)
                .coerceIn(0, railButtons.lastIndex)
            railButtons[next].first.requestFocus()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && rail.hasFocus() &&
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            showGroups()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && sidebar.hasFocus()) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    rail.visibility = View.VISIBLE
                    rail.requestFocus()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { closePanels(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun expandRail(expanded: Boolean) {
        railExpanded = expanded
        rail.layoutParams = rail.layoutParams.apply { width = context.dp(if (expanded) 160 else 52) }
        railButtons.forEach { (button, icon, label) ->
            button.text = if (expanded) "$icon   $label" else icon
            button.textSize = if (expanded) 18f else 23f
            button.gravity = if (expanded) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER
            button.setPadding(if (expanded) context.dp(12) else 0, 0, 0, 0)
            if (button.contentDescription == "TV guide") {
                val tvIcon = requireNotNull(context.getDrawable(R.drawable.ic_tv)).mutate()
                tvIcon.setBounds(0, 0, context.dp(24), context.dp(24))
                tvIcon.setTintList(button.textColors)
                button.setCompoundDrawablesRelative(tvIcon, null, null, null)
                button.compoundDrawablePadding = if (expanded) context.dp(12) else 0
                button.text = if (expanded) label else ""
                button.setPadding(context.dp(if (expanded) 12 else 9), 0, 0, 0)
            }
        }
    }

    fun refreshClock(time: Long = System.currentTimeMillis()) {
        grid.refresh()
    }
}
