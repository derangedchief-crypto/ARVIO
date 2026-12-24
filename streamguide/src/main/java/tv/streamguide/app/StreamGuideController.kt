package tv.streamguide.app

import android.content.Context
import android.view.ContextThemeWrapper
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import tv.streamguide.app.TvStyle.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
/**
 * StreamGuide's screen, owned by Hub's TV route. No Activity, Application,
 * classloader or second login: the host supplies its verified activation.
 */
class StreamGuideController(
    context: Context,
    private val credentials: ProviderCredentials,
    preferenceScope: String,
    private val authorized: (String?) -> Boolean,
    private val onExit: () -> Unit,
    private val onSignOut: () -> Unit,
    private val onFullscreenChanged: (Boolean) -> Unit = {},
    private val initialStreamUrl: String? = null,
    private val providerClient: XtreamClient = XtreamClient(),
    private val executor: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor(),
    private val onVoiceSearch: ((String) -> Unit) -> Unit = {},
    private val mobileControls: Boolean? = null,
    private val brandLogo: android.graphics.drawable.Drawable? = null,
    artworkMetadata: ((String) -> String)? = null,
    private val sportsScreenFactory: (Context, TvArtwork) -> SportsScreen = { ctx, art -> SportsScreen(ctx, art) },
    private val sportsMatcher: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor(),
    private val onPlaybackEvent: (String) -> Unit = {},
    private val initialChannelId: String? = null,
    private val sportsLogo: android.graphics.drawable.Drawable? = null,
    private val lineupWorker: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor(),
) : ContextThemeWrapper(context, R.style.AppTheme) {
    private var pendingHubTune = initialChannelId != null || initialStreamUrl != null
    private val handler = Handler(Looper.getMainLooper())
    private val logos = LogoStore()
    private val artwork = TvArtwork(artworkMetadata)
    private var sportsScreen: SportsScreen? = null
    private lateinit var repository: Repository
    private lateinit var root: FrameLayout
    private lateinit var screen: GuideScreen
    private lateinit var tvHome: TvHomeScreen
    private var homeVisible = true
    private lateinit var video: PlayerView
    private lateinit var overlay: PlaybackOverlay
    private lateinit var player: ExoPlayer
    private var destroyed = false
    private var renderedFrame = false
    private var capturingFrame = false
    private var captureGeneration = 0
    private val dialogs = mutableSetOf<Dialog>()
    val view: View get() = root
    private var account: ProviderAccount? = null
    private var channels = emptyList<Channel>()
    private var providerChannels = emptyList<Channel>()
    private var sortOrder = "provider"
    private var nextPrebufferSeconds = 0
    @Volatile private var tunePrebufferSeconds = 0
    private var stopManagementListener: () -> Unit = {}
    private var stopImageCacheOwner: () -> Unit = {}
    private var visibleChannels = emptyList<Channel>()
    private var guide = Guide(emptyList())
    private var favorites = mutableSetOf<String>()
    private var playingChannel: Channel? = null
    private var highlightedChannel: Channel? = null
    private var highlightedProgramme: Programme? = null
    private var group: String? = null
    private var filter = "all"
    private var searchQuery = ""
    private var fullscreen = false
    private var guideOverPlayback = false
    private var backPressed = false
    private var searchScreen: SearchScreen? = null
    private var playbackFromSearch = false
    private var busy = false
    private var resumePlayback = false
    private var playbackState = "Ready"
    private val hideControls = Runnable {
        if (fullscreen) { overlay.visibility = View.GONE; video.requestFocus() }
    }
    private val tick = object : Runnable {
        override fun run() {
            screen.refreshClock()
            tvHome.refreshClock()
            refreshDetails()
            updateOverlay()
            handler.postDelayed(this, 30000)
        }
    }

    init {
        repository = Repository(this, preferenceScope, providerClient)
        favorites = repository.favorites()
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        // Goldfish's host decoder mis-scales resolution changes. Real TVs retain their hardware decoder.
        if (android.os.Build.HARDWARE in listOf("ranchu", "goldfish")) {
            renderers.setMediaCodecSelector { mime, secure, tunneled ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneled).sortedBy {
                    if (it.name.startsWith("c2.android.") || it.name.startsWith("OMX.google.")) 0 else 1
                }
            }
        }
        val managedLoadControl = object : DefaultLoadControl() {
            override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
                guideStartBufferReady(parameters.bufferedDurationUs, tunePrebufferSeconds, parameters.rebuffering) &&
                    super.shouldStartPlayback(parameters)
            override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
                !guideStartBufferReady(parameters.bufferedDurationUs, tunePrebufferSeconds, parameters.rebuffering) ||
                    super.shouldContinueLoading(parameters)
        }
        player = ExoPlayer.Builder(this, renderers).setLoadControl(managedLoadControl).setMediaSourceFactory(
            DefaultMediaSourceFactory(this).setDataSourceFactory(
                DefaultHttpDataSource.Factory().setUserAgent("StreamGuide/0.2")
                    .setConnectTimeoutMs(15000).setReadTimeoutMs(20000).setAllowCrossProtocolRedirects(true),
            ),
        ).build()
        createUi()
        stopImageCacheOwner = GuideImageCaches.register(this) {
            logos.clearCache(); artwork.clearCache(); root.invalidate()
        }
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { renderedFrame = true; onPlaybackEvent("started") }
            override fun onPlaybackStateChanged(state: Int) {
                playbackState = when (state) {
                    Player.STATE_BUFFERING -> "Connecting…"
                    Player.STATE_READY -> if (player.playWhenReady) "Live playback" else "Paused"
                    Player.STATE_ENDED -> "Stream ended. Select the channel to reconnect."
                    else -> "Ready"
                }
                if (!busy && playingChannel != null) screen.status.text = playbackState
                updateOverlay()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { updateOverlay() }
            override fun onPlayerError(error: PlaybackException) {
                onPlaybackEvent("error")
                playbackState = "Playback failed (${error.errorCodeName}). Select the channel to retry."
                screen.status.text = playbackState
                if (fullscreen) showControls()
            }
        })
        stopManagementListener = repository.management.listen {
            handler.post {
                if (!destroyed && authorized(null)) {
                    // Metadata reads can involve the saved XMLTV cache: never parse it on the UI thread.
                    executor.execute {
                        val saved = runCatching { repository.saved(credentials) }.getOrNull()
                        handler.post { if (!destroyed && authorized(null) && saved != null) applySession(saved) }
                    }
                }
            }
        }
        handler.post(tick)
        signIn(credentials)
    }

    private fun createUi() {
        root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val key = desktopKey(event)
                return handleKeyEvent(key) || super.dispatchKeyEvent(key)
            }
        }.apply {
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
        }
        screen = GuideScreen(this, mobileControls ?: false, brandLogo, artwork)
        screen.keepCategoriesOpen = repository.keepCategoriesOpen
        screen.onHome = ::showTvHome
        screen.onSources = ::showSources
        screen.onSearch = ::showSearch
        screen.onGroup = { name -> group = name; filter = "all"; searchQuery = ""; filterChannels() }
        screen.onFavorites = { group = null; filter = "favorites"; searchQuery = ""; filterChannels() }
        screen.onHistory = { group = null; filter = "history"; searchQuery = ""; filterChannels() }
        screen.onFullscreen = { highlightedChannel?.let { tune(it); enterFullscreen() } }
        screen.grid.logos = logos
        screen.grid.onHighlight = { channel, programme ->
            highlightedChannel = channel
            highlightedProgramme = programme
            screen.showProgramme(channel, programme, channel.id in favorites)
        }
        screen.grid.onActivate = { channel, programme ->
            when {
                programme != null && programme.start > System.currentTimeMillis() -> showProgramme(channel, programme)
                playingChannel?.id == channel.id && player.playbackState != Player.STATE_IDLE &&
                    player.playbackState != Player.STATE_ENDED -> enterFullscreen()
                else -> tune(channel)
            }
        }
        screen.grid.onFavorite = ::toggleFavorite
        screen.grid.onLongPress = { channel ->
            sidePanel(channel.name, listOf(
                (if (channel.id in favorites) "Remove from favorites" else "Add to favorites") to { toggleFavorite(channel) },
            ))
        }
        video = (android.view.LayoutInflater.from(this).inflate(R.layout.player_surface, screen.previewSlot, false) as PlayerView).apply {
            player = this@StreamGuideController.player
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            isFocusable = true
            if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            visibility = View.GONE
            setOnClickListener { if (fullscreen) showControls() else enterFullscreen() }
        }
        screen.previewSlot.addView(video, 0, FrameLayout.LayoutParams(-1, -1))
        root.addView(screen, FrameLayout.LayoutParams(-1, -1))
        tvHome = TvHomeScreen(this, logos, brandLogo, artwork, lineupWorker,
            repository.onNowIds(), repository::saveOnNow).apply {
            onSports = ::showSports
            onHub = ::returnToHub
            onGuide = ::showTvGuide
            onSearch = ::showSearch
            onSettings = ::showSources
            onWatch = { channel -> tune(channel); enterFullscreen() }
        }
        root.addView(tvHome, FrameLayout.LayoutParams(-1, -1))
        screen.visibility = View.GONE
        screen.previewSlot.removeView(video)
        tvHome.backdrop.addView(video, FrameLayout.LayoutParams(-1, -1))
        tvHome.focusNavigation()
        overlay = PlaybackOverlay(this).apply {
            onGuide = { exitFullscreen(openGuide = true) }
            onPause = {
                if (player.playWhenReady) player.pause() else player.play()
                updateOverlay()
            }
            onFavorite = { playingChannel?.let(::toggleFavorite) }
            onSettings = ::showSources
            onChannel = { tune(it); showControls() }
        }
    }

    private fun rebuildLibrary() {
        channels = managedGuideChannels(providerChannels, repository.management.read(), sortOrder)
        if (group != null && channels.none { it.group == group }) group = null
        screen.setGroups(channels.map { it.group }.distinct())
        searchScreen?.submit(channels, guide)
        filterChannels()
        tvHome.submit(channels, guide, favorites, repository.history(), loadingGuide = busy)
    }

    private fun moveVideoTo(slot: FrameLayout) {
        (video.parent as? android.view.ViewGroup)?.removeView(video)
        slot.addView(video, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showTvHome() {
        guideOverPlayback = false
        closeSports()
        homeVisible = true
        screen.visibility = View.GONE
        tvHome.visibility = View.VISIBLE
        moveVideoTo(tvHome.backdrop)
        tvHome.submit(channels, guide, favorites, repository.history(), loadingGuide = busy)
        tvHome.focusNavigation()
    }

    private fun showTvGuide() {
        showTvGuide(clearFrame = true)
    }

    private fun showTvGuide(clearFrame: Boolean) {
        if (clearFrame) clearLastFrame()
        closeSports()
        homeVisible = false
        tvHome.visibility = View.GONE
        screen.visibility = View.VISIBLE
        moveVideoTo(screen.previewSlot)
        screen.closePanels()
        screen.grid.requestFocus()
    }

    private fun closeSports() {
        sportsScreen?.let { it.close(); root.removeView(it) }
        sportsScreen = null
    }

    private fun showSports() {
        closeSports()
        val matchCache = mutableMapOf<SportsEvent, List<Channel>>()
        val pending = mutableMapOf<SportsEvent, MutableList<(List<Channel>) -> Unit>>()
        var cachedChannels = channels
        var cachedGuide = guide
        var selection = 0
        lateinit var sports: SportsScreen
        fun findMatches(event: SportsEvent, ready: (List<Channel>) -> Unit) {
            if (cachedChannels !== channels || cachedGuide !== guide) {
                matchCache.clear()
                cachedChannels = channels
                cachedGuide = guide
            }
            matchCache[event]?.let { ready(it); return }
            pending[event]?.let { it.add(ready); return }
            pending[event] = mutableListOf(ready)
            val lineup = channels
            val listings = guide
            sportsMatcher.execute {
                val matches = event.matchingChannels(lineup, listings)
                handler.post {
                    val callbacks = pending.remove(event).orEmpty()
                    if (!destroyed && sportsScreen === sports) {
                        if (channels === lineup && guide === listings) {
                            matchCache[event] = matches
                            callbacks.forEach { it(matches) }
                        } else {
                            callbacks.forEach { findMatches(event, it) }
                        }
                    }
                }
            }
        }
        fun playMatch(channel: Channel) {
            if (sportsScreen !== sports || fullscreen || !authorized(channel.url) ||
                channels.none { it.id == channel.id && it.url == channel.url }) return
            tune(channel)
            if (playingChannel == channel) enterFullscreen()
        }
        fun select(event: SportsEvent, autoplay: Boolean) {
            val request = ++selection
            sports.showMatching()
            findMatches(event) { matches ->
                if (request == selection && !fullscreen) {
                    sports.finishMatching()
                    if (autoplay && matches.size == 1) playMatch(matches.single())
                    else sports.showPicker(event, matches, ::playMatch)
                }
            }
        }
        sports = sportsScreenFactory(this, artwork).apply {
            logo = sportsLogo ?: brandLogo?.constantState?.newDrawable()
            onBack = ::showTvHome
            onGuide = ::showTvGuide
            onPreviewEvent = { event ->
                selection++
                finishMatching()
                findMatches(event) {}
            }
            onEvent = { select(it, true) }
            onChannels = { select(it, false) }
        }
        sportsScreen = sports
        tvHome.visibility = View.GONE
        root.addView(sports, FrameLayout.LayoutParams(-1, -1))
    }

    private fun filterChannels() {
        val recent = repository.history()
        visibleChannels = channels.filter {
            (group == null || group == it.group) &&
                (filter != "favorites" || it.id in favorites) &&
                (filter != "history" || it.id in recent) &&
                (searchQuery.isBlank() || it.name.contains(searchQuery, true))
        }.let { list -> if (filter == "history") list.sortedBy { recent.indexOf(it.id) } else list }
        val key = group?.let { "group:$it" } ?: filter
        val label = if (searchQuery.isNotBlank()) "Search: $searchQuery" else group ?: when (filter) {
            "favorites" -> "Favorites"
            "history" -> "History"
            else -> "All channels"
        }
        screen.setFilter(key, label, visibleChannels.size)
        screen.grid.submit(visibleChannels, guide, favorites, playingChannel?.id)
        updateRecent()
    }

    private fun tune(channel: Channel) {
        if (destroyed || account == null || !XtreamProvider.permitsStream(channel.url) || !authorized(channel.url)) return
        pendingHubTune = false
        clearLastFrame()
        renderedFrame = false
        playingChannel = channel
        tunePrebufferSeconds = nextPrebufferSeconds
        onPlaybackEvent("tune")
        repository.lastChannel = channel.id
        repository.recordHistory(channel.id)
        player.setMediaItem(MediaItem.fromUri(channel.url))
        player.prepare()
        player.play()
        video.visibility = View.VISIBLE
        screen.setPreviewActive(true)
        screen.grid.submit(visibleChannels, guide, favorites, channel.id)
        screen.grid.selectChannel(channel.id)
        playbackState = "Connecting to ${channel.name}…"
        screen.status.text = playbackState
        updateRecent()
        updateOverlay()
    }

    private fun toggleFavorite(channel: Channel) {
        repository.management.toggleFavorite(channel.id)
        favorites = repository.favorites()
        tvHome.submit(channels, guide, favorites, repository.history())
        filterChannels()
        refreshDetails()
        updateOverlay()
    }

    private fun refreshDetails() {
        val item = highlightedChannel ?: return
        val programme = highlightedProgramme
        screen.showProgramme(item, programme, item.id in favorites)
    }

    private fun updateRecent() {
        val ids = repository.history()
        overlay.setRecent(ids.mapNotNull { id -> channels.firstOrNull { it.id == id } }.filter { it.id != playingChannel?.id })
    }

    private fun updateOverlay() {
        val item = playingChannel ?: return
        overlay.update(item, guide.now(item, System.currentTimeMillis()), item.id in favorites, player.playWhenReady, playbackState)
    }

    private fun libraryMessage(): String = when {
        channels.isEmpty() -> "No live channels returned by ${XtreamProvider.HOST}"
        else -> "OK: watch / full screen    •    ← →: programmes    •    Menu: channel options"
    }

    private fun showSearch() {
        if (searchScreen != null) return
        searchScreen = SearchScreen(this, repository, logos, onVoiceSearch, artwork = artwork).apply {
            onChannel = { channel ->
                tune(channel)
                playbackFromSearch = true
                visibility = View.GONE
                enterFullscreen()
            }
            onProgramme = { channel, programme -> showProgramme(channel, programme) }
            submit(channels, guide)
        }.also {
            root.addView(it, FrameLayout.LayoutParams(-1, -1))
            it.focusSearch()
        }
    }

    private fun sidePanel(title: String, items: List<Pair<String, () -> Unit>>, description: String? = null) {
        handler.removeCallbacks(hideControls)
        val dialog = Dialog(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(TvStyle.rail)
            setPadding(dp(18), dp(28), dp(18), dp(22))
        }
        content.addView(TvStyle.text(this, title, 24f), LinearLayout.LayoutParams(-1, dp(54)))
        description?.let {
            content.addView(TvStyle.text(this, it, 14f, TvStyle.muted), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
        }
        val choices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        items.forEach { (label, action) ->
            choices.addView(TvStyle.button(this, label) { dialog.dismiss(); action() },
                LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(4) })
        }
        content.addView(ScrollView(this).apply { addView(choices) }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(TvStyle.button(this, "Back") { dialog.dismiss() }, LinearLayout.LayoutParams(-1, dp(44)))
        dialog.setContentView(content)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setGravity(Gravity.END)
            setLayout(dp(330), -1)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(.45f)
        }
        dialogs.add(dialog)
        dialog.setOnDismissListener { dialogs.remove(dialog); if (fullscreen && !destroyed) showControls() }
        dialog.show()
        dialog.window?.setLayout(dp(330), -1)
        choices.getChildAt(0)?.requestFocus()
    }

    private fun showSources() {
        if (busy) { toast("An import is already running"); return }
        sidePanel("Settings", listOf(
            "Keep Categories sidebar open: ${if (repository.keepCategoriesOpen) "On" else "Off"}" to {
                repository.keepCategoriesOpen = !repository.keepCategoriesOpen
                screen.keepCategoriesOpen = repository.keepCategoriesOpen
                showSources()
            },
            "Refresh channels and guide" to { refresh() },
            "Sign out" to {
                resetPlayback()
                repository.signOut()
                onSignOut()
            },
        ), "${XtreamProvider.HOST}\n${account?.username.orEmpty()}\n${account?.status.orEmpty()}")
    }

    private fun showChannelOptions() {
        val channel = if (fullscreen) playingChannel else highlightedChannel
        if (channel == null) { showSources(); return }
        sidePanel(channel.name, listOf(
            "Watch channel" to { tune(channel); enterFullscreen() },
            (if (channel.id in favorites) "Remove from favorites" else "Add to favorites") to { toggleFavorite(channel) },
            "Programme schedule" to { showSchedule(channel) },
            "Jump to now" to { screen.grid.goToNow(); if (fullscreen) exitFullscreen() },
            "Settings" to { showSources() },
        ))
    }

    private fun showProgramme(channel: Channel, programme: Programme) {
        val dialog = Dialog(this)
        dialog.setContentView(ProgrammeScreen(this, channel, programme, artwork,
            onWatch = { dialog.dismiss(); tune(channel); enterFullscreen() },
            onSchedule = { dialog.dismiss(); showSchedule(channel) },
            onClose = { dialog.dismiss() }))
        track(dialog).show()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(-1, -1)
            addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun showSchedule(channel: Channel) {
        val programmes = guide.schedule(channel, System.currentTimeMillis())
        val format = SimpleDateFormat("EEE HH:mm", Locale.getDefault())
        sidePanel(channel.name, programmes.map { p ->
            "${format.format(Date(p.start))}  ${p.title}" to { showProgramme(channel, p) }
        }, if (programmes.isEmpty()) "No provider listings. Try Refresh in Settings." else "Programme schedule")
    }

    private fun refresh() {
        runTask("Refreshing provider…", { repository.refresh() }) { session ->
            applySession(session)
        }
    }

    private fun applySession(session: ProviderSession) {
        account = session.account
        providerChannels = session.channels
        guide = session.guide
        favorites = repository.favorites()
        rebuildLibrary()
        screen.status.text = session.guideWarning ?: libraryMessage()
    }

    private fun openHubChannel(finalList: Boolean = false) {
        if (!pendingHubTune || destroyed || !authorized(null)) return
        // Hub and the guide use different channel keys. Resolve against the active,
        // managed lineup only; never play a URL supplied by a navigation argument.
        val id = initialChannelId?.takeIf { it.startsWith("xtream:") }
            ?.substringAfter(':')?.toLongOrNull()?.takeIf { it > 0 }
        val channel = if (id != null) {
            channels.firstOrNull { it.url.endsWith("/$id.ts") || it.url.endsWith("/$id.m3u8") }
        } else {
            channels.firstOrNull { it.url == initialStreamUrl || it.id == initialChannelId }
        }
        if (channel == null) {
            if (finalList) {
                pendingHubTune = false
                toast("This channel is unavailable")
            }
            return
        }
        tune(channel)
        if (playingChannel == channel) {
            homeVisible = false // Back restores the guide, with tune()'s selection.
            enterFullscreen()
        }
    }

    private fun signIn(credentials: ProviderCredentials) {
        if (busy || destroyed || !authorized(null)) return
        busy = true
        var displayed: ProviderSession? = null
        repository.cached(credentials)?.let {
            displayed = it
            applySession(it)
            screen.grid.selectChannel(repository.lastChannel)
            if (pendingHubTune) handler.post { openHubChannel() }
        }
        screen.status.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        screen.status.text = "Loading channels…"
        executor.execute {
            val result = runCatching { repository.signIn(credentials) { available ->
                handler.post {
                    if (!destroyed && authorized(null)) {
                        val first = channels.isEmpty()
                        if (displayed?.guide !== available.guide || displayed?.channels != available.channels) {
                            applySession(available)
                        }
                        displayed = available
                        screen.status.visibility = View.GONE
                        if (first) {
                            screen.grid.selectChannel(repository.lastChannel)
                            if (!homeVisible) screen.grid.requestFocus()
                        }
                        openHubChannel()
                    }
                }
            } }
            handler.post {
                if (destroyed || !authorized(null)) return@post
                busy = false
                result.onSuccess {
                    if (displayed !== it || it.guide.count == 0) applySession(it)
                    else screen.status.text = it.guideWarning ?: libraryMessage()
                    screen.status.visibility = if (it.guideWarning == null) View.GONE else View.VISIBLE
                    if (!homeVisible && searchScreen == null && !screen.hasFocus()) screen.grid.requestFocus()
                    openHubChannel(finalList = true)
                }.onFailure {
                    screen.status.text = providerError(it)
                    if (channels.isNotEmpty()) {
                        screen.status.visibility = View.VISIBLE
                        screen.status.text = "Using saved channels and guide. Refresh unavailable; try again in Settings."
                        return@onFailure
                    }
                    track(AlertDialog.Builder(this).setTitle("Provider unavailable")
                        .setMessage(providerError(it))
                        .setNegativeButton("Home") { _, _ -> onExit() }
                        .setPositiveButton("Retry") { _, _ -> signIn(credentials) }.create()).show()
                }
            }
        }
    }

    private fun providerError(error: Throwable): String = when (error) {
        is ProviderFailure -> error.userMessage
        is java.net.SocketTimeoutException -> "The provider timed out. Please try again."
        is java.net.UnknownHostException -> "The provider host could not be reached."
        else -> "Unable to connect securely to the provider. Please try again."
    }
    private fun resetPlayback() {
        stopPlayback()
        highlightedChannel = null
        highlightedProgramme = null
    }

    private fun stopPlayback() {
        guideOverPlayback = false
        if (playingChannel != null) onPlaybackEvent("stop")
        resumePlayback = false
        playingChannel = null
        player.pause()
        player.stop()
        player.clearMediaItems()
        video.visibility = View.GONE
        screen.setPreviewActive(false)
        screen.grid.submit(visibleChannels, guide, favorites, null)
        playbackState = "Stopped"
        if (!busy) screen.status.text = playbackState
    }

    private fun <T> runTask(message: String, work: () -> T, done: (T) -> Unit) {
        if (busy) { toast("Please wait for the current import"); return }
        busy = true
        screen.status.text = message
        executor.execute {
            val result = runCatching(work)
            handler.post {
                if (destroyed || !authorized(null)) return@post
                busy = false
                result.onSuccess(done).onFailure { error ->
                    screen.status.text = providerError(error)
                    track(AlertDialog.Builder(this).setTitle("Provider unavailable").setMessage(providerError(error)).setPositiveButton("OK", null).create()).show()
                }
            }
        }
    }

    private fun enterFullscreen() {
        if (fullscreen) return
        if (player.mediaItemCount == 0) { highlightedChannel?.let(::tune) ?: toast("Select a channel first"); if (player.mediaItemCount == 0) return }
        fullscreen = true
        guideOverPlayback = false
        onFullscreenChanged(true)
        (video.parent as? android.view.ViewGroup)?.removeView(video)
        tvHome.visibility = View.GONE
        screen.visibility = View.GONE
        sportsScreen?.visibility = View.GONE
        root.addView(video, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        showControls()
    }

    private fun showControls() {
        if (destroyed || !fullscreen) return
        updateOverlay()
        overlay.visibility = View.VISIBLE
        overlay.guideButton.requestFocus()
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, 7000)
    }

    private fun exitFullscreen(openGuide: Boolean = false) {
        if (!fullscreen) return
        fullscreen = false
        onFullscreenChanged(false)
        handler.removeCallbacks(hideControls)
        root.removeView(overlay)
        root.removeView(video)
        if (openGuide) {
            playbackFromSearch = false
            searchScreen?.let { it.close(); root.removeView(it) }
            searchScreen = null
            showTvGuide()
            guideOverPlayback = true
        } else if (sportsScreen != null) {
            moveVideoTo(screen.previewSlot)
            sportsScreen?.visibility = View.VISIBLE
            sportsScreen?.restoreEventFocus()
        } else if (homeVisible) showTvHome() else showTvGuide(clearFrame = false)
        if (!openGuide && playbackFromSearch) {
            playbackFromSearch = false
            searchScreen?.visibility = View.VISIBLE
            searchScreen?.restoreResultFocus()
        }
    }

    fun onBackPressed() {
        if (destroyed) return
        if (!fullscreen && sportsScreen?.dismissPicker() == true) return
        pendingHubTune = false
        if (guideOverPlayback && !fullscreen && !homeVisible && player.mediaItemCount > 0) {
            if (searchScreen != null) finishBackNavigation() else enterFullscreen()
            return
        }
        if (capturingFrame) return
        if (renderedFrame && playingChannel != null) {
            captureLastFrame {
                stopPlayback()
                finishBackNavigation()
            }
            return
        }
        if (playingChannel != null || player.mediaItemCount > 0) stopPlayback()
        finishBackNavigation()
    }

    private fun finishBackNavigation() {
        if (fullscreen) { exitFullscreen(); return }
        if (sportsScreen != null) { showTvHome(); return }
        searchScreen?.let {
            it.close()
            root.removeView(it)
            searchScreen = null
            if (homeVisible) tvHome.focusNavigation() else screen.closePanels()
            return
        }
        if (!homeVisible) {
            if (screen.backFromPanels()) return
            showTvHome()
            return
        }
        returnToHub()
    }

    private fun clearLastFrame() {
        captureGeneration++
        capturingFrame = false
        tvHome.setLastFrame(null)
    }

    /** Copy only a displayed frame. Audio stops immediately; failed/slow copies never block Back. */
    private fun captureLastFrame(done: () -> Unit) {
        player.pause()
        renderedFrame = false
        val texture = video.videoSurfaceView as? android.view.TextureView
        if (texture != null) {
            if (texture.isAvailable && texture.width > 0 && texture.height > 0) {
                val scale = minOf(1f, 960f / texture.width, 540f / texture.height)
                val frame = runCatching {
                    texture.getBitmap((texture.width * scale).toInt().coerceAtLeast(1),
                        (texture.height * scale).toInt().coerceAtLeast(1))
                }.getOrNull()
                if (frame != null) tvHome.setLastFrame(frame)
            }
            done()
            return
        }
        val surface = video.videoSurfaceView as? android.view.SurfaceView
        if (surface == null || !surface.holder.surface.isValid || surface.width <= 0 || surface.height <= 0) {
            done()
            return
        }
        val scale = minOf(1f, 960f / surface.width, 540f / surface.height)
        val bitmap = android.graphics.Bitmap.createBitmap(
            (surface.width * scale).toInt().coerceAtLeast(1),
            (surface.height * scale).toInt().coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888)
        val generation = ++captureGeneration
        capturingFrame = true
        fun finish() {
            if (!destroyed && capturingFrame && generation == captureGeneration) {
                capturingFrame = false
                done()
            }
        }
        val timeout = Runnable { finish() }
        handler.postDelayed(timeout, 180)
        try {
            android.view.PixelCopy.request(surface, bitmap, { result ->
                handler.removeCallbacks(timeout)
                if (!destroyed && capturingFrame && generation == captureGeneration &&
                    result == android.view.PixelCopy.SUCCESS) {
                    tvHome.setLastFrame(bitmap)
                } else bitmap.recycle()
                finish()
            }, handler)
        } catch (_: IllegalArgumentException) {
            handler.removeCallbacks(timeout)
            bitmap.recycle()
            finish()
        }
    }

    private fun returnToHub() {
        if (destroyed) return
        close()
        onExit()
    }

    private fun handleKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) backPressed = true
            if (event.action == KeyEvent.ACTION_UP) {
                val handledPress = backPressed
                backPressed = false
                if (handledPress && !event.isCanceled) onBackPressed()
            }
            return true
        }
        if (account == null) return false
        if (searchScreen?.visibility == View.VISIBLE) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU -> { showChannelOptions(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (player.playWhenReady) player.pause() else player.play(); updateOverlay(); return true }
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    changeChannel(if (event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP) 1 else -1)
                    return true
                }
            }
            if (fullscreen) {
                val direction = event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
                if (direction && overlay.visibility != View.VISIBLE) { showControls(); return true }
                handler.removeCallbacks(hideControls)
                handler.postDelayed(hideControls, 7000)
            }
        }
        return false
    }

    private fun changeChannel(delta: Int) {
        if (visibleChannels.isEmpty()) return
        val index = visibleChannels.indexOfFirst { it.id == playingChannel?.id }
        tune(visibleChannels[Math.floorMod(index + delta, visibleChannels.size)])
        if (fullscreen) showControls()
    }

    fun onStop() {
        if (destroyed) return
        backPressed = false
        resumePlayback = player.playWhenReady
        player.pause()
    }

    fun onStart() {
        if (!destroyed && ::player.isInitialized && resumePlayback && authorized(playingChannel?.url)) player.play()
    }

    fun close() {
        if (destroyed) return
        clearLastFrame()
        destroyed = true
        stopManagementListener()
        stopImageCacheOwner()
        searchScreen?.close()
        closeSports()
        artwork.close()
        handler.removeCallbacksAndMessages(null)
        dialogs.toList().forEach { it.dismiss() }
        dialogs.clear()
        video.player = null
        player.release()
        logos.close()
        executor.shutdownNow()
        lineupWorker.shutdownNow()
        sportsMatcher.shutdownNow()
        onFullscreenChanged(false)
    }

    /** Host revocation is immediate, including while a request is in flight. */
    fun revoke() {
        if (destroyed) return
        resumePlayback = false
        resetPlayback()
        close()
        onExit()
    }

    /** Host settings are observed live; a buffer edit takes effect on the next tune only. */
    fun updateHostSettings(sort: String, prebufferSeconds: Int, preferences: Map<String,String>) {
        if (destroyed) return
        nextPrebufferSeconds = prebufferSeconds.takeIf { it in listOf(0,2,5,10) } ?: 0
        if (sortOrder != sort) { sortOrder = sort; rebuildLibrary() }
        fun language(value: String?) = when (value) {
            "English" -> "en"; "French" -> "fr"; "Spanish" -> "es"; "German" -> "de"
            "Italian" -> "it"; "Portuguese" -> "pt"; else -> null
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(language(preferences["default_audio_language"]))
            .setPreferredTextLanguage(language(preferences["default_subtitle"]))
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, preferences["default_subtitle"] in listOf(null,"Off"))
            .build()
        video.subtitleView?.setFractionalTextSize(when(preferences["subtitle_size"]) {
            "Small" -> .04f; "Large" -> .065f; else -> .0533f
        })
    }

    private fun track(dialog: Dialog): Dialog {
        dialogs.add(dialog)
        dialog.setOnDismissListener { dialogs.remove(dialog) }
        return dialog
    }

    private fun padded(view: View) = LinearLayout(this).apply {
        setPadding(dp(24), dp(8), dp(24), 0)
        addView(view, LinearLayout.LayoutParams(-1, -2))
    }
    private fun toast(message: String) { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
}
