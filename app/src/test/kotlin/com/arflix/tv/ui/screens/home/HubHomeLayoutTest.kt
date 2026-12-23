package com.arflix.tv.ui.screens.home

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import com.arflix.tv.util.DeviceType
import com.arflix.tv.util.LocalDeviceType
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import com.arflix.tv.ui.screens.player.HubPlaybackControls
import com.arflix.tv.ui.screens.player.PlaybackAction
import com.arflix.tv.ui.screens.player.TitleLoadingOverlay
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.arflix.tv.data.model.Category
import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.model.Episode
import com.arflix.tv.ui.screens.details.DetailsContent
import com.arflix.tv.ui.screens.details.FocusSection
import com.arflix.tv.ui.components.AppTopBar
import com.arflix.tv.ui.components.SidebarItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

class HubFixtureApplication : Application(), coil.ImageLoaderFactory {
    override fun newImageLoader() = coil.ImageLoader.Builder(this)
        .components {
            add(coil.intercept.Interceptor { chain ->
                val path = (chain.request.data as? File)?.toURI()?.let { "file://${it.path}" }
                    ?: chain.request.data.toString()
                if (!path.startsWith("file://")) return@Interceptor chain.proceed(chain.request)
                val bitmap = android.graphics.BitmapFactory.decodeFile(path.removePrefix("file://"))
                coil.request.SuccessResult(android.graphics.drawable.BitmapDrawable(resources, bitmap),
                    chain.request, coil.decode.DataSource.MEMORY_CACHE)
            })
        }.build()
}

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], application = HubFixtureApplication::class, qualifiers = "w960dp-h540dp-land-mdpi")
class HubHomeLayoutTest {
    @get:Rule val compose = createComposeRule()
    @org.junit.Before fun useLocalFixtureLoader() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HubFixtureApplication>()
        coil.Coil.setImageLoader(app.newImageLoader())
    }
    @org.junit.After fun resetLoader() = coil.Coil.reset()

    @Test fun savedCollectionUrlsDecodeOffline() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HubFixtureApplication>()
        val loader = coil.ImageLoader.Builder(app)
            .components { add(com.arflix.tv.util.CollectionCoverInterceptor) }.build()
        val manifest = com.arflix.tv.data.repository.CollectionTemplateManifest
        val bundled = manifest.entries.filter { manifest.bundledCover(it.coverImageUrl) != null }
        assertEquals(33, bundled.size)
        assertEquals(null, manifest.bundledCover("https://example.org/Marvel.jpg"))
        try {
            val results = java.util.concurrent.ConcurrentHashMap<String, coil.request.ImageResult>()
            for (cover in bundled) {
                loader.enqueue(coil.request.ImageRequest.Builder(app)
                    .data(cover.coverImageUrl).networkCachePolicy(coil.request.CachePolicy.DISABLED)
                    .listener(onError = { _, result -> results[cover.title] = result },
                        onSuccess = { _, result -> results[cover.title] = result })
                    .size(320, 180).build())
            }
            compose.waitUntil(15000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                results.size == bundled.size
            }
            for ((title, result) in results) {
                if (result is coil.request.ErrorResult) throw AssertionError(title, result.throwable)
                assertEquals(coil.decode.DataSource.DISK, (result as coil.request.SuccessResult).dataSource)
            }
        } finally { loader.shutdown() }
    }
    private val art = System.getenv("HUB_FIXTURE_DIR")
    private val items = listOf("Dune: Part Two", "Severance", "F1", "The Wild Robot", "The Bear", "Interstellar").mapIndexed { i, title ->
        val url = art?.let { "file://$it/a$i-1.jpg" }.orEmpty()
        MediaItem(i+1, title, year = "2024", duration = "2h 46m", imdbRating = "8.5", genreIds = listOf(878, 12),
            image = url, backdrop = if (art != null && i == 0) "file://$art/a0-3.jpg" else url)
    }
    private fun fixture(name: String) = art?.let { File(it, name) }?.takeIf { it.exists() }?.let { "file://${it.path}" }
    private fun shelf(vararg titles: Pair<Int, String>) = titles.map { (index, title) ->
        val url = fixture("a$index-1.jpg").orEmpty()
        MediaItem(index + 1, title, image = url, backdrop = url)
    }
    private val films = listOf(items.first()) + shelf(2 to "F1", 3 to "The Wild Robot", 5 to "Interstellar",
        9 to "Spider-Verse", 6 to "Inception")
    private val shows = shelf(1 to "Severance", 4 to "The Bear", 16 to "Game of Thrones",
        18 to "Stranger Things", 19 to "The Last of Us", 20 to "Wednesday").map { it.copy(mediaType = MediaType.TV) }
    private val rows = listOf(
        Category("row0", "Trending Movies", films), Category("row1", "TV Shows", shows),
        Category("row2", "Anime", shelf(25 to "Attack on Titan", 26 to "Demon Slayer", 27 to "Naruto", 28 to "Jujutsu Kaisen")),
        Category("row3", "K-Dramas", shelf(36 to "Squid Game", 38 to "Sweet Home", 39 to "Business Proposal")),
        Category("row4", "Family Movies", shelf(15 to "Coco", 32 to "Minions", 45 to "Zootopia 2"))
    )
    private val titleArt = art?.let { File(it, "h6-title.png") }?.takeIf { it.exists() }
        ?.let { mapOf("${items.first().mediaType}_1" to "file://${it.path}") }.orEmpty()

    // Wall time includes the Robolectric input harness and Compose synchronization.
    // Reuse the mounted screen so startup, fixture decoding and navigation are excluded.
    private fun measureInput(label: String, count: () -> Int, action: () -> Unit) {
        if (System.getenv("HUB_INPUT_BENCH") != "1") return
        val samples = List(26) {
            val expected = compose.runOnIdle(count) + 1
            val elapsed = kotlin.system.measureNanoTime {
                action()
                compose.waitForIdle()
            }
            compose.runOnIdle { assertEquals(expected, count()) }
            elapsed
        }.drop(5).sorted()
        println("INPUT_BENCH $label n=${samples.size} medianMs=${samples[10] / 1e6} p95Ms=${samples[19] / 1e6}")
    }

    private fun capture(name: String) {
        if (art == null) return
        val scan = when (name) {
            "hub-tv" -> 324 to 60
            "hub-phone" -> 210 to 30
            "picker-photos" -> 250 to 120
            else -> null
        }
        if (scan != null) compose.waitUntil(timeoutMillis = 8000) {
            val frame = compose.onRoot().captureToImage().asAndroidBitmap()
            (scan.second until scan.second + 100).map { frame.getPixel(it, scan.first) }.distinct().size > 32
        }
        compose.mainClock.advanceTimeBy(500)
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(art, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun activationIsUsableAtTvHeight() {
        activation("hub-activation")
    }

    @Test @Config(qualifiers = "w384dp-h854dp-port-mdpi")
    fun phoneActivation() = activation("hub-activation-phone")

    private fun activation(name: String) {
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalInspectionMode provides true
            ) {
                com.arflix.tv.ui.screens.xtreamgate.XtreamGateContent(
                    com.arflix.tv.ui.screens.xtreamgate.XtreamGateUiState(),
                    onActivationCodeChange = {}, onSubmit = {}
                )
            }
        }
        compose.onNodeWithText("Activate").assertIsDisplayed()
        capture(name)
    }

    @Test fun illustratedPicker() = picker(false, false, false)
    @Test fun tvPlayerControls() = playerControls(false)
    @Test @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    fun mobilePlayerControls() = playerControls(true)

    @Test fun loadingHasAnImmediateCancelAction() {
        var cancelled = false
        compose.setContent {
            TitleLoadingOverlay("Dune: Part Two", items.first().backdrop, { cancelled = true })
        }
        compose.onNodeWithText("Loading your title…").assertIsDisplayed()
        compose.onNodeWithText("Dune: Part Two").assertIsDisplayed()
        capture("hub-loading")
        compose.onNodeWithContentDescription("Cancel").performTouchInput { click() }
        compose.runOnIdle { assertEquals(true, cancelled) }
    }

    private fun playerControls(phone: Boolean) {
        val play = FocusRequester()
        val timeline = FocusRequester()
        val cc = FocusRequester()
        var toggled = 0
        var skipped = 0L
        var caption = false
        var preview = 0L
        var committed = 0L
        val actions = buildList {
            add(PlaybackAction(Icons.Default.ClosedCaption, "Audio & Subtitles", cc) { caption = true })
            add(PlaybackAction(Icons.Default.Tune, "Subtitle Settings", FocusRequester()) {})
            add(PlaybackAction(Icons.Default.Folder, "Sources", FocusRequester()) {})
            add(PlaybackAction(Icons.Default.AspectRatio, "Aspect: Fit", FocusRequester()) {})
            if (phone) add(PlaybackAction(Icons.Default.PictureInPicture, "Picture in Picture", FocusRequester()) {})
        }
        compose.setContent {
            val input = androidx.compose.ui.platform.LocalInputModeManager.current
            if (!phone) androidx.compose.runtime.SideEffect {
                input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (art != null) {
                    val bitmap = remember { android.graphics.BitmapFactory.decodeFile("$art/a0-3.jpg").asImageBitmap() }
                    Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                HubPlaybackControls("Dune: Part Two", "2024  ·  4K", phone, true, 3310000L, 9960000L,
                    actions, play, timeline, {}, { toggled++ }, { skipped += it },
                    { preview = it }, { committed = preview }, {}, {}) {
                    if (!phone) androidx.compose.material3.Text("10:22 PM", color = Color.White)
                }
            }
        }
        if (!phone) compose.runOnIdle { play.requestFocus() }
        val pause = compose.onNodeWithContentDescription("Pause")
        pause.assertIsDisplayed()
        capture(if (phone) "hub-player-phone" else "hub-player-tv")
        if (phone) {
            pause.performTouchInput { click() }
            compose.onNodeWithContentDescription("Forward 10s").performTouchInput { click() }
            compose.onNodeWithContentDescription("Playback position").performTouchInput { click(center) }
            compose.runOnIdle { org.junit.Assert.assertTrue(committed in 4900000L..5050000L) }
            compose.onNodeWithContentDescription("Audio & Subtitles").performTouchInput { click() }
        } else {
            pause.assertIsFocused()
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter); pressKey(Key.DirectionRight) }
            compose.onNodeWithContentDescription("Forward 10s").assertIsFocused()
            compose.onRoot().performKeyInput { pressKey(Key.Enter); pressKey(Key.DirectionDown) }
            compose.onNodeWithContentDescription("Playback position").assertIsFocused()
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.Enter) }
        }
        compose.runOnIdle {
            assertEquals(1, toggled)
            assertEquals(10000L, skipped)
            assertEquals(true, caption)
        }
    }
    @Test fun photoPicker() = picker(false, true, false)
    @Test fun managePicker() = picker(false, false, true)
    @Test @Config(qualifiers = "w390dp-h844dp-port-mdpi")
    fun mobilePicker() = picker(true, false, false)
    @Test @Config(qualifiers = "w360dp-h740dp-port-mdpi")
    fun fullMobilePicker() = picker(true, false, false, full = true)
    @Test fun fullTvPicker() = picker(false, false, false, full = true)

    @Test @Config(qualifiers = "w384dp-h854dp-port-mdpi")
    fun disconnectedPhone() = picker(true, false, false, true)
    @Test fun disconnectedTv() = picker(false, false, false, true)

    @Test fun profileSceneSurvivesRestorationAndChangesOnReentry() {
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        val visible = androidx.compose.runtime.mutableStateOf(true)
        var scene = 0
        restoration.setContent {
            if (visible.value) {
                val selected = com.arflix.tv.ui.screens.profile.rememberProfileScene()
                androidx.compose.runtime.SideEffect { scene = selected }
            }
        }
        val first = compose.runOnIdle { scene }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertEquals(first, scene)
            visible.value = false
        }
        compose.runOnIdle { visible.value = true }
        compose.runOnIdle { org.junit.Assert.assertNotEquals(first, scene) }
    }

    private fun picker(phone: Boolean, photos: Boolean, manage: Boolean, disconnected: Boolean = false, full: Boolean = false) {
        var selected = ""
        var choices = 0
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val names = when {
            disconnected -> listOf("Profile 1", "test kids")
            full -> listOf("Alex", "Sam", "Jamie", "Kids", "Chris")
            else -> listOf("Alex", "Sam", "Jamie", "Kids")
        }
        val profiles = names.mapIndexed { i, name ->
            val photo = photos && art != null && i < 3
            if (photo) File(art, "a${listOf(3,15,35)[i]}-1.jpg")
                .copyTo(com.arflix.tv.util.ProfileAvatarFiles.localFile(context, name, 1L), overwrite = true)
            com.arflix.tv.data.model.Profile(id = name, name = name, avatarId = if (disconnected) listOf(77,1)[i] else listOf(7,3,16,6,77)[i],
                avatarImageVersion = if (photo) 1L else 0L, isLocked = !disconnected && i == 0, isKidsProfile = name.contains("kids", true))
        }
        val requesters = List(6) { androidx.compose.ui.focus.FocusRequester() }
        compose.setContent {
            CompositionLocalProvider(LocalDeviceType provides if (phone) DeviceType.PHONE else DeviceType.TV) {
                if (!phone) {
                    val input = androidx.compose.ui.platform.LocalInputModeManager.current
                    androidx.compose.runtime.SideEffect {
                        input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
                    }
                }
                com.arflix.tv.ui.screens.profile.ProfilePicker(
                    com.arflix.tv.ui.screens.profile.ProfileUiState(profiles = profiles, activeProfile = profiles[0],
                        isLoading = false, isManageMode = manage),
                    requesters, cloudConnected = !disconnected, onChoose = { selected = it.name; choices++ },
                    onAdd = { selected = "add" }, onManage = { selected = "manage" })
            }
        }
        if (!phone) compose.runOnIdle { requesters[0].requestFocus() }
        compose.onNodeWithText(names.last()).assertIsDisplayed()
        if (disconnected) compose.onNodeWithText(context.getString(com.arflix.tv.R.string.connect_to_cloud)).assertIsDisplayed()
        if (!manage && !full) compose.onNodeWithText("Add").assertIsDisplayed()
        if (full) {
            compose.onNodeWithText("Add").assertDoesNotExist()
            compose.onNodeWithText("Manage Profiles").assertIsDisplayed()
        }
        if (!phone) compose.onNodeWithText(names.first()).assertIsFocused()
        capture(when {
            full -> if (phone) "full-phone" else "full-tv"
            disconnected -> if (phone) "pair-phone" else "pair-tv"
            phone -> "picker-phone"
            manage -> "picker-manage"
            photos -> "picker-photos"
            else -> "picker-builtins"
        })
        if (phone) compose.onNodeWithText(names[1]).performTouchInput { click() }
        else compose.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionCenter)
        }
        compose.runOnIdle { assertEquals(names[1], selected) }
        if (disconnected) measureInput(if (phone) "phone_profile" else "tv_profile", { choices }) {
            if (phone) compose.onNodeWithText(names[1]).performTouchInput { click() }
            else compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        }
    }

    @Test fun movieDetailsTv() = details(false, false)
    @Test fun showDetailsTv() = details(false, true)
    @Test @Config(qualifiers = "w390dp-h844dp-port-mdpi")
    fun movieDetailsPhone() = details(true, false)
    @Test @Config(qualifiers = "w390dp-h844dp-port-mdpi")
    fun showDetailsPhone() = details(true, true)

    private fun details(phone: Boolean, series: Boolean) {
        val media = if (series) shows.first().copy(year = "2022", imdbRating = "8.7", duration = "50m",
            overview = "Mark leads a team whose memories are split between work and home. A familiar face outside the office makes him question everything.",
            backdrop = fixture("h6-series-2.jpg") ?: shows.first().backdrop)
        else films.first().copy(overview = "Paul joins Chani and the Fremen in the desert, where he must choose between the people he loves and the future he fears.")
        val episodes = if (!series) emptyList() else listOf("Good News About Hell", "Half Loop", "In Perpetuity", "The You You Are", "The Grim Barbarity of Optics and Design")
            .mapIndexed { i, name -> Episode(i+1, i+1, 1, name, stillPath = fixture("h6-series-${listOf(4,3,0,1,5)[i]}.jpg"), runtime = 50) }
        var action = -1
        compose.setContent {
            CompositionLocalProvider(LocalDeviceType provides if (phone) DeviceType.PHONE else DeviceType.TV) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    DetailsContent(item = media, logoUrl = fixture(if (series) "h6-series-logo.png" else "h6-title.png"),
                        episodes = episodes, totalSeasons = if (series) 2 else 0, currentSeason = 1,
                        cast = emptyList(), reviews = emptyList(), similar = (if (series) shows else films).drop(1), similarLogoUrls = emptyMap(),
                        focusedSection = FocusSection.BUTTONS, buttonIndex = 0, episodeIndex = 0, ratingsIndex = 0,
                        seasonIndex = 0, castIndex = 0, reviewIndex = 0, similarIndex = 0, isInWatchlist = false,
                        genres = if (series) listOf("Drama", "Mystery") else listOf("Sci-Fi", "Adventure"),
                        playLabel = if (series) "Play S1 E1" else "Play", hasTrailer = true,
                        isMobile = phone, onButtonClick = { action = it })
                    if (!phone) AppTopBar(selectedItem = SidebarItem.HOME, isFocused = false, focusedIndex = 0, profile = null)
                }
            }
        }
        val play = compose.onNodeWithText(if (series) "Play S1 E1" else "Play").assertIsDisplayed()
        val name = "hub-${if (series) "show" else "movie"}-${if (phone) "phone" else "tv"}"
        capture(name)
        play.performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, action) }
        if (phone && series) {
            compose.onRoot().performTouchInput { swipeUp() }
            compose.waitForIdle()
            capture("$name-more")
        }
    }

    @Test fun remoteCanReachHeroAndOpenDetails() = tvHome(false)

    @Test @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun compactTvCanPlayWithoutLogo() = tvHome(true)

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun tvCanBrowseSeriesAndOpenCategoryPicker() = tvHome(false, browse = true)

    private fun tvHome(compact: Boolean, browse: Boolean = false) {
        var opened = 0
        val focus = HomeFocusState()
        val series = shows.first().copy(year = "2022", duration = "50m", imdbRating = "8.7",
            genreIds = listOf(18, 9648))
        val logos = titleArt + fixture("h6-series-logo.png")?.let { mapOf("TV_2" to it) }.orEmpty()
        compose.setContent {
            val show = focus.currentRowIndex == 1
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (art != null) {
                    val bitmap = remember(show) {
                        val file = if (show && fixture("h6-series-2.jpg") != null) "h6-series-2.jpg" else "a0-3.jpg"
                        android.graphics.BitmapFactory.decodeFile("$art/$file").asImageBitmap()
                    }
                    Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    HomeScrim()
                }
                HomeInputLayer({}, rows, if (compact) emptyMap() else logos, focusState = focus,
                    limitRowsDuringStartup = false, suppressSelectUntilMs = 0, contentStartPadding = 40.dp,
                    fastScrollThresholdMs = 80, usePosterCards = false, isContextMenuOpen = false,
                    heroItem = if (show) series else items.first(), currentProfile = null, onPlay = { opened++ },
                    onNavigateToDetails = { _,_,_,_ -> }, onNavigateToCollection = {},
                    onNavigateToSearch = {}, onNavigateToWatchlist = {}, onNavigateToTv = { _,_ -> },
                    getIptvStreamUrl = { null }, onNavigateToSettings = {}, onSwitchProfile = {},
                    onExitApp = {}, onOpenContextMenu = { _,_ -> })
            }
        }
        compose.onNodeWithText("Play").assertIsDisplayed()
        compose.onNodeWithText("More info").assertIsDisplayed()
        if (browse) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            compose.runOnIdle { assertEquals(1, focus.currentRowIndex) }
            capture("hub-tv-more")
            compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
            compose.onNode(hasText("K-Dramas") and hasClickAction()).performClick()
            compose.runOnIdle { assertEquals(3, focus.currentRowIndex) }
            return
        }
        capture(if (compact) "hub-compact" else "hub-tv")
        compose.onRoot().performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(1, opened) }
        if (!compact) measureInput("tv_play", { opened }) {
            compose.onRoot().performKeyInput { pressKey(Key.Enter) }
        }
    }

    @Test @Config(qualifiers = "w390dp-h844dp-port-mdpi")
    fun phoneOpensFeaturedItem() {
        var opened = 0
        var plays = 0
        compose.setContent {
            CompositionLocalProvider(LocalDeviceType provides DeviceType.PHONE) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
            HomeInputLayer({ opened = it.id; plays++ }, rows, titleArt, focusState = remember { HomeFocusState() },
                limitRowsDuringStartup = false, suppressSelectUntilMs = 0, contentStartPadding = 16.dp,
                fastScrollThresholdMs = 80, usePosterCards = false, isContextMenuOpen = false,
                isMobile = true, currentProfile = null,
                onNavigateToDetails = { _,id,_,_ -> opened = id }, onNavigateToCollection = {},
                onNavigateToSearch = {}, onNavigateToWatchlist = {}, onNavigateToTv = { _,_ -> },
                getIptvStreamUrl = { null }, onNavigateToSettings = {}, onSwitchProfile = {},
                onExitApp = {}, onOpenContextMenu = { _,_ -> })
            }
        }
        }
        capture("hub-phone")
        compose.onNodeWithText("Play").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
        measureInput("phone_play", { plays }) {
            compose.onNodeWithText("Play").performTouchInput { click() }
        }
        compose.onNodeWithContentDescription("All rows").performClick()
        compose.onNode(hasText("Anime") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Anime").assertIsDisplayed()
        capture("hub-phone-more")
    }
}
