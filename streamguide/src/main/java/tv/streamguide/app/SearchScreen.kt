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

/** Original TiviMate search layout, independently drawn using Hub's loaded library. */
class SearchScreen(
    context: Context,
    private val repository: Repository,
    private val logos: LogoStore,
    private val voiceSearch: ((String) -> Unit) -> Unit = {},
    private val worker: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor(),
) : LinearLayout(context) {
    var onChannel: (Channel) -> Unit = {}
    var onProgramme: (Channel, Programme) -> Unit = { _, _ -> }
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    private var closed = false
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
        setTextColor(Color.rgb(65, 68, 71))
        setHintTextColor(Color.rgb(115, 118, 121))
        setPadding(context.dp(24), 0, context.dp(18), 0)
        background = TvStyle.shape(context, Color.rgb(190, 193, 196), 8)
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        contentDescription = "Search channels and programmes"
    }
    private val update = Runnable { search() }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.rgb(28, 35, 43))
        setPadding(context.dp(24), context.dp(24), context.dp(24), context.dp(16))
        val header = FrameLayout(context)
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
        header.addView(microphone, FrameLayout.LayoutParams(context.dp(62), context.dp(62)).apply { leftMargin = context.dp(26) })
        header.addView(queryField, FrameLayout.LayoutParams(-1, context.dp(56)).apply {
            leftMargin = context.dp(154); rightMargin = context.dp(158); topMargin = context.dp(2)
        })
        header.addView(TvStyle.button(context, "⚙") {
            options = AlertDialog.Builder(context).setTitle("Search")
                .setMultiChoiceItems(arrayOf("Channels", "Programmes"), showKinds) { _, index, enabled ->
                    showKinds[index] = enabled
                    search()
                }.setPositiveButton("Done", null).show()
        }.apply { contentDescription = "Search settings"; textSize = 24f }, FrameLayout.LayoutParams(context.dp(40), context.dp(56), Gravity.END))
        addView(header, LayoutParams(-1, context.dp(98)))
        addView(ScrollView(context).apply { addView(results) }, LayoutParams(-1, 0, 1f))
        queryField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                generation++ // Reject in-flight results as soon as the text changes.
                handler.removeCallbacks(update)
                handler.postDelayed(update, 200)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        queryField.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                repository.rememberSearch(queryField.text.toString().trim())
                hideKeyboard()
                results.focusSearch(FOCUS_DOWN)?.requestFocus()
                true
            } else false
        }
        showHistory()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Keep the original TV proportions; don't squeeze the entry on phones.
        val width = View.MeasureSpec.getSize(widthMeasureSpec)
        val params = queryField.layoutParams as FrameLayout.LayoutParams
        val tvWidth = width >= context.dp(800)
        params.leftMargin = if (tvWidth) context.dp(154) else (width * .18f).toInt()
        params.rightMargin = if (tvWidth) context.dp(158) else context.dp(48)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun submit(items: List<Channel>, data: Guide) {
        channels = items
        guide = data
        handler.removeCallbacks(update)
        handler.post(update)
    }

    fun focusSearch() { queryField.requestFocus() }
    fun restoreResultFocus() { (selected?.takeIf { it.isAttachedToWindow } ?: queryField).requestFocus() }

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
            val image = object : View(context) {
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
            card.addView(image, LayoutParams(-1, context.dp(46)))
            listOf(channel.name, subtitle).forEach { label ->
                card.addView(TvStyle.text(context, label, 14f, TvStyle.white).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LayoutParams(-1, context.dp(20)))
            }
            cards.addView(card, LayoutParams(context.dp(124), context.dp(94)).apply { rightMargin = context.dp(8) })
        }
        results.addView(HorizontalScrollView(context).apply { addView(cards) },
            LayoutParams(-1, context.dp(126)))
    }

    private fun showHistory() {
        results.removeAllViews()
        val heading = LinearLayout(context).apply {
            setPadding(context.dp(168), 0, context.dp(156), 0)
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
