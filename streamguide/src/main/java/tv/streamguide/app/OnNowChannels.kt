package tv.streamguide.app

import kotlin.random.Random

/** A fresh mix per Home instance, stable during metadata refreshes in that visit. */
internal class OnNowChannels(private val seed: Int = Random.nextInt()) {
    private val region = Regex("(?i)\\b(CA|CAN|CANADA|US|USA|UNITED STATES)\\b")
    private val excluded = Regex("(?i)\\b(ATN|INDIA|INDIAN|SOUTH ASIAN|PPV|BACKUP)\\b")
    private val sports = Regex("(?i)\\b(TSN\\s*\\d*|SPORTSNET|SN\\s*(ONE|360|WORLD)|ESPN\\s*\\d*|FS[12]|FOX SPORTS|NFL NETWORK|NBA TV|NHL NETWORK|MLB NETWORK|GOLF|CBS SPORTS|BIG TEN|BTN|SEC NETWORK|ACC NETWORK)\\b")
    private val news = Regex("(?i)\\b(CP24|CP42|CBC NEWS|CTV NEWS|CNN|MSNBC|CNBC|FOX NEWS|NEWSNATION|THE WEATHER NETWORK|WEATHER CHANNEL)\\b")
    private val entertainment = Regex("(?i)\\b(CBC|CTV\\s*2?|GLOBAL|CITY\\s*TV|CITY|ABC|CBS|NBC|FOX|PBS|CW|TNT|TBS|USA|FX|FXX|AMC|A&E|BRAVO|SHOWCASE|W NETWORK|WILD BRAIN|DISCOVERY|HISTORY|NATIONAL GEOGRAPHIC|NAT GEO|HGTV|FOOD NETWORK|TLC|COMEDY|CRAVE|HBO|SHOWTIME|STARZ|HALLMARK|SYFY|SPACE|E!|MUCH|MTV|PARAMOUNT)\\b")
    private val unavailable = Regex("(?i)^(no (event|game)|coming up|next game|channel no longer|sports play.by.play|\\(\\d{4}\\))")
    private val prefix = Regex("(?i)^\\s*(CA|CAN|CANADA|US|USA)\\s*[:|\\-]\\s*")
    private val foreignPrefix = Regex("(?i)^\\s*(MX|MEX|UK|GB|IN|IND|AU|NZ|FR|DE|IT|ES|PT|BR|AR|PK|BD|TR)\\s*[:|\\-]")
    private val quality = Regex("(?i)\\b(FHD|UHD|HD|SD|4K|HEVC|H265|H264)\\b")
    private val punctuation = Regex("[^a-zA-Z0-9]")
    private var indexedChannels: List<Channel>? = null
    private var candidates = emptyList<Triple<Channel, Int, String>>()

    fun select(channels: List<Channel>, guide: Guide, now: Long, loadingGuide: Boolean = false): List<Channel> {
        if (guide.count == 0 && !loadingGuide) return emptyList()
        if (indexedChannels !== channels) {
            candidates = channels.mapNotNull { channel ->
                if (Thread.currentThread().isInterrupted) return emptyList()
                val label = "${channel.group} ${channel.name}"
                if (foreignPrefix.containsMatchIn(channel.name) ||
                    !region.containsMatchIn(label) ||
                    excluded.containsMatchIn(label)) return@mapNotNull null
                val name = channel.name.replace(prefix, "")
                val bucket = when {
                    sports.containsMatchIn(name) -> 0
                    news.containsMatchIn(name) -> 1
                    entertainment.containsMatchIn(name) -> 2
                    else -> return@mapNotNull null
                }
                Triple(channel, bucket, name.replace(quality, "").replace(punctuation, "").lowercase())
            }
            indexedChannels = channels
        }
        val random = Random(seed)
        val buckets = Array(3) { mutableListOf<Channel>() }
        val seen = mutableSetOf<String>()
        for ((channel, bucket, identity) in candidates) {
            if (Thread.currentThread().isInterrupted) return emptyList()
            if (guide.count > 0) {
                val programme = guide.now(channel, now) ?: continue
                if (programme.title.isBlank() || unavailable.containsMatchIn(programme.title)) continue
            }
            if (seen.add(identity)) buckets[bucket].add(channel)
        }
        buckets.forEach { it.shuffle(random) }
        val order = buckets.indices.shuffled(random)
        val result = mutableListOf<Channel>()
        var index = 0
        while (result.size < 40 && buckets.any { index < it.size }) {
            for (bucket in order) {
                buckets[bucket].getOrNull(index)?.let { if (result.size < 40) result.add(it) }
            }
            index++
        }
        return result
    }
}
