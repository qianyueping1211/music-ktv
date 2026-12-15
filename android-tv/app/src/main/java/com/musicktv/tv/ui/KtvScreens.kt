package com.musicktv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
        mutableStateOf(initialUrl.ifBlank { "http://192.168.3.11:28080" })
    }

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
                ApplePillBadge(text = "Apple TV Style · 家庭 KTV")
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Music KTV",
                    color = AppleTvColors.TextPrimary,
                    fontSize = 54.sp,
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
                    onClick = onRescan
                )
            }

            AppleGlassCard(
                modifier = Modifier.weight(1.1f),
                cornerRadius = 28.dp
            ) {
                Column(modifier = Modifier.padding(32.dp)) {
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
                        onValueChange = { manualInput = it },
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
                        text = "连接服务端",
                        accent = true,
                        onClick = { onConnect(manualInput) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun IdleScreen(
    serverUrl: String,
    connected: Boolean,
    isListening: Boolean,
    voiceBanner: String?,
    onBrowseSongs: () -> Unit,
    onVoiceClick: () -> Unit,
    onChangeServer: () -> Unit
) {
    val mobileUrl = "$serverUrl/m/"
    val qrBitmap = remember(mobileUrl) { generateQrBitmap(mobileUrl, 360) }

    Box(modifier = Modifier.fillMaxSize()) {
        AppleAmbientBackground(coverUrl = null)
        VoiceBannerOverlay(banner = voiceBanner, isListening = isListening)

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 72.dp, vertical = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1.2f)) {
                ApplePillBadge(
                    text = if (connected) "● 已连接 NAS · 待机中" else "○ 正在重连 NAS...",
                    color = if (connected) Color(0x3330D158) else Color(0x33FF9F0A),
                    textColor = if (connected) Color(0xFF63E688) else Color(0xFFFFD60A)
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Music KTV",
                    color = AppleTvColors.TextPrimary,
                    fontSize = 62.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.5).sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "手机扫码或直接语音点歌，支持本地 MP3 歌词秀、在线 MV 与 AI 伴奏导唱。",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 22.sp,
                    lineHeight = 32.sp
                )
                Spacer(modifier = Modifier.height(34.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    AppleTvFocusButton(
                        text = "🎵 电视选歌",
                        accent = true,
                        onClick = onBrowseSongs
                    )
                    AppleTvFocusButton(
                        text = if (isListening) "⏹ 结束聆听" else "🎙️ 语音点歌",
                        accent = isListening,
                        onClick = onVoiceClick
                    )
                    AppleTvFocusButton(
                        text = "切换 NAS",
                        onClick = onChangeServer
                    )
                }
            }

            Spacer(modifier = Modifier.width(48.dp))

            AppleGlassCard(cornerRadius = 32.dp) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap,
                            contentDescription = "手机扫码点歌",
                            modifier = Modifier
                                .size(240.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White)
                                .padding(10.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = "微信 / 相机扫码点歌",
                        color = AppleTvColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = mobileUrl,
                        color = AppleTvColors.TextSecondary,
                        fontSize = 13.sp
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
    onVoiceClick: () -> Unit,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onNext: () -> Unit,
    onCycleAudioMode: () -> Unit,
    onCycleChannelMode: () -> Unit,
    onStepPitch: (Int) -> Unit,
    onToggleQr: () -> Unit,
    onChangeServer: () -> Unit
) {
    val current = roomState.current ?: return
    val song = current.song
    val coverUrl = if (song.hasCover) "$serverUrl/api/covers/${song.id}" else null
    val mobileUrl = "$serverUrl/m/"
    val miniQr = remember(mobileUrl) { generateQrBitmap(mobileUrl, 220) }

    Box(modifier = Modifier.fillMaxSize()) {
        if (song.mediaType == "video") {
            // Fullscreen MV stage
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        player = engine.primaryPlayer
                    }
                },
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
                hasStems = song.hasStems,
                audioMode = roomState.audioMode,
                lyrics = lyrics,
                positionMs = positionMs,
                durationMs = durationMs
            )
        }

        // Top floating Apple TV frosted pill: Now Playing & Up Next
        val nextSong = roomState.queue.firstOrNull()?.song
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 36.dp, top = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppleGlassCard(cornerRadius = 999.dp, fillColor = Color(0x8816161E)) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (roomState.isPlaying) "♪ 正在演唱：${song.title}" else "⏸ 已暂停：${song.title}",
                        color = AppleTvColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (nextSong != null) {
                        Text(
                            text = "下一首：${nextSong.title}",
                            color = AppleTvColors.TextSecondary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Top-center Apple TV Siri-style Voice Feedback Banner
        VoiceBannerOverlay(banner = voiceBanner, isListening = isListening)

        // Bottom-right compact glass QR card
        if (showQr && miniQr != null) {
            AppleGlassCard(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 30.dp, bottom = if (showControls) 112.dp else 28.dp),
                cornerRadius = 18.dp,
                fillColor = Color(0x9916161E)
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        bitmap = miniQr,
                        contentDescription = "扫码点歌",
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(4.dp)
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = "扫码点歌",
                        color = AppleTvColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // tvOS floating glass control dock (summoned via Menu / Up / Down on remote)
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
        ) {
            val modeText = when (roomState.audioMode) {
                "accompaniment" -> "纯伴奏"
                "guide" -> "导唱"
                else -> "原唱"
            }
            val chText = when (roomState.channelMode) {
                "left" -> "左声道"
                "right" -> "右声道"
                "swap_track" -> "反相轨"
                else -> "声道:自动"
            }
            val pitchText = when {
                roomState.pitchSemitones > 0 -> "调:+${roomState.pitchSemitones}"
                roomState.pitchSemitones < 0 -> "调:${roomState.pitchSemitones}"
                else -> "原调"
            }
            AppleGlassCard(cornerRadius = 999.dp, fillColor = Color(0xCC181822)) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppleTvFocusButton(
                        text = "🎵 选歌",
                        accent = true,
                        onClick = onBrowseSongs,
                        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = if (roomState.isPlaying) "暂停" else "播放",
                        onClick = onTogglePlay,
                        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = "重唱",
                        onClick = onReplay,
                        padding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = "切歌",
                        onClick = onNext,
                        padding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = modeText,
                        onClick = onCycleAudioMode,
                        padding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = chText,
                        onClick = onCycleChannelMode,
                        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = "♭",
                        onClick = { onStepPitch(-1) },
                        padding = PaddingValues(horizontal = 11.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = pitchText,
                        onClick = { onStepPitch(-roomState.pitchSemitones) },
                        padding = PaddingValues(horizontal = 11.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = "♯",
                        onClick = { onStepPitch(1) },
                        padding = PaddingValues(horizontal = 11.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = if (isListening) "⏹" else "🎙️",
                        accent = isListening,
                        onClick = onVoiceClick,
                        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = if (showQr) "隐码" else "显码",
                        onClick = onToggleQr,
                        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppleMusicSingStage(
    songTitle: String,
    songArtist: String,
    coverUrl: String?,
    hasStems: Boolean,
    audioMode: String,
    lyrics: List<LrcLine>,
    positionMs: Long,
    durationMs: Long
) {
    val activeIdx = remember(lyrics, positionMs) {
        if (lyrics.isEmpty()) -1
        else lyrics.indexOfLast { it.timeMs <= positionMs + 180L }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIdx) {
        if (activeIdx >= 0) {
            listState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0))
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 56.dp, end = 56.dp, top = 84.dp, bottom = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Album Artwork & Track Info (Apple Music tvOS layout)
        Column(
            modifier = Modifier.weight(0.38f),
            verticalArrangement = Arrangement.Center
        ) {
            AppleGlassCard(
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .aspectRatio(1f),
                cornerRadius = 26.dp
            ) {
                if (!coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = songTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x33FA2D48)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("♪", fontSize = 84.sp, color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = songTitle,
                color = AppleTvColors.TextPrimary,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = songArtist,
                color = AppleTvColors.TextSecondary,
                fontSize = 19.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val modeBadge = when (audioMode) {
                    "accompaniment" -> "纯伴奏"
                    "guide" -> "导唱模式"
                    else -> "原唱"
                }
                ApplePillBadge(text = modeBadge, color = Color(0x33FA2D48))
                if (hasStems) {
                    ApplePillBadge(text = "AI 双轨伴奏", color = Color(0x2E30D158), textColor = Color(0xFF63E688))
                } else if (audioMode != "original") {
                    ApplePillBadge(text = "实时消人声", color = Color(0x2E0A84FF), textColor = Color(0xFF64B5FF))
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            val frac = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color(0x33FFFFFF))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .background(Color.White)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(0.88f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(fmtTime(positionMs), color = AppleTvColors.TextSecondary, fontSize = 13.sp)
                Text(fmtTime(durationMs), color = AppleTvColors.TextSecondary, fontSize = 13.sp)
            }
        }

        // Right: Apple Music Sing Large Scrolling Lyrics
        Box(
            modifier = Modifier
                .weight(0.62f)
                .fillMaxHeight(),
            contentAlignment = Alignment.CenterStart
        ) {
            if (lyrics.isEmpty()) {
                Column {
                    Text(
                        text = "暂无同步歌词",
                        color = AppleTvColors.TextPrimary.copy(alpha = 0.72f),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "可在 NAS 同目录放入同名 .lrc 文件，或等待自动匹配",
                        color = AppleTvColors.TextSecondary,
                        fontSize = 18.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(lyrics) { idx, line ->
                        val isActive = idx == activeIdx
                        val alpha by animateFloatAsState(
                            targetValue = when {
                                isActive -> 1.0f
                                idx == activeIdx + 1 || idx == activeIdx - 1 -> 0.44f
                                else -> 0.24f
                            },
                            label = "lrcAlpha"
                        )
                        val scale by animateFloatAsState(
                            targetValue = if (isActive) 1.03f else 0.98f,
                            label = "lrcScale"
                        )
                        Text(
                            text = line.text,
                            color = Color.White,
                            fontSize = if (isActive) 38.sp else 28.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                            lineHeight = if (isActive) 48.sp else 38.sp,
                            modifier = Modifier
                                .scale(scale)
                                .alpha(alpha)
                                .padding(end = 24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VoiceBannerOverlay(banner: String?, isListening: Boolean) {
    val displayText = when {
        isListening -> "🎙️ 正在聆听... 请说出歌名或播控指令"
        !banner.isNullOrBlank() -> "🎙️ $banner"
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
