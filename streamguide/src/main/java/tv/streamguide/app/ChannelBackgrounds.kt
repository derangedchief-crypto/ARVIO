package tv.streamguide.app

import org.json.JSONObject
import java.util.Locale

/** Curated photographs/promo backgrounds, never provider logos or guessed programme art. */
internal object ChannelBackgrounds {
    const val manifestUrl = "https://raw.githubusercontent.com/derangedchief-crypto/ARVIO/design/tv-visual-refresh/artwork/channel-backgrounds.json"
    const val cp24 = "https://bellmedia-images.imgix.net/lede/wp-content/uploads/2018/06/CP24-Election.jpg?w=1280&auto=format&q=75"
    val bundled = mapOf("cp24" to cp24)

    fun key(name: String): String = name.lowercase(Locale.ROOT)
        .replace(Regex("^\\s*(?:ca|can|canada|us|usa|uk)\\s*[|:⁃-]\\s*"), "")
        .replace(Regex("\\s+(?:fhd|uhd|hd|sd|4k|1080p|720p)(?:\\s.*)?$"), "")
        .replace(Regex("[^\\p{L}\\p{N}]"), "")

    fun parse(text: String): Map<String, String> {
        val document = JSONObject(text)
        require(document.getInt("version") == 1)
        val entries = document.getJSONArray("channels")
        require(entries.length() <= 2000)
        val result = mutableMapOf<String, String>()
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            val url = entry.getString("background")
            require(url.startsWith("https://"))
            require(entry.getString("source").startsWith("https://"))
            val names = entry.getJSONArray("names")
            for (j in 0 until names.length()) {
                val name = key(names.getString(j))
                require(name.isNotBlank())
                result[name] = url
            }
        }
        return result
    }
}
