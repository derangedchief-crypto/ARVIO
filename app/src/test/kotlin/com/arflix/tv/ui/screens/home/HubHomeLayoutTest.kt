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
    private val art = System.getenv("HUB_FIXTURE_DIR")
    private val items = listOf("Dune: Part Two", "Severance", "F1", "The Wild Robot", "The Bear", "Interstellar").mapIndexed { i, title ->
        val url = art?.let { "file://$it/a$i-1.jpg" }.orEmpty()
        MediaItem(i+1, title, year = "2024", duration = "2h 46m", imdbRating = "8.5", genreIds = listOf(878, 12),
            image = url, backdrop = if (art != null && i == 0) "file://$art/a0-3.jpg" else url)
    }
    private val rows = listOf("Trending Movies", "TV Shows", "Anime", "Sports", "K-Dramas", "Collections")
        .mapIndexed { i, name -> Category("row$i", name, items) }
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
            "hub-tv" -> 415 to 60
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

    @Test fun remoteCanReachHeroAndOpenDetails() = tvHome(false)

    @Test @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun compactTvCanPlayWithoutLogo() = tvHome(true)

    private fun tvHome(compact: Boolean) {
        var opened = 0
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (art != null) {
                    val bitmap = remember { android.graphics.BitmapFactory.decodeFile("$art/a0-3.jpg").asImageBitmap() }
                    Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    HomeScrim()
                }
                HomeInputLayer({}, rows, if (compact) emptyMap() else titleArt, focusState = remember { HomeFocusState() },
                    limitRowsDuringStartup = false, suppressSelectUntilMs = 0, contentStartPadding = 40.dp,
                    fastScrollThresholdMs = 80, usePosterCards = false, isContextMenuOpen = false,
                    heroItem = items.first(), currentProfile = null, onPlay = { opened++ },
                    onNavigateToDetails = { _,_,_,_ -> }, onNavigateToCollection = {},
                    onNavigateToSearch = {}, onNavigateToWatchlist = {}, onNavigateToTv = { _,_ -> },
                    getIptvStreamUrl = { null }, onNavigateToSettings = {}, onSwitchProfile = {},
                    onExitApp = {}, onOpenContextMenu = { _,_ -> })
            }
        }
        compose.onNodeWithText("Play").assertIsDisplayed()
        compose.onNodeWithText("More info").assertIsDisplayed()
        capture(if (compact) "hub-compact" else "hub-tv")
        compose.onRoot().performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp); pressKey(Key.Enter) }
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
    }
}
