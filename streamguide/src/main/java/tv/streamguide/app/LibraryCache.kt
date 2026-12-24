package tv.streamguide.app

import android.content.Context
import android.util.AtomicFile
import android.util.JsonReader
import android.util.JsonWriter
import java.io.File
import java.io.FilterOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal data class CachedLibrary(val session: ProviderSession, val loadedAt: Long)

/** Stores only guide/channel metadata. Stream URLs are rebuilt with Hub's current
 * credentials; passwords and credential-bearing URLs are never written here. */
internal class LibraryCache(context: Context, scope: String) {
    private val name = MessageDigest.getInstance("SHA-256").digest(scope.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val file = AtomicFile(File(context.noBackupFilesDir, "streamguide-$name.json"))

    fun memory(login: ProviderCredentials): CachedLibrary? = latest?.takeIf {
        it.first == name && it.second == login.username
    }?.third?.let { cached ->
        cached.copy(session = cached.session.copy(channels = rebind(cached.session.channels, login)))
    }

    fun load(login: ProviderCredentials, onChannels: (ProviderSession) -> Unit = {}): CachedLibrary? {
        memory(login)?.let { return it }
        return runCatching {
            var legacy = false
            val restored = file.openRead().buffered().use { source ->
                require(file.baseFile.length() <= 256L * 1024 * 1024)
                source.mark(2)
                legacy = source.read() != 0x1f || source.read() != 0x8b
                source.reset()
                val stream = if (legacy) source else GZIPInputStream(source)
                JsonReader(stream.bufferedReader()).use { input -> readLibrary(input, login, onChannels) }
            } ?: return null
            // The repository holds the profile lock. A failed migration leaves the old file usable.
            if (legacy) runCatching { save(login, restored) }
            publish(login, restored)
            restored
        }.getOrNull()
    }

    private fun readLibrary(input: JsonReader, login: ProviderCredentials,
        onChannels: (ProviderSession) -> Unit): CachedLibrary? {
        input.beginArray()
        val version = input.nextInt()
        require(version in 1..3)
        val username = input.nextString()
        if (username != login.username) return null
        val loaded = input.nextLong()
        val status = input.nextString()
        val expiry = input.nextLong().takeIf { it > 0 }
        val format = input.nextString()
        val channels = mutableListOf<Channel>()
        input.beginArray()
        while (input.hasNext()) {
            require(channels.size < 100_000)
            input.beginArray()
            val id = input.nextLong()
            val name = input.nextString()
            val group = input.nextString()
            val tvgId = input.nextString()
            val tvgName = input.nextString()
            val logo = input.nextString()
            val number = if (version >= 3) input.nextInt().takeIf { it > 0 } else channels.size + 1
            input.endArray()
            channels += Channel(name, XtreamProvider.stream(login, id, format), group, tvgId, tvgName, logo, number)
        }
        input.endArray()
        onChannels(ProviderSession(ProviderAccount(username, status, expiry, format), channels, Guide(emptyList()), null))
        val programmes = mutableListOf<Programme>()
        input.beginArray()
        while (input.hasNext()) {
            require(programmes.size < 300_000)
            input.beginArray()
            val programme = Programme(input.nextString(), input.nextString(), input.nextLong(), input.nextLong(), input.nextString())
            programmes += if (version >= 2) programme.copy(artwork = input.nextString(), category = input.nextString()) else programme
            input.endArray()
        }
        input.endArray()
        val aliases = mutableMapOf<String, String>()
        input.beginObject()
        while (input.hasNext()) { require(aliases.size < 100_000); aliases[input.nextName()] = input.nextString() }
        input.endObject()
        input.endArray()
        require(input.peek() == android.util.JsonToken.END_DOCUMENT)
        return CachedLibrary(ProviderSession(ProviderAccount(username, status, expiry, format), channels, Guide(programmes, aliases), null),
            if (version < 3) 0 else loaded)
    }

    fun publish(login: ProviderCredentials, cached: CachedLibrary) {
        latest = Triple(name, login.username, cached)
    }

    fun save(login: ProviderCredentials, cached: CachedLibrary) {
        publish(login, cached)
        val output = file.startWrite()
        try {
            val session = cached.session
            // Close gzip (including trailer) before AtomicFile syncs and closes its own descriptor.
            val sink = object : FilterOutputStream(output) {
                override fun close() = flush()
                override fun write(bytes: ByteArray, off: Int, len: Int) = output.write(bytes, off, len)
            }
            GZIPOutputStream(sink, 32768).use { gzip ->
                val writer = JsonWriter(gzip.bufferedWriter())
                writer.beginArray().value(3).value(login.username).value(cached.loadedAt)
                    .value(session.account.status).value(session.account.expiresAt ?: 0).value(session.account.format)
                writer.beginArray()
                session.channels.forEach { channel ->
                    writer.beginArray().value(streamId(channel)).value(channel.name).value(channel.group)
                        .value(channel.tvgId).value(channel.tvgName).value(channel.logo).value(channel.number ?: 0).endArray()
                }
                writer.endArray().beginArray()
                session.guide.cachedProgrammes().forEach {
                    writer.beginArray().value(it.channel).value(it.title).value(it.start).value(it.end).value(it.description)
                        .value(it.artwork).value(it.category).endArray()
                }
                writer.endArray().beginObject()
                session.guide.cachedAliases().forEach { (alias, id) -> writer.name(alias).value(id) }
                writer.endObject().endArray()
                writer.flush()
            }
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    fun forget() {
        if (latest?.first == name) latest = null
        file.delete()
    }

    companion object {
        // One active library: don't pin multiple 300k-programme guides in TV RAM.
        @Volatile private var latest: Triple<String, String, CachedLibrary>? = null
        internal fun clearMemory() { latest = null }
        private fun streamId(channel: Channel) = URI(channel.url).path.substringAfterLast('/').substringBefore('.').toLong()
        private fun rebind(channels: List<Channel>, login: ProviderCredentials): List<Channel> {
            if (channels.firstOrNull()?.let {
                it.url == XtreamProvider.stream(login, streamId(it), it.url.substringAfterLast('.'))
            } != false) return channels
            return channels.map { it.copy(url = XtreamProvider.stream(login, streamId(it), it.url.substringAfterLast('.'))) }
        }
    }
}
