package tv.streamguide.app

import android.content.Context

data class ProviderSession(
    val account: ProviderAccount,
    val channels: List<Channel>,
    val guide: Guide,
    val guideWarning: String?,
)

class Repository(context: Context, scope: String, private val client: XtreamClient = XtreamClient()) {
    private val preferences = context.getSharedPreferences("streamguide-$scope", Context.MODE_PRIVATE)
    private var currentCredentials: ProviderCredentials? = null
    private var cachedGuide = Guide(emptyList())

    var lastChannel: String
        get() = preferences.getString("lastChannel", "").orEmpty()
        set(value) { preferences.edit().putString("lastChannel", value).apply() }

    fun favorites(): MutableSet<String> = preferences.getStringSet("favorites", emptySet()).orEmpty().toMutableSet()
    fun saveFavorites(ids: Set<String>) { preferences.edit().putStringSet("favorites", ids.toSet()).apply() }
    fun history(): List<String> = preferences.getString("history", "").orEmpty().split(',').filter { it.isNotBlank() }
    fun recordHistory(id: String) {
        preferences.edit().putString("history", (listOf(id) + history().filter { it != id }).take(30).joinToString(",")).apply()
    }

    fun signIn(login: ProviderCredentials): ProviderSession {
        val library = client.load(login)
        val guideResult = runCatching { client.guide(login, library.channels) }
        val previousUser = preferences.getString("account", null)
        if (previousUser != login.username) preferences.edit().clear().putString("account", login.username).commit()
        currentCredentials = login
        cachedGuide = guideResult.getOrNull() ?: Guide(emptyList())
        return ProviderSession(library.account, library.channels, cachedGuide,
            if (guideResult.isFailure) "Signed in. The provider guide could not be loaded; use Refresh to retry." else null)
    }

    fun refresh(): ProviderSession {
        val login = currentCredentials ?: throw ProviderFailure("Sign in to your provider account.")
        val library = client.load(login)
        val guideResult = runCatching { client.guide(login, library.channels) }
        guideResult.getOrNull()?.let { cachedGuide = it }
        return ProviderSession(library.account, library.channels, cachedGuide,
            if (guideResult.isFailure) "Channels refreshed. The guide could not be refreshed; existing listings are retained." else null)
    }

    fun signOut() {
        currentCredentials = null
        cachedGuide = Guide(emptyList())
        preferences.edit().clear().commit()
    }
}
