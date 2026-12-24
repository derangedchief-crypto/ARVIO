package com.arflix.tv

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.imageLoader
import coil.memory.MemoryCache
import com.arflix.tv.network.OkHttpProvider
import com.arflix.tv.data.repository.AppUsageAnalyticsRepository
import com.arflix.tv.data.repository.AuthRepository
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncCoordinator
import com.arflix.tv.data.repository.CloudSyncRepository
import com.arflix.tv.data.repository.RealtimeSyncManager
import com.arflix.tv.data.repository.WatchlistRepository
// ── ADDED (1 of 3): import for the silent entitlement re-check ──
import com.arflix.tv.data.repository.XtreamEntitlementsGuard
import com.arflix.tv.data.repository.ProfileManager
import com.arflix.tv.util.AppLogger
import com.arflix.tv.util.DiagnosticsManager
import com.arflix.tv.util.DeviceType
import com.arflix.tv.util.detectDeviceType
import com.arflix.tv.worker.TraktSyncWorker
import com.arflix.tv.worker.IptvEpgRefreshWorker
import dagger.hilt.android.HiltAndroidApp
import dagger.Lazy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.arflix.tv.util.settingsDataStore
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * ARVIO TV Application class
 */
@HiltAndroidApp
class ArflixApplication : Application(), Configuration.Provider, ImageLoaderFactory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var appImageLoader: ImageLoader? = null

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var profileManagerProvider: Lazy<ProfileManager>
    private val profileManager get() = profileManagerProvider.get()

    @Inject
    lateinit var authRepositoryProvider: Lazy<AuthRepository>
    private val authRepository get() = authRepositoryProvider.get()

    @Inject
    lateinit var cloudSyncRepositoryProvider: Lazy<CloudSyncRepository>
    private val cloudSyncRepository get() = cloudSyncRepositoryProvider.get()

    @Inject
    lateinit var cloudSyncCoordinatorProvider: Lazy<CloudSyncCoordinator>
    private val cloudSyncCoordinator get() = cloudSyncCoordinatorProvider.get()

    @Inject
    lateinit var realtimeSyncManagerProvider: Lazy<RealtimeSyncManager>
    private val realtimeSyncManager get() = realtimeSyncManagerProvider.get()

    @Inject
    lateinit var watchlistRepositoryProvider: Lazy<WatchlistRepository>
    private val watchlistRepository get() = watchlistRepositoryProvider.get()

    @Inject
    lateinit var appUsageAnalyticsRepositoryProvider: Lazy<AppUsageAnalyticsRepository>
    private val appUsageAnalyticsRepository get() = appUsageAnalyticsRepositoryProvider.get()

    // ── ADDED (2 of 3): injected guard singleton ──
    @Inject
    lateinit var xtreamEntitlementsGuard: XtreamEntitlementsGuard

    override fun onCreate() {
        com.arflix.tv.util.HubTiming.mark("process_start")
        super.onCreate()
        instance = this

        // OkHttpProvider.init(context) just stashes the app context; it does
        // not build the OkHttpClient. Safe to keep on the main thread — it's
        // a single volatile assignment.
        OkHttpProvider.init(this)

        // ── ADDED (3 of 3): silent package re-check on every app open ──
        // Re-reads the line's category list from the panel and installs or
        // removes entitlement addons to match. Delayed so it never competes
        // with first-frame work; minIntervalMs = 0 so a cold start is never
        // throttled by the previous session's timestamp.
        xtreamEntitlementsGuard.attach(this)
        xtreamEntitlementsGuard.scheduleCheck(
            reason = "cold_start",
            initialDelayMs = 4_000L,
            minIntervalMs = 0L
        )
        scheduleIptvEpgRefresh()

        appScope.launch(Dispatchers.IO) {
            delay(5_000L)
            runCatching { com.arflix.tv.updater.removeInstalledUpdateDownloads(this@ArflixApplication) }
            runCatching { retirePlaybackCache(this@ArflixApplication) }
            // Old cache journals may be oversized even if the owner never writes another entry.
            runCatching { OkHttpProvider.trimDiskCache(this@ArflixApplication) }
            runCatching { imageLoader.diskCache?.let { if (it.size > it.maxSize) it.clear() } }
        }

        // Initialize global DNS provider and user agent from DataStore before network calls.
        appScope.launch(Dispatchers.IO) {
            val prefs = settingsDataStore.data.first()
            val dnsKey = androidx.datastore.preferences.core.stringPreferencesKey(OkHttpProvider.DNS_PROVIDER_PREF_KEY)
            val dnsPref = prefs[dnsKey]
            val provider = OkHttpProvider.parseDnsProvider(dnsPref)
            OkHttpProvider.setDnsProvider(provider)
            val uaKey = androidx.datastore.preferences.core.stringPreferencesKey(OkHttpProvider.USER_AGENT_PREF_KEY)
            val savedUserAgent = prefs[uaKey].orEmpty()
            OkHttpProvider.setCustomUserAgent(savedUserAgent)
            runCatching { OkHttpProvider.dns.lookup("image.tmdb.org") }
        }

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val prefs = getSharedPreferences("arvio_crash_store", android.content.Context.MODE_PRIVATE)
                val fallbackId = java.util.UUID.randomUUID().toString()
                prefs.edit()
                    .putString("last_crash_id", fallbackId)
                    .putString("last_crash_msg", "${throwable::class.java.simpleName}: ${throwable.message?.take(200) ?: ""}")
                    .putLong("last_crash_time", System.currentTimeMillis())
                    .putString("last_crash_version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    .putBoolean("has_pending_crash_report", true)
                    .commit()
            } catch (_: Throwable) {
            } finally {
                defaultHandler?.uncaughtException(thread, throwable) ?: android.os.Process.killProcess(android.os.Process.myPid())
            }
        }

        // Install our local crash fallback first, then let Sentry wrap it on IO.
        // SDK class/resource loading must not block Application.onCreate/main.
        appScope.launch(Dispatchers.IO) {
            DiagnosticsManager.initialize(this@ArflixApplication)
        }

        // Initialize active profile asynchronously to avoid blocking cold start.
        // Wire realtime push notification when realtime is enabled.
        appScope.launch {
            // Resolve the repository graph on the worker, not during Hilt's
            // Application injection (ANDROID-1Q/1R/1S cold-start ANRs).
            cloudSyncRepository.onPushCompleted = { realtimeSyncManager.markPush() }
            runCatching { profileManager.initialize() }
            // Preload watchlist cache in background for instant display
            runCatching { watchlistRepository.getWatchlistItems() }
            delay(2_500L)
            cloudSyncCoordinator.start()
            if (!authRepository.getCurrentUserId().isNullOrBlank()) {
                if (BuildConfig.ENABLE_REALTIME_CLOUD_SYNC) {
                    realtimeSyncManager.start()
                }
                // Pull early enough that reopening the app feels like an actual
                // sync, while still letting the first frame and profile bootstrap land.
                delay(3_000L)
                runCatching { cloudSyncRepository.pullFromCloud() }
            }
        }

        appScope.launch {
            // Wait for first navigation/auth restore work to start so the
            // event can include account context without delaying app launch.
            delay(3_000L)
            try {
                appUsageAnalyticsRepository.recordAppOpen()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ArflixApplication", "Failed to record app open analytics", e)
            }
        }

        // Observe auth state: start realtime on login, stop on logout
        appScope.launch {
            authRepository.authState.collectLatest { state ->
                when (state) {
                    is AuthState.Authenticated -> {
                        delay(2_000L)
                        if (!authRepository.getCurrentUserId().isNullOrBlank()) {
                            cloudSyncCoordinator.start()
                            if (BuildConfig.ENABLE_REALTIME_CLOUD_SYNC) {
                                realtimeSyncManager.start()
                            }
                            runCatching { cloudSyncRepository.pullFromCloud() }
                        }
                    }
                    AuthState.NotAuthenticated -> {
                        realtimeSyncManager.stop()
                        cloudSyncCoordinator.stop()
                    }
                    is AuthState.Error -> {
                        realtimeSyncManager.stop()
                        cloudSyncCoordinator.stop()
                    }
                    AuthState.Loading -> Unit
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val isTvDevice = detectDeviceType(this) == DeviceType.TV
        val isLowRamDevice = isLowRamDevice()
        return ImageLoader.Builder(this)
            // Use the dedicated Coil HTTP client instead of the main API client.
            // Avoids logging interceptor overhead and connection pool contention.
            .okHttpClient(OkHttpProvider.coilClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    // The 2 GB Android TV dump showed Arvio spending most of
                    // its memory in native bitmap/texture allocations
                    // (255 MB native heap, 77 MB GPU cache). Use a fixed TV
                    // image budget instead of a percent of largeHeap memory so
                    // low-RAM TVs do not drift into zram pressure while rows
                    // are being scrolled.
                    .maxSizeBytes(
                        when {
                            isTvDevice && isLowRamDevice -> 32 * 1024 * 1024
                            isTvDevice -> 48 * 1024 * 1024
                            else -> 64 * 1024 * 1024
                        }
                    )
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(OkHttpProvider.IMAGE_DISK_CACHE_SIZE)
                    .build()
            }
            .crossfade(false)
            .respectCacheHeaders(false)
            .allowRgb565(true)
            .bitmapConfig(Bitmap.Config.RGB_565)
            // No global placeholder — card composables use their own surface
            // background color as the visual placeholder. A global placeholder
            // causes a dark-rectangle flash behind transparent clearlogo PNGs
            // on the home hero. Error = transparent so failed loads are invisible
            // (the card surface background is the fallback visual).
            .error(android.R.color.transparent)
            .components {
                add(com.arflix.tv.util.CollectionCoverInterceptor)
                add(com.arflix.tv.util.LegacyWebpGuard())
                add(SvgDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
            .also { appImageLoader = it }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
        ) {
            clearImageMemoryCaches()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        clearImageMemoryCaches()
    }

    private fun clearImageMemoryCaches() {
        appImageLoader?.memoryCache?.clear()
        // Settings can replace Coil's global loader after DNS changes; clear the
        // active loader too so memory-pressure callbacks always affect what UI uses.
        runCatching { imageLoader.memoryCache?.clear() }
    }

    /** Safe owner APIs, including a loader replaced after a DNS change. */
    fun clearManagedImageCaches() {
        var failure: Exception? = null
        listOfNotNull(appImageLoader, imageLoader).distinct().forEach { loader ->
            try { loader.memoryCache?.clear(); loader.diskCache?.clear() }
            catch (error: Exception) { failure = error }
        }
        failure?.let { throw it }
    }

    private fun isLowRamDevice(): Boolean {
        val activityManager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
        return activityManager?.isLowRamDevice == true
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.ASSERT)
            .build()

    /**
     * Schedule periodic Trakt data sync
     */
    fun scheduleTraktSyncIfNeeded() {
        // Use INCREMENTAL sync on startup for fast app launch
        // Full sync only happens on periodic schedule or explicit user action
        val oneTimeRequest = OneTimeWorkRequestBuilder<TraktSyncWorker>()
            // Defer startup sync to keep first-run navigation and scrolling smooth.
            .setInitialDelay(2, TimeUnit.MINUTES)
            .setInputData(
                workDataOf(TraktSyncWorker.INPUT_SYNC_MODE to TraktSyncWorker.SYNC_MODE_INCREMENTAL)
            )
            .addTag(TraktSyncWorker.TAG)
            .build()

        val syncRequest = PeriodicWorkRequestBuilder<TraktSyncWorker>(
            TraktSyncWorker.SYNC_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .addTag(TraktSyncWorker.TAG)
            .build()

        WorkManager.getInstance(this).enqueueUniqueWork(
            TraktSyncWorker.WORK_NAME_ON_OPEN,
            ExistingWorkPolicy.KEEP,
            oneTimeRequest
        )

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            TraktSyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            syncRequest
        )
    }

    /** Keep the persisted IPTV guide index fresh even when Live TV is closed. */
    private fun scheduleIptvEpgRefresh() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val appOpenRequest = OneTimeWorkRequestBuilder<IptvEpgRefreshWorker>()
            .setInitialDelay(IptvEpgRefreshWorker.APP_OPEN_DELAY_SECONDS, TimeUnit.SECONDS)
            .setConstraints(constraints)
            .addTag(IptvEpgRefreshWorker.TAG)
            .build()
        val periodicRequest = PeriodicWorkRequestBuilder<IptvEpgRefreshWorker>(
            IptvEpgRefreshWorker.PERIODIC_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .addTag(IptvEpgRefreshWorker.TAG)
            .build()

        WorkManager.getInstance(this).enqueueUniqueWork(
            IptvEpgRefreshWorker.APP_OPEN_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            appOpenRequest
        )
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            IptvEpgRefreshWorker.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodicRequest
        )
    }

    companion object {
        lateinit var instance: ArflixApplication
            private set

        fun trimImageMemory() {
            if (::instance.isInitialized) {
                instance.clearImageMemoryCaches()
            }
        }
    }
}

/** Media3 also owns per-cache index tables; let it remove those with the obsolete segments. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun retirePlaybackCache(context: android.content.Context) {
    val directory = context.cacheDir.resolve("media3_playback_cache")
    if (!directory.isDirectory || java.nio.file.Files.isSymbolicLink(directory.toPath())) return
    // On older Android versions SQLiteOpenHelper has close() but isn't AutoCloseable.
    val provider = androidx.media3.database.StandaloneDatabaseProvider(context)
    try {
        androidx.media3.datasource.cache.SimpleCache.delete(directory, provider)
    } finally {
        provider.close()
    }
}
