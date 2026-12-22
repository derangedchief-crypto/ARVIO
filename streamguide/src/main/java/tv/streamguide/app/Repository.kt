package tv.streamguide.app

import android.content.Context

data class ProviderSession(
    val account: ProviderAccount,
    val channels: List<Channel>,
    val guide: Guide,
    val guideWarning: String?,
)

class Repository(context: Context, scope: String, private val client: XtreamClient = XtreamClient()) {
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
    fun saveFavorites(ids: Set<String>) { preferences.edit().putStringSet("favorites", ids.toSet()).apply() }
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

    fun signIn(login: ProviderCredentials, onAvailable: (ProviderSession) -> Unit = {}): ProviderSession =
        load(login, false, onAvailable)

    private fun load(login: ProviderCredentials, force: Boolean, onAvailable: (ProviderSession) -> Unit): ProviderSession {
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
        if (previousUser != login.username) preferences.edit().clear().putString("account", login.username).commit()
        cachedGuide = guideResult.getOrNull() ?: cachedGuide
        val session = ProviderSession(library.account, library.channels, cachedGuide,
            if (guideResult.isFailure) "Signed in. The provider guide could not be loaded; use Refresh to retry." else null)
        // A failed guide refresh remains stale and retryable on the next visit.
        runCatching { cache.save(login, CachedLibrary(session, if (guideResult.isSuccess) System.currentTimeMillis() else 0)) }
        return session
    }

    fun refresh(onAvailable: (ProviderSession) -> Unit = {}): ProviderSession {
        val login = currentCredentials ?: throw ProviderFailure("Sign in to your provider account.")
        return load(login, true, onAvailable)
    }

    fun signOut() {
        cache.forget()
        currentCredentials = null
        cachedGuide = Guide(emptyList())
        preferences.edit().clear().commit()
    }
}
