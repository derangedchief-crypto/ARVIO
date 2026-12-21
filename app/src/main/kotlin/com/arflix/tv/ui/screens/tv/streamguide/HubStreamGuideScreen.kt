package com.arflix.tv.ui.screens.tv.streamguide

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arflix.tv.data.model.Profile
import com.arflix.tv.ui.components.LocalPrimaryAccess
import com.arflix.tv.ui.components.ObservePrimaryPlayback
import com.arflix.tv.util.findActivity
import okhttp3.HttpUrl.Companion.toHttpUrl
import tv.streamguide.app.ProviderCredentials
import tv.streamguide.app.StreamGuideController
import java.security.MessageDigest
import kotlinx.coroutines.launch

/** The actual StreamGuide views and EPG engine, inside the existing Hub Activity. */
@Composable
fun HubStreamGuideScreen(
    currentProfile: Profile?,
    initialStreamUrl: String?,
    onFullscreenChanged: (Boolean) -> Unit,
    onNavigateToHome: () -> Unit,
) {
    val access = LocalPrimaryAccess.current ?: return
    val state by access.state.collectAsStateWithLifecycle()
    if (!state.primaryAllowed) return // Hub's primary activation gate owns recovery.
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val exit by rememberUpdatedState(onNavigateToHome)
    val coroutineScope = rememberCoroutineScope()
    val fullscreen by rememberUpdatedState(onFullscreenChanged)
    val binding = state.bindingRevision
    val credentials = remember(access, binding) {
        val url = access.canonicalConfig().m3uUrl.toHttpUrl()
        ProviderCredentials(
            requireNotNull(url.queryParameter("username")),
            requireNotNull(url.queryParameter("password")),
        )
    }
    val scope = remember(currentProfile?.id, credentials) {
        MessageDigest.getInstance("SHA-256")
            .digest("${currentProfile?.id.orEmpty()}\u0000${credentials.username}".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
    val controller = remember(context, scope, binding) {
        StreamGuideController(
            context = context,
            credentials = credentials,
            preferenceScope = scope,
            authorized = { url ->
                access.state.value.bindingRevision == binding &&
                    access.primaryAllowed() && (url == null || access.permitsIptvUrl(url))
            },
            onExit = { exit() },
            onSignOut = { coroutineScope.launch { access.signOut() } },
            onFullscreenChanged = { fullscreen(it) },
            initialStreamUrl = initialStreamUrl,
        )
    }
    ObservePrimaryPlayback { controller.revoke() }
    BackHandler { controller.onBackPressed() }
    DisposableEffect(controller, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> controller.onStart()
                Lifecycle.Event.ON_STOP -> controller.onStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            controller.close()
        }
    }
    DisposableEffect(context) {
        val activity = context.findActivity()
        val orientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (orientation != null) activity?.requestedOrientation = orientation
        }
    }
    androidx.compose.runtime.key(controller) {
        AndroidView(factory = { controller.view }, modifier = Modifier.fillMaxSize())
    }
}
