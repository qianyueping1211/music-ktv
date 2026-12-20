package com.musicktv.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
import com.musicktv.tv.ui.KaraokeHome
import com.musicktv.tv.ui.KtvPlayerScreen
import com.musicktv.tv.ui.TvBrowseScreen
import com.musicktv.tv.voice.VoiceRecorder
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var client: ServerClient
    private lateinit var engine: KtvPlayerEngine
    private val voiceRecorder = VoiceRecorder()

    private val showControlsState = mutableStateOf(false)
    private val controlActivityNonce = mutableLongStateOf(0L)
    private val serverUrlState = mutableStateOf("")
    private val isListeningState = mutableStateOf(false)
    private enum class Page { HOME, BROWSE, PLAYER }
    private val pageState = mutableStateOf(Page.HOME)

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

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        // Map phone slider 0..100% onto 0..20% of TV hardware max volume so it never blasts too loud
        val tvVolumeCapRatio = 0.20f
        fun getTvVolumePct(): Int? {
            val am = audioManager ?: return null
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return null
            val effectiveMax = (max * tvVolumeCapRatio).coerceAtLeast(1f)
            return kotlin.math.round(am.getStreamVolume(AudioManager.STREAM_MUSIC) / effectiveMax * 100f)
                .toInt()
                .coerceIn(0, 100)
        }
        fun applyTvVolumePct(pct: Int) {
            val am = audioManager ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return
            val effectiveMax = (max * tvVolumeCapRatio).coerceAtLeast(1f)
            val target = kotlin.math.round(pct.coerceIn(0, 100) / 100f * effectiveMax)
                .toInt()
                .coerceIn(0, max)
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) != target) {
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
            }
        }

        val prefs = getSharedPreferences("music_ktv_prefs", Context.MODE_PRIVATE)
        serverUrlState.value = prefs.getString("server_url", null) ?: "http://192.168.3.11:28080"

        client = ServerClient(lifecycleScope)
        engine = KtvPlayerEngine(
            context = this,
            onEnded = { client.sendEnded() },
            onError = { errMsg ->
                val failedId = client.roomState.value.current?.queueId
                client.showVoiceBanner("播放异常：$errMsg，即将自动切歌")
                lifecycleScope.launch {
                    delay(2200)
                    if (failedId != null && failedId == client.roomState.value.current?.queueId &&
                        engine.primaryPlayer.playerError != null) client.sendEnded()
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
            val lyricsVersion by client.lyricsVersion.collectAsState()
            val isListening by isListeningState
            var showControls by showControlsState
            val activityNonce by controlActivityNonce

            // Auto-hide Apple TV bottom glass control dock after 10s of inactivity
            LaunchedEffect(showControls, activityNonce, isListening) {
                if (showControls && !isListening) {
                    delay(10_000)
                    showControls = false
                }
            }
            var page by pageState
            val goHome: () -> Unit = {
                showControls = false
                page = Page.HOME
            }
            var browseTab by remember { mutableStateOf("library") }
            val browse: (String) -> Unit = { tab ->
                browseTab = tab
                showControls = false
                page = Page.BROWSE
            }
            var librarySongs by remember { mutableStateOf<List<Song>>(emptyList()) }
            var librarySingers by remember { mutableStateOf<List<SingerItem>>(emptyList()) }
            var catalogPlaylists by remember { mutableStateOf<List<CatalogPlaylist>>(emptyList()) }
            var loadingSongs by remember { mutableStateOf(false) }
            var lastBackPressMs by remember { mutableLongStateOf(0L) }

            BackHandler(enabled = serverUrl.isNotBlank()) {
                when {
                    page == Page.PLAYER && showControls -> showControls = false
                    page == Page.PLAYER -> goHome()
                    page != Page.HOME && roomState.current != null -> {
                        showControls = false
                        page = Page.PLAYER
                    }
                    page != Page.HOME -> goHome()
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

            // Load local songs IMMEDIATELY with progressive pagination (first 500 appear in <200ms)
            LaunchedEffect(serverUrl, connected, libraryVersion) {
                if (serverUrl.isNotBlank()) {
                    launch {
                        loadingSongs = true
                        val fetched = client.fetchSongs { partial ->
                            librarySongs = partial
                            loadingSongs = false
                        }
                        if (fetched.isNotEmpty() || connected) {
                            librarySongs = fetched
                        }
                        loadingSongs = false
                    }
                    if (connected) {
                        launch { librarySingers = client.fetchSingers() }
                        launch { client.refreshTasks() }
                        if (catalogPlaylists.isEmpty() || libraryVersion > 0L) {
                            launch { catalogPlaylists = client.fetchPlaylists() }
                        }
                    }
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

            // Live reload lyrics when user picks/replaces lyrics from mobile remote
            LaunchedEffect(lyricsVersion) {
                val cur = roomState.current
                if (lyricsVersion > 0L && cur != null && cur.song.mediaType == "audio" && serverUrl.isNotBlank()) {
                    lyrics = client.fetchLyrics(cur.song.id)
                }
            }

            // Sync media item when current song or stem availability changes
            // Playback survives navigation. Room updates must not replace an open browser.
            LaunchedEffect(roomState.current?.queueId) {
                if (roomState.current == null && page == Page.PLAYER) goHome()
            }
            val preview = remember(librarySongs) {
                librarySongs.firstOrNull { it.source == "local_ktv" && it.mediaType == "video" }
                    ?: librarySongs.firstOrNull { it.mediaType == "video" }
                    ?: librarySongs.firstOrNull()
            }
            var starting by remember(serverUrl) { mutableStateOf(false) }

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
                    lyrics = emptyList()
                    positionMs = keepPos
                    durationMs = 0L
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

            // Sync TV system volume (allows phone to raise TV/mic output while lowering KTV backing track)
            LaunchedEffect(roomState.tvVolume) {
                if (roomState.tvVolume in 0..100) {
                    applyTvVolumePct(roomState.tvVolume)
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
                    if (tick % 6 == 0 && engine.primaryPlayer.playbackState == androidx.media3.common.Player.STATE_READY) {
                        client.sendProgress(positionMs, durationMs, engine.isActuallyPlaying, getTvVolumePct())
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
                librarySongs = emptyList()
                librarySingers = emptyList()
                catalogPlaylists = emptyList()
                showControls = false
                page = Page.HOME
                client.disconnect()
                engine.clear()
                serverUrlState.value = ""
            }

            TvViewport {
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

                    page == Page.BROWSE -> {
                        TvBrowseScreen(
                            initialTab = browseTab,
                            initialQuery = "",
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
                                    }
                                }
                            },
                            onPickSongId = { songId, title ->
                                lifecycleScope.launch {
                                    val wasIdle = roomState.current == null
                                    val ok = client.addToQueue(songId)
                                    if (ok) {
                                        client.showVoiceBanner(if (wasIdle) "开始演唱：$title" else "已加入点歌单：$title")
                                    }
                                }
                            },
                            onOnlineSingers = { client.fetchSingers(online = true) },
                            onSingerSongs = { client.fetchSingerSongs(it) },
                            onLoadPlaylistSongs = { num, pkgType -> client.fetchPlaylistSongs(num, pkgType) },
                            onSearchOnline = { q, source -> client.searchOnline(q, source) },
                            onDownloadOnline = { item ->
                                lifecycleScope.launch {
                                    val ok = client.startOnlineDownload(item.url, item.title, item.uploader, item.source, autoQueue = true)
                                    client.showVoiceBanner(if (ok) "已加入歌单 · ${item.title}" else "下载提交失败")
                                    client.refreshTasks()
                                }
                            },
                            onDownloadChartSong = { cs ->
                                lifecycleScope.launch {
                                    val ok = client.startOnlineDownload("igeba:${cs.number}", cs.title, cs.artist, "igeba", autoQueue = true)
                                    client.showVoiceBanner(if (ok) "已加入歌单 · ${cs.title}" else "请在已点中查看任务状态")
                                    client.refreshTasks()
                                }
                            },
                            onRetryTask = { id ->
                                lifecycleScope.launch {
                                    val ok = client.retryTask(id)
                                    client.showVoiceBanner(if (ok) "已重新点唱" else "重试失败，请重新搜歌")
                                    client.refreshTasks()
                                }
                            },
                            onPriorityTask = { id, priority ->
                                lifecycleScope.launch {
                                    if (!client.setTaskPriority(id, priority)) client.showVoiceBanner("任务已变化，请在歌单中重新选择")
                                    client.refreshTasks()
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
                            onHome = goHome,
                            onChangeServer = {
                                openSetup()
                            }
                        )
                    }

                    page == Page.HOME || roomState.current == null -> {
                        KaraokeHome(
                            currentTitle = roomState.current?.song?.title,
                            previewTitle = preview?.title,
                            preparing = starting || (loadingSongs && preview == null),
                            queueCount = roomState.queue.size + (if (roomState.current == null) 0 else 1) +
                                tasks.count { (it.autoQueue || it.type == "separate") && it.status in listOf("queued","running") },
                            onPlayer = {
                                when {
                                    roomState.current != null -> page = Page.PLAYER
                                    starting -> Unit
                                    preview == null -> browse("online")
                                    else -> {
                                        starting = true
                                        lifecycleScope.launch {
                                            try {
                                                val ok = client.addToQueue(preview.id)
                                                if (ok && page == Page.HOME) page = Page.PLAYER
                                                if (!ok) client.showVoiceBanner("播放失败，请检查 NAS 连接")
                                            } finally {
                                                starting = false
                                            }
                                        }
                                    }
                                }
                            },
                            videoCount = librarySongs.count { it.mediaType == "video" },
                            audioCount = librarySongs.count { it.mediaType == "audio" },
                            singers = librarySingers.size,
                            charts = catalogPlaylists.size,
                            serverUrl = serverUrl,
                            connected = connected,
                            isListening = isListening,
                            voiceBanner = voiceBanner,
                            onOpen = browse,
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
                            tasks = tasks,
                            onTopQueue = { qid -> lifecycleScope.launch { client.topQueueItem(qid) } },
                            onRemoveQueue = { qid -> lifecycleScope.launch { client.removeQueueItem(qid) } },
                            onPriorityTask = { id, priority -> lifecycleScope.launch {
                                client.setTaskPriority(id, priority)
                                client.refreshTasks()
                            } },
                            onCancelTask = { id -> lifecycleScope.launch {
                                client.cancelTask(id)
                                client.refreshTasks()
                            } },
                            onRetryTask = { id -> lifecycleScope.launch {
                                client.retryTask(id)
                                client.refreshTasks()
                            } },
                            onTogglePlay = { client.sendControl("toggle_play") },
                            onReplay = { client.sendControl("replay") },
                            onNext = { client.sendControl("next") },
                            onCycleAudioMode = {
                                val next = when (roomState.audioMode) {
                                    "original" -> if (roomState.current?.song?.fileExt.equals(".mp3", ignoreCase = true)) "guide" else "accompaniment"
                                    "guide" -> "accompaniment"
                                    else -> "original"
                                }
                                client.sendControl("audio_mode", audioMode = next)
                            },
                            onStepPitch = { delta ->
                                val next = (roomState.pitchSemitones + delta).coerceIn(-4, 4)
                                client.sendControl("pitch", pitchSemitones = next)
                            }
                        )
                    }
                }
            }
        }
    }

    // Some TV launchers report a phone-like density even in landscape.
    @Composable
    private fun TvViewport(content: @Composable () -> Unit) {
        BoxWithConstraints {
            val density = LocalDensity.current
            val fit = minOf(density.density, constraints.maxWidth / 960f, constraints.maxHeight / 540f)
            CompositionLocalProvider(LocalDensity provides Density(fit, density.fontScale), content = content)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Focused Compose buttons consume directional keys before Activity.onKeyDown.
        if (event.action == KeyEvent.ACTION_DOWN && showControlsState.value) {
            controlActivityNonce.longValue = event.eventTime
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (serverUrlState.value.isNotBlank() &&
            (pageState.value != Page.PLAYER || client.roomState.value.current == null) &&
            (keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || keyCode == KeyEvent.KEYCODE_SEARCH)
        ) {
            triggerVoiceCapture()
            return true
        }
        if (pageState.value != Page.PLAYER) {
            return super.onKeyDown(keyCode, event)
        }
        val hasSong = client.roomState.value.current != null && serverUrlState.value.isNotBlank()
        if (hasSong) {
            if ((event?.repeatCount ?: 0) > 0 && !showControlsState.value &&
                keyCode in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) return true
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!showControlsState.value) {
                        showControlsState.value = true
                        return true
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (event?.repeatCount == 0 && (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) != client.roomState.value.isPlaying) {
                        client.sendControl("toggle_play")
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    if (event?.repeatCount == 0) client.sendControl("replay")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (event?.repeatCount == 0) client.sendControl("toggle_play")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (event?.repeatCount == 0) client.sendControl("next")
                    return true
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
