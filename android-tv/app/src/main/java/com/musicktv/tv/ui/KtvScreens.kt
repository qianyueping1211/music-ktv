package com.musicktv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.BoxWithConstraints
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.musicktv.tv.model.DiscoveredServer
import com.musicktv.tv.model.LrcLine
import com.musicktv.tv.model.RoomState
import com.musicktv.tv.player.KtvPlayerEngine

@Composable
fun ConnectScreen(
    discovered: List<DiscoveredServer>,
    initialUrl: String,
    scanning: Boolean,
    onRescan: () -> Unit,
    onConnect: (String) -> Unit
) {
    var manualInput by remember(initialUrl) {
        mutableStateOf(initialUrl)
    }

    var invalid by remember { mutableStateOf(false) }
    val rescanFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { rescanFocus.requestFocus() }
    Box(modifier = Modifier.fillMaxSize()) {
        AppleAmbientBackground(coverUrl = null)

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 64.dp, vertical = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(48.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                RoomMark()
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "连接点歌台",
                    color = AppleTvColors.TextPrimary,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.2).sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "选择局域网内的 NAS 服务端，或输入地址连接。",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 20.sp
                )
                Spacer(modifier = Modifier.height(28.dp))
                AppleTvFocusButton(
                    text = if (scanning) "正在搜索局域网 NAS..." else "重新搜索局域网 NAS",
                    modifier = Modifier.focusRequester(rescanFocus),
                    onClick = { if (!scanning) onRescan() }
                )
            }

            AppleGlassCard(
                modifier = Modifier.weight(1.1f),
                cornerRadius = 28.dp
            ) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                    Text(
                        text = "发现的 NAS 服务",
                        color = AppleTvColors.TextSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    if (discovered.isEmpty()) {
                        Text(
                            text = if (scanning) "扫描中..." else "未自动发现服务，可在下方直接输入 NAS 地址",
                            color = AppleTvColors.TextSecondary,
                            fontSize = 15.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            discovered.forEach { srv ->
                                AppleTvFocusButton(
                                    text = "${srv.name}  (${srv.host}:${srv.port})",
                                    accent = true,
                                    onClick = { onConnect(srv.baseUrl) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(26.dp))
                    Text(
                        text = "手动输入 NAS 地址",
                        color = AppleTvColors.TextSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it; invalid = false },
                        placeholder = { Text("192.168.1.10:8080", color = AppleTvColors.TextSecondary) },
                        isError = invalid,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White,
                            unfocusedBorderColor = AppleTvColors.GlassBorder
                        )
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    AppleTvFocusButton(
                        text = if (invalid) "请检查地址和端口" else "连接点歌台",
                        accent = true,
                        onClick = {
                            val raw = manualInput.trim()
                            val url = if ("://" in raw) raw else "http://$raw"
                            if (url.toHttpUrlOrNull() == null) invalid = true else onConnect(url)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun KtvPlayerScreen(
    serverUrl: String,
    roomState: RoomState,
    lyrics: List<LrcLine>,
    positionMs: Long,
    durationMs: Long,
    engine: KtvPlayerEngine,
    showControls: Boolean,
    showQr: Boolean,
    isListening: Boolean,
    voiceBanner: String?,
    onBrowseSongs: () -> Unit,
    onQueue: () -> Unit,
    onVoiceClick: () -> Unit,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onNext: () -> Unit,
    onCycleAudioMode: () -> Unit,
    onToggleQr: () -> Unit,
    onChangeServer: () -> Unit
) {
    val current = roomState.current ?: return
    val song = current.song
    val coverUrl = if (song.hasCover) "$serverUrl/api/covers/${song.id}" else null
    val mobileUrl = "$serverUrl/m/"
    val miniQr = remember(mobileUrl, showQr) { if (showQr) generateQrBitmap(mobileUrl, 384) else null }
    val video = song.mediaType == "video"
    var failed by remember(current.queueId) { mutableStateOf(engine.primaryPlayer.playerError != null) }
    androidx.compose.runtime.DisposableEffect(engine, current.queueId) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerErrorChanged(error: androidx.media3.common.PlaybackException?) {
                failed = error != null
            }
        }
        engine.primaryPlayer.addListener(listener)
        onDispose { engine.primaryPlayer.removeListener(listener) }
    }
    val next = roomState.queue.firstOrNull()?.song
    val remaining = durationMs - positionMs
    val ending = next != null && remaining in 1..12000L
    val mode = when (roomState.audioMode) {
        "accompaniment" -> "伴奏"
        "guide" -> if (song.dualTrackMv) "原唱" else "导唱"
        else -> "原唱"
    }
    var intro by remember(current.queueId) { mutableStateOf(true) }
    LaunchedEffect(current.queueId) {
        delay(5200)
        intro = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (song.mediaType == "video") {
            // Fullscreen MV stage
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        isFocusable = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        player = engine.primaryPlayer
                    }
                },
                onRelease = { it.player = null },
                update = { view ->
                    if (view.player != engine.primaryPlayer) {
                        view.player = engine.primaryPlayer
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        } else {
            // Apple Music Sing MP3 Lyrics Stage
            AppleAmbientBackground(coverUrl = coverUrl)
            AppleMusicSingStage(
                songTitle = song.title,
                songArtist = song.artist.ifBlank { "未知歌手" },
                coverUrl = coverUrl,
                lyrics = lyrics,
                positionMs = positionMs,
                controls = showControls
            )
        }

        AnimatedVisibility(visible = !video || intro || showControls || !roomState.isPlaying || ending,
            enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xDC060611), Color.Transparent)))
                .padding(start = 34.dp, end = if (showQr) 185.dp else 34.dp, top = 21.dp, bottom = 30.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ApplePillBadge(if (roomState.isPlaying) mode else "已暂停", Color(0xDDED325A))
                Text(song.title, Modifier.weight(1f), color = Color.White, fontSize = 19.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                if (next != null) {
                    Text("下一首", color = if (ending) Color(0xFFFFD581) else Color(0xDDFFFFFF), fontSize = 15.sp)
                    Text(next.title, Modifier.weight(1f, fill = false), color = Color.White,
                        fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (miniQr != null) {
            AppleGlassCard(Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 30.dp),
                cornerRadius = 16.dp, fillColor = Color(0xDF101018)) {
                Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(miniQr, "扫码点歌", Modifier.size(116.dp).background(Color.White).padding(6.dp))
                    Text("手机点歌", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (!showControls && (!video || intro || !roomState.isPlaying)) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCB080811))))
                .padding(horizontal = 36.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("↑ 点歌与控制     ← 重唱     确认 暂停 / 播放     → 切歌", color = Color(0xDBFFFFFF), fontSize = 14.sp)
                    Text("${fmtTime(positionMs)}  /  ${fmtTime(durationMs)}", color = Color.White, fontSize = 14.sp)
                }
                val progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f,1f) else 0f
                Box(Modifier.fillMaxWidth().height(4.dp).background(Color(0x42FFFFFF))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(AppleTvColors.AppleRed))
                }
            }
        }
        AnimatedVisibility(showControls, enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 25.dp, vertical = 20.dp)) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            AppleGlassCard(cornerRadius = 28.dp, fillColor = Color(0xF0151522)) {
                Row(Modifier.padding(13.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val pad = PaddingValues(13.dp, 11.dp)
                    AppleTvFocusButton("点歌", onBrowseSongs, accent = true, padding = pad)
                    AppleTvFocusButton("已点 ${roomState.queue.size}", onQueue, padding = pad)
                    AppleTvFocusButton(if (roomState.isPlaying) "暂停" else "播放", onTogglePlay,
                        Modifier.focusRequester(focus), padding = pad)
                    AppleTvFocusButton("重唱", onReplay, padding = pad)
                    AppleTvFocusButton("切歌", onNext, padding = pad)
                    AppleTvFocusButton("声轨 · $mode", onCycleAudioMode, padding = pad)
                    AppleTvFocusButton(if (isListening) "结束" else "语音", onVoiceClick, padding = pad)
                    AppleTvFocusButton(if (showQr) "收起码" else "扫码", onToggleQr, padding = pad)
                    AppleTvFocusButton("设置", onChangeServer, padding = pad)
                }
            }
        }
        if (failed) {
            AppleGlassCard(Modifier.align(Alignment.Center), fillColor = Color(0xF01A1525)) {
                Text("播放失败，请检查媒体文件或按 → 切歌", Modifier.padding(22.dp),
                    color = Color.White, fontSize = 20.sp)
            }
        }
        VoiceBannerOverlay(voiceBanner, isListening)
    }
}

@Composable
private fun AppleMusicSingStage(
    songTitle: String,
    songArtist: String,
    coverUrl: String?,
    lyrics: List<LrcLine>,
    positionMs: Long,
    controls: Boolean
) {
    // LRC timestamps describe lines. Keep the active line anchored, including after a seek.
    val lines = remember(lyrics) { lyrics.filter { it.text.isNotBlank() }.sortedBy { it.timeMs } }
    val index = lines.indexOfLast { it.timeMs <= positionMs }
    val next = lines.getOrNull(index + 1)
    val lead = (next?.timeMs ?: 0L) - positionMs
    val countdown = index == -1 && lead in 1L..3000L
    val current = lines.getOrNull(index)?.text ?: songTitle
    val preview = next?.text ?: if (lines.isEmpty()) "暂无同步歌词" else ""
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 48.dp)
        .padding(top = 78.dp, bottom = if (controls) 108.dp else 72.dp)) {
        val artSize = minOf(maxWidth * .22f, maxHeight * .66f)
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(34.dp)) {
            Column(Modifier.width(artSize), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(artSize).clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFEA4268), Color(0xFF432171)))),
                    contentAlignment = Alignment.Center) {
                    Text("♪", color = Color.White, fontSize = 74.sp)
                    if (coverUrl != null) AsyncImage(coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Text(songArtist, color = Color.White, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (countdown) "准备开唱   ${(lead+999)/1000}" else lines.getOrNull(index - 1)?.text.orEmpty(),
                    color = if (countdown) Color(0xFFFFC55A) else Color(0x78FFFFFF), fontSize = 21.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedContent(targetState = current, transitionSpec = {
                    (fadeIn(tween(120)) + slideInVertically(tween(150)) { it / 5 }) togetherWith
                        (fadeOut(tween(90)) + slideOutVertically(tween(120)) { -it / 5 })
                }, label = "lyricLine") { line ->
                    val font = when {
                        line.length > 42 -> 24
                        line.length > 26 -> 30
                        else -> 38
                    }
                    Text(line, color = Color.White, fontSize = font.sp, lineHeight = (font+8).sp,
                        fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Text(preview, color = Color(0xFFFF9CB4), fontSize = 25.sp, lineHeight = 32.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun VoiceBannerOverlay(banner: String?, isListening: Boolean) {
    val displayText = when {
        isListening -> "正在聆听，请说出歌名或播放指令"
        !banner.isNullOrBlank() -> "$banner"
        else -> null
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 24.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = displayText != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 }
        ) {
            AppleGlassCard(
                cornerRadius = 999.dp,
                fillColor = if (isListening) Color(0xDDFA2D48) else Color(0xDD1A1A26)
            ) {
                Text(
                    text = displayText ?: "",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 12.dp)
                )
            }
        }
    }
}

private fun fmtTime(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val m = sec / 60L
    val s = sec % 60L
    return "%d:%02d".format(m, s)
}
