package com.musicktv.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.musicktv.tv.model.QueueItem
import com.musicktv.tv.model.RoomState
import com.musicktv.tv.model.Song

@Composable
fun TvBrowseScreen(
    serverUrl: String,
    songs: List<Song>,
    loading: Boolean,
    roomState: RoomState,
    isListening: Boolean,
    voiceBanner: String?,
    onRefresh: () -> Unit,
    onPickSong: (Song) -> Unit,
    onTopQueue: (String) -> Unit,
    onRemoveQueue: (String) -> Unit,
    onVoiceClick: () -> Unit,
    onBackToPlayer: () -> Unit,
    onChangeServer: () -> Unit
) {
    var activeTab by remember { mutableStateOf("library") } // "library" or "queue"
    var selectedLetter by remember { mutableStateOf("全部") }

    val letters = remember {
        listOf("全部", "A", "B", "C", "D", "E", "F", "G", "H", "J", "K", "L", "M", "N", "P", "Q", "R", "S", "T", "W", "X", "Y", "Z")
    }

    val filteredSongs = remember(songs, selectedLetter) {
        if (selectedLetter == "全部") {
            songs
        } else {
            val l = selectedLetter.lowercase()
            songs.filter { s ->
                s.initials.startsWith(l, ignoreCase = true) ||
                    s.initials.contains(l, ignoreCase = true) ||
                    s.title.startsWith(selectedLetter, ignoreCase = true) ||
                    s.artist.startsWith(selectedLetter, ignoreCase = true)
            }
        }
    }

    val activeCover = roomState.current?.song?.takeIf { it.hasCover }?.let { "$serverUrl/api/covers/${it.id}" }

    Box(modifier = Modifier.fillMaxSize()) {
        AppleAmbientBackground(coverUrl = activeCover)
        VoiceBannerOverlay(banner = voiceBanner, isListening = isListening)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 44.dp, vertical = 28.dp)
        ) {
            // Top Apple TV Navigation Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Music KTV",
                        color = AppleTvColors.TextPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    AppleTvFocusButton(
                        text = "全部曲库 (${songs.size})",
                        accent = activeTab == "library",
                        onClick = { activeTab = "library" },
                        padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = "已点歌单 (${roomState.queue.size})",
                        accent = activeTab == "queue",
                        onClick = { activeTab = "queue" },
                        padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = if (isListening) "⏹ 结束" else "🎙️ 语音点歌",
                        accent = isListening,
                        onClick = onVoiceClick,
                        padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (roomState.current != null) {
                        AppleTvFocusButton(
                            text = "返回演唱",
                            accent = true,
                            onClick = onBackToPlayer,
                            padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                    AppleTvFocusButton(
                        text = "刷新",
                        onClick = onRefresh,
                        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    )
                    AppleTvFocusButton(
                        text = "换 NAS",
                        onClick = onChangeServer,
                        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (activeTab == "library") {
                // Pinyin Initials Quick Filter Bar (built for TV remote D-pad)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(letters) { letter ->
                        AppleTvFocusButton(
                            text = letter,
                            accent = selectedLetter == letter,
                            onClick = { selectedLetter = letter },
                            padding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (loading && songs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在加载 NAS 曲库...", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
                    }
                } else if (filteredSongs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (selectedLetter == "全部") "曲库暂无歌曲，请先在 /admin 扫描曲库" else "没有匹配「$selectedLetter」的歌曲",
                            color = AppleTvColors.TextSecondary,
                            fontSize = 20.sp
                        )
                    }
                } else {
                    // Apple TV Poster Grid Wall
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                        contentPadding = PaddingValues(bottom = 36.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredSongs, key = { it.id }) { song ->
                            AppleSongPosterCard(
                                song = song,
                                coverUrl = if (song.hasCover) "$serverUrl/api/covers/${song.id}" else null,
                                onClick = { onPickSong(song) }
                            )
                        }
                    }
                }
            } else {
                // Queue Management View
                TvQueueList(
                    serverUrl = serverUrl,
                    current = roomState.current,
                    queue = roomState.queue,
                    onTop = onTopQueue,
                    onRemove = onRemoveQueue
                )
            }
        }
    }
}

@Composable
private fun AppleSongPosterCard(
    song: Song,
    coverUrl: String?,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "posterScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (focused) Color.White else AppleTvColors.GlassBorder,
        label = "posterBorder"
    )

    Column(
        modifier = Modifier
            .scale(scale)
            .focusable(interactionSource = interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = RoundedCornerShape(20.dp),
            color = Color(0x551C1C24),
            border = BorderStroke(if (focused) 2.5.dp else 1.dp, borderColor),
            shadowElevation = if (focused) 22.dp else 6.dp
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (!coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0x88FA2D48), Color(0x880A84FF))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (song.mediaType == "video") "🎬" else "♪",
                            fontSize = 44.sp,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }

                // Subtle top-right badges
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (song.hasStems || song.dualTrackMv) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xCC30D158))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("AI伴奏", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xAA000000))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (song.mediaType == "video") "MV" else "MP3",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(9.dp))
        Text(
            text = song.title,
            color = if (focused) Color.White else AppleTvColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.artist.ifBlank { "未知歌手" },
            color = AppleTvColors.TextSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TvQueueList(
    serverUrl: String,
    current: QueueItem?,
    queue: List<QueueItem>,
    onTop: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    if (current == null && queue.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("当前队列为空，去「全部曲库」选几首歌吧", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
        }
        return
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (current != null) {
            item {
                AppleGlassCard(cornerRadius = 20.dp, fillColor = Color(0x88FA2D48)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("正在演唱", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(current.song.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(current.song.artist, color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
                        }
                    }
                }
            }
        }

        itemsIndexed(queue, key = { _, it -> it.queueId }) { idx, item ->
            val coverUrl = if (item.song.hasCover) "$serverUrl/api/covers/${item.song.id}" else null
            AppleGlassCard(cornerRadius = 18.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "${idx + 1}",
                            color = AppleTvColors.TextSecondary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(28.dp)
                        )
                        if (coverUrl != null) {
                            AsyncImage(
                                model = coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        }
                        Column {
                            Text(item.song.title, color = AppleTvColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            Text(item.song.artist.ifBlank { "未知歌手" }, color = AppleTvColors.TextSecondary, fontSize = 14.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (idx > 0) {
                            AppleTvFocusButton(
                                text = "顶歌",
                                onClick = { onTop(item.queueId) },
                                padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        AppleTvFocusButton(
                            text = "移除",
                            onClick = { onRemove(item.queueId) },
                            padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}
