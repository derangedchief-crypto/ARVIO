package tv.streamguide.app

// Test fixtures only; not shipped in the provider-locked application.
object DemoLibrary {
    private const val VIDEO = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
    fun channels(): List<Channel> = listOf(
        "Sample News" to "News",
        "Sample Cinema" to "Entertainment",
        "Sample Nature" to "Documentary",
        "Sample Music" to "Entertainment",
        "Sample Travel" to "Documentary",
        "Sample Kitchen" to "Lifestyle",
        "Sample Sports" to "Sports",
        "Sample Culture" to "Documentary",
    ).mapIndexed { index, (name, group) -> Channel(name, VIDEO, group, "demo.$index") }

    fun guide(channels: List<Channel>, now: Long = System.currentTimeMillis()): Guide {
        val titles = listOf(
            listOf("World Today", "The Evening Report", "In Focus", "Newsroom"),
            listOf("The Midnight Hour", "Behind the Scenes", "Cinema Stories", "Weekend Matinee"),
            listOf("Wild Coast", "Life in the Forest", "Our Living Planet", "Ocean Worlds"),
            listOf("Studio Sessions", "The Live Set", "Late Night Jazz", "Sound & Vision"),
            listOf("Along the Coast", "Hidden Cities", "The Long Way Home", "On the Road"),
            listOf("The Weekend Table", "A Taste of Home", "Kitchen Stories", "Fresh Ideas"),
            listOf("Matchday", "Sporting Stories", "Inside the Game", "The Highlights"),
            listOf("World of Design", "Art & Architecture", "People and Places", "The Makers"),
        )
        val start = Timeline.floor(now) - Timeline.HALF_HOUR
        return Guide(channels.flatMapIndexed { index, channel ->
            var cursor = start
            (0 until 12).map { slot ->
                val duration = (if ((index + slot) % 3 == 0) 90 else if ((index + slot) % 2 == 0) 60 else 30) * 60000L
                Programme(channel.tvgId, titles[index % titles.size][slot % 4], cursor, cursor + duration,
                    "Sample programme listing for the demo guide. These are illustrative listings; every demo channel plays the same public Big Buck Bunny test stream.")
                    .also { cursor += duration }
            }
        })
    }
}
