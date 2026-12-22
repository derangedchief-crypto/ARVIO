package com.arflix.tv.management

import android.content.Context
import com.arflix.tv.data.model.PlaylistGroupKey
import com.arflix.tv.data.repository.*
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import tv.streamguide.app.GuideChoices
import tv.streamguide.app.ProviderCredentials
import tv.streamguide.app.Repository
import tv.streamguide.app.streamGuideScope

/** The management protocol stays unchanged; its TV data now comes from staging's engine. */
internal class ManagementStreamGuide(
    private val context: Context, private val iptv: IptvRepository, private val profiles: ProfileManager,
) {
    private data class Target(val profile: String, val login: ProviderCredentials, val store: Repository, val binding: Long) {
        override fun toString() = "StreamGuideTarget([redacted])"
    }
    private suspend fun target(profile: String, account: String): Target {
        val binding = iptv.managedTvBindingRevision()
        val config = iptv.readManagedSources(profile) { managementAccount(it)?.scope == account }
        val login = requireNotNull(managementAccount(config))
        check(binding == iptv.managedTvBindingRevision() && iptv.managedTvAllowed())
        return Target(profile, ProviderCredentials(login.username, login.password),
            Repository(context, streamGuideScope(profile, login.username)),binding)
    }
    private fun eligible(t: Target) = profiles.getProfileIdSync() == t.profile &&
        iptv.managedTvBindingRevision() == t.binding && iptv.managedTvAllowed()
    private fun categoryState(t: Target, choices: GuideChoices): ManagedCategoryState {
        val channels = requireNotNull(t.store.saved(t.login)) { "Open TV or refresh its playlist first" }.channels
        val groups = channels.groupBy { it.group }.map { (name, rows) ->
            ManagedCategoryGroup(PlaylistGroupKey.build(SOURCE, name), name, rows.size)
        }
        require(groups.size <= 2000)
        return ManagedCategoryState(t.profile, listOf(ManagedCategorySource(SOURCE, "TV provider",
            managementHash("streamguide-v1\n${t.login.username}"), groups)),
            choices.hidden.map { PlaylistGroupKey.build(SOURCE, it) },
            choices.order.map { PlaylistGroupKey.build(SOURCE, it) },
            Gson().toJson(choices.hidden), Gson().toJson(choices.order), IPTV_GROUP_ORDER_SCHEMA.toString())
    }
    suspend fun categories(profile: String, account: String) = withContext(Dispatchers.IO) {
        val t = target(profile, account)
        categoryState(t, t.store.management.read()).also { check(eligible(t)) }
    }
    suspend fun categoriesUpdate(expected: ManagedCategoryState, account: String, sourceId: String,
                                 plan: (ManagedCategoryState, ManagedCategorySource) -> ManagedCategoryPatch?): Boolean = withContext(Dispatchers.IO) {
        val t = target(expected.profileId, account)
        t.store.withLibrary {
            val before = t.store.management.read()
            val current = categoryState(t, before)
            if (current != expected) return@withLibrary false
            val source = current.sources.singleOrNull { it.id == sourceId } ?: return@withLibrary false
            val patch = plan(current, source) ?: return@withLibrary false
            if (!eligible(t)) return@withLibrary false
            t.store.management.update(before,
                hidden = if (patch.writesHidden) patch.hidden.map { PlaylistGroupKey(it).groupName } else before.hidden,
                order = if (patch.writesOrder) patch.order.map { PlaylistGroupKey(it).groupName } else before.order)
        }
    }
    private fun favouriteState(t: Target, choices: GuideChoices, candidates: List<ManagedFavouriteKey>): ManagedFavouriteState {
        val channels = t.store.saved(t.login)?.channels.orEmpty().associateBy { it.id }
        val keys = (choices.favorites.map { ManagedFavouriteKey("channel", it) } + candidates).distinct()
        require(choices.favorites.size <= 1000 && keys.size <= 2000)
        return ManagedFavouriteState(t.profile, managementHash("streamguide-favourites-v1\n${t.login.username}"),
            choices.favorites, emptyList(), Gson().toJson(choices.favorites), "[]",
            keys.map { key -> val channel = channels[key.identity].takeIf { key.kind == "channel" }
                ManagedFavouriteItem(key, channel?.name ?: "Unavailable saved channel", channel != null) })
    }
    suspend fun favourites(profile: String, account: String, candidates: List<ManagedFavouriteKey> = emptyList()) = withContext(Dispatchers.IO) {
        val t = target(profile, account)
        favouriteState(t, t.store.management.read(), candidates).also { check(eligible(t)) }
    }
    suspend fun restore(expected: ManagedFavouriteState, account: String, keys: List<ManagedFavouriteKey>, mode: String): Boolean = withContext(Dispatchers.IO) {
        val t = target(expected.profileId, account)
        t.store.withLibrary {
            val before = t.store.management.read()
            val current = favouriteState(t, before, expected.items.map { it.key })
            if (current != expected) return@withLibrary false
            val patch = planManagedFavouriteRestore(current, keys, mode) ?: return@withLibrary false
            if (patch.groups.isNotEmpty() || !eligible(t)) return@withLibrary false
            t.store.management.update(before, favorites = patch.channels)
        }
    }
    suspend fun refresh(profile: String, account: String, guideOnly: Boolean): Int = withContext(Dispatchers.IO) {
        val t = target(profile, account)
        val session = runInterruptible {
            t.store.refreshManaged(t.login, guideOnly) { eligible(t) }
        }
        check(eligible(t))
        session.channels.size
    }
    suspend fun counts(profile: String, account: String): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val t = target(profile, account)
        (t.store.saved(t.login)?.channels?.size ?: 0) to t.store.management.read().favorites.size
    }
    suspend fun guideState(profile: String, account: String) = target(profile,account).store.management.importState
    companion object { const val SOURCE = "streamguide" }
}
