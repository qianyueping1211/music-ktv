package com.musicktv.tv.net

import com.musicktv.tv.model.CatalogPlaylist
import com.musicktv.tv.model.CatalogPlaylistSong
import com.musicktv.tv.model.DiscoveredServer
import com.musicktv.tv.model.JsonParsers
import com.musicktv.tv.model.LrcLine
import com.musicktv.tv.model.OnlineResult
import com.musicktv.tv.model.RoomState
import com.musicktv.tv.model.SingerItem
import com.musicktv.tv.model.Song
import com.musicktv.tv.model.TaskItem
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class ServerClient(private val scope: CoroutineScope) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    private val _roomState = MutableStateFlow(RoomState())
    val roomState: StateFlow<RoomState> = _roomState

    private val _voiceBanner = MutableStateFlow<String?>(null)
    val voiceBanner: StateFlow<String?> = _voiceBanner

    private val _tasks = MutableStateFlow<List<TaskItem>>(emptyList())
    val tasks: StateFlow<List<TaskItem>> = _tasks

    private val _libraryVersion = MutableStateFlow(0L)
    val libraryVersion: StateFlow<Long> = _libraryVersion

    private val _lyricsVersion = MutableStateFlow(0L)
    val lyricsVersion: StateFlow<Long> = _lyricsVersion

    fun showVoiceBanner(text: String?) {
        _voiceBanner.value = text
    }

    @Volatile private var baseUrl: String = ""
    @Volatile private var ws: WebSocket? = null
    private var reconnectJob: Job? = null

    fun connect(url: String) {
        disconnect()
        baseUrl = url.trim().trimEnd('/')
        openWebSocket()
    }

    fun disconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
        ws?.close(1000, "disconnect")
        ws = null
        baseUrl = ""
        _roomState.value = RoomState()
        _tasks.value = emptyList()
        _connected.value = false
    }

    private fun openWebSocket() {
        if (baseUrl.isBlank()) return
        val wsUrl = baseUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/ws?role=tv"
        val req = Request.Builder().url(wsUrl).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (webSocket !== ws) return
                _connected.value = true
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== ws) return
                try {
                    val env = JSONObject(text)
                    when (env.optString("type")) {
                        "room_state" -> env.optJSONObject("data")?.let {
                            _roomState.value = JsonParsers.parseRoomState(it)
                        }
                        "voice_toast" -> env.optJSONObject("data")?.let { d ->
                            val msg = d.optString("message", "")
                            val spoken = d.optString("text", "")
                            _voiceBanner.value = when {
                                spoken.isNotBlank() && msg.isNotBlank() -> "「$spoken」 → $msg"
                                msg.isNotBlank() -> msg
                                else -> null
                            }
                        }
                        "task_update" -> env.optJSONObject("data")?.let { d ->
                            val updated = JsonParsers.parseTask(d)
                            if (updated.id.isNotBlank()) {
                                val cur = _tasks.value.filterNot { it.id == updated.id }
                                _tasks.value = (listOf(updated) + cur).take(60)
                                if (updated.status == "completed") {
                                    _voiceBanner.value = if (updated.type == "separate") "伴奏已就绪 · ${updated.title}" else "已入库 · ${updated.title}"
                                } else if (updated.status == "failed") {
                                    _voiceBanner.value = "任务失败：${updated.title}"
                                }
                            }
                        }
                        "library_updated" -> {
                            _libraryVersion.value = System.currentTimeMillis()
                        }
                        "lyrics_updated" -> {
                            _lyricsVersion.value = System.currentTimeMillis()
                            _voiceBanner.value = "歌词已更新"
                        }
                    }
                } catch (_: Exception) {
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket !== ws) return
                _connected.value = false
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== ws) return
                _connected.value = false
                if (code != 1000) scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(2500)
            openWebSocket()
        }
    }

    fun sendProgress(posMs: Long, durMs: Long, isPlaying: Boolean, tvVolumePct: Int? = null) {
        val payload = JSONObject().apply {
            put("type", "tv_progress")
            put("position_ms", posMs)
            put("duration_ms", durMs)
            put("is_playing", isPlaying)
            if (tvVolumePct != null && tvVolumePct in 0..100) {
                put("tv_volume", tvVolumePct)
            }
        }
        ws?.send(payload.toString())
    }

    fun sendEnded() {
        ws?.send(JSONObject().put("type", "tv_ended").toString())
    }

    fun sendControl(
        action: String,
        audioMode: String? = null,
        channelMode: String? = null,
        pitchSemitones: Int? = null,
        vocalVolume: Float? = null
    ) {
        val payload = JSONObject().apply {
            put("type", "control")
            put("action", action)
            if (audioMode != null) put("audio_mode", audioMode)
            if (channelMode != null) put("channel_mode", channelMode)
            if (pitchSemitones != null) put("pitch_semitones", pitchSemitones)
            if (vocalVolume != null) put("vocal_volume", vocalVolume.toDouble())
        }
        ws?.send(payload.toString())
    }

    suspend fun sendVoiceCommand(wavBytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext "未连接 NAS 服务端"
        try {
            val body = wavBytes.toRequestBody("audio/wav".toMediaType())
            val req = Request.Builder()
                .url("$baseUrl/api/voice/ktv")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: ""
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful) {
                    return@withContext obj?.optString("error")?.ifBlank { "语音识别失败 (${resp.code})" }
                        ?: "语音识别失败 (${resp.code})"
                }
                obj?.optString("message")?.ifBlank { "已执行语音指令" } ?: "已执行语音指令"
            }
        } catch (e: Exception) {
            "语音请求失败：${e.message}"
        }
    }

    suspend fun searchOnline(query: String, source: String = "bilibili"): List<OnlineResult> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank() || query.isBlank()) return@withContext emptyList()
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val req = Request.Builder().url("$baseUrl/api/online/search?source=$source&q=$encoded").build()
            http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build().newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("items") ?: return@withContext emptyList()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(JsonParsers::parseOnlineResult) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun startOnlineDownload(
        url: String,
        title: String,
        artist: String = "",
        source: String = "bilibili",
        autoQueue: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank() || url.isBlank()) return@withContext false
        try {
            val payload = JSONObject().apply {
                put("url", url)
                put("title", title)
                put("artist", artist)
                put("source", source)
                put("auto_queue", autoQueue)
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url("$baseUrl/api/online/download").post(body).build()
            http.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun refreshTasks() = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext
        runCatching {
            val req = Request.Builder().url("$baseUrl/api/tasks").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("items") ?: return@use
                _tasks.value = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(JsonParsers::parseTask) }.take(60)
            }
        }
    }

    suspend fun setTaskPriority(taskId: String, priority: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("priority", priority).toString().toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url("$baseUrl/api/tasks/$taskId/priority").post(body).build()
            http.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun retryTask(taskId: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = "{}".toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url("$baseUrl/api/tasks/$taskId/retry").post(body).build()
            http.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun cancelTask(taskId: String) = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank() || taskId.isBlank()) return@withContext
        runCatching {
            val empty = "".toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url("$baseUrl/api/tasks/$taskId/cancel").post(empty).build()
            http.newCall(req).execute().close()
        }
    }

    suspend fun fetchSingers(online: Boolean = false): List<SingerItem> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext emptyList()
        try {
            val suffix = if (online) "?source=igeba" else ""
            val req = Request.Builder().url("$baseUrl/api/catalog/singers$suffix").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("items") ?: return@withContext emptyList()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(JsonParsers::parseSinger) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchPlaylists(): List<CatalogPlaylist> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext emptyList()
        try {
            val req = Request.Builder().url("$baseUrl/api/catalog/playlists").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("items") ?: return@withContext emptyList()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(JsonParsers::parsePlaylist) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchPlaylistSongs(number: String, packageType: Int): List<CatalogPlaylistSong> =
        fetchCatalogTracks("playlists/$number?package_type=$packageType")

    suspend fun fetchSingerSongs(number: String): List<CatalogPlaylistSong> =
        fetchCatalogTracks("singers/$number/songs")

    private suspend fun fetchCatalogTracks(path: String): List<CatalogPlaylistSong> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext emptyList()
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/catalog/$path")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("items") ?: return@withContext emptyList()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(JsonParsers::parsePlaylistSong) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // Stream pages progressively so the TV shows the first 500 songs immediately instead of waiting for the full library.
    suspend fun fetchSongs(onProgress: ((List<Song>) -> Unit)? = null): List<Song> = withContext(Dispatchers.IO) {
        val server = baseUrl
        if (server.isBlank()) return@withContext emptyList()
        val songs = linkedMapOf<String, Song>()
        var offset = 0
        try {
            do {
                ensureActive()
                val req = Request.Builder().url("$server/api/songs?limit=500&offset=$offset").build()
                val page = http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext songs.values.toList()
                    JSONObject(resp.body?.string() ?: "{}")
                }
                val items = page.optJSONArray("items") ?: break
                val before = songs.size
                for (i in 0 until items.length()) {
                    val song = items.optJSONObject(i)?.let(JsonParsers::parseSong) ?: continue
                    songs[song.id] = song
                }
                offset += items.length()
                if (songs.size > before) {
                    val snapshot = songs.values.toList()
                    withContext(Dispatchers.Main) { onProgress?.invoke(snapshot) }
                }
                if (songs.size == before || offset >= page.optInt("total", offset)) break
            } while (server == baseUrl)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _voiceBanner.value = "本地曲库加载中断，请刷新"
        }
        songs.values.toList()
    }

    suspend fun addToQueue(songId: String, playNow: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext false
        try {
            val payload = JSONObject().apply {
                put("song_id", songId)
                put("added_by", "电视遥控器")
                put("play_now", playNow)
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url("$baseUrl/api/room/queue").post(body).build()
            http.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun topQueueItem(queueId: String) = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext
        runCatching {
            val empty = "".toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url("$baseUrl/api/room/queue/$queueId/top").post(empty).build()
            http.newCall(req).execute().close()
        }
    }

    suspend fun removeQueueItem(queueId: String) = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext
        runCatching {
            val req = Request.Builder().url("$baseUrl/api/room/queue/$queueId").delete().build()
            http.newCall(req).execute().close()
        }
    }

    suspend fun fetchLyrics(songId: String): List<LrcLine> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext emptyList()
        try {
            val req = Request.Builder().url("$baseUrl/api/lyrics/$songId").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string() ?: return@withContext emptyList()
                val obj = JSONObject(body)
                if (!obj.optBoolean("found", false)) return@withContext emptyList()
                JsonParsers.parseLrc(obj.optString("lrc", ""))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun discoverLanServers(): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val results = linkedMapOf<String, DiscoveredServer>()
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 1200
            }
            val data = "MUSIC_KTV_DISCOVER".toByteArray()
            val packet = DatagramPacket(
                data, data.size, InetAddress.getByName("255.255.255.255"), 18080
            )
            socket.send(packet)

            val deadline = System.currentTimeMillis() + 1400
            val buf = ByteArray(512)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val resp = DatagramPacket(buf, buf.size)
                    socket.receive(resp)
                    val host = resp.address.hostAddress ?: continue
                    val json = JSONObject(String(resp.data, 0, resp.length))
                    val port = json.optInt("port", 8080)
                    val name = json.optString("name", "Music KTV")
                    results["$host:$port"] = DiscoveredServer(name, host, port)
                } catch (_: Exception) {
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            socket?.close()
        }
        results.values.toList()
    }
}
