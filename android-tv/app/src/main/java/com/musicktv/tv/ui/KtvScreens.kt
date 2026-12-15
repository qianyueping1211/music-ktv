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
import androidx.compose.ui.text.style.TextAlign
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
                .padding(horizontal = 72.dp, vertical = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(56.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                ApplePillBadge(text = "Apple TV · 客厅包厢 KTV")
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Music KTV",
                    color = AppleTvColors.TextPrimary,
                    fontSize = 58.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.4).sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "连接您的家庭 NAS 曲库，开启沉浸式大屏 K 歌体验。",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 22.sp,
                    lineHeight = 32.sp
                )
                Spacer(modifier = Modifier.height(30.dp))
                AppleTvFocusButton(
                    text = if (scanning) "正在搜索局域网 NAS..." else "重新搜索局域网 NAS",
                    onClick = onRescan
                )
            }

            AppleGlassCard(
                modifier = Modifier.weight(1.05f),
                cornerRadius = 28.dp
            ) {
                Column(modifier = Modifier.padding(34.dp)) {
                    Text(
                        text = "局域网 NAS 服务",
                        color = AppleTvColors.TextSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    if (discovered.isEmpty()) {
                        Text(
                            text = if (scanning) "扫描中..." else "确认下方 NAS 地址后即可直连",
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
                        text = "NAS 服务地址",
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
                    Spacer(modifier = Modifier.height(18.dp))
                    AppleTvFocusButton(
                        text = "立即进入包厢",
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
                .padding(horizontal = 76.dp, vertical = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1.25f)) {
                ApplePillBadge(
                    text = if (connected) "● 客厅包厢就绪 · 已连 NAS" else "○ 正在重连 NAS...",
                    color = if (connected) Color(0x3330D158) else Color(0x33FF9F0A),
                    textColor = if (connected) Color(0xFF63E688) else Color(0xFFFFD60A)
                )
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = "今晚想唱什么？",
                    color = AppleTvColors.TextPrimary,
                    fontSize = 58.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.4).sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "按确认键进入 KTV 点歌大厅，或微信扫码、语音点播您想唱的歌。",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 22.sp,
                    lineHeight = 34.sp
                )
                Spacer(modifier = Modifier.height(38.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    AppleTvFocusButton(
                        text = "🎵 进入点歌大厅",
                        accent = true,
                        fontSize = 18.sp,
                        padding = PaddingValues(horizontal = 28.dp, vertical = 16.dp),
                        onClick = onBrowseSongs
                    )
                    AppleTvFocusButton(
                        text = if (isListening) "⏹ 结束聆听" else "🎙️ 语音点歌",
                        accent = isListening,
                        fontSize = 18.sp,
                        padding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                        onClick = onVoiceClick
                    )
                    AppleTvFocusButton(
                        text = "切换 NAS",
                        fontSize = 16.sp,
                        padding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        onClick = onChangeServer
                    )
                }
            }

            Spacer(modifier = Modifier.width(48.dp))

            AppleGlassCard(cornerRadius = 30.dp) {
                Column(
                    modifier = Modifier.padding(30.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap,
                            contentDescription = "手机扫码点歌",
                            modifier = Modifier
                                .size(230.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White)
                                .padding(10.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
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
    val miniQr = remember(mobileUrl) { generateQrBitmap(mobileUrl, 200) }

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
            // True KTV Cinema Giant-Lyrics Stage (not a music player layout!)
            AppleAmbientBackground(coverUrl = coverUrl)
            KtvGiantLyricsStage(
                lyrics = lyrics,
                positionMs = positionMs,
                songTitle = song.title,
                songArtist = song.artist.ifBlank { "未知歌手" }
            )
        }

        // Top KTV Room Marquee Bar (Now Singing -> Up Next)
        val nextSong = roomState.queue.firstOrNull()?.song
        val modeLabel = when (roomState.audioMode) {
            "accompaniment" -> "纯伴奏"
            "guide" -> "导唱"
            else -> "原唱"
        }
        val pitchBadge = when {
            roomState.pitchSemitones > 0 -> "升${roomState.pitchSemitones}调"
            roomState.pitchSemitones < 0 -> "降${-roomState.pitchSemitones}调"
            else -> ""
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 36.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppleGlassCard(cornerRadius = 999.dp, fillColor = Color(0x9912121A)) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (coverUrl != null) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }
                    Text(
                        text = if (roomState.isPlaying) "${song.title}${if (song.artist.isNotBlank()) " · ${song.artist}" else ""}" else "⏸ 已暂停 · ${song.title}",
                        color = AppleTvColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    ApplePillBadge(text = modeLabel, color = Color(0x44FA2D48))
                    if (song.hasStems || song.dualTrackMv) {
                        ApplePillBadge(text = "AI双轨", color = Color(0x3330D158), textColor = Color(0xFF63E688))
                    } else if (roomState.audioMode != "original") {
                        ApplePillBadge(text = "实时消人声", color = Color(0x330A84FF), textColor = Color(0xFF64B5FF))
                    }
                    if (pitchBadge.isNotBlank()) {
                        ApplePillBadge(text = pitchBadge, color = Color(0x33FFD68A), textColor = AppleTvColors.Champagne)
                    }
                }
            }

            AppleGlassCard(cornerRadius = 999.dp, fillColor = Color(0x8812121A)) {
                Text(
                    text = if (nextSong != null) "下一首：${nextSong.title}" else "已点 ${roomState.queue.size} 首 · 按返回键点歌",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        // Top-center Apple TV Siri-style Voice Feedback Banner
        VoiceBannerOverlay(banner = voiceBanner, isListening = isListening)

        // Subtle bottom-right glass QR card
        if (showQr && miniQr != null) {
            AppleGlassCard(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 30.dp, bottom = if (showControls) 164.dp else 28.dp),
                cornerRadius = 18.dp,
                fillColor = Color(0x9912121A)
            ) {
                Column(
                    modifier = Modifier.padding(9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        bitmap = miniQr,
                        contentDescription = "扫码点歌",
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(4.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "扫码点歌",
                        color = AppleTvColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Ultra-thin edge progress line (non-intrusive cinema style)
        if (!showControls && durationMs > 0L) {
            val frac = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0x22FFFFFF))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .background(AppleTvColors.AppleRed)
                )
            }
        }

        // Two-tier uncrowded Apple TV Glass Control Dock (auto-hides after 10s)
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        ) {
            val chText = when (roomState.channelMode) {
                "left" -> "声道：左"
                "right" -> "声道：右"
                "swap_track" -> "声道：反相"
                else -> "声道：自动"
            }
            val pitchText = when {
                roomState.pitchSemitones > 0 -> "升 ${roomState.pitchSemitones} 调"
                roomState.pitchSemitones < 0 -> "降 ${-roomState.pitchSemitones} 调"
                else -> "原调 0"
            }

            AppleGlassCard(cornerRadius = 28.dp, fillColor = Color(0xDC14141E)) {
                Column(
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Row 1: Primary 6 KTV Actions (generous spacing, 10-foot readable)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppleTvFocusButton(
                            text = "🎵 点歌台",
                            accent = true,
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                            onClick = onBrowseSongs
                        )
                        AppleTvFocusButton(
                            text = if (roomState.isPlaying) "⏸ 暂停" else "▶ 继续",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            onClick = onTogglePlay
                        )
                        AppleTvFocusButton(
                            text = "↺ 重唱",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            onClick = onReplay
                        )
                        AppleTvFocusButton(
                            text = "⏭ 切歌",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            onClick = onNext
                        )
                        AppleTvFocusButton(
                            text = "🎤 $modeLabel",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            onClick = onCycleAudioMode
                        )
                        AppleTvFocusButton(
                            text = if (isListening) "⏹ 结束" else "🎙️ 语音",
                            accent = isListening,
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            onClick = onVoiceClick
                        )
                    }

                    // Row 2: Secondary Audio Tuning & Display Controls
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppleTvFocusButton(
                            text = "♭ 降调",
                            fontSize = 14.sp,
                            padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            onClick = { onStepPitch(-1) }
                        )
                        AppleTvFocusButton(
                            text = pitchText,
                            fontSize = 14.sp,
                            padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            onClick = { onStepPitch(-roomState.pitchSemitones) }
                        )
                        AppleTvFocusButton(
                            text = "♯ 升调",
                            fontSize = 14.sp,
                            padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            onClick = { onStepPitch(1) }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        AppleTvFocusButton(
                            text = chText,
                            fontSize = 14.sp,
                            padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            onClick = onCycleChannelMode
                        )
                        AppleTvFocusButton(
                            text = if (showQr) "隐藏二维码" else "显示二维码",
                            fontSize = 14.sp,
                            padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            onClick = onToggleQr
                        )
                        Text(
                            text = "${fmtTime(positionMs)} / ${fmtTime(durationMs)}",
                            color = AppleTvColors.TextSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(start = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KtvGiantLyricsStage(
    lyrics: List<LrcLine>,
    positionMs: Long,
    songTitle: String,
    songArtist: String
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 88.dp, vertical = 96.dp),
        contentAlignment = Alignment.Center
    ) {
        if (lyrics.isEmpty()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = songTitle,
                    color = Color.White,
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "$songArtist  ·  暂无同步歌词",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 24.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = listState,
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(vertical = 150.dp),
                verticalArrangement = Arrangement.spacedBy(30.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(lyrics) { idx, line ->
                    val isActive = idx == activeIdx
                    val isNext = idx == activeIdx + 1
                    val alpha by animateFloatAsState(
                        targetValue = when {
                            isActive -> 1.0f
                            isNext -> 0.56f
                            idx == activeIdx - 1 -> 0.34f
                            else -> 0.16f
                        },
                        label = "ktvLrcAlpha"
                    )
                    val scale by animateFloatAsState(
                        targetValue = if (isActive) 1.04f else 0.96f,
                        label = "ktvLrcScale"
                    )
                    Text(
                        text = line.text,
                        color = if (isActive) Color.White else AppleTvColors.TextPrimary,
                        fontSize = if (isActive) 50.sp else 32.sp,
                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                        lineHeight = if (isActive) 64.sp else 44.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .scale(scale)
                            .alpha(alpha)
                    )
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
            .padding(top = 26.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = displayText != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 }
        ) {
            AppleGlassCard(
                cornerRadius = 999.dp,
                fillColor = if (isListening) Color(0xEEFA2D48) else Color(0xEE181824)
            ) {
                Text(
                    text = displayText ?: "",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 13.dp)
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
