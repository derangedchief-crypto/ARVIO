package tv.streamguide.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Shared by the host's command handler and the actual TV screens. */
fun streamGuideScope(profile: String, username: String): String =
    MessageDigest.getInstance("SHA-256").digest("$profile\u0000$username".toByteArray())
        .joinToString("") { "%02x".format(it) }

data class GuideChoices(val hidden: List<String>, val order: List<String>, val favorites: List<String>)

internal fun guideStartBufferReady(bufferedUs: Long, seconds: Int, rebuffering: Boolean): Boolean =
    rebuffering || seconds == 0 || bufferedUs >= seconds.coerceIn(0,10) * 1_000_000L

class GuideManagement(context: Context, private val scope: String) {
    private val prefs = context.getSharedPreferences("streamguide-$scope", Context.MODE_PRIVATE)
    private val lock = locks.getOrPut(scope) { Any() }
    var importState: String
        get() = imports[scope] ?: "idle"
        set(value) { require(value in listOf("idle","loading","failed")); imports[scope] = value }
    private fun list(key: String): List<String> = JSONArray(prefs.getString(key, "[]")).let { a ->
        (0 until a.length()).map { a.getString(it) }
    }
    fun read(): GuideChoices = synchronized(lock) {
        GuideChoices(list("managedHidden"), list("managedOrder"),
            prefs.getStringSet("favorites", emptySet()).orEmpty().sorted())
    }
    fun update(expected: GuideChoices, hidden: List<String> = expected.hidden,
               order: List<String> = expected.order, favorites: List<String> = expected.favorites): Boolean = synchronized(lock) {
        if (read() != expected) return false
        prefs.edit().putString("managedHidden", JSONArray(hidden).toString())
            .putString("managedOrder", JSONArray(order).toString())
            .putStringSet("favorites", favorites.toSet()).commit()
    }
    fun toggleFavorite(id: String) = synchronized(lock) {
        val before = read()
        update(before, favorites = if (id in before.favorites) before.favorites - id else before.favorites + id)
    }
    fun saveFavorites(ids: Set<String>) = synchronized(lock) { update(read(), favorites = ids.sorted()) }
    fun listen(changed: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in setOf("managedHidden", "managedOrder", "favorites", "libraryRevision")) changed()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun libraryChanged() { prefs.edit().putLong("libraryRevision", prefs.getLong("libraryRevision", 0) + 1).apply() }
    companion object {
        private val locks = ConcurrentHashMap<String, Any>()
        private val imports = ConcurrentHashMap<String, String>()
    }
}

/** Visibility applies to Home, guide, search and sports, not just the category menu. */
fun managedGuideChannels(channels: List<Channel>, choices: GuideChoices, sort: String): List<Channel> {
    val groups = (choices.order + channels.map { it.group }).distinct().withIndex().associate { it.value to it.index }
    val visible = channels.filterNot { it.group in choices.hidden }
    return when (sort) {
        "name" -> visible.sortedWith(compareBy<Channel> { groups[it.group] }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        "number" -> visible.sortedWith(compareBy<Channel> { groups[it.group] }.thenBy { it.number ?: Int.MAX_VALUE })
        else -> visible.sortedBy { groups[it.group] }
    }
}
