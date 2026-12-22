package tv.streamguide.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.*
import tv.streamguide.app.TvStyle.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** X1 TV Listings layout: full-width grid over video, programme information below. */
class GuideScreen(
    context: Context,
    private val mobileControls: Boolean = false,
    brandLogo: android.graphics.drawable.Drawable? = null,
    private val artwork: TvArtwork? = null,
) : FrameLayout(context) {
    var onHome: () -> Unit = {}
    var onSources: () -> Unit = {}
    var onSearch: () -> Unit = {}
    var onGroup: (String?) -> Unit = {}
    var onFavorites: () -> Unit = {}
    var onHistory: () -> Unit = {}
    var onFullscreen: () -> Unit = {}
    val previewSlot = FrameLayout(context)
    val grid = EpgGridView(context).apply { mobileLayout = mobileControls }
    val status = TvStyle.text(context, "", 11f, TvStyle.muted)
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val heading = TvStyle.button(context, "☰ Categories · All Channels") { showGroups() }.apply {
        if (mobileControls) {
            contentDescription = "Open channel categories"
            background = TvStyle.focusBackground(context, TvStyle.playing)
            setOnClickListener { if (menu.visibility == View.VISIBLE) closePanels() else showGroups() }
        } else {
            text = "Guide / All Channels"
            contentDescription = "TV guide"
            setOnClickListener(null)
            isClickable = false
            isFocusable = false
            background = null
        }
    }
    private val clock = TvStyle.text(context, "", 12f)
    private val information = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val title = TvStyle.text(context, "Choose a programme", 20f)
    private val description = TvStyle.text(context, "Use the arrow keys or swipe to browse.", 14f)
    private val programmeTime = TvStyle.text(context, "", 12f)
    private val channelLabel = TvStyle.text(context, "", 12f)
    private val poster = artwork?.let { TvArtView(context, it).apply { crop = false } }
    private val menu = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    private val menuTitle = TvStyle.text(context, "Categories", 20f)
    private val groups = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val groupButtons = mutableMapOf<String, Button>()
    private var activeGroup = "all"
    private val menuHome = TvStyle.button(context, "Home") { onHome() }.apply { contentDescription = "Home — TV home" }
    private val searchButton = TvStyle.button(context, "⌕") { onSearch() }.apply { contentDescription = "Search channels" }
    private val settingsButton = TvStyle.button(context, "⚙") { onSources() }.apply { contentDescription = "Settings and sources" }
    private var selectedChannel: Channel? = null
    private var selectedProgramme: Programme? = null
    var keepCategoriesOpen = false
        set(value) {
            field = value
            closePanels()
        }

    init {
        setBackgroundColor(Color.BLACK)
        addView(previewSlot, LayoutParams(-1,-1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xE6101216.toInt(),0xC9000000.toInt(),0xE6101420.toInt()))
        },LayoutParams(-1,-1))
        content.setPadding(context.dp(30),context.dp(14),context.dp(30),context.dp(12))
        addView(content,LayoutParams(-1,-1))
        header.addView(heading,LinearLayout.LayoutParams(context.dp(230),-1))
        header.addView(TvStyle.text(context,"Left: Categories  •  Right: TV Guide",11f,TvStyle.muted).apply {
            gravity=Gravity.CENTER
        },LinearLayout.LayoutParams(0,-1,1f))
        header.addView(clock,LinearLayout.LayoutParams(-2,-1))
        header.addView(searchButton,LinearLayout.LayoutParams(context.dp(38),-1))
        header.addView(settingsButton,LinearLayout.LayoutParams(context.dp(38),-1))
        header.addView(ImageView(context).apply {
            setImageDrawable(brandLogo);scaleType=ImageView.ScaleType.FIT_CENTER
            contentDescription="Extreme Hub"
            isFocusable=false
            isClickable=false
        },LinearLayout.LayoutParams(context.dp(56),context.dp(36)))
        content.addView(header,LinearLayout.LayoutParams(-1,context.dp(38)))
        content.addView(View(context).apply { setBackgroundColor(TvStyle.line) },LinearLayout.LayoutParams(-1,context.dp(1)))
        content.addView(grid,LinearLayout.LayoutParams(-1,0,1f))
        information.setPadding(0,context.dp(12),0,0)
        poster?.let { information.addView(it,LinearLayout.LayoutParams(context.dp(74),-1).apply { rightMargin=context.dp(16) }) }
        val details=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.TOP }
        title.maxLines=1;title.ellipsize=android.text.TextUtils.TruncateAt.END
        description.maxLines=3;description.ellipsize=android.text.TextUtils.TruncateAt.END
        description.gravity=Gravity.TOP
        details.addView(title,LinearLayout.LayoutParams(-1,context.dp(32)))
        details.addView(description,LinearLayout.LayoutParams(-1,0,1f))
        information.addView(details,LinearLayout.LayoutParams(0,-1,1f))
        information.addView(View(context).apply { setBackgroundColor(TvStyle.line) },LinearLayout.LayoutParams(context.dp(1),context.dp(70)).apply {
            leftMargin=context.dp(18);rightMargin=context.dp(18);topMargin=context.dp(16)
        })
        val metadata=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL;setPadding(0,context.dp(16),0,0) }
        metadata.addView(programmeTime)
        channelLabel.maxLines=2
        metadata.addView(channelLabel)
        metadata.addView(TvStyle.button(context,"Watch") { onFullscreen() }.apply { contentDescription="Watch selected channel" },
            LinearLayout.LayoutParams(-1,context.dp(32)))
        information.addView(metadata,LinearLayout.LayoutParams(context.dp(145),-1))
        content.addView(information,LinearLayout.LayoutParams(-1,context.dp(112)))
        status.visibility=View.GONE
        content.addView(status,LinearLayout.LayoutParams(-1,context.dp(20)))

        menu.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF172632.toInt(), 0xFF0C141D.toInt(), 0xFF080E15.toInt())).apply {
            cornerRadius = context.dp(12).toFloat()
            setStroke(context.dp(1), 0xFF344B5C.toInt())
        }
        menu.setPadding(context.dp(22),context.dp(22),context.dp(22),context.dp(18))
        menu.addView(TvStyle.text(context, "LIVE TV", 10f, TvStyle.accent, true).apply {
            letterSpacing = .18f
        }, LinearLayout.LayoutParams(-1, context.dp(24)))
        if (mobileControls) {
            menu.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(menuTitle, LinearLayout.LayoutParams(0, -1, 1f))
                addView(TvStyle.button(context, "⌕") { onSearch() }.apply {
                    contentDescription = "Search categories and channels"
                }, LinearLayout.LayoutParams(context.dp(48), -1))
                addView(TvStyle.button(context, "⚙") { onSources() }.apply {
                    contentDescription = "Guide settings"
                }, LinearLayout.LayoutParams(context.dp(48), -1))
            }, LinearLayout.LayoutParams(-1, context.dp(48)))
        } else menu.addView(menuTitle,LinearLayout.LayoutParams(-1,context.dp(32)))
        menu.addView(menuRule(), LinearLayout.LayoutParams(-1, context.dp(1)).apply {
            bottomMargin = context.dp(12)
        })
        menuHome.background = menuRow()
        menu.addView(menuHome,LinearLayout.LayoutParams(-1,context.dp(38)))
        val groupScroll: FrameLayout = if (mobileControls) HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(groups)
        } else ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(groups)
        }
        menu.addView(groupScroll,LinearLayout.LayoutParams(-1,0,1f))
        addView(menu,LayoutParams(context.dp(300),-1,Gravity.START).apply {
            leftMargin = context.dp(6); topMargin = context.dp(8); bottomMargin = context.dp(8)
        })
        grid.onExitLeft={showGroups()}
        grid.onExitUp={if (mobileControls && menu.visibility != VISIBLE) heading.requestFocus() else showGroups()}
        setGroups(emptyList())
        refreshClock()
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val width = View.MeasureSpec.getSize(widthMeasureSpec)
        val sidebarWidth = minOf(context.dp(208), (width * .24f).toInt())
        val mobilePanel = mobileControls && menu.visibility == VISIBLE
        val inset = if (!mobileControls && menu.visibility == VISIBLE) sidebarWidth else 0
        (content.layoutParams as LayoutParams).leftMargin = inset
        (content.layoutParams as LayoutParams).topMargin = if (mobilePanel) context.dp(124) else 0
        (previewSlot.layoutParams as LayoutParams).leftMargin = inset
        val availableWidth = width - inset
        val narrow = mobileControls || availableWidth < context.dp(600)
        val compact = availableWidth < context.dp(300)
        content.setPadding(context.dp(if (narrow) 8 else 30),context.dp(if (narrow) 8 else 14),context.dp(if (narrow) 8 else 30),context.dp(if (narrow) 8 else 12))
        heading.layoutParams = LinearLayout.LayoutParams(if (narrow) 0 else context.dp(230), -1, if (narrow) 1f else 0f)
        heading.maxLines = 1
        heading.ellipsize = android.text.TextUtils.TruncateAt.END
        header.getChildAt(1).visibility = if (narrow) GONE else VISIBLE
        clock.visibility = if (narrow) GONE else VISIBLE
        header.getChildAt(5).visibility = if (narrow) GONE else VISIBLE
        searchButton.visibility = if (compact) GONE else VISIBLE
        settingsButton.visibility = if (compact) GONE else VISIBLE
        header.layoutParams.height = context.dp(if (narrow) 48 else 38)
        header.visibility = if (mobilePanel) GONE else VISIBLE
        poster?.visibility = if (narrow) GONE else VISIBLE
        information.getChildAt(information.childCount - 2).visibility = if (narrow) GONE else VISIBLE
        information.getChildAt(information.childCount - 1).layoutParams.width = context.dp(if (narrow) 110 else 145)
        title.textSize = if (narrow) 16f else 20f
        description.textSize = if (narrow) 12f else 14f
        menu.layoutParams.width = if (mobileControls) width - context.dp(12) else sidebarWidth - context.dp(6)
        menu.layoutParams.height = if (mobileControls) context.dp(112) else -1
        val menuPadding = context.dp(10)
        menu.setPadding(menuPadding, context.dp(12), menuPadding, context.dp(12))
        menuTitle.textSize = 16f
        menuHome.textSize = if (mobileControls) 14f else 13f
        menuHome.layoutParams.height = context.dp(if (mobileControls) 48 else 32)
        groupButtons.values.forEach {
            it.textSize = if (mobileControls) 14f else 13f
            it.maxLines = if (mobileControls) 2 else 1
            it.layoutParams.height = context.dp(if (mobileControls) 48 else 34)
            (it.layoutParams as LinearLayout.LayoutParams).bottomMargin = context.dp(if (mobileControls) 4 else 2)
            it.setPadding(context.dp(12), 0, context.dp(8), 0)
            it.layoutParams.width = if (mobileControls) context.dp(136) else -1
            (it.layoutParams as LinearLayout.LayoutParams).rightMargin = if (mobileControls) context.dp(6) else 0
        }
        if (mobileControls) {
            menu.setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
            menuTitle.text = "Categories  ›"
            menuTitle.textSize = 13f
            menuTitle.layoutParams.height = -1
            menu.getChildAt(0).visibility = GONE
            menuHome.visibility = GONE
            menu.getChildAt(2).visibility = GONE
            groups.orientation = LinearLayout.HORIZONTAL
            groups.isBaselineAligned = false
            for (i in 0 until groups.childCount) {
                if (groups.getChildAt(i) !is Button) groups.getChildAt(i).visibility = GONE
            }
        }
        information.visibility = if (compact || (mobileControls &&
            View.MeasureSpec.getSize(heightMeasureSpec) < context.dp(440))) GONE else VISIBLE
        information.layoutParams.height=if (mobileControls) context.dp(112) else
            (View.MeasureSpec.getSize(heightMeasureSpec)*.24f).toInt().coerceAtLeast(context.dp(92))
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
    private fun menuRule() = View(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF34B8E9.toInt(), 0xFF344B5C.toInt(), 0x00344B5C))
    }

    private fun menuRow() = StateListDrawable().apply {
        fun row(top: Int, bottom: Int, stroke: Int, marked: Boolean = false): android.graphics.drawable.Drawable {
            val base = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(top, bottom)).apply {
                cornerRadius = context.dp(6).toFloat()
                setStroke(context.dp(1), stroke)
            }
            if (!marked) return base
            val marker = GradientDrawable().apply {
                setColor(TvStyle.accent)
                cornerRadius = context.dp(2).toFloat()
            }
            return android.graphics.drawable.LayerDrawable(arrayOf(base, marker)).apply {
                setLayerWidth(1, context.dp(3))
                setLayerGravity(1, Gravity.LEFT or Gravity.FILL_VERTICAL)
                setLayerInset(1, 0, context.dp(9), 0, context.dp(9))
            }
        }
        addState(intArrayOf(android.R.attr.state_focused), row(0xFF244D65.toInt(),0xFF173047.toInt(),TvStyle.accent,true))
        addState(intArrayOf(android.R.attr.state_pressed), row(0xFF244D65.toInt(),0xFF173047.toInt(),TvStyle.accent,true))
        addState(intArrayOf(android.R.attr.state_selected), row(0xFF182F40.toInt(),0xFF122331.toInt(),0xFF35546A.toInt(),true))
        addState(intArrayOf(), row(0x00132230,0x00132230,Color.TRANSPARENT))
    }
    fun setGroups(names:List<String>) {
        groups.removeAllViews();groupButtons.clear()
        fun item(key:String,label:String,action:()->Unit) {
            val button=TvStyle.button(context,label,action).apply {
                background = menuRow()
                setOnClickListener { action(); requestFocus() }
                isFocusableInTouchMode = true
                maxLines=1
                ellipsize=android.text.TextUtils.TruncateAt.END
                setOnTouchListener { view, event ->
                    if (event.action == android.view.MotionEvent.ACTION_UP) {
                        view.performClick()
                        true
                    } else false
                }
            }
            groupButtons[key]=button;groups.addView(button,LinearLayout.LayoutParams(-1,context.dp(44)).apply {
                bottomMargin = context.dp(4)
            })
        }
        item("all","All Channels"){onGroup(null)}
        item("favorites","Favorite Channels"){onFavorites()}
        item("history","History"){onHistory()}
        groups.addView(menuRule(), LinearLayout.LayoutParams(-1, context.dp(1)).apply {
            topMargin = context.dp(12)
        })
        groups.addView(TvStyle.text(context,"CHANNEL GROUPS",10f,TvStyle.muted,true).apply {
            letterSpacing = .08f
        },LinearLayout.LayoutParams(-1,context.dp(36)))
        names.forEach { name->item("group:$name",name){onGroup(name)} }
        groupButtons[activeGroup]?.isSelected=true
    }
    fun setFilter(key:String,label:String,count:Int) {
        activeGroup=key
        heading.text="${if (mobileControls) "☰ Categories · " else "Guide / "}${if(key=="all")"All Channels" else label}"
        heading.contentDescription=if (mobileControls) "Open channel categories" else "TV guide"
        groupButtons.forEach { (id,view)->view.isSelected=id==key }
    }
    fun showProgramme(channel:Channel,programme:Programme?,saved:Boolean,now:Long=System.currentTimeMillis()) {
        selectedChannel=channel;selectedProgramme=programme
        title.text=programme?.title?:channel.name
        description.text=programme?.description?.takeIf { it.isNotBlank() }?:"No programme description available."
        programmeTime.text=programme?.let {
            val f=SimpleDateFormat("h:mm a",Locale.getDefault())
            "${f.format(Date(it.start))} – ${f.format(Date(it.end))}"
        }?:"Live TV"
        channelLabel.text=(if(saved)"★  " else "")+channel.name
        poster?.apply {
            fallback=channel.logo
            image={ artwork?.programme(selectedProgramme, selectedChannel){invalidate()}?.let { it.poster.ifBlank { it.backdrop } }.orEmpty() }
        }
    }
    fun setPreviewActive(active:Boolean) { previewSlot.visibility=if(active)View.VISIBLE else View.INVISIBLE }
    fun closePanels() {
        menu.visibility = if (keepCategoriesOpen) View.VISIBLE else View.GONE
        requestLayout()
        content.descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        grid.requestFocus()
    }
    fun showGroups() {
        content.descendantFocusability = if (keepCategoriesOpen) android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            else android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        content.clearFocus()
        menu.visibility=View.VISIBLE
        requestLayout()
        (groupButtons[activeGroup]?:groupButtons["all"])?.requestFocus()
    }
    fun backFromPanels():Boolean {
        if(menu.visibility!=View.VISIBLE)return false
        if(keepCategoriesOpen && !menu.hasFocus())return false
        closePanels();return true
    }
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (!keepCategoriesOpen && menu.visibility == View.VISIBLE &&
            (if (mobileControls) event.y >= menu.bottom else event.x >= menu.right)) {
            if (event.action == android.view.MotionEvent.ACTION_UP) closePanels()
            return true
        }
        return super.dispatchTouchEvent(event)
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if(event.action==KeyEvent.ACTION_DOWN && menu.hasFocus()) {
            if (mobileControls) {
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { closePanels(); return true }
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    val buttons = groupButtons.values.toList()
                    val index = buttons.indexOf(findFocus())
                    if (index >= 0) {
                        buttons.getOrNull(index + if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)?.requestFocus()
                        return true
                    }
                }
            } else {
                if(event.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT) {closePanels();return true}
                if(event.keyCode==KeyEvent.KEYCODE_DPAD_LEFT) {menuHome.requestFocus();return true}
            }
        }
        if(event.action==KeyEvent.ACTION_DOWN && event.keyCode==KeyEvent.KEYCODE_GUIDE) {showGroups();return true}
        return super.dispatchKeyEvent(event)
    }
    fun refreshClock(time:Long=System.currentTimeMillis()) {
        clock.text=SimpleDateFormat("h:mm a",Locale.getDefault()).format(Date(time))
        grid.refresh()
    }
}
