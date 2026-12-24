package tv.streamguide.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

class SportsScreen(context: Context, private val art: TvArtwork,
    private val scheduleLoader: (String) -> String = {
        TvArtwork.readUrl("https://site.api.espn.com/apis/site/v2/sports/$it/scoreboard").decodeToString()
    },
) : FrameLayout(context) {
    var onBack: () -> Unit = {}
    var onGuide: () -> Unit = {}
    var onEvent: (SportsEvent) -> Unit = {}
    var onChannels: (SportsEvent) -> Unit = {}
    var onPreviewEvent: (SportsEvent) -> Unit = {}
    internal var logo: Drawable? = null
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(3)
    private var closed = false
    private var league = "All Sports"
    private var day: LocalDate? = null
    private var expanded = false
    private var upcomingPages = 0
    private var resultsPages = 0
    private val schedules = mutableMapOf<String, List<SportsEvent>>()
    private var failures = 0
    private var remaining = 0
    private var selected: SportsEvent? = null
    private var lastFocus: String? = null
    private var matching = false
    private var initialFocus = true
    private var panel: SportsChannelPicker? = null
    private var measured = 0 to 0
    private lateinit var style: SportsStyle
    private lateinit var content: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var hero: LinearLayout
    private lateinit var rows: LinearLayout
    private val shelfCards = mutableListOf<List<View>>()
    private lateinit var scroll: ScrollView
    private lateinit var backdrop: TvArtView
    private val refresh = Runnable { load() }

    init {
        setBackgroundColor(0xff080a0f.toInt())
        load()
    }

    private fun load() {
        if (closed) return
        if (!isShown && schedules.isNotEmpty()) {
            handler.postDelayed(refresh, 15000)
            return
        }
        val initial = schedules.isEmpty()
        failures = 0
        remaining = SportsFeed.leagues.size
        for ((name, path) in SportsFeed.leagues) worker.execute {
            val result = runCatching { SportsFeed.parse(scheduleLoader(path), name) }
            handler.post {
                if (closed) return@post
                remaining--
                result.onSuccess { schedules[name] = it }.onFailure { failures++ }
                if (::style.isInitialized && panel == null && visibility == VISIBLE &&
                    (remaining == 0 || (initial && selected == null && schedules[name]?.isNotEmpty() == true))) render()
                if (remaining == 0) handler.postDelayed(refresh, 60000)
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (w > 0 && h > 0 && measured != (w to h)) {
            measured = w to h
            val portrait = h > w
            val scale = if (portrait) minOf(w / 390f, resources.displayMetrics.density * 1.3f)
                else minOf(w / 1024f, h / 576f).coerceAtLeast(w / 1280f)
            style = SportsStyle(context, portrait, scale)
            buildLayout(w, h)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun buildLayout(w: Int, h: Int) = with(style) {
        val activePanel = panel
        removeAllViews()
        val pad = px(if (phone) 16 else 40)
        val artHeight = minOf(h, px(if (phone) 390 else 360))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.sports_arena)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, LayoutParams(-1, artHeight))
        backdrop = TvArtView(context, art)
        addView(backdrop, LayoutParams(-1, artHeight))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xfa03050a.toInt(), 0xad060d1b.toInt(), 0x94030913.toInt(), 0xff080a0f.toInt()))
        }, LayoutParams(-1, artHeight))
        content = row(true).apply { gravity = Gravity.TOP; setPadding(pad, 0, pad, 0) }
        addView(content, LayoutParams(-1, -1))
        val header = row()
        val home = row().apply {
            isFocusable = true
            contentDescription = "Back to TV Home"
            background = focus(Color.TRANSPARENT, 12)
            setOnClickListener { onBack() }
            if (!phone && logo != null) {
                put(ImageView(context).apply { setImageDrawable(logo); scaleType = ImageView.ScaleType.FIT_CENTER },
                    px(119), px(31))
                put(View(context).apply { setBackgroundColor(0x55ffffff) }, px(1), px(21), gap = px(12))
            } else put(label("‹", 28), px(19))
            put(label("Sports", if (phone) 22 else 18, true), gap = px(if (phone) 4 else 12))
            setPadding(px(3), 0, px(6), 0)
        }
        header.put(home, -2, px(42))
        tabs = row()
        val tabScroll = HorizontalScrollView(context).apply {
            isFocusable = false
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        }
        (listOf("All Sports") + SportsFeed.leagues.keys).forEach { name ->
            val tab = button(name, 14) {
                initialFocus = false
                league = name
                day = null
                expanded = false
                upcomingPages = 0
                resultsPages = 0
                selected = null
                lastFocus = null
                scroll.scrollTo(0, 0)
                render()
            }
            tab.tag = name
            tabs.put(tab, -2, px(if (phone) 40 else 34), gap = px(if (phone) 1 else 3))
        }
        if (phone) header.put(Space(context), 0, 1, 1f) else {
            header.put(Space(context), 0, 1, 1f)
            header.put(tabScroll, minOf(w - pad * 2 - px(321), px(565)), px(36))
            header.put(Space(context), 0, 1, 1f)
        }
        header.put(button("▦  TV Guide") { onGuide() }, -2, px(42))
        content.put(header, -1, px(if (phone) 56 else 61))
        if (phone) content.put(tabScroll, -1, px(42))

        val body = row(true).apply { gravity = Gravity.TOP }
        scroll = ScrollView(context).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        hero = row(true)
        (if (phone) body else content).put(hero, -1, px(if (phone) 236 else 177))
        rows = row(true).apply { gravity = Gravity.TOP }
        body.put(rows, -1)
        content.put(scroll, -1, 0, 1f)
        render()
        if (activePanel != null) {
            panel = null
            showPicker(activePanel.event, activePanel.channels, activePanel.choose)
        }
    }

    fun showMatching() { matching = true; updateAction() }
    fun finishMatching() { matching = false; updateAction() }
    private fun updateAction() {
        if (!::hero.isInitialized) return
        val watch = hero.findViewWithTag<TextView>("watch")
        watch?.text = if (matching) "Finding channels…" else "▶  Watch live"
        hero.findViewWithTag<TextView>("channels")?.text =
            if (matching && watch == null) "Finding channels…" else "☰  Channels"
    }

    fun restoreEventFocus() {
        if (!::hero.isInitialized || panel != null) return
        (lastFocus?.let { content.findViewWithTag<View>(it) } ?: hero.findViewWithTag<View>("watch")
            ?: hero.findViewWithTag<View>("channels")
            ?: tabs.findViewWithTag<View>(league))?.requestFocus()
    }

    private fun open(event: SportsEvent, source: String, explicit: Boolean = false) {
        lastFocus = source
        highlight(event)
        if (explicit || !event.live) onChannels(event) else onEvent(event)
    }

    private fun highlight(event: SportsEvent) = with(style) {
        val previous = selected
        selected = event
        if (previous?.key != event.key || hero.childCount == 0) {
            onPreviewEvent(event)
            backdrop.image = {
                if (event.league == "NBA") "" else art.teamBackdrop(event.teams.firstOrNull().orEmpty()) { backdrop.invalidate() }
            }
        }
        if (previous == event && hero.childCount > 0 && hero.tag == event.key) return@with
        hero.tag = event.key
        hero.removeAllViews()
        val meta = row()
        if (event.live) meta.put(liveTag())
        val station = event.networks.firstOrNull()
        meta.put(label(listOfNotNull(event.league, station).joinToString("  ·  "), 13, true), gap = px(8))
        hero.put(meta, -1, px(22))
        val matchup = row()
        fun team(i: Int): View = row(phone).apply {
            val name = event.shortNames.getOrNull(i).orEmpty()
            val city = event.cities.getOrNull(i).orEmpty()
            val text = row(true).apply {
                val align = if (phone) Gravity.CENTER else if (i == 0) Gravity.END else Gravity.START
                if (city.isNotEmpty() && city != name) put(label(city, if (phone) 11 else 14, color = muted)
                    .apply { gravity = align }, -1)
                put(label(name, if (phone) 15 else 21, true).apply { gravity = align; maxLines = 2 }, -1)
            }
            val size = if (phone) 68 else 85
            if (!phone && i == 0) put(text, 0, -2, 1f)
            put(badge(event, i, size), px(size), px(size), gap = if (!phone && i == 0) px(16) else 0)
            if (phone) put(text, -1, gap = px(4)) else if (i == 1) put(text, 0, -2, 1f, px(16))
        }
        matchup.put(team(0), 0, -1, 1f)
        val score = row(true)
        val scored = (event.live || event.finished) && event.scores.take(2).count { it.isNotBlank() } == 2
        val value = if (scored) event.scores.take(2).joinToString(" – ") else "VS"
        score.put(label(value, if (phone) 34 else 46, true).apply {
            setAutoSizeTextTypeUniformWithConfiguration(px(16), px(if (phone) 34 else 46), 1, android.util.TypedValue.COMPLEX_UNIT_PX)
        }, -1, px(if (phone) 45 else 58))
        score.put(label(event.whenLabel(), if (phone) 12 else 13, true, muted).apply { maxLines = 2 }, -1)
        matchup.put(score, px(if (phone) 145 else 245), -1)
        matchup.put(team(1), 0, -1, 1f)
        hero.put(matchup, -1, px(if (phone) 128 else 102))
        val actions = row()
        if (event.live) actions.put(button("▶  Watch live", 14, primary = true) { open(event, "watch") }
            .apply { tag = "watch" }, if (phone) 0 else px(139), px(if (phone) 44 else 40), if (phone) 1f else 0f)
        actions.put(button("☰  Channels", 14, if (event.live) 0xeb282d38.toInt() else Color.WHITE, !event.live) {
            open(event, "channels", true)
        }.apply { tag = "channels" }, if (phone) 0 else px(139), px(if (phone) 44 else 40),
            if (phone) 1f else 0f, if (event.live) px(12) else 0)
        hero.put(actions, -1, gap = px(3))
        if (matching) updateAction()
    }

    private fun render(): Unit = with(style) {
        val focused = content.findFocus()?.tag as? String
        for (i in 0 until tabs.childCount) {
            val tab = tabs.getChildAt(i) as TextView
            val active = tab.tag == league
            tab.setTextColor(if (active || tab.hasFocus()) Color.WHITE else muted)
            val underline = surface(if (active) red else Color.TRANSPARENT, 2)
            underline.setBounds(0, 0, tab.paint.measureText(tab.text.toString()).toInt(), px(3))
            tab.compoundDrawablePadding = px(4)
            tab.setCompoundDrawables(null, null, null, underline)
        }
        val events = schedules.filterKeys { league == "All Sports" || it == league }.values.flatten().distinctBy { it.key }
        val upcoming = events.filterNot { it.finished }.sortedWith(compareByDescending<SportsEvent> { it.live }.thenBy { it.start })
        val current = upcoming.filter { day == null || it.localStart.toLocalDate() == day }
        val finished = events.filter { it.finished }.sortedByDescending { it.start }
        val chosen = (if (lastFocus != null) (current + finished).firstOrNull { it.key == selected?.key } else null)
            ?: current.firstOrNull() ?: finished.firstOrNull()
        if (chosen != null) highlight(chosen) else {
            selected = null
            backdrop.image = { "" }
            hero.removeAllViews()
            hero.tag = null
            hero.put(label(when {
                remaining > 0 -> "Loading sports schedules…"
                failures == SportsFeed.leagues.size -> "Sports schedules unavailable"
                else -> "No scheduled events"
            }, 20, true))
            if (remaining == 0) hero.put(button("Open TV Guide", primary = true) { onGuide() }, px(154), px(42), gap = px(14))
        }
        shelfCards.clear()
        rows.removeAllViews()
        if (upcoming.isNotEmpty()) {
            val dates = upcoming.map { it.localStart.toLocalDate() }.distinct().sorted()
            val filter = day?.format(DateTimeFormatter.ofPattern("MMM d")) ?: "All dates"
            shelf("Live & upcoming", current, "$filter  ⌄", false) { anchor ->
                PopupMenu(context, anchor).apply {
                    menu.add(0, 0, 0, "All dates")
                    dates.forEachIndexed { i, date -> menu.add(0, i + 1, i + 1, date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))) }
                    setOnMenuItemClickListener {
                        day = dates.getOrNull(it.itemId - 1)
                        upcomingPages = 0
                        selected = null
                        render()
                        true
                    }
                }.show()
            }
        }
        if (finished.isNotEmpty()) shelf("Latest results", finished, if (expanded) "Show less" else "See all  ›", true) {
            expanded = !expanded
            resultsPages = 0
            render()
        }
        connectShelfNavigation(shelfCards) {
            hero.findViewWithTag<View>("watch") ?: hero.findViewWithTag<View>("channels")
        }
        rows.put(label(if (failures > 0) "Some schedules unavailable  ·  ESPN" else "Scores and schedules by ESPN", 11,
            color = muted).apply { gravity = Gravity.START }, -1, px(34), gap = px(10))
        if (initialFocus && chosen != null && !phone && !isInTouchMode && focused == null) {
            restoreEventFocus()
            initialFocus = false
        } else if (focused != null) content.findViewWithTag<View>(focused)?.requestFocus()
    }

    private fun shelf(title: String, items: List<SportsEvent>, action: String, results: Boolean, click: (View) -> Unit) = with(style) {
        val heading = row()
        heading.put(label(title, if (phone) 20 else 19, true).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }, 0, -1, 1f)
        val control = button(action, if (phone) 13 else 12) {}
        control.tag = title
        control.setOnClickListener(click)
        heading.put(control, -2, -1)
        rows.put(heading, -1, px(if (phone) 43 else 37), gap = if (results) px(10) else 0)
        val vertical = phone || (results && expanded)
        val rail = row(vertical)
        val viewport = if (vertical) null else HorizontalScrollView(context).apply {
            isFocusable = false
            isHorizontalScrollBarEnabled = false
            addView(rail)
        }
        val gap = px(10)
        val width = (measured.first - px(80) - 3 * gap) / 4
        // Limit simultaneous logo downloads when a full college schedule arrives.
        val pages = if (results) resultsPages else upcomingPages
        val limit = (if (phone && !(results && expanded)) 3 else 12) + pages * 12
        val shown = items.take(limit)
        for ((i, event) in shown.withIndex()) {
            val card = eventCard(event, vertical)
            rail.put(card, if (vertical) -1 else width, px(if (vertical) 82 else if (results) 96 else 111),
                gap = if (i == 0) 0 else gap)
        }
        if (shown.size < items.size && !(results && phone && !expanded)) {
            val more = button("More games  ›", 13, 0x1affffff) {
                if (results) resultsPages++ else upcomingPages++
                render()
                content.findViewWithTag<View>(items[limit].key)?.requestFocus()
            }
            rail.put(more, if (vertical) -1 else px(115), px(40), gap = gap)
        }
        // Keep date and results controls reachable without landing on scroll containers.
        shelfCards.add(listOf(control))
        val cards = (0 until rail.childCount).map(rail::getChildAt)
        if (vertical) cards.forEach { shelfCards.add(listOf(it)) }
        else if (cards.isNotEmpty()) shelfCards.add(cards)
        rows.put(viewport ?: rail, -1)
    }

    private fun eventCard(event: SportsEvent, vertical: Boolean): View = with(style) {
        val card = row(!vertical)
        val tint = event.colors.firstOrNull()?.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }
        val normal = if (event.finished || tint == null) 0xff151923.toInt()
            else Color.parseColor("#$tint").let { Color.rgb(16 + Color.red(it) / 4, 19 + Color.green(it) / 4, 27 + Color.blue(it) / 4) }
        card.apply {
            tag = event.key
            contentDescription = "${event.title}, ${event.whenLabel()}"
            isFocusable = true
            background = focus(normal, 14)
            setPadding(px(12), px(6), px(12), px(6))
            setOnFocusChangeListener { _, focused ->
                if (focused) {
                    lastFocus = event.key
                    highlight(event)
                }
            }
            setOnClickListener { open(event, event.key) }
        }
        val info = row(vertical)
        info.put(label(event.league, if (vertical) 11 else 12, color = muted).apply {
            if (!vertical) gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }, if (vertical) -1 else 0, -2, if (vertical) 0f else 1f)
        info.put(if (event.live) liveTag() else label(event.whenLabel(), 12, true).apply { maxLines = 2 },
            if (vertical && !event.live) -1 else -2, -2, gap = if (vertical) px(5) else 0)
        val teams = row(true)
        for (i in 0..1) {
            val line = row()
            val size = if (vertical || event.finished) 25 else 28
            line.put(badge(event, i, size), px(size), px(size))
            line.put(label(event.shortNames.getOrNull(i).orEmpty(), 14, true).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }, 0, -1, 1f, px(8))
            if (event.live || event.finished) {
                val score = event.scores.getOrNull(i).orEmpty()
                val behind = (score.toIntOrNull() ?: 0) < (event.scores.getOrNull(1-i)?.toIntOrNull() ?: 0)
                line.put(label(score, 16, true, if (behind) muted else Color.WHITE), gap = px(4))
            }
            teams.put(line, -1, 0, 1f)
        }
        if (vertical) {
            card.put(teams, 0, -1, 1f)
            card.put(View(context).apply { setBackgroundColor(0x25ffffff) }, px(1), px(46), gap = px(10))
            card.put(info, px(92), -1, gap = px(6))
        } else {
            card.put(info, -1, px(23))
            card.put(teams, -1, 0, 1f)
        }
        card
    }

    internal fun showPicker(event: SportsEvent, channels: List<Channel>, choose: (Channel) -> Unit) {
        if (!::style.isInitialized) return
        panel?.let { removeView(it) }
        content.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        content.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        panel = SportsChannelPicker(style, event, channels, choose, { dismissPicker() }, onGuide).also {
            addView(it, LayoutParams(-1, -1))
            it.focusFirst()
        }
    }

    internal fun dismissPicker(): Boolean {
        val picker = panel ?: return false
        removeView(picker)
        panel = null
        content.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        content.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
        render()
        restoreEventFocus()
        return true
    }

    fun close() {
        closed = true
        worker.shutdownNow()
        handler.removeCallbacksAndMessages(null)
    }
}
