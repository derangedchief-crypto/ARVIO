package tv.streamguide.app

import java.security.MessageDigest

data class Channel(
    val name: String,
    val url: String,
    val group: String = "Ungrouped",
    val tvgId: String = "",
    val tvgName: String = "",
    val logo: String = "",
    val number: Int? = null,
) {
    val id: String by lazy {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$tvgId\u0000$url".toByteArray(Charsets.UTF_8))
        // Avoid allocating a Formatter for every byte when a large lineup loads.
        val hex = "0123456789abcdef"
        CharArray(bytes.size * 2) { index ->
            val byte = bytes[index / 2].toInt() and 0xff
            hex[if (index % 2 == 0) byte ushr 4 else byte and 0xf]
        }.concatToString()
    }
}

data class Playlist(val channels: List<Channel>, val guideUrl: String?)

data class Programme(
    val channel: String,
    val title: String,
    val start: Long,
    val end: Long,
    val description: String = "",
    val artwork: String = "",
    val category: String = "",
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

    fun now(channel: Channel, time: Long): Programme? {
        // A current-programme lookup must not allocate/filter the full future schedule.
        for (id in arrayOf(channel.tvgId, channel.tvgName, channel.name)) {
            if (id.isBlank()) continue
            val schedule = byChannel[id] ?: aliases[id.lowercase()]?.let { byChannel[it] } ?: continue
            return schedule.firstOrNull { it.start <= time && it.end > time }
        }
        return null
    }
}
