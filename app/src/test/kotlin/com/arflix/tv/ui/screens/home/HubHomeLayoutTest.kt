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
                val path = chain.request.data.toString()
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
    private val art = System.getenv("HUB_FIXTURE_DIR")
    private val items = listOf("Dune: Part Two", "Severance", "F1", "The Wild Robot", "The Bear", "Interstellar").mapIndexed { i, title ->
        val url = art?.let { "file://$it/a$i-1.jpg" }.orEmpty()
        MediaItem(i+1, title, year = "2024", duration = "2h 46m", imdbRating = "8.5",
            image = url, backdrop = if (art != null && i == 0) "file://$art/a0-3.jpg" else url)
    }
    private val rows = listOf("Trending Movies", "TV Shows", "Anime", "Sports", "K-Dramas", "Collections")
        .mapIndexed { i, name -> Category("row$i", name, items) }

    private fun capture(name: String) {
        if (art == null) return
        compose.mainClock.advanceTimeBy(500)
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(art, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun activationIsUsableAtTvHeight() {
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
        capture("hub-activation")
    }

    @Test fun portraitCardsKeepSeparateClickTargets() {
        var selected = ""
        compose.setContent {
            CompositionLocalProvider(LocalDeviceType provides DeviceType.PHONE) {
            Row(Modifier.fillMaxSize().background(Color.Black),
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                listOf("Alex", "Sam", "Morgan").forEachIndexed { index, name ->
                    com.arflix.tv.ui.screens.profile.ProfileAvatar(
                        profile = com.arflix.tv.data.model.Profile(id = name, name = name, avatarId = index * 3),
                        isManageMode = false, isActiveProfile = index == 0,
                        onClick = { selected = name }, onDelete = {}
                    )
                }
            }
        }
        }
        compose.onNodeWithText("Morgan").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { assertEquals("Morgan", selected) }
        capture("hub-portraits")
    }

    @Test fun remoteCanReachHeroAndOpenDetails() {
        var opened = 0
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (art != null) {
                    val bitmap = remember { android.graphics.BitmapFactory.decodeFile("$art/a0-3.jpg").asImageBitmap() }
                    Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    HomeScrim()
                }
                HomeInputLayer(rows, emptyMap(), focusState = remember { HomeFocusState() },
                    limitRowsDuringStartup = false, suppressSelectUntilMs = 0, contentStartPadding = 40.dp,
                    fastScrollThresholdMs = 80, usePosterCards = false, isContextMenuOpen = false,
                    heroItem = items.first(), currentProfile = null, onPlay = { opened++ },
                    onNavigateToDetails = { _,_,_,_ -> }, onNavigateToCollection = {},
                    onNavigateToSearch = {}, onNavigateToWatchlist = {}, onNavigateToTv = { _,_ -> },
                    getIptvStreamUrl = { null }, onNavigateToSettings = {}, onSwitchProfile = {},
                    onExitApp = {}, onOpenContextMenu = { _,_ -> })
            }
        }
        compose.onNodeWithText("Details").assertIsDisplayed()
        capture("hub-tv")
        compose.onRoot().performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp); pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test @Config(qualifiers = "w390dp-h844dp-port-mdpi")
    fun phoneOpensFeaturedItem() {
        var opened = 0
        compose.setContent {
            CompositionLocalProvider(LocalDeviceType provides DeviceType.PHONE) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
            HomeInputLayer(rows, emptyMap(), focusState = remember { HomeFocusState() },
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
        compose.onNodeWithText("Details").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }
}
