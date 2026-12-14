package com.osbin.tumbao.data

import org.json.JSONObject

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnail: String,
    val durationSec: Long = 0,
) {
    /** Portada cuadrada en buena resolución. */
    val artwork: String
        get() = when {
            thumbnail.contains("googleusercontent.com") ->
                thumbnail.replace(Regex("=w\\d+-h\\d+.*$"), "=w544-h544-l90-rj")
            else -> "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("artist", artist)
        .put("thumbnail", thumbnail).put("duration", durationSec)

    companion object {
        fun fromJson(o: JSONObject) = Song(
            id = o.getString("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            thumbnail = o.optString("thumbnail"),
            durationSec = o.optLong("duration"),
        )
    }
}

fun formatDuration(sec: Long): String {
    if (sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** "4:51" -> 291 */
fun parseDuration(text: String?): Long {
    if (text.isNullOrBlank()) return 0
    return text.trim().split(":").fold(0L) { acc, p -> acc * 60 + (p.toLongOrNull() ?: return 0) }
}
