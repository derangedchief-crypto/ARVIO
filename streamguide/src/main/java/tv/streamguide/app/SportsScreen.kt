package tv.streamguide.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import coil.load
import coil.size.Scale
import org.json.JSONObject
import tv.streamguide.app.TvStyle.dp
import java.time.OffsetDateTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class SportsEvent(
    val id: String, val league: String, val title: String, val start: Long, val status: String,
    val live: Boolean, val finished: Boolean, val teams: List<String>, val badges: List<String>,
    val scores: List<String>, val networks: List<String>,
) {
    companion object {
        private val separators = Regex("[^\\p{L}\\p{N}]+")
        private fun normalized(value: String) =
            " " + value.lowercase(Locale.ROOT).replace(separators, " ").trim() + " "
    }
    fun matchingChannels(channels: List<Channel>, guide: Guide): List<Channel> {
        val aliases = teams.map { team ->
            listOf(team, team.substringAfterLast(' ')).filter { it.length >= 4 }
        }
        if (aliases.size < 2 || aliases.any { it.isEmpty() }) return emptyList()
        val epgMatches = channels.filter { channel ->
            guide.schedule(channel, start).any { programme ->
                programme.start < start + 4 * 3600000L && programme.end > start &&
                    aliases.all { names -> names.any { name -> programme.title.contains(name, true) } }
            }
        }
        val teamNames = teams.map(::normalized)
        val nicknames = aliases.flatten().map(::normalized)
        val leagueName = normalized(league)
        val teamChannels = channels.filter { channel ->
            val name = normalized(channel.name)
            teamNames.any(name::contains) ||
                ((name.contains(leagueName) || normalized(channel.group).contains(leagueName)) &&
                    nicknames.any(name::contains))
        }
        return (epgMatches + teamChannels).distinctBy { it.id }
    }
}

internal object SportsFeed {
    val leagues = linkedMapOf(
        "NFL" to "football/nfl", "NBA" to "basketball/nba", "NHL" to "hockey/nhl",
        "MLB" to "baseball/mlb", "Soccer" to "soccer/eng.1", "College Football" to "football/college-football",
    )
    fun parse(text: String, league: String): List<SportsEvent> {
        val events = JSONObject(text).optJSONArray("events") ?: return emptyList()
        val parsed = (0 until events.length()).mapNotNull { index ->
            runCatching {
                val event = events.getJSONObject(index)
                val competition = event.getJSONArray("competitions").getJSONObject(0)
                val competitors = competition.getJSONArray("competitors")
                val teams = (0 until competitors.length()).map { competitors.getJSONObject(it) }
                val type = event.getJSONObject("status").getJSONObject("type")
                val broadcasts = competition.optJSONArray("broadcasts")
                val networks = broadcasts?.let { list ->
                    (0 until list.length()).flatMap { i ->
                        val names = list.getJSONObject(i).optJSONArray("names")
                        names?.let { (0 until it.length()).map(it::getString) } ?: emptyList()
                    }
                } ?: emptyList()
                SportsEvent(event.getString("id"), league, event.getString("name"),
                    OffsetDateTime.parse(event.getString("date")).toInstant().toEpochMilli(),
                    type.optString("shortDetail", type.optString("detail")), type.optString("state") == "in",
                    type.optBoolean("completed"), teams.map { it.getJSONObject("team").getString("displayName") },
                    teams.map {
                        val team = it.getJSONObject("team")
                        team.optString("logo").takeUnless { url -> url.isBlank() || url == "null" }
                            ?: team.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()
                    },
                    teams.map { it.optString("score") }, networks)
            }.getOrNull()
        }
        require(events.length() == 0 || parsed.isNotEmpty()) { "Unsupported sports schedule response" }
        return parsed
    }
}

/** Event-first sports hub, backed by actual public schedules and provider EPG matches. */
class SportsScreen(context: Context, private val art: TvArtwork,
    private val scheduleLoader: (String) -> String = {
        TvArtwork.readUrl("https://site.api.espn.com/apis/site/v2/sports/$it/scoreboard").decodeToString()
    },
) : FrameLayout(context) {
    private var lastEventFocus: View? = null
    fun restoreEventFocus() { lastEventFocus?.requestFocus() }
    var onBack: () -> Unit = {}
    var onGuide: () -> Unit = {}
    var onEvent: (SportsEvent) -> Unit = {}
    var onPreviewEvent: (SportsEvent) -> Unit = {}
    fun showMatching() { status.text = "Finding available channels…" }
    fun finishMatching() { status.text = "Scores and schedules: ESPN  •  Matches TV guide listings and dedicated team channels" }
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(3)
    private var closed = false
    private var league = "All Sports"
    private var events = emptyList<SportsEvent>()
    private var failures = 0
    private var remaining = SportsFeed.leagues.size
    private var selectedId: String? = null
    private val backgroundArt = TvArtView(context, art)
    private val title = TvStyle.text(context, "The best seat in the house.", 28f)
    private val subtitle = TvStyle.text(context, "Live games, upcoming matchups and scores.", 14f)
    private val status = TvStyle.text(context, "Loading sports schedules…", 12f, TvStyle.muted)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val tabs = LinearLayout(context)
    init {
        setBackgroundColor(Color.BLACK)
        addView(backgroundArt, LayoutParams(-1, -1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xF5000000.toInt(),0xA8000000.toInt(),0x55000000))
        }, LayoutParams(-1,-1))
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(Color.BLACK,0xCC000000.toInt(),Color.TRANSPARENT))
        }
        addView(content, LayoutParams(-1,-1))
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TvStyle.button(context, "‹  Home") { onBack() }, LinearLayout.LayoutParams(context.dp(100),context.dp(40)))
        header.addView(TvStyle.text(context, "Sports",22f),LinearLayout.LayoutParams(0,-1,1f))
        header.addView(TvStyle.button(context, "TV Guide") { onGuide() },LinearLayout.LayoutParams(context.dp(100),context.dp(40)))
        content.addView(header,LinearLayout.LayoutParams(-1,context.dp(44)))
        (listOf("All Sports")+SportsFeed.leagues.keys).forEach { name ->
            tabs.addView(TvStyle.button(context,name) {
                league=name
                for(i in 0 until tabs.childCount)(tabs.getChildAt(i) as Button).let { it.isSelected=it.text==name }
                render()
            }.apply { isSelected=name==league },LinearLayout.LayoutParams(-2,context.dp(36)))
        }
        content.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled=false;addView(tabs) },
            LinearLayout.LayoutParams(-1,context.dp(42)))
        title.maxLines = 2
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        content.addView(title,LinearLayout.LayoutParams(-1,context.dp(76)))
        subtitle.maxLines=2
        content.addView(subtitle,LinearLayout.LayoutParams(-1,context.dp(42)))
        status.maxLines = 3
        content.addView(status,LinearLayout.LayoutParams(-1,-2))
        content.addView(ScrollView(context).apply { addView(rows);isVerticalScrollBarEnabled=false },LinearLayout.LayoutParams(-1,0,1f))
        for ((name,path) in SportsFeed.leagues) worker.execute {
            val result=runCatching { SportsFeed.parse(scheduleLoader(path),name) }
            handler.post {
                if (!closed) {
                    remaining--
                    if(result.isFailure) failures++
                    events=(events+result.getOrDefault(emptyList())).distinctBy { "${it.league}:${it.id}" }
                    render()
                }
            }
        }
        header.getChildAt(0).requestFocus()
    }
    private fun highlight(event: SportsEvent) {
        onPreviewEvent(event)
        selectedId = event.id
        title.text=event.title
        val whenText=SimpleDateFormat("EEE, MMM d  •  h:mm a",Locale.getDefault()).format(Date(event.start))
        subtitle.text="${event.league}  •  ${event.status}  •  $whenText" +
            event.networks.takeIf { it.isNotEmpty() }?.joinToString(prefix="  •  ").orEmpty()
        val team=event.teams.firstOrNull().orEmpty()
        backgroundArt.image={ art.teamBackdrop(team) { backgroundArt.invalidate() } }
        backgroundArt.fallback=""
    }
    private fun render() {
        val hadFocus=rows.hasFocus()
        val previous = selectedId
        rows.removeAllViews()
        val items=events.filter { league=="All Sports" || it.league==league }
        status.text=when {
            remaining>0 -> "Loading schedules…"
            failures==SportsFeed.leagues.size -> "Sports schedules unavailable. Open TV Guide to browse your sports channels."
            failures>0 -> "Some league schedules are unavailable. Scores and schedules: ESPN."
            else -> "Scores and schedules: ESPN  •  Matches TV guide listings and dedicated team channels"
        }
        val current=items.filter { !it.finished }.sortedWith(compareByDescending<SportsEvent>{it.live}.thenBy{it.start})
        if(current.isNotEmpty())shelf("Live & Upcoming",current)
        val finished=items.filter { it.finished }.sortedByDescending { it.start }
        if(finished.isNotEmpty())shelf("Latest Results",finished)
        if(items.isEmpty() && remaining==0) rows.addView(TvStyle.text(context,"No scheduled events available for this league.",16f))
        (items.firstOrNull { it.id == previous } ?: current.firstOrNull() ?: finished.firstOrNull())?.let(::highlight)
        if(hadFocus) rows.findViewWithTag<View>(previous)?.requestFocus()
    }
    private fun shelf(label:String, items:List<SportsEvent>) {
        rows.addView(TvStyle.text(context,label,16f),LinearLayout.LayoutParams(-1,context.dp(30)))
        val row=LinearLayout(context)
        items.take(20).forEach { event ->
            val card=LinearLayout(context).apply {
                orientation=LinearLayout.VERTICAL;isFocusable=true
                background=TvStyle.focusBackground(context,0xCC111820.toInt())
                setPadding(context.dp(12),context.dp(10),context.dp(12),context.dp(10))
                contentDescription="${event.title}, ${event.status}"
                tag = event.id
                setOnFocusChangeListener { _,focused -> if(focused)highlight(event) }
                setOnClickListener { lastEventFocus = this; highlight(event);onEvent(event) }
            }
            val badges=LinearLayout(context).apply { gravity=Gravity.CENTER }
            event.badges.take(2).forEachIndexed { i,url ->
                badges.addView(TeamBadgeView(context, url), LinearLayout.LayoutParams(0,context.dp(54),1f))
                if(i==0)badges.addView(TvStyle.text(context,if(event.live||event.finished)event.scores.joinToString(" – ")else"vs",14f))
            }
            card.addView(badges,LinearLayout.LayoutParams(-1,context.dp(54)))
            card.addView(TvStyle.text(context,event.title,14f).apply { maxLines=2 },LinearLayout.LayoutParams(-1,context.dp(40)))
            card.addView(TvStyle.text(context,"${event.league}  •  ${event.status}",11f,TvStyle.accent).apply { maxLines=1 })
            row.addView(card,LinearLayout.LayoutParams(context.dp(250),context.dp(136)).apply { rightMargin=context.dp(10) })
        }
        rows.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled=false;addView(row) },LinearLayout.LayoutParams(-1,context.dp(148)))
    }
    fun close() { closed=true;worker.shutdownNow();handler.removeCallbacksAndMessages(null) }
}

/** Each league response can replace the entire shelf while a badge is in flight.
 * Bind to the current ImageView so Coil cancels detached targets and redraws on delivery. */
internal class TeamBadgeView(context: Context, private val url: String) : ImageView(context) {
    private val retry = Runnable { if (isAttachedToWindow) requestBadge(false) }

    init {
        scaleType = ScaleType.FIT_CENTER
        if (url.isNotBlank()) requestBadge(true)
    }

    private fun requestBadge(canRetry: Boolean) {
        load(url) {
            size(context.dp(54))
            scale(Scale.FIT)
            allowRgb565(false)
            bitmapConfig(android.graphics.Bitmap.Config.ARGB_8888)
            listener(onError = { _, _ ->
                if (canRetry && isAttachedToWindow) postDelayed(retry, 1000)
            })
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(retry)
        super.onDetachedFromWindow()
    }
}
