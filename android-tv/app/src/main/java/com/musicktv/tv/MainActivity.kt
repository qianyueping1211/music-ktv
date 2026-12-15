package com.musicktv.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.musicktv.tv.model.CatalogPlaylist
import com.musicktv.tv.model.DiscoveredServer
import com.musicktv.tv.model.LrcLine
import com.musicktv.tv.model.SingerItem
import com.musicktv.tv.model.Song
import com.musicktv.tv.net.ServerClient
import com.musicktv.tv.player.KtvPlayerEngine
import com.musicktv.tv.ui.ConnectScreen
import com.musicktv.tv.ui.IdleScreen
import com.musicktv.tv.ui.KtvPlayerScreen
import com.musicktv.tv.ui.TvBrowseScreen
import com.musicktv.tv.voice.VoiceRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var client: ServerClient
    private lateinit var engine: KtvPlayerEngine
    private val voiceRecorder = VoiceRecorder()

    private val showControlsState = mutableStateOf(false)
    private val controlActivityNonce = mutableLongStateOf(0L)
    private val showQrState = mutableStateOf(true)
    private val serverUrlState = mutableStateOf("")
    private val isListeningState = mutableStateOf(false)
    private val browsingSongsState = mutableStateOf(false)

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            triggerVoiceCapture()
        } else {
            client.showVoiceBanner("未授予麦克风权限，无法语音点歌")
        }
    }

    private fun triggerVoiceCapture() {
        if (voiceRecorder.isRecording) {
            voiceRecorder.stop()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        lifecycleScope.launch {
            isListeningState.value = true
            val wav = voiceRecorder.recordWav16k(5000L)
            isListeningState.value = false
            if (wav == null) {
                client.showVoiceBanner("未检测到有效语音，请靠近麦克风重试")
                return@launch
            }
            client.showVoiceBanner("识别中...")
            val msg = client.sendVoiceCommand(wav)
            client.showVoiceBanner(msg)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences("music_ktv_prefs", Context.MODE_PRIVATE)
        serverUrlState.value = prefs.getString("server_url", null) ?: "http://192.168.3.11:28080"

        client = ServerClient(lifecycleScope)
        engine = KtvPlayerEngine(
            context = this,
            onEnded = { client.sendEnded() },
            onError = { errMsg ->
                client.showVoiceBanner("播放异常：$errMsg，即将自动切歌")
                lifecycleScope.launch {
                    delay(2200)
                    client.sendEnded()
                }
            }
        )

        if (serverUrlState.value.isNotBlank()) {
            client.connect(serverUrlState.value)
        }

        setContent {
            val serverUrl by serverUrlState
            val connected by client.connected.collectAsState()
            val roomState by client.roomState.collectAsState()
            val voiceBanner by client.voiceBanner.collectAsState()
            val tasks by client.tasks.collectAsState()
            val libraryVersion by client.libraryVersion.collectAsState()
            val isListening by isListeningState
            var showControls by showControlsState
            val activityNonce by controlActivityNonce
            var showQr by showQrState

            // Auto-hide Apple TV bottom glass control dock after 10s of inactivity
            LaunchedEffect(showControls, activityNonce) {
                if (showControls) {
                    delay(10_000)
                    showControls = false
                }
            }
            var browsingSongs by browsingSongsState

            var librarySongs by remember { mutableStateOf<List<Song>>(emptyList()) }
            var librarySingers by remember { mutableStateOf<List<SingerItem>>(emptyList()) }
            var catalogPlaylists by remember { mutableStateOf<List<CatalogPlaylist>>(emptyList()) }
            var loadingSongs by remember { mutableStateOf(false) }
            var lastBackPressMs by remember { mutableLongStateOf(0L) }

            BackHandler(enabled = serverUrl.isNotBlank()) {
                when {
                    browsingSongs -> browsingSongs = false
                    roomState.current != null && showControls -> showControls = false
                    roomState.current != null -> browsingSongs = true
                    else -> {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressMs < 2000L) {
                            finish()
                        } else {
                            lastBackPressMs = now
                            client.showVoiceBanner("再按一次返回键退出 Music KTV")
                        }
                    }
                }
            }

            LaunchedEffect(serverUrl, browsingSongs, libraryVersion) {
                if (serverUrl.isNotBlank() && (browsingSongs || librarySongs.isEmpty() || libraryVersion > 0L)) {
                    loadingSongs = true
                    librarySongs = client.fetchSongs()
                    librarySingers = client.fetchSingers()
                    client.refreshTasks()
                    if (catalogPlaylists.isEmpty()) {
                        catalogPlaylists = client.fetchPlaylists()
                    }
                    loadingSongs = false
                }
            }

            LaunchedEffect(voiceBanner) {
                if (!voiceBanner.isNullOrBlank()) {
                    delay(4200)
                    client.showVoiceBanner(null)
                }
            }

            var discovered by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }
            var scanning by remember { mutableStateOf(false) }

            var lyrics by remember { mutableStateOf<List<LrcLine>>(emptyList()) }
            var positionMs by remember { mutableLongStateOf(0L) }
            var durationMs by remember { mutableLongStateOf(0L) }

            var loadedQueueId by remember { mutableStateOf<String?>(null) }
            var loadedHasStems by remember { mutableStateOf(false) }
            var lastReplayNonce by remember { mutableLongStateOf(0L) }
            var lastSeekNonce by remember { mutableLongStateOf(0L) }

            LaunchedEffect(serverUrl) {
                if (serverUrl.isBlank()) {
                    scanning = true
                    discovered = client.discoverLanServers()
                    scanning = false
                }
            }

            // Sync media item when current song or stem availability changes
            LaunchedEffect(roomState.current?.queueId, roomState.current?.song?.hasStems, serverUrl) {
                val cur = roomState.current
                if (cur == null || serverUrl.isBlank()) {
                    loadedQueueId = null
                    lyrics = emptyList()
                    engine.clear()
                } else if (cur.queueId != loadedQueueId || cur.song.hasStems != loadedHasStems) {
                    val keepPos = if (cur.queueId == loadedQueueId) engine.currentPositionMs else 0L
                    loadedQueueId = cur.queueId
                    loadedHasStems = cur.song.hasStems
                    engine.loadSong(serverUrl, cur.song, roomState.isPlaying)
                    if (keepPos > 0L) engine.seekTo(keepPos)
                    engine.applyAudioMix(
                        roomState.audioMode,
                        roomState.channelMode,
                        roomState.pitchSemitones,
                        roomState.vocalVolume,
                        roomState.masterVolume
                    )
                    lyrics = if (cur.song.mediaType == "audio") client.fetchLyrics(cur.song.id) else emptyList()
                }
            }

            // Sync play/pause & audio mix
            LaunchedEffect(
                roomState.isPlaying,
                roomState.audioMode,
                roomState.channelMode,
                roomState.pitchSemitones,
                roomState.vocalVolume,
                roomState.masterVolume
            ) {
                engine.setPlaying(roomState.isPlaying)
                engine.applyAudioMix(
                    roomState.audioMode,
                    roomState.channelMode,
                    roomState.pitchSemitones,
                    roomState.vocalVolume,
                    roomState.masterVolume
                )
            }

            // Sync replay & seek commands
            LaunchedEffect(roomState.replayNonce) {
                if (roomState.replayNonce != lastReplayNonce && roomState.replayNonce > 0) {
                    lastReplayNonce = roomState.replayNonce
                    engine.seekTo(0L)
                    engine.setPlaying(true)
                }
            }
            LaunchedEffect(roomState.seekNonce) {
                if (roomState.seekNonce != lastSeekNonce && roomState.seekNonce > 0) {
                    lastSeekNonce = roomState.seekNonce
                    engine.seekTo(roomState.seekTargetMs)
                }
            }

            // Smooth lyric ticker + vocal stem drift sync + progress heartbeat
            LaunchedEffect(loadedQueueId) {
                var tick = 0
                while (loadedQueueId != null) {
                    positionMs = engine.currentPositionMs
                    durationMs = engine.durationMs
                    engine.syncVocalDrift()
                    if (tick % 6 == 0) {
                        client.sendProgress(positionMs, durationMs, engine.isActuallyPlaying)
                    }
                    tick++
                    delay(160)
                }
            }

            val connectTo: (String) -> Unit = { url ->
                val raw = url.trim().trimEnd('/')
                val clean = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "http://$raw"
                prefs.edit().putString("server_url", clean).apply()
                serverUrlState.value = clean
                client.connect(clean)
            }

            val openSetup: () -> Unit = {
                client.disconnect()
                engine.clear()
                serverUrlState.value = ""
            }

            when {
                serverUrl.isBlank() -> {
                    ConnectScreen(
                        discovered = discovered,
                        initialUrl = prefs.getString("server_url", "") ?: "",
                        scanning = scanning,
                        onRescan = {
                            lifecycleScope.launch {
                                scanning = true
                                discovered = client.discoverLanServers()
                                scanning = false
                            }
                        },
                        onConnect = connectTo
                    )
                }

                browsingSongs -> {
                    TvBrowseScreen(
                        serverUrl = serverUrl,
                        songs = librarySongs,
                        singers = librarySingers,
                        playlists = catalogPlaylists,
                        tasks = tasks,
                        loading = loadingSongs,
                        roomState = roomState,
                        isListening = isListening,
                        voiceBanner = voiceBanner,
                        onRefresh = {
                            lifecycleScope.launch {
                                loadingSongs = true
                                librarySongs = client.fetchSongs()
                                librarySingers = client.fetchSingers()
                                catalogPlaylists = client.fetchPlaylists()
                                client.refreshTasks()
                                loadingSongs = false
                            }
                        },
                        onPickSong = { song ->
                            lifecycleScope.launch {
                                val wasIdle = roomState.current == null
                                val ok = client.addToQueue(song.id)
                                if (ok) {
                                    client.showVoiceBanner(if (wasIdle) "开始演唱：${song.title}" else "已加入点歌单：${song.title}")
                                    if (wasIdle) {
                                        browsingSongs = false
                                    }
                                }
                            }
                        },
                        onPickSongId = { songId, title ->
                            lifecycleScope.launch {
                                val wasIdle = roomState.current == null
                                val ok = client.addToQueue(songId)
                                if (ok) {
                                    client.showVoiceBanner(if (wasIdle) "开始演唱：$title" else "已加入点歌单：$title")
                                    if (wasIdle) {
                                        browsingSongs = false
                                    }
                                }
                            }
                        },
                        onLoadPlaylistSongs = { num, pkgType -> client.fetchPlaylistSongs(num, pkgType) },
                        onSearchOnline = { q, source -> client.searchOnline(q, source) },
                        onDownloadOnline = { item ->
                            lifecycleScope.launch {
                                val ok = client.startOnlineDownload(item.url, item.title, item.uploader, item.source, autoQueue = true)
                                client.showVoiceBanner(if (ok) "已开始下载「${item.title}」，完成后自动点唱" else "下载提交失败")
                                client.refreshTasks()
                            }
                        },
                        onDownloadChartSong = { cs, useIgeba ->
                            lifecycleScope.launch {
                                if (useIgeba) {
                                    val ok = client.startOnlineDownload("igeba:${cs.number}", cs.title, cs.artist, "igeba", autoQueue = true)
                                    client.showVoiceBanner(if (ok) "i歌霸下载后自动点唱" else "提交失败，请检查曲库")
                                    client.refreshTasks()
                                    return@launch
                                }
                                val q = listOf(cs.artist, cs.title).filter { it.isNotBlank() }.joinToString(" ")
                                client.showVoiceBanner("正在为「${cs.title}」匹配 B站 KTV 源...")
                                val found = client.searchOnline(q, "bilibili")
                                val best = found.firstOrNull()
                                if (best == null) {
                                    client.showVoiceBanner("未找到「${cs.title}」的在线源")
                                } else {
                                    val ok = client.startOnlineDownload(best.url, cs.title, cs.artist, "bilibili", autoQueue = true)
                                    client.showVoiceBanner(if (ok) "正在下载「${cs.title}」，完成后自动入库并点唱" else "下载提交失败")
                                    client.refreshTasks()
                                }
                            }
                        },
                        onCancelTask = { tid ->
                            lifecycleScope.launch {
                                client.cancelTask(tid)
                                client.refreshTasks()
                            }
                        },
                        onTopQueue = { qid -> lifecycleScope.launch { client.topQueueItem(qid) } },
                        onRemoveQueue = { qid -> lifecycleScope.launch { client.removeQueueItem(qid) } },
                        onVoiceClick = { triggerVoiceCapture() },
                        onBackToPlayer = { browsingSongs = false },
                        onChangeServer = {
                            browsingSongs = false
                            openSetup()
                        }
                    )
                }

                roomState.current == null -> {
                    IdleScreen(
                        serverUrl = serverUrl,
                        connected = connected,
                        isListening = isListening,
                        voiceBanner = voiceBanner,
                        onBrowseSongs = { browsingSongs = true },
                        onVoiceClick = { triggerVoiceCapture() },
                        onChangeServer = openSetup
                    )
                }

                else -> {
                    KtvPlayerScreen(
                        serverUrl = serverUrl,
                        roomState = roomState,
                        lyrics = lyrics,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        engine = engine,
                        showControls = showControls,
                        showQr = showQr,
                        isListening = isListening,
                        voiceBanner = voiceBanner,
                        onBrowseSongs = {
                            showControls = false
                            browsingSongs = true
                        },
                        onVoiceClick = { triggerVoiceCapture() },
                        onTogglePlay = { client.sendControl("toggle_play") },
                        onReplay = { client.sendControl("replay") },
                        onNext = { client.sendControl("next") },
                        onCycleAudioMode = {
                            val next = when (roomState.audioMode) {
                                "original" -> "guide"
                                "guide" -> "accompaniment"
                                else -> "original"
                            }
                            client.sendControl("audio_mode", audioMode = next)
                        },
                        onCycleChannelMode = {
                            val next = when (roomState.channelMode) {
                                "auto" -> "left"
                                "left" -> "right"
                                "right" -> "swap_track"
                                else -> "auto"
                            }
                            client.sendControl("channel_mode", channelMode = next)
                        },
                        onStepPitch = { delta ->
                            val next = (roomState.pitchSemitones + delta).coerceIn(-4, 4)
                            client.sendControl("pitch", pitchSemitones = next)
                        },
                        onToggleQr = { showQr = !showQr },
                        onChangeServer = openSetup
                    )
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (showControlsState.value) {
            controlActivityNonce.longValue = System.currentTimeMillis()
        }
        if (serverUrlState.value.isNotBlank() &&
            (keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || keyCode == KeyEvent.KEYCODE_SEARCH)
        ) {
            triggerVoiceCapture()
            return true
        }
        if (browsingSongsState.value) {
            return super.onKeyDown(keyCode, event)
        }
        val hasSong = client.roomState.value.current != null && serverUrlState.value.isNotBlank()
        if (hasSong) {
            when (keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!showControlsState.value) {
                        showControlsState.value = true
                        return true
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    client.sendControl("toggle_play")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    client.sendControl("next")
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (!showControlsState.value) {
                        client.sendControl("toggle_play")
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!showControlsState.value) {
                        client.sendControl("next")
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!showControlsState.value) {
                        client.sendControl("replay")
                        return true
                    }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        super.onDestroy()
        client.disconnect()
        engine.release()
    }
}
