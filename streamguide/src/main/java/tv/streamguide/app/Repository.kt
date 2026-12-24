package tv.streamguide.app

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

data class ProviderSession(
    val account: ProviderAccount,
    val channels: List<Channel>,
    val guide: Guide,
    val guideWarning: String?,
)

class Repository(context: Context, scope: String, private val client: XtreamClient = XtreamClient()) {
    val management = GuideManagement(context, scope)
    private val libraryLock = libraryLocks.getOrPut(scope) { ReentrantLock() }
    fun <T> withLibrary(block: () -> T): T {
        libraryLock.lockInterruptibly()
        try { return block() } finally { libraryLock.unlock() }
    }
    private val cache = LibraryCache(context, scope)
    private val preferences = context.getSharedPreferences("streamguide-$scope", Context.MODE_PRIVATE)
    var keepCategoriesOpen: Boolean
        get() = preferences.getBoolean("keepCategoriesOpen", true)
        set(value) { preferences.edit().putBoolean("keepCategoriesOpen", value).apply() }
    private var currentCredentials: ProviderCredentials? = null
    private var cachedGuide = Guide(emptyList())

    var lastChannel: String
        get() = preferences.getString("lastChannel", "").orEmpty()
        set(value) { preferences.edit().putString("lastChannel", value).apply() }

    fun favorites(): MutableSet<String> = preferences.getStringSet("favorites", emptySet()).orEmpty().toMutableSet()
    fun saveFavorites(ids: Set<String>) { management.saveFavorites(ids) }
    fun history(): List<String> = preferences.getString("history", "").orEmpty().split(',').filter { it.isNotBlank() }
    fun onNowIds(): List<String> = preferences.getString("onNow", "").orEmpty().split(',').filter { it.isNotBlank() }
    fun saveOnNow(ids: List<String>) {
        preferences.edit().putString("onNow", ids.take(40).joinToString(",")).apply()
    }
    fun recordHistory(id: String) {
        preferences.edit().putString("history", (listOf(id) + history().filter { it != id }).take(30).joinToString(",")).apply()
    }
    fun searches(): List<String> = org.json.JSONArray(preferences.getString("searches", "[]")).let { array ->
        (0 until array.length()).map { array.getString(it) }
    }
    fun rememberSearch(query: String) {
        if (query.isBlank()) return
        preferences.edit().putString("searches", org.json.JSONArray((listOf(query) + searches().filter { it != query }).take(20)).toString()).apply()
    }
    fun clearSearches() { preferences.edit().remove("searches").apply() }

    fun cached(login: ProviderCredentials): ProviderSession? = cache.memory(login)?.session
    fun saved(login: ProviderCredentials): ProviderSession? = withLibrary { cache.load(login)?.session }

    /** Explicit remote operations use this engine's cache; never the retired Hub guide. */
    fun refreshManaged(login: ProviderCredentials, guideOnly: Boolean, eligible: () -> Boolean): ProviderSession = withLibrary {
        check(eligible())
        management.importState = "loading"
        try {
        val before = cache.load(login)?.session
        val library = if (guideOnly) {
            requireNotNull(before) { "Open TV or refresh its playlist first" }
        } else client.load(login).let {
            ProviderSession(it.account, it.channels, before?.guide ?: Guide(emptyList()), null)
        }
        val next = if (guideOnly) library.copy(guide = client.guide(login, library.channels), guideWarning = null) else library
        check(!Thread.currentThread().isInterrupted && eligible())
        // A playlist-only refresh does not claim that its guide was refreshed.
        cache.save(login, CachedLibrary(next, if (guideOnly) System.currentTimeMillis() else 0))
        management.libraryChanged()
        management.importState = "idle"
        next
        } catch (error: Exception) {
            management.importState = "failed"
            throw error
        }
    }

    fun signIn(login: ProviderCredentials, onAvailable: (ProviderSession) -> Unit = {}): ProviderSession =
        withLibrary { load(login, false, onAvailable) }

    private fun load(login: ProviderCredentials, force: Boolean, onAvailable: (ProviderSession) -> Unit): ProviderSession {
        management.importState = "loading"
        return try {
            loadLibrary(login,force,onAvailable).also {
                management.importState = if (it.guideWarning == null) "idle" else "failed"
            }
        } catch (error: Exception) {
            management.importState = "failed"
            throw error
        }
    }

    private fun loadLibrary(login: ProviderCredentials, force: Boolean, onAvailable: (ProviderSession) -> Unit): ProviderSession {
        if (currentCredentials?.username != login.username) cachedGuide = Guide(emptyList())
        currentCredentials = login
        val saved = cache.load(login, onAvailable)
        saved?.let { cachedGuide = it.session.guide; onAvailable(it.session) }
        val age = saved?.let { System.currentTimeMillis() - it.loadedAt }
        if (!force && saved != null && age != null && age in 0 until 30 * 60_000L) return saved.session
        val library = client.load(login)
        // Channels are usable immediately; a large XMLTV fetch never gates TV.
        val available = ProviderSession(library.account, library.channels, cachedGuide, null)
        cache.publish(login, CachedLibrary(available, 0))
        onAvailable(available)
        val guideResult = runCatching { client.guide(login, library.channels) }
        val previousUser = preferences.getString("account", null)
        if (previousUser != null && previousUser != login.username) preferences.edit().clear().commit()
        preferences.edit().putString("account", login.username).commit()
        cachedGuide = guideResult.getOrNull() ?: cachedGuide
        val session = ProviderSession(library.account, library.channels, cachedGuide,
            if (guideResult.isFailure) "Signed in. The provider guide could not be loaded; use Refresh to retry." else null)
        // A failed guide refresh remains stale and retryable on the next visit.
        runCatching { cache.save(login, CachedLibrary(session, if (guideResult.isSuccess) System.currentTimeMillis() else 0)) }
        return session
    }

    fun refresh(onAvailable: (ProviderSession) -> Unit = {}): ProviderSession = withLibrary {
        val login = currentCredentials ?: throw ProviderFailure("Sign in to your provider account.")
        load(login, true, onAvailable)
    }

    fun signOut() = withLibrary {
        cache.forget()
        currentCredentials = null
        cachedGuide = Guide(emptyList())
        preferences.edit().clear().commit()
    }
    companion object { private val libraryLocks = ConcurrentHashMap<String, ReentrantLock>() }
}
