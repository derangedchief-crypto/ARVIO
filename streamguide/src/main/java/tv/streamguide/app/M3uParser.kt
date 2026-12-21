package tv.streamguide.app

import java.net.URI

object M3uParser {
    private val attribute = Regex("""([\w-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))""")

    fun parse(text: String, source: String? = null): Playlist {
        val result = mutableListOf<Channel>()
        var metadata = emptyMap<String, String>()
        var title = ""
        var group = ""
        var guide: String? = null
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTM3U", true) -> {
                    val attrs = attributes(line)
                    guide = (attrs["url-tvg"] ?: attrs["x-tvg-url"])?.split(',')?.firstOrNull()
                        ?.let { resolve(it, source) }
                }
                line.startsWith("#EXTINF:", true) -> {
                    val comma = unquotedComma(line)
                    metadata = attributes(if (comma >= 0) line.substring(0, comma) else line)
                    title = if (comma >= 0) line.substring(comma + 1).trim() else ""
                    group = metadata["group-title"].orEmpty()
                }
                line.startsWith("#EXTGRP:", true) -> group = line.substringAfter(':').trim()
                line.startsWith("#") -> Unit
                else -> {
                    val url = resolve(line, source)
                    if (url != null) {
                        result += Channel(
                            name = title.ifBlank { metadata["tvg-name"].orEmpty().ifBlank { "Channel ${result.size + 1}" } },
                            url = url,
                            group = group.ifBlank { "Ungrouped" },
                            tvgId = metadata["tvg-id"].orEmpty(),
                            tvgName = metadata["tvg-name"].orEmpty(),
                            logo = metadata["tvg-logo"].orEmpty(),
                        )
                    }
                    metadata = emptyMap()
                    title = ""
                    group = ""
                }
            }
        }
        return Playlist(result.distinctBy { it.id }, guide)
    }

    private fun attributes(value: String): Map<String, String> = attribute.findAll(value).associate {
        it.groupValues[1].lowercase() to it.groupValues.drop(2).firstOrNull { v -> v.isNotEmpty() }.orEmpty()
    }

    private fun unquotedComma(value: String): Int {
        var quote: Char? = null
        value.forEachIndexed { index, c ->
            if ((c == '"' || c == '\'') && (quote == null || quote == c)) quote = if (quote == null) c else null
            if (c == ',' && quote == null) return index
        }
        return -1
    }

    private fun resolve(value: String, source: String?): String? = runCatching {
        val uri = URI(value.trim())
        val resolved = if (uri.isAbsolute) uri else source?.let { URI(it).resolve(uri) } ?: return null
        if (resolved.scheme?.lowercase() in setOf("http", "https", "rtsp") && !resolved.host.isNullOrBlank()) resolved.toString() else null
    }.getOrNull()
}
