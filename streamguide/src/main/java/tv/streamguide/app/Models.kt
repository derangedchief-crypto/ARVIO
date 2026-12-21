package tv.streamguide.app

import java.security.MessageDigest

data class Channel(
    val name: String,
    val url: String,
    val group: String = "Ungrouped",
    val tvgId: String = "",
    val tvgName: String = "",
    val logo: String = "",
) {
    val id: String by lazy {
        MessageDigest.getInstance("SHA-256")
            .digest("$tvgId\u0000$url".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

data class Playlist(val channels: List<Channel>, val guideUrl: String?)

data class Programme(
    val channel: String,
    val title: String,
    val start: Long,
    val end: Long,
    val description: String = "",
)

class Guide(
    programmes: List<Programme>,
    private val aliases: Map<String, String> = emptyMap(),
) {
    private val byChannel = programmes.groupBy { it.channel }.mapValues { (_, value) -> value.sortedBy { it.start } }
    val count: Int = programmes.size
    internal fun cachedProgrammes(): Sequence<Programme> = byChannel.values.asSequence().flatten()
    internal fun cachedAliases(): Map<String, String> = aliases

    fun schedule(channel: Channel, now: Long): List<Programme> {
        val key = sequenceOf(channel.tvgId, channel.tvgName, channel.name)
            .filter { it.isNotBlank() }
            .map { if (byChannel.containsKey(it)) it else aliases[it.lowercase()] ?: it }
            .firstOrNull { byChannel.containsKey(it) } ?: return emptyList()
        return byChannel.getValue(key).filter { it.end > now }.take(48)
    }

    fun now(channel: Channel, time: Long): Programme? =
        schedule(channel, time).firstOrNull { it.start <= time && it.end > time }
}
