package com.arflix.tv.ui.screens.tv.streamguide

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    initialChannelId: String?,
    initialStreamUrl: String?,
    onFullscreenChanged: (Boolean) -> Unit,
    onNavigateToHome: () -> Unit,
) {
    val access = LocalPrimaryAccess.current ?: return
    val state by access.state.collectAsStateWithLifecycle()
    if (!state.primaryAllowed) return // Hub's primary activation gate owns recovery.
    val context = LocalContext.current
    val repository = remember(context) {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext,
            com.arflix.tv.di.RepositoryAccessEntryPoint::class.java).iptvRepository()
    }
    val config by repository.observeConfig().collectAsStateWithLifecycle(initialValue = com.arflix.tv.data.repository.IptvConfig())
    val prebuffer by repository.observeLivePrebufferSeconds().collectAsStateWithLifecycle(initialValue = 0)
    val preferences by remember(repository,currentProfile?.id) {
        repository.observeTvPreferences(currentProfile?.id.orEmpty())
    }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val owner = LocalLifecycleOwner.current
    val exit by rememberUpdatedState(onNavigateToHome)
    val coroutineScope = rememberCoroutineScope()
    val fullscreen by rememberUpdatedState(onFullscreenChanged)
    var voiceResult by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = voiceResult
        voiceResult = null
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { callback?.invoke(it) }
        }
    }
    val binding = state.bindingRevision
    val credentials = remember(access, binding) {
        val url = access.canonicalConfig().m3uUrl.toHttpUrl()
        ProviderCredentials(
            requireNotNull(url.queryParameter("username")),
            requireNotNull(url.queryParameter("password")),
        )
    }
    val scope = remember(currentProfile?.id, credentials) {
        tv.streamguide.app.streamGuideScope(currentProfile?.id.orEmpty(),credentials.username)
    }
    val controller = remember(context, scope, binding, initialChannelId, initialStreamUrl) {
        StreamGuideController(
            context = context,
            credentials = credentials,
            preferenceScope = scope,
            onPlaybackEvent = { event ->
                com.arflix.tv.management.ManagementEvents.record(when(event) {
                    "tune" -> com.arflix.tv.management.ManagementEventCode.LIVE_TUNE_REQUEST
                    "started" -> com.arflix.tv.management.ManagementEventCode.LIVE_FAST_STARTED
                    "stop" -> com.arflix.tv.management.ManagementEventCode.LIVE_STOP
                    else -> com.arflix.tv.management.ManagementEventCode.LIVE_RECOVERY
                })
            },
            authorized = { url ->
                access.state.value.bindingRevision == binding &&
                    access.primaryAllowed() && (url == null || access.permitsIptvUrl(url))
            },
            onExit = { exit() },
            onSignOut = { coroutineScope.launch { access.signOut() } },
            onFullscreenChanged = { fullscreen(it) },
            initialStreamUrl = initialStreamUrl,
            initialChannelId = initialChannelId,
            artworkMetadata = { title ->
                // Reuse Hub's configured DNS, cache and optional TMDB proxy.
                val key = com.arflix.tv.util.Constants.TMDB_API_KEY
                val builder = if (key.isBlank()) {
                    com.arflix.tv.util.Constants.TMDB_PROXY_URL.toHttpUrl().newBuilder()
                        .addQueryParameter("path", "/search/multi")
                } else {
                    (com.arflix.tv.util.Constants.TMDB_BASE_URL + "search/multi").toHttpUrl().newBuilder()
                        .addQueryParameter("api_key", key)
                }
                val url = builder.addQueryParameter("query", title)
                    .addQueryParameter("include_adult", "false").build()
                val request = okhttp3.Request.Builder().url(url).apply {
                    if (key.isBlank()) {
                        header("apikey", com.arflix.tv.util.Constants.APP_ANON_KEY)
                        header("Authorization", "Bearer ${com.arflix.tv.util.Constants.APP_ANON_KEY}")
                    }
                }.build()
                com.arflix.tv.network.OkHttpProvider.client.newCall(request).execute().use { response ->
                    check(response.isSuccessful)
                    response.body?.string().orEmpty()
                }
            },
            mobileControls = com.arflix.tv.util.detectDeviceType(context) != com.arflix.tv.util.DeviceType.TV,
            brandLogo = androidx.core.content.ContextCompat.getDrawable(context, com.arflix.tv.R.drawable.arvio_loading_logo),
            sportsLogo = androidx.core.content.ContextCompat.getDrawable(context,
                if (com.arflix.tv.branding.AppBrand.id.isBlank()) com.arflix.tv.R.drawable.hub_wordmark
                else com.arflix.tv.R.drawable.arvio_loading_logo),
            onVoiceSearch = { callback ->
                voiceResult = callback
                try {
                    voiceLauncher.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Search channels and programmes"))
                } catch (_: android.content.ActivityNotFoundException) {
                    voiceResult = null
                    android.widget.Toast.makeText(context, "Voice search is unavailable on this device. Use the search field.", android.widget.Toast.LENGTH_LONG).show()
                }
            },
        )
    }
    LaunchedEffect(controller,config.sortOrder,prebuffer,preferences) {
        controller.updateHostSettings(config.sortOrder,prebuffer,preferences)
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
        activity?.requestedOrientation =
            if (com.arflix.tv.util.detectDeviceType(context) == com.arflix.tv.util.DeviceType.TV)
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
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
