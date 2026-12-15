package com.musicktv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.BoxWithConstraints
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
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
    var invalid by remember { mutableStateOf(false) }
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
                        onValueChange = { manualInput = it; invalid = false },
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
                    Spacer(modifier = Modifier.height(18.dp))
                    AppleTvFocusButton(
                        text = if (invalid) "请检查地址和端口" else "立即进入包厢",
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
    onCycleChannelMode: () -> Unit,
    onStepPitch: (Int) -> Unit,
    onToggleQr: () -> Unit,
    onChangeServer: () -> Unit
) {
    val current = roomState.current ?: return
    val song = current.song
    val coverUrl = if (song.hasCover) "$serverUrl/api/covers/${song.id}" else null
    val mobileUrl = "$serverUrl/m/"
    val miniQr = remember(mobileUrl, showQr) { if (showQr) generateQrBitmap(mobileUrl, 320) else null }
    var intro by remember(current.queueId) { mutableStateOf(true) }
    LaunchedEffect(current.queueId) {
        delay(5500)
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
            // True KTV Cinema Giant-Lyrics Stage (not a music player layout!)
            AppleAmbientBackground(coverUrl = coverUrl)
            KtvGiantLyricsStage(
                lyrics = lyrics,
                positionMs = positionMs,
                songTitle = song.title,
                songArtist = song.artist.ifBlank { "未知歌手" },
                controls = showControls, qrVisible = showQr
            )
        }

        // Top KTV Room Marquee Bar (Now Singing -> Up Next)
        val nextSong = roomState.queue.firstOrNull()?.song
        val modeLabel = when (roomState.audioMode) {
            "accompaniment" -> "纯伴奏"
            "guide" -> if (engine.hasMultipleAudioTracks) "原唱" else "导唱"
            else -> "原唱"
        }
        val pitchBadge = when {
            roomState.pitchSemitones > 0 -> "升${roomState.pitchSemitones}调"
            roomState.pitchSemitones < 0 -> "降${-roomState.pitchSemitones}调"
            else -> ""
        }
        val ending = nextSong != null && durationMs - positionMs in 1L..12000L
        AnimatedVisibility(visible = song.mediaType != "video" || intro || ending || showControls || !roomState.isPlaying,
            enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = if (showQr) 165.dp else 32.dp, top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppleGlassCard(Modifier.weight(1.65f), cornerRadius = 24.dp, fillColor = Color(0xCC111119)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ApplePillBadge(if (roomState.isPlaying) modeLabel else "已暂停", color = Color(0xCCCF2348))
                        Text(listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" · "),
                            modifier = Modifier.weight(1f), color = Color.White, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (pitchBadge.isNotBlank()) ApplePillBadge(pitchBadge, textColor = AppleTvColors.Champagne)
                    }
                }
                AppleGlassCard(Modifier.weight(1f), cornerRadius = 24.dp, fillColor = Color(0xCC111119)) {
                    Text(if (nextSong != null) "下一首  ${nextSong.title}" else "按 ↑ 控制播放 · 返回点歌",
                        color = if (ending) AppleTvColors.Champagne else Color.White,
                        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp))
                }
            }
        }

        // Top-center Apple TV Siri-style Voice Feedback Banner
        VoiceBannerOverlay(banner = voiceBanner, isListening = isListening)

        // Keep the bottom of the MV clear for embedded subtitles.
        if (showQr && miniQr != null) {
            AppleGlassCard(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 26.dp, top = 20.dp),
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
            val playFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { playFocus.requestFocus() }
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
                    // Primary playback actions
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppleTvFocusButton(
                            text = "点歌台",
                            accent = true,
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                            onClick = onBrowseSongs
                        )
                        AppleTvFocusButton(
                            text = if (roomState.isPlaying) "暂停" else "继续",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 15.dp, vertical = 12.dp),
                            modifier = Modifier.focusRequester(playFocus),
                            onClick = onTogglePlay
                        )
                        AppleTvFocusButton("已点 ${roomState.queue.size}", onQueue,
                            fontSize = 17.sp, padding = PaddingValues(16.dp, 12.dp))
                        AppleTvFocusButton(
                            text = "重唱",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 15.dp, vertical = 12.dp),
                            onClick = onReplay
                        )
                        AppleTvFocusButton(
                            text = "切歌",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 15.dp, vertical = 12.dp),
                            onClick = onNext
                        )
                        AppleTvFocusButton(
                            text = "声轨 · $modeLabel",
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 15.dp, vertical = 12.dp),
                            onClick = onCycleAudioMode
                        )
                        AppleTvFocusButton(
                            text = if (isListening) "⏹ 结束" else "🎙️ 语音",
                            accent = isListening,
                            fontSize = 17.sp,
                            padding = PaddingValues(horizontal = 15.dp, vertical = 12.dp),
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
    songArtist: String,
    controls: Boolean,
    qrVisible: Boolean
) {
    // LRC provides line timestamps. Keep the current line centered even on seeks and replays.
    val index = lyrics.indexOfLast { it.timeMs <= positionMs }
    val current = lyrics.getOrNull(index)?.text ?: songTitle
    val next = lyrics.getOrNull(index + 1)
    val lead = (next?.timeMs ?: 0L) - positionMs
    val cue = index == -1 && lead in 1L..3000L
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 48.dp, end = if (qrVisible) 162.dp else 48.dp,
        top = 78.dp, bottom = if (controls) 178.dp else 42.dp), contentAlignment = Alignment.Center) {
        val compact = maxHeight < 250.dp
        val width = maxWidth.value
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
            if (!compact || cue) {
                Text(if (cue) "准备开唱   ${(lead + 999) / 1000}" else lyrics.getOrNull(index - 1)?.text.orEmpty(),
                    color = if (cue) AppleTvColors.Champagne else Color(0x88FFFFFF),
                    fontSize = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AnimatedContent(targetState = current, transitionSpec = {
                (fadeIn(tween(120)) + slideInVertically(tween(150)) { it / 5 }) togetherWith
                    (fadeOut(tween(90)) + slideOutVertically(tween(120)) { -it / 5 })
            }, label = "currentLyric") { line ->
                val size = (width * 1.85f / line.length.coerceAtLeast(1))
                    .coerceIn(24f, if (compact) 36f else 50f)
                Text(line, color = Color.White, fontSize = size.sp, lineHeight = (size + 10f).sp,
                    fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                    maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
            }
            Text(if (lyrics.isEmpty()) "$songArtist  ·  暂无同步歌词" else next?.text.orEmpty(),
                color = AppleTvColors.Champagne, textAlign = TextAlign.Center,
                fontSize = if (compact) 22.sp else 30.sp, lineHeight = if (compact) 28.sp else 38.sp,
                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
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
