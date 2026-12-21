package tv.streamguide.app

/** Live factual programmes must never inherit a same-named film's artwork. */
internal object ArtworkMatch {
    private val factual = Regex("(?i)\\b(sports?|news|NFL|NHL|NBA|MLB|football|hockey|basketball|baseball|highlights|press conferences|weather|newscast)\\b")
    fun kind(programme: Programme, channel: Channel?): String {
        if (factual.containsMatchIn("${programme.category} ${programme.title} ${programme.description}") ||
            Regex("(?i)\\b(TSN|ESPN|SPORTSNET|CNN|CP24|CP42|MSNBC|NEWS)\\b")
                .containsMatchIn(channel?.name.orEmpty())) return "factual"
        if (Regex("(?i)movie|film").containsMatchIn(programme.category)) return "movie"
        if (Regex("(?i)series|sitcom|episode|S\\d+\\s*E\\d+").containsMatchIn("${programme.category} ${programme.description}")) return "tv"
        return "unknown"
    }

    fun compatible(kind: String, mediaType: String, description: String, overview: String): Boolean {
        if (kind == "factual") return false
        if (kind != "unknown") return kind == mediaType
        if (mediaType == "tv") return true
        if (mediaType != "movie") return false
        fun words(value: String) = Regex("[a-z]{5,}").findAll(value.lowercase())
            .map { it.value }.filter { it !in setOf("their", "there", "about", "after", "before", "while", "which", "through") }.toSet()
        return words(description).intersect(words(overview)).size >= 3
    }
}
