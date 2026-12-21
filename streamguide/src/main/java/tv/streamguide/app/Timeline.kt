package tv.streamguide.app

data class GuideCell(val start: Long, val end: Long, val programme: Programme?)

object Timeline {
    const val HALF_HOUR = 30 * 60 * 1000L
    const val WINDOW = 3 * 60 * 60 * 1000L

    fun floor(time: Long): Long = Math.floorDiv(time, HALF_HOUR) * HALF_HOUR

    fun cells(programmes: List<Programme>, start: Long, end: Long): List<GuideCell> {
        require(end > start)
        val cells = mutableListOf<GuideCell>()
        var cursor = start
        for (programme in programmes.sortedBy { it.start }) {
            if (programme.end <= cursor || programme.start >= end) continue
            if (programme.start > cursor) cells += GuideCell(cursor, programme.start.coerceAtMost(end), null)
            val left = maxOf(cursor, programme.start)
            val right = minOf(end, programme.end)
            if (right > left) {
                cells += GuideCell(left, right, programme)
                cursor = right
            }
            if (cursor >= end) break
        }
        if (cursor < end) cells += GuideCell(cursor, end, null)
        return cells
    }
}
