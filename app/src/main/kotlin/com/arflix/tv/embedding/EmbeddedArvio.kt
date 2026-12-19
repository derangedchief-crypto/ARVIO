package com.arflix.tv.embedding

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.widget.FrameLayout
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.arflix.tv.ArflixApp
import com.arflix.tv.ArflixApplication
import com.arflix.tv.data.repository.*
import com.arflix.tv.ui.theme.ArflixTvTheme
import com.arflix.tv.util.*
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.internal.managers.EmbeddedComponents
import dagger.hilt.android.internal.lifecycle.EmbeddedViewModelFactory
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface EmbeddedDependencies {
    fun authRepository(): AuthRepository
    fun profileRepository(): ProfileRepository
    fun traktRepository(): TraktRepository
    fun profileManager(): ProfileManager
    fun watchHistoryRepository(): WatchHistoryRepository
    fun watchlistRepository(): WatchlistRepository
    fun iptvRepository(): IptvRepository
    fun launcherContinueWatchingRepository(): LauncherContinueWatchingRepository
    fun primaryAccess(): com.arflix.tv.access.PrimaryAccessRepository
    fun entitlementsGuard(): XtreamEntitlementsGuard
    fun requiredUpdateController(): com.arflix.tv.updater.RequiredUpdateController
    fun updateStatusManager(): com.arflix.tv.updater.UpdateStatusManager
}

/** Runs the real ARVIO composition as a view inside an existing Android activity. */
object EmbeddedArvio {
    private var application: ArflixApplication? = null
    private const val TAG = "ARVIO_NATIVE_UI"

    @JvmStatic
    fun handleInstallResult(host: Activity, resources: Resources, loader: ClassLoader,
                            intent: android.content.Intent): Boolean {
        val app = application ?: return false
        val context = EmbeddedContext(host, resources, loader) { app }
        val dependencies = EntryPoints.get(app, EmbeddedDependencies::class.java)
        com.arflix.tv.updater.ApkInstallResultHandler.handle(context, intent, dependencies.updateStatusManager())
        return true
    }

    @JvmStatic
    fun show(host: Activity, resources: Resources, loader: ClassLoader) {
        check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
        val returningHome = application != null
        val app = application ?: ArflixApplication().also { instance ->
            val context = EmbeddedContext(host.applicationContext, resources, loader) { instance }
            instance.initializeForEmbedding(context)
            application = instance
        }
        val context = EmbeddedContext(host, resources, loader) { app }
        com.arflix.tv.core.runtime.PluginRuntimeHooks.onActivityCreate(host)
        val dependencies = EntryPoints.get(app, EmbeddedDependencies::class.java)
        val updater = dependencies.requiredUpdateController()
        val primaryAccess = dependencies.primaryAccess()
        primaryAccess.start()
        primaryAccess.foreground(true)
        if (!returningHome) {
            dependencies.entitlementsGuard().attach(host.application)
            dependencies.entitlementsGuard().scheduleCheck(
                reason = "cold_start", initialDelayMs = 4_000L, minIntervalMs = 0L,
            )
        } else {
            dependencies.entitlementsGuard().scheduleCheck(reason = "foreground", initialDelayMs = 1_500L)
        }
        val owner = EmbeddedOwner(app)
        val components = EmbeddedComponents(app, host, owner.defaultViewModelCreationExtras)
        owner.factory = EmbeddedViewModelFactory.create(components.activityComponent)

        val decor = host.window.decorView as ViewGroup
        val previousFocus = host.currentFocus
        val playerContent = host.findViewById<ViewGroup>(android.R.id.content)
        val playerFocusability = playerContent?.descendantFocusability
        val playerFocusable = playerContent?.isFocusable
        val previousCallback = host.window.callback
        val previousOrientation = host.requestedOrientation
        val view = ComposeView(context)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeViewModelStoreOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        // Compose otherwise walks to the host DecorView when choosing its
        // window recomposer. The isolated ARVIO runtime owns only this view,
        // not TiviMate's window or its lifecycle tags.
        val recomposer = view.createLifecycleAwareWindowRecomposer(lifecycle = owner.lifecycle)
        view.setParentCompositionContext(recomposer)
        var closed = false
        val inputCallback = object : Window.Callback by previousCallback {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                // Numeric IMEs may send key events instead of commitText.
                // Do not let the TV activity interpret them as channel shortcuts.
                if (closed || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                    event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                    event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
                    return previousCallback.dispatchKeyEvent(event)
                }
                val handled = view.dispatchKeyEvent(event)
                if (!handled && event.keyCode == KeyEvent.KEYCODE_BACK &&
                    event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    owner.onBackPressedDispatcher.onBackPressed()
                }
                return true
            }

            override fun dispatchKeyShortcutEvent(event: KeyEvent): Boolean {
                if (closed) return previousCallback.dispatchKeyShortcutEvent(event)
                view.dispatchKeyShortcutEvent(event)
                return true
            }
        }
        lateinit var callbacks: Application.ActivityLifecycleCallbacks
        val close: () -> Unit = {
            if (!closed) {
                closed = true
                if (host.window.callback === inputCallback) host.window.callback = previousCallback
                host.application.unregisterActivityLifecycleCallbacks(callbacks)
                view.disposeComposition()
                recomposer.cancel()
                decor.removeView(view)
                owner.destroy()
                components.close()
                com.arflix.tv.core.runtime.PluginRuntimeHooks.onActivityDestroy()
                primaryAccess.foreground(false)
                host.requestedOrientation = previousOrientation
                if (playerFocusability != null) playerContent?.descendantFocusability = playerFocusability
                if (playerFocusable != null) playerContent?.isFocusable = playerFocusable
                if (previousFocus?.isAttachedToWindow == true) previousFocus.requestFocus()
                else host.findViewById<View>(android.R.id.content)?.requestFocus()
                android.util.Log.i(TAG, "Native ARVIO closed; original TV revealed")
            }
        }
        fun preparePlayer(onReady: () -> Unit, onFailure: () -> Unit) {
            try {
                val binding = primaryAccess.requirePlayback()
                val playlist = primaryAccess.canonicalConfig().m3uUrl
                host.classLoader.loadClass("com.arvio.mergeproof.PlayerLineProvisioner")
                    .getMethod("ensure", Activity::class.java, String::class.java, Runnable::class.java, Runnable::class.java)
                    .invoke(null, host, playlist, Runnable {
                        if (!closed && !host.isDestroyed) {
                            if (runCatching { primaryAccess.requirePlayback(binding) }.isSuccess) onReady()
                            else onFailure()
                        }
                    }, Runnable { if (!closed && !host.isDestroyed) onFailure() })
            } catch (_: Exception) {
                onFailure()
            }
        }
        var enteringTv = false
        val enterTv: () -> Unit = enterTv@{
            if (closed || enteringTv) return@enterTv
            if (updater.state.value.blocksApp) {
                android.widget.Toast.makeText(host, "Complete the required update first.", android.widget.Toast.LENGTH_SHORT).show()
            } else if (primaryAccess.primaryAllowed()) {
                enteringTv = true
                android.widget.Toast.makeText(host, "Preparing your TV channels…", android.widget.Toast.LENGTH_SHORT).show()
                preparePlayer(close) {
                    enteringTv = false
                    android.widget.Toast.makeText(host, "TV channels could not load. Check your connection and try again.",
                        android.widget.Toast.LENGTH_LONG).show()
                }
            } else {
                android.widget.Toast.makeText(host, "Activate your Hub line first.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                if (activity === host && !closed) {
                    primaryAccess.foreground(true)
                    owner.state(Lifecycle.State.STARTED)
                }
            }
            override fun onActivityResumed(activity: Activity) {
                if (activity === host && !closed) owner.state(Lifecycle.State.RESUMED)
            }
            override fun onActivityPaused(activity: Activity) {
                if (activity === host && !closed) owner.state(Lifecycle.State.STARTED)
            }
            override fun onActivityStopped(activity: Activity) {
                if (activity === host && !closed) {
                    primaryAccess.foreground(false)
                    owner.state(Lifecycle.State.CREATED)
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (activity === host) close()
            }
        }
        host.application.registerActivityLifecycleCallbacks(callbacks)
        owner.onBackPressedDispatcher.addCallback(owner, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = enterTv()
        })
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            owner.onBackPressedDispatcher.setOnBackInvokedDispatcher(host.onBackInvokedDispatcher)
        }
        view.setContent {
            val requiredUpdate by updater.state.collectAsStateWithLifecycle()
            val updateStatus by updater.status.collectAsStateWithLifecycle()
            LaunchedEffect(owner) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { updater.refresh() }
            }
            val access by primaryAccess.state.collectAsStateWithLifecycle()
            LaunchedEffect(access.primaryAllowed, access.bindingRevision) {
                if (access.primaryAllowed) preparePlayer({}, {})
            }
            val prefs by context.settingsDataStore.data.collectAsStateWithLifecycle(initialValue = null)
            val detectedDevice = remember(context) { detectDeviceType(context) }
            val effectiveDevice = when (prefs?.get(DEVICE_MODE_OVERRIDE_KEY)) {
                "tv" -> DeviceType.TV
                "tablet" -> DeviceType.TABLET
                "phone" -> DeviceType.PHONE
                else -> detectedDevice
            }
            LaunchedEffect(effectiveDevice) {
                WindowCompat.setDecorFitsSystemWindows(host.window, false)
                val bars = WindowInsetsControllerCompat(host.window, decor)
                if (effectiveDevice == DeviceType.TV) {
                    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    bars.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    host.window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                    @Suppress("DEPRECATION")
                    host.window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    host.window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    bars.isAppearanceLightStatusBars = false
                    bars.isAppearanceLightNavigationBars = false
                    bars.show(WindowInsetsCompat.Type.systemBars())
                }
                host.requestedOrientation = if (effectiveDevice == DeviceType.TV)
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                android.util.Log.i(TAG, "Embedded device mode=$effectiveDevice; production orientation applied")
            }
            // Production MainActivity starts this after its first draw.
            // ArflixApp waits for auth restoration even for a signed-out user.
            LaunchedEffect(app) {
                android.util.Log.i(TAG, "Starting auth restoration")
                dependencies.authRepository().checkAuthState()
                android.util.Log.i(TAG, "Auth restoration completed")
            }
            LaunchedEffect(app) {
                // Same foreground catalogue startup as production MainActivity.
                launch(Dispatchers.IO) {
                    val repo = dependencies.iptvRepository()
                    repo.startPeriodicPlaylistRefresh()
                    repo.requestLaunchContentRefresh()
                    runCatching { repo.warmupFromCacheOnly() }
                    runCatching { repo.prefetchFreshStartupData() }
                }
            }
            CompositionLocalProvider(
                LocalContext provides context,
                LocalEmbeddedTv provides enterTv,
                LocalEmbeddedViewModelFactory provides owner.factory,
                LocalOnBackPressedDispatcherOwner provides owner,
                LocalDeviceType provides effectiveDevice,
                LocalHasTouchScreen provides deviceHasTouchScreen(host),
                LocalAppLanguage provides "en-US",
            ) {
                ArflixTvTheme(
                    oledBlackBackground = prefs?.get(OLED_BLACK_BACKGROUND_KEY) ?: false,
                    accentColorName = prefs?.get(ACCENT_COLOR_KEY),
                ) {
                    com.arflix.tv.ui.components.RequiredUpdateGate(
                        state = requiredUpdate,
                        status = updateStatus,
                        onDownload = updater::download,
                        onInstall = updater::install,
                        onPermission = updater::openInstallPermission,
                    ) {
                    com.arflix.tv.ui.components.PrimaryActivationGate(primaryAccess, fullScreenActivation = true) {
                    ArflixApp(
                        authRepository = dependencies.authRepository(),
                        profileRepository = dependencies.profileRepository(),
                        traktRepository = dependencies.traktRepository(),
                        profileManager = dependencies.profileManager(),
                        watchHistoryRepository = dependencies.watchHistoryRepository(),
                        watchlistRepository = dependencies.watchlistRepository(),
                        iptvRepository = dependencies.iptvRepository(),
                        launcherContinueWatchingRepository = dependencies.launcherContinueWatchingRepository(),
                        skipProfileSelection = returningHome || (prefs?.get(SKIP_PROFILE_SELECTION_KEY) ?: false),
                        onExitApp = enterTv,
                    )
                    }
                    }
                }
            }
        }
        try {
            playerContent?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            playerContent?.isFocusable = false
            host.window.callback = inputCallback
            decor.addView(view, FrameLayout.LayoutParams(-1, -1))
            view.requestFocus()
            owner.state(Lifecycle.State.RESUMED)
        } catch (error: Throwable) {
            // addView can throw after inserting the child. Remove it so the
            // next layout pass cannot retry the same failed composition.
            close()
            throw error
        }
        android.util.Log.i(TAG, "Native ARVIO composition mounted on ${host.javaClass.name}")
    }
}

private class EmbeddedOwner(app: Application) : SavedStateRegistryOwner,
    ViewModelStoreOwner, HasDefaultViewModelProviderFactory, OnBackPressedDispatcherOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle = registry
    override val viewModelStore = ViewModelStore()
    override val savedStateRegistry: SavedStateRegistry = controller.savedStateRegistry
    override val onBackPressedDispatcher = OnBackPressedDispatcher()
    lateinit var factory: ViewModelProvider.Factory
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory get() = factory
    override val defaultViewModelCreationExtras: CreationExtras = MutableCreationExtras().apply {
        set(ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY, app)
        set(SAVED_STATE_REGISTRY_OWNER_KEY, this@EmbeddedOwner)
        set(VIEW_MODEL_STORE_OWNER_KEY, this@EmbeddedOwner)
    }
    init {
        controller.performAttach()
        enableSavedStateHandles()
        controller.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }
    fun state(state: Lifecycle.State) { registry.currentState = state }
    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

private class EmbeddedContext(
    base: Context,
    private val uiResources: Resources,
    private val uiLoader: ClassLoader,
    private val app: () -> Application,
) : ContextWrapper(base) {
    // A Hub update already owns production ARVIO's data directory. Reuse it
    // directly so activation, profiles and installed extensions survive.
    // The earlier ar.tvplayer.tv prototypes keep their isolated test storage.
    private val productionStorage = base.packageName == "com.arvio.tv.beta"
    private val uiTheme by lazy {
        uiResources.newTheme().apply { applyStyle(android.R.style.Theme_Material_NoActionBar, true) }
    }
    override fun getTheme(): Resources.Theme = uiTheme
    override fun setTheme(resid: Int) { uiTheme.applyStyle(resid, true) }
    private val uiInflater by lazy { EmbeddedLayoutInflater(this) }
    override fun getSystemService(name: String): Any? =
        if (name == Context.LAYOUT_INFLATER_SERVICE)
            uiInflater
        else super.getSystemService(name)
    override fun getResources() = uiResources
    override fun getAssets() = uiResources.assets
    override fun getClassLoader() = uiLoader
    override fun getApplicationContext(): Context = app()
    override fun getSharedPreferences(name: String, mode: Int) =
        super.getSharedPreferences(if (productionStorage) name else "arvio_embedded_$name", mode)
    override fun getFilesDir(): File = if (productionStorage) super.getFilesDir()
        else File(super.getFilesDir(), "arvio-embedded").apply { mkdirs() }
    override fun getCacheDir(): File = if (productionStorage) super.getCacheDir()
        else File(super.getCacheDir(), "arvio-embedded").apply { mkdirs() }
    override fun getNoBackupFilesDir(): File = if (productionStorage) super.getNoBackupFilesDir()
        else File(super.getNoBackupFilesDir(), "arvio-embedded").apply { mkdirs() }
    override fun getDatabasePath(name: String): File =
        // ActivationVault and ManagementVault must retain their production
        // no-backup paths. Isolate only WorkManager, whose runtime is separate
        // from the player's WorkManager classes and scheduler.
        if (productionStorage && File(name).name.startsWith("androidx.work.workdb"))
            File(File(super.getNoBackupFilesDir(), "arvio-embedded-work").apply { mkdirs() }, File(name).name)
        else if (File(name).isAbsolute) File(name)
        else super.getDatabasePath(if (productionStorage) name else "arvio_embedded_$name")

    override fun openOrCreateDatabase(
        name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?,
    ): android.database.sqlite.SQLiteDatabase =
        baseContext.openOrCreateDatabase(getDatabasePath(name).absolutePath, mode, factory)

    override fun openOrCreateDatabase(
        name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?,
        errorHandler: android.database.DatabaseErrorHandler?,
    ): android.database.sqlite.SQLiteDatabase =
        baseContext.openOrCreateDatabase(getDatabasePath(name).absolutePath, mode, factory, errorHandler)

    override fun deleteDatabase(name: String): Boolean =
        baseContext.deleteDatabase(getDatabasePath(name).absolutePath)
}
