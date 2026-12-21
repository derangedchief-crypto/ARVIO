package tv.streamguide.app

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

object XmlTvParser {
    private val dateFormat = DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT)
    private val whitespace = Regex("\\s+")
    fun parse(input: InputStream, now: Long = System.currentTimeMillis(),
              channelIds: Set<String>? = null, perChannelLimit: Int = Int.MAX_VALUE): Guide {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        val programmes = mutableListOf<Programme>()
        val counts = mutableMapOf<String, Int>()
        val aliases = mutableMapOf<String, String>()
        var channel = ""
        var start: Long? = null
        var end: Long? = null
        var title = ""
        var description = ""
        var artwork = ""
        var category = ""
        var channelDefinition: String? = null
        var inProgramme = false
        var rootSeen = false
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && !rootSeen) {
                require(parser.name == "tv") { "This file is not an XMLTV guide (expected a tv root element)." }
                rootSeen = true
            }
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "channel" -> if (!inProgramme) channelDefinition = parser.getAttributeValue(null, "id")
                    "display-name" -> if (channelDefinition != null) aliases[parser.nextText().lowercase()] = channelDefinition
                    "programme" -> {
                        inProgramme = true
                        channel = parser.getAttributeValue(null, "channel").orEmpty()
                        start = timestamp(parser.getAttributeValue(null, "start"))
                        end = timestamp(parser.getAttributeValue(null, "stop"))
                        title = ""
                        description = ""
                        artwork = ""
                        category = ""
                    }
                    "title" -> if (inProgramme) {
                        val text = parser.nextText()
                        if (title.isBlank()) title = text
                    }
                    "desc" -> if (inProgramme) {
                        val text = parser.nextText()
                        if (description.isBlank()) description = text.take(4000)
                    }
                    "icon" -> if (inProgramme && artwork.isBlank()) {
                        val url = parser.getAttributeValue(null, "src").orEmpty()
                        if (url.startsWith("https://") || url.startsWith("http://")) artwork = url
                    }
                    "category" -> if (inProgramme) {
                        val text = parser.nextText()
                        category = listOf(category, text).filter { it.isNotBlank() }.joinToString(", ")
                    }
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "channel" -> channelDefinition = null
                    "programme" -> {
                        val s = start
                        val e = end
                        if (channel.isNotBlank() && title.isNotBlank() && s != null && e != null &&
                            e > s && e > now && s < now + 8 * 86400000L &&
                            (channelIds == null || channel in channelIds) &&
                            counts.getOrDefault(channel, 0) < perChannelLimit) {
                            programmes += Programme(channel, title, s, e, description, artwork, category)
                            counts[channel] = counts.getOrDefault(channel, 0) + 1
                            require(programmes.size <= 300000) { "Guide is too large (maximum 300,000 upcoming programmes)." }
                        }
                        inProgramme = false
                    }
                }
            }
            parser.next()
        }
        require(rootSeen) { "The XMLTV guide is empty." }
        return Guide(programmes, aliases)
    }

    fun timestamp(value: String?): Long? = runCatching {
        val parts = value?.trim()?.split(whitespace) ?: return null
        val digits = parts[0]
        if (digits.length !in listOf(8, 10, 12, 14)) return null
        val padded = digits.padEnd(14, '0')
        val offset = if (parts.size > 1) ZoneOffset.of(parts[1]) else ZoneOffset.UTC
        LocalDateTime.parse(padded, dateFormat)
            .toInstant(offset).toEpochMilli()
    }.getOrNull()
}
