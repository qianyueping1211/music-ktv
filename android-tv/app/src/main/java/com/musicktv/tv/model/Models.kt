package com.musicktv.tv.model

import org.json.JSONArray
import org.json.JSONObject

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val initials: String = "",
    val pinyin: String = "",
    val language: String = "",
    val mediaType: String, // "audio" or "video"
    val fileExt: String = "",
    val durationMs: Long,
    val hasCover: Boolean,
    val hasLyrics: Boolean,
    val hasStems: Boolean,
    val dualTrackMv: Boolean,
    val source: String
)

data class SingerItem(
    val number: String = "",
    val pinyin: String = "",
    val name: String,
    val avatarUrl: String,
    val songCount: Int
)

data class CatalogPlaylist(
    val number: String,
    val packageType: Int,
    val name: String,
    val picture: String,
    val description: String,
    val songCount: Int
)

data class CatalogPlaylistSong(
    val number: String,
    val title: String,
    val artist: String,
    val language: String,
    val localSongId: String,
    val localMediaType: String,
    val hasStems: Boolean
)

data class OnlineResult(
    val id: String,
    val title: String,
    val uploader: String,
    val duration: Long,
    val thumbnail: String,
    val url: String,
    val source: String,
    val localSongId: String = "",
    val localMediaType: String = "",
    val dualTrackMv: Boolean = false
)

data class TaskItem(
    val updatedAt: Long,
    val autoQueue: Boolean,
    val priority: Boolean,
    val id: String,
    val type: String,
    val status: String,
    val progress: Int,
    val message: String,
    val songId: String,
    val title: String
)

data class QueueItem(
    val queueId: String,
    val song: Song,
    val addedBy: String
)

data class RoomState(
    val current: QueueItem? = null,
    val queue: List<QueueItem> = emptyList(),
    val history: List<QueueItem> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val audioMode: String = "original", // "original", "guide", "accompaniment"
    val channelMode: String = "auto",   // "auto", "left", "right", "swap_track"
    val pitchSemitones: Int = 0,        // -4 .. +4
    val vocalVolume: Float = 1.0f,
    val masterVolume: Float = 0.85f,
    val tvVolume: Int = -1,
    val replayNonce: Long = 0L,
    val seekNonce: Long = 0L,
    val seekTargetMs: Long = 0L
)

data class DiscoveredServer(
    val name: String,
    val host: String,
    val port: Int
) {
    val baseUrl: String get() = "http://$host:$port"
}

data class LrcLine(
    val timeMs: Long,
    val text: String
)

object JsonParsers {
    fun parseSong(obj: JSONObject): Song = Song(
        id = obj.optString("id"),
        title = obj.optString("title", "未知歌曲"),
        artist = obj.optString("artist", ""),
        album = obj.optString("album", ""),
        initials = obj.optString("initials", ""),
        pinyin = obj.optString("pinyin", ""),
        language = obj.optString("language", ""),
        mediaType = obj.optString("media_type", "audio"),
        fileExt = obj.optString("file_ext", ""),
        durationMs = obj.optLong("duration_ms", 0L),
        hasCover = obj.optBoolean("has_cover", false),
        hasLyrics = obj.optBoolean("has_lyrics", false),
        hasStems = obj.optBoolean("has_stems", false),
        dualTrackMv = obj.optBoolean("dual_track_mv", false),
        source = obj.optString("source", "local")
    )

    fun parseSinger(obj: JSONObject): SingerItem = SingerItem(
        number = obj.optString("number"),
        pinyin = obj.optString("pinyin"),
        name = obj.optString("name", ""),
        avatarUrl = obj.optString("avatar_url", ""),
        songCount = obj.optInt("song_count", 0)
    )

    fun parsePlaylist(obj: JSONObject): CatalogPlaylist = CatalogPlaylist(
        number = obj.optString("number", ""),
        packageType = obj.optInt("package_type", 0),
        name = obj.optString("name", ""),
        picture = obj.optString("picture", ""),
        description = obj.optString("description", ""),
        songCount = obj.optInt("song_count", 0)
    )

    fun parsePlaylistSong(obj: JSONObject): CatalogPlaylistSong = CatalogPlaylistSong(
        number = obj.optString("number", ""),
        title = obj.optString("title", ""),
        artist = obj.optString("artist", ""),
        language = obj.optString("language", ""),
        localSongId = obj.optString("local_song_id", ""),
        localMediaType = obj.optString("local_media_type", ""),
        hasStems = obj.optBoolean("has_stems", false)
    )

    fun parseOnlineResult(obj: JSONObject): OnlineResult = OnlineResult(
        id = obj.optString("id", ""),
        title = obj.optString("title", "未知标题"),
        uploader = obj.optString("uploader", ""),
        duration = obj.optLong("duration", 0L),
        thumbnail = obj.optString("thumbnail", ""),
        url = obj.optString("url", ""),
        localSongId = obj.optString("local_song_id", ""),
        localMediaType = obj.optString("local_media_type", ""),
        dualTrackMv = obj.optBoolean("dual_track_mv", false),
        source = obj.optString("source", "bilibili")
    )

    fun parseTask(obj: JSONObject): TaskItem = TaskItem(
        updatedAt = obj.optLong("updated_at", System.currentTimeMillis()),
        autoQueue = obj.optBoolean("auto_queue", false),
        priority = obj.optBoolean("priority", false),
        id = obj.optString("id", ""),
        type = obj.optString("type", "download"),
        status = obj.optString("status", ""),
        progress = obj.optInt("progress", 0),
        message = obj.optString("message", ""),
        songId = obj.optString("song_id", ""),
        title = obj.optString("title", "")
    )

    fun parseQueueItem(obj: JSONObject): QueueItem = QueueItem(
        queueId = obj.optString("queue_id"),
        song = parseSong(obj.optJSONObject("song") ?: JSONObject()),
        addedBy = obj.optString("added_by", "")
    )

    fun parseRoomState(obj: JSONObject): RoomState {
        val currentObj = obj.optJSONObject("current")
        val queueArr = obj.optJSONArray("queue") ?: JSONArray()
        val list = mutableListOf<QueueItem>()
        for (i in 0 until queueArr.length()) {
            queueArr.optJSONObject(i)?.let { list.add(parseQueueItem(it)) }
        }
        return RoomState(
            current = currentObj?.let { parseQueueItem(it) },
            queue = list,
            history = obj.optJSONArray("history")?.let { array ->
                (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let { parseQueueItem(it) } }
            }.orEmpty(),
            isPlaying = obj.optBoolean("is_playing", false),
            positionMs = obj.optLong("position_ms", 0L),
            durationMs = obj.optLong("duration_ms", 0L),
            audioMode = obj.optString("audio_mode", "original"),
            channelMode = obj.optString("channel_mode", "auto"),
            pitchSemitones = obj.optInt("pitch_semitones", 0),
            vocalVolume = obj.optDouble("vocal_volume", 1.0).toFloat(),
            masterVolume = obj.optDouble("master_volume", 0.85).toFloat(),
            tvVolume = obj.optInt("tv_volume", -1),
            replayNonce = obj.optLong("replay_nonce", 0L),
            seekNonce = obj.optLong("seek_nonce", 0L),
            seekTargetMs = obj.optLong("seek_target_ms", 0L)
        )
    }

    private val lrcRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")

    fun parseLrc(raw: String): List<LrcLine> {
        if (raw.isBlank()) return emptyList()
        val out = mutableListOf<LrcLine>()
        for (line in raw.lines()) {
            val matches = lrcRegex.findAll(line).toList()
            if (matches.isEmpty()) continue
            val text = line.replace(lrcRegex, "").trim()
            if (text.isEmpty()) continue
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val ms = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                out.add(LrcLine(timeMs = min * 60_000 + sec * 1_000 + ms, text = text))
            }
        }
        return out.sortedBy { it.timeMs }
    }
}
