package tv.streamguide.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import tv.streamguide.app.TvStyle.dp
import java.util.concurrent.Executors

internal data class SearchMatches(val channels: List<Channel>, val programmes: List<Pair<Channel, Programme>>)

internal fun searchLibrary(channels: List<Channel>, guide: Guide, query: String, now: Long): SearchMatches {
    if (query.isBlank()) return SearchMatches(emptyList(), emptyList())
    return SearchMatches(
        channels.asSequence().filter { it.name.contains(query, true) }.take(100).toList(),
        channels.asSequence().flatMap { channel ->
            guide.schedule(channel, now).asSequence().filter { it.title.contains(query, true) }.map { channel to it }
        }.take(100).toList(),
    )
}

/** TV search with a remote-friendly alphabet keyboard and programme artwork. */
class SearchScreen(
    context: Context,
    private val repository: Repository,
    private val logos: LogoStore,
    private val voiceSearch: ((String) -> Unit) -> Unit = {},
    private val worker: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor(),
    private val artwork: TvArtwork? = null,
) : LinearLayout(context) {
    var onChannel: (Channel) -> Unit = {}
    var onProgramme: (Channel, Programme) -> Unit = { _, _ -> }
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    private var closed = false
    private var focusResultsAfterSearch = false
    private var channels = emptyList<Channel>()
    private var guide = Guide(emptyList())
    private var selected: View? = null
    private var options: AlertDialog? = null
    private val showKinds = booleanArrayOf(true, true)
    private val results = LinearLayout(context).apply { orientation = VERTICAL }
    val queryField = EditText(context).apply {
        setSingleLine(true)
        hint = "Search"
        textSize = 18f
        setTextColor(TvStyle.white)
        setHintTextColor(TvStyle.muted)
        setPadding(context.dp(24), 0, context.dp(18), 0)
        background = TvStyle.shape(context, TvStyle.rail, 0).apply { setStroke(context.dp(1), TvStyle.line) }
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        showSoftInputOnFocus = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_TYPE_MASK) != android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        contentDescription = "Search channels and programmes"
    }
    private val update = Runnable { search() }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)
        setPadding(context.dp(24), context.dp(24), context.dp(24), context.dp(16))
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val microphone = object : View(context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: Canvas) {
                val cx = width / 2f
                val cy = height / 2f
                val scale = minOf(width, height) / 62f
                paint.color = if (isFocused) Color.WHITE else Color.LTGRAY
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, 30 * scale, paint)
                paint.color = Color.DKGRAY
                paint.strokeWidth = 2.5f * scale
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(cx - 3 * scale, cy - 13 * scale, cx + 3 * scale, cy + 4 * scale, 3 * scale, 3 * scale, paint)
                canvas.drawArc(cx - 8 * scale, cy - 9 * scale, cx + 8 * scale, cy + 9 * scale, 0f, 180f, false, paint)
                canvas.drawLine(cx, cy + 9 * scale, cx, cy + 15 * scale, paint)
            }
        }.apply {
            isFocusable = true
            contentDescription = "Voice search"
            setOnFocusChangeListener { _, _ -> invalidate() }
            setOnClickListener { voiceSearch { if (!closed) queryField.setText(it) } }
        }
        header.addView(microphone, LayoutParams(context.dp(48), context.dp(48)))
        header.addView(queryField, LayoutParams(0, context.dp(56), 1f).apply {
            leftMargin = context.dp(8); rightMargin = context.dp(8)
        })
        header.addView(TvStyle.button(context, "⚙") {
            options = AlertDialog.Builder(context).setTitle("Search")
                .setMultiChoiceItems(arrayOf("Channels", "Programmes"), showKinds) { _, index, enabled ->
                    showKinds[index] = enabled
                    search()
                }.setPositiveButton("Done", null).show()
        }.apply { contentDescription = "Search settings"; textSize = 24f; gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) },
            LayoutParams(context.dp(48), context.dp(56)))
        addView(header, LayoutParams(-1, context.dp(98)))
        val body = LinearLayout(context)
        val keyboard = LinearLayout(context).apply { orientation = VERTICAL }
        keyboard.addView(TvStyle.text(context, "Search", 24f), LayoutParams(-1, context.dp(42)))
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".chunked(6).forEach { letters ->
            val keys = LinearLayout(context)
            letters.forEach { letter ->
                keys.addView(TvStyle.button(context, letter.toString()) {
                    queryField.append(letter.toString())
                }.apply { gravity = Gravity.CENTER }, LayoutParams(0, context.dp(37), 1f))
            }
            keyboard.addView(keys)
        }
        val editing = LinearLayout(context)
        listOf("Space" to { queryField.append(" ") }, "Delete" to {
            val length = queryField.text.length
            if (length > 0) queryField.text.delete(length - 1, length)
            Unit
        }, "Clear" to { queryField.setText("") }).forEach { (label, action) ->
            editing.addView(TvStyle.button(context, label) { action() }.apply { textSize = 11f },
                LayoutParams(0, context.dp(38), 1f))
        }
        keyboard.addView(editing)
        body.addView(ScrollView(context).apply { addView(keyboard) },
            LayoutParams(context.dp(240), -1).apply { rightMargin = context.dp(26) })
        if (queryField.showSoftInputOnFocus) body.getChildAt(0).visibility = View.GONE
        body.addView(ScrollView(context).apply { addView(results) }, LayoutParams(0, -1, 1f))
        addView(body, LayoutParams(-1, 0, 1f))
        queryField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                generation++ // Reject in-flight results as soon as the text changes.
                handler.removeCallbacks(update)
                handler.postDelayed(update, 200)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        queryField.setOnKeyListener { _, code, event ->
            if (code == android.view.KeyEvent.KEYCODE_ENTER || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) submitSearch()
                true
            } else false
        }
        queryField.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                submitSearch()
                true
            } else false
        }
        showHistory()
    }

    fun submit(items: List<Channel>, data: Guide) {
        channels = items
        guide = data
        handler.removeCallbacks(update)
        handler.post(update)
    }

    fun focusSearch() { queryField.requestFocus() }
    fun restoreResultFocus() { (selected?.takeIf { it.isAttachedToWindow } ?: queryField).requestFocus() }

    private fun submitSearch() {
        repository.rememberSearch(queryField.text.toString().trim())
        hideKeyboard()
        focusResultsAfterSearch = queryField.text.isNotBlank()
        handler.removeCallbacks(update)
        search()
    }

    private fun search() {
        if (closed) return
        val query = queryField.text.toString().trim()
        if (query.isEmpty()) { showHistory(); return }
        val revision = ++generation
        val items = channels
        val data = guide
        worker.execute {
            val matches = searchLibrary(items, data, query, System.currentTimeMillis())
            handler.post {
                if (closed || generation != revision) return@post
                results.removeAllViews()
                if (showKinds[0]) row("Channels", matches.channels.map { channel ->
                    Triple(channel, guide.now(channel, System.currentTimeMillis())?.title ?: "No information") {
                        onChannel(channel)
                    }
                })
                if (showKinds[1]) row("Programs", matches.programmes.map { (channel, programme) ->
                    Triple(channel, programme.title) { onProgramme(channel, programme) }
                })
                if (focusResultsAfterSearch && queryField.hasFocus()) {
                    results.getFocusables(FOCUS_FORWARD).firstOrNull { it.isClickable }?.requestFocus()
                }
                focusResultsAfterSearch = false
            }
        }
    }

    private fun row(title: String, items: List<Triple<Channel, String, () -> Unit>>) {
        results.addView(TvStyle.text(context, title, 14f, TvStyle.muted), LayoutParams(-1, context.dp(34)))
        if (items.isEmpty()) {
            results.addView(TvStyle.text(context, "No results", 16f, TvStyle.muted), LayoutParams(-1, context.dp(90)))
            return
        }
        val cards = LinearLayout(context).apply { orientation = HORIZONTAL }
        items.forEach { (channel, subtitle, action) ->
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(context.dp(8), context.dp(6), context.dp(8), context.dp(6))
                background = TvStyle.focusBackground(context, Color.rgb(35, 43, 52))
                contentDescription = "${channel.name}, $subtitle"
                setOnClickListener {
                    selected = this
                    repository.rememberSearch(queryField.text.toString().trim())
                    hideKeyboard()
                    action()
                }
            }
            val programme = guide.schedule(channel, System.currentTimeMillis()).firstOrNull { it.title == subtitle }
            val image = if (artwork != null) TvArtView(context, artwork).apply {
                fallback = channel.logo
                image = { artwork.programme(programme, channel) { invalidate() }.let { it.backdrop.ifBlank { it.poster } } }
            } else object : View(context) {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(canvas: Canvas) {
                    val bitmap = logos.get(channel.logo) { invalidate() }
                    if (bitmap != null) {
                        val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
                        val w = bitmap.width * scale; val h = bitmap.height * scale
                        canvas.drawBitmap(bitmap, null, android.graphics.RectF((width-w)/2, (height-h)/2, (width+w)/2, (height+h)/2), paint)
                    } else {
                        paint.color = TvStyle.muted; paint.textSize = context.dp(26).toFloat(); paint.textAlign = Paint.Align.CENTER
                        canvas.drawText("TV", width / 2f, height * .72f, paint)
                    }
                }
            }
            card.addView(image, LayoutParams(-1, context.dp(80)))
            listOf(channel.name, subtitle).forEach { label ->
                card.addView(TvStyle.text(context, label, 14f, TvStyle.white).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LayoutParams(-1, context.dp(20)))
            }
            cards.addView(card, LayoutParams(context.dp(185), context.dp(134)).apply { rightMargin = context.dp(8) })
        }
        results.addView(HorizontalScrollView(context).apply { addView(cards) },
            LayoutParams(-1, context.dp(148)))
    }

    private fun showHistory() {
        results.removeAllViews()
        val heading = LinearLayout(context).apply {
            setPadding(context.dp(8), 0, context.dp(8), 0)
        }
        heading.addView(TvStyle.text(context, "Search history", 14f, TvStyle.muted), LayoutParams(0, context.dp(40), 1f))
        heading.addView(TvStyle.button(context, "×") { repository.clearSearches(); showHistory() }.apply {
            contentDescription = "Clear search history"
        }, LayoutParams(context.dp(48), context.dp(40)))
        results.addView(heading)
        val history = repository.searches()
        if (history.isEmpty()) results.addView(TvStyle.text(context, "No history", 16f, TvStyle.muted).apply {
            gravity = Gravity.CENTER
        }, LayoutParams(-1, context.dp(300)))
        history.forEach { query ->
            results.addView(TvStyle.button(context, query) { queryField.setText(query) }, LayoutParams(-1, context.dp(44)))
        }
    }

    private fun hideKeyboard() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
    }

    fun close() {
        closed = true
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        options?.dismiss()
        hideKeyboard()
    }
}
