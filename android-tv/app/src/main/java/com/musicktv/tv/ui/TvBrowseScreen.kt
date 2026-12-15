package com.musicktv.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.musicktv.tv.model.CatalogPlaylist
import com.musicktv.tv.model.CatalogPlaylistSong
import com.musicktv.tv.model.OnlineResult
import com.musicktv.tv.model.QueueItem
import com.musicktv.tv.model.RoomState
import com.musicktv.tv.model.SingerItem
import com.musicktv.tv.model.Song
import com.musicktv.tv.model.TaskItem

@Composable
fun TvBrowseScreen(
    initialTab: String,
    serverUrl: String,
    songs: List<Song>,
    singers: List<SingerItem>,
    playlists: List<CatalogPlaylist>,
    tasks: List<TaskItem>,
    loading: Boolean,
    roomState: RoomState,
    isListening: Boolean,
    voiceBanner: String?,
    onRefresh: () -> Unit,
    onPickSong: (Song) -> Unit,
    onPickSongId: (String, String) -> Unit,
    onLoadPlaylistSongs: suspend (String, Int) -> List<CatalogPlaylistSong>,
    onSearchOnline: suspend (String, String) -> List<OnlineResult>,
    onDownloadOnline: (OnlineResult) -> Unit,
    onDownloadChartSong: (CatalogPlaylistSong, Boolean) -> Unit,
    onCancelTask: (String) -> Unit,
    onTopQueue: (String) -> Unit,
    onRemoveQueue: (String) -> Unit,
    onVoiceClick: () -> Unit,
    onBackToPlayer: () -> Unit,
    onChangeServer: () -> Unit
) {
    var activeTab by remember { mutableStateOf(initialTab) } // "library", "singers", "charts", "online", "queue"
    var selectedLetter by remember { mutableStateOf("全部") }
    var selectedLang by remember { mutableStateOf("全部") }
    var selectedArtistFilter by remember { mutableStateOf<String?>(null) }

    var activeChart by remember { mutableStateOf<CatalogPlaylist?>(null) }
    var chartSongs by remember { mutableStateOf<List<CatalogPlaylistSong>>(emptyList()) }
    var loadingChart by remember { mutableStateOf(false) }

    var onlineQuery by remember { mutableStateOf("") }
    var onlineSource by remember { mutableStateOf("igeba") }
    var onlineResults by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }
    var searchingOnline by remember { mutableStateOf(false) }

    val activeTaskCount = remember(tasks) { tasks.count { it.status == "queued" || it.status == "running" } }
    val mobileUrl = "$serverUrl/m/"
    val sidebarQr = remember(mobileUrl) { generateQrBitmap(mobileUrl, 180) }
    var searchRequest by remember { mutableStateOf<Pair<String, String>?>(null) }

    val initialFocus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var searched by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { initialFocus.requestFocus() }
    LaunchedEffect(searchRequest, onlineSource, onlineQuery) {
        val request = searchRequest
        if (request == null || request != (onlineSource to onlineQuery)) {
            searchRequest = null
            searchingOnline = false
            return@LaunchedEffect
        }
        searchingOnline = true
        onlineResults = onSearchOnline(request.second.trim(), request.first)
        searched = true
        searchRequest = null
    }
    BackHandler(activeTab == "charts" && activeChart != null) { activeChart = null }
    BackHandler(activeTab == "library" && selectedArtistFilter != null) {
        selectedArtistFilter = null
        activeTab = "singers"
    }
    LaunchedEffect(activeChart) {
        val chart = activeChart ?: return@LaunchedEffect
        chartSongs = onLoadPlaylistSongs(chart.number, chart.packageType)
        loadingChart = false
    }
    val letters = remember { listOf("全部") + ('A'..'Z').map { it.toString() } }
    val langs = remember { listOf("全部", "国语", "粤语", "英语") }

    val filteredSongs = remember(songs, selectedLetter, selectedLang, selectedArtistFilter, query) {
        val phrase = query.trim()
        songs.filter { s ->
            val artistOk = selectedArtistFilter == null || s.artist.equals(selectedArtistFilter, ignoreCase = true)
            val langOk = selectedLang == "全部" || s.language.contains(selectedLang, ignoreCase = true)
            val letterOk = selectedLetter == "全部" ||
                s.initials.startsWith(selectedLetter, ignoreCase = true) ||
                s.title.startsWith(selectedLetter, ignoreCase = true) ||
                s.artist.startsWith(selectedLetter, ignoreCase = true)
            artistOk && langOk && letterOk && (phrase.isEmpty() ||
                s.title.contains(phrase, true) || s.artist.contains(phrase, true) || s.initials.contains(phrase, true))
        }
    }

    val ranked = remember(playlists) { playlists.sortedByDescending { it.packageType } }
    val activeCover = roomState.current?.song?.takeIf { it.hasCover }?.let { "$serverUrl/api/covers/${it.id}" }

    Box(modifier = Modifier.fillMaxSize()) {
        AppleAmbientBackground(coverUrl = activeCover)

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            // ===== LEFT: Authentic tvOS 18 Frosted Glass Sidebar =====
            AppleGlassCard(
                modifier = Modifier
                    .width(248.dp)
                    .fillMaxHeight(),
                cornerRadius = 26.dp,
                fillColor = AppleTvColors.SidebarGlass
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RoomMark()
                        Spacer(Modifier.height(2.dp))
                        AppleTvSidebarItem(
                            icon = "🎵",
                            label = "点歌台",
                            selected = activeTab == "library",
                            modifier = if (initialTab == "library") Modifier.focusRequester(initialFocus) else Modifier,
                            badge = if (songs.isNotEmpty()) "${songs.size}" else null,
                            onClick = {
                                selectedArtistFilter = null
                                query = ""
                                activeTab = "library"
                            }
                        )
                        AppleTvSidebarItem(
                            icon = "🎤",
                            label = "歌手点歌",
                            selected = activeTab == "singers",
                            modifier = if (initialTab == "singers") Modifier.focusRequester(initialFocus) else Modifier,
                            badge = if (singers.isNotEmpty()) "${singers.size}" else null,
                            onClick = { activeTab = "singers" }
                        )
                        AppleTvSidebarItem(
                            icon = "🏆",
                            label = "KTV 榜单",
                            selected = activeTab == "charts",
                            modifier = if (initialTab == "charts") Modifier.focusRequester(initialFocus) else Modifier,
                            badge = if (playlists.isNotEmpty()) "${playlists.size}" else null,
                            onClick = {
                                activeChart = null
                                activeTab = "charts"
                            }
                        )
                        AppleTvSidebarItem(
                            icon = "☁️",
                            label = "云端搜歌",
                            selected = activeTab == "online",
                            modifier = if (initialTab == "online") Modifier.focusRequester(initialFocus) else Modifier,
                            badge = if (activeTaskCount > 0) "$activeTaskCount" else null,
                            onClick = { activeTab = "online" }
                        )
                        AppleTvSidebarItem(
                            icon = "📋",
                            label = "已点歌单",
                            selected = activeTab == "queue",
                            modifier = if (initialTab == "queue") Modifier.focusRequester(initialFocus) else Modifier,
                            badge = if (roomState.queue.isNotEmpty()) "${roomState.queue.size}" else null,
                            onClick = { activeTab = "queue" }
                        )
                    }

                    // Sidebar Footer: Voice + QR + NAS switch
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppleTvFocusButton(
                            text = if (isListening) "⏹ 结束聆听" else "🎙️ 语音点歌",
                            accent = true,
                            fontSize = 16.sp,
                            padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onVoiceClick
                        )
                        if (sidebarQr != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0x22FFFFFF))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    bitmap = sidebarQr,
                                    contentDescription = "手机扫码点歌",
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White)
                                        .padding(3.dp)
                                )
                                Column {
                                    Text("手机扫码点歌", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text("免装 App 同步控场", color = AppleTvColors.TextMuted, fontSize = 11.sp)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppleTvFocusButton(
                                text = "刷新",
                                fontSize = 13.sp,
                                padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                                onClick = onRefresh
                            )
                            AppleTvFocusButton(
                                text = "换 NAS",
                                fontSize = 13.sp,
                                padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                                onClick = onChangeServer
                            )
                        }
                    }
                }
            }

            // ===== RIGHT: Wide 10-Foot KTV Stage Content Area =====
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                // Hero Now-Singing Bar (jumps right back to fullscreen KTV stage)
                val curSong = roomState.current?.song
                if (curSong != null) {
                    val nextTitle = roomState.queue.firstOrNull()?.song?.title
                    AppleGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        fillColor = Color(0xBB1E1622)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (activeCover != null) {
                                    AsyncImage(
                                        model = activeCover,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }
                                Column {
                                    Text(
                                        text = "♪ 正在演唱：${curSong.title}${if (curSong.artist.isNotBlank()) " · ${curSong.artist}" else ""}",
                                        color = Color.White,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (nextTitle != null) "下一首：$nextTitle（共 ${roomState.queue.size} 首待唱）" else "当前无待唱歌曲，选一首接力吧",
                                        color = AppleTvColors.TextSecondary,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            AppleTvFocusButton(
                                text = "回到全屏舞台 →",
                                accent = true,
                                fontSize = 16.sp,
                                padding = PaddingValues(horizontal = 20.dp, vertical = 11.dp),
                                onClick = onBackToPlayer
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                when (activeTab) {
                    "library" -> {
                        // Local search is scoped to the current singer, language and initial.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            OutlinedTextField(
                                value = query, onValueChange = { query = it }, singleLine = true,
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                placeholder = { Text(selectedArtistFilter?.let { "$it · 搜歌" } ?: "本地歌名、歌手、首字母",
                                    color = AppleTvColors.TextSecondary, maxLines = 1) },
                                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White, focusedBorderColor = Color.White,
                                    unfocusedBorderColor = AppleTvColors.GlassBorder)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                langs.forEach { lg ->
                                    AppleTvFocusButton(
                                        text = lg,
                                        accent = selectedLang == lg,
                                        fontSize = 14.sp,
                                        padding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                                        onClick = { selectedLang = lg }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            items(letters) { letter ->
                                AppleTvFocusButton(
                                    text = letter,
                                    accent = selectedLetter == letter,
                                    fontSize = 14.sp,
                                    padding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
                                    onClick = { selectedLetter = letter }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        if (loading && songs.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("正在加载 NAS 曲库...", color = AppleTvColors.TextSecondary, fontSize = 22.sp)
                            }
                        } else if (filteredSongs.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("没有匹配的歌曲，试试切换语种或首字母", color = AppleTvColors.TextSecondary, fontSize = 22.sp)
                            }
                        } else {
                            // 2-Column Large KTV Horizontal Glass Cards (10-Foot Living Room Legibility!)
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(bottom = 28.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(filteredSongs, key = { it.id }) { song ->
                                    AppleKtvSongRowCard(
                                        song = song,
                                        coverUrl = if (song.hasCover) "$serverUrl/api/covers/${song.id}" else null,
                                        onClick = { onPickSong(song) }
                                    )
                                }
                            }
                        }
                    }

                    "singers" -> {
                        Text(
                            text = "歌手点歌",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        if (singers.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("暂无歌手数据", color = AppleTvColors.TextSecondary, fontSize = 22.sp)
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(4),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalArrangement = Arrangement.spacedBy(26.dp),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(singers, key = { it.name }) { singer ->
                                    AppleSingerAvatarCard(
                                        singer = singer,
                                        onClick = {
                                            query = ""
                                            selectedArtistFilter = singer.name
                                            selectedLetter = "全部"
                                            selectedLang = "全部"
                                            activeTab = "library"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    "charts" -> {
                        val curChart = activeChart
                        if (curChart == null) {
                            Text(
                                text = "热门 KTV 榜单",
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            if (playlists.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        "将 igeba_catalog.db 放入 NAS data/catalog/ 目录即可解锁 70 个 KTV 榜单",
                                        color = AppleTvColors.TextSecondary,
                                        fontSize = 20.sp
                                    )
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(bottom = 32.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(ranked, key = { "${it.number}_${it.packageType}" }) { pl ->
                                        AppleChartCard(
                                            playlist = pl,
                                            onClick = {
                                                activeChart = pl
                                                loadingChart = true
                                                chartSongs = emptyList()
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${curChart.name}（${curChart.songCount} 首）",
                                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                AppleTvFocusButton(
                                    text = "← 返回榜单",
                                    fontSize = 15.sp,
                                    padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
                                    onClick = { activeChart = null }
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            if (loadingChart || chartSongs.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(if (loadingChart) "正在加载榜单…" else "榜单暂无曲目，请返回重试", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
                                }
                            } else {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(bottom = 32.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsIndexed(chartSongs, key = { _, s -> s.number }) { idx, cs ->
                                        AppleGlassCard(cornerRadius = 18.dp) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(
                                                        text = "${idx + 1}",
                                                        color = AppleTvColors.Champagne,
                                                        fontSize = 18.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(34.dp)
                                                    )
                                                    Column {
                                                        Text(cs.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                                        Text(
                                                            listOf(cs.artist, cs.language).filter { it.isNotBlank() }.joinToString(" · "),
                                                            color = AppleTvColors.TextSecondary,
                                                            fontSize = 14.sp
                                                        )
                                                    }
                                                }
                                                if (cs.localSongId.isNotBlank()) {
                                                    AppleTvFocusButton(
                                                        text = "本地点唱",
                                                        accent = true,
                                                        fontSize = 15.sp,
                                                        padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
                                                        onClick = { onPickSongId(cs.localSongId, cs.title) }
                                                    )
                                                } else {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        AppleTvFocusButton(
                                                            text = "☁️ 下载并点唱",
                                                            accent = true,
                                                            fontSize = 15.sp,
                                                            padding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                                            onClick = { onDownloadChartSong(cs, true) }
                                                        )
                                                        AppleTvFocusButton(
                                                            text = "B站备选",
                                                            fontSize = 14.sp,
                                                            padding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                                                            onClick = { onDownloadChartSong(cs, false) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "online" -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = onlineQuery,
                                    onValueChange = { onlineQuery = it; onlineResults = emptyList(); searched = false },
                                    singleLine = true,
                                    placeholder = { Text("输入歌名、歌手或拼音首字母搜云端 MV", color = AppleTvColors.TextSecondary) },
                                    modifier = Modifier.weight(1f),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = Color.White,
                                        unfocusedBorderColor = AppleTvColors.GlassBorder
                                    )
                                )
                                AppleTvFocusButton(
                                    text = if (onlineSource == "igeba") "歌源 · i歌霸" else "歌源 · B站",
                                    fontSize = 15.sp,
                                    padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                    onClick = {
                                        onlineSource = if (onlineSource == "igeba") "bilibili" else "igeba"
                                        onlineResults = emptyList()
                                        searched = false
                                    }
                                )
                                AppleTvFocusButton(
                                    text = if (searchingOnline) "搜索中..." else "搜索",
                                    accent = true,
                                    fontSize = 16.sp,
                                    padding = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
                                    onClick = {
                                        if (!searchingOnline && onlineQuery.isNotBlank()) {
                                            onlineResults = emptyList()
                                            searchRequest = onlineSource to onlineQuery
                                        }
                                    }
                                )
                            }

                            val visibleTasks = tasks.filter { it.status in listOf("queued", "running", "failed") }.take(2)
                            if (visibleTasks.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                AppleGlassCard(cornerRadius = 18.dp, fillColor = Color(0xBB161622)) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 18.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        visibleTasks.forEach { t ->
                                            val running = t.status == "queued" || t.status == "running"
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${t.title.ifBlank { t.type }}  ·  ${t.message} ${if (running) "(${t.progress}%)" else ""}",
                                                        color = Color.White,
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(modifier = Modifier.height(5.dp))
                                                    val frac = (t.progress.coerceIn(0, 100) / 100f)
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth(0.92f)
                                                            .height(4.dp)
                                                            .clip(RoundedCornerShape(99.dp))
                                                            .background(Color(0x33FFFFFF))
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth(if (t.status == "completed") 1f else frac)
                                                                .height(4.dp)
                                                                .background(if (t.status == "completed") AppleTvColors.AppleGreen else AppleTvColors.AppleRed)
                                                        )
                                                    }
                                                }
                                                if (running) {
                                                    AppleTvFocusButton(
                                                        text = "取消",
                                                        fontSize = 14.sp,
                                                        padding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                                                        onClick = { onCancelTask(t.id) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            if (onlineResults.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (searchingOnline) "正在搜索云端曲库..." else if (searched) "未找到歌曲，请换个关键词或检查歌源" else "输入歌名或歌手，也可从榜单直接点唱",
                                        color = AppleTvColors.TextSecondary,
                                        fontSize = 20.sp
                                    )
                                }
                            } else if (onlineSource == "igeba") {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(onlineResults, key = { it.id }) { song ->
                                        Row(Modifier.fillMaxWidth().background(AppleTvColors.GlassFill, RoundedCornerShape(16.dp))
                                            .padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(song.title, Modifier.weight(1.4f), color = Color.White, fontSize = 19.sp,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                                            Text(song.uploader, Modifier.weight(1f), color = AppleTvColors.TextSecondary,
                                                fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("%d:%02d".format(song.duration / 60, song.duration % 60), color = AppleTvColors.TextSecondary,
                                                modifier = Modifier.padding(horizontal = 18.dp))
                                            AppleTvFocusButton("下载并点唱", { onDownloadOnline(song) }, padding = PaddingValues(16.dp, 9.dp))
                                        }
                                    }
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(3),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                    contentPadding = PaddingValues(bottom = 32.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(onlineResults, key = { it.id }) { item ->
                                        AppleOnlineVideoCard(
                                            item = item,
                                            onClick = { onDownloadOnline(item) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "queue" -> {
                        Text(
                            text = "已点歌单（${roomState.queue.size} 首待唱）",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(16.dp))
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
        VoiceBannerOverlay(voiceBanner, isListening)
    }
}

/**
 * 10-Foot Apple TV KTV Song Horizontal Glass Card (2-column layout).
 */
@Composable
private fun AppleKtvSongRowCard(
    song: Song,
    coverUrl: String?,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.035f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "ktvCardScale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (focused) Color(0xEEFFFFFF) else AppleTvColors.GlassFill,
        label = "ktvCardBg"
    )
    val titleColor by animateColorAsState(
        targetValue = if (focused) Color(0xFF0A0A0E) else Color.White,
        label = "ktvCardTitle"
    )
    val subColor by animateColorAsState(
        targetValue = if (focused) Color(0xB30A0A0E) else AppleTvColors.TextSecondary,
        label = "ktvCardSub"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = bgColor,
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Color.White else AppleTvColors.GlassBorder),
        shadowElevation = if (focused) 22.dp else 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(66.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Color(0x99FA2D48), Color(0x993A2A9A)))),
                contentAlignment = Alignment.Center
            ) {
                if (!coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = if (song.mediaType == "video") "🎬" else "♪",
                        fontSize = 28.sp,
                        color = Color.White
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    color = titleColor,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = song.artist.ifBlank { "未知歌手" },
                        color = subColor,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (song.language.isNotBlank()) {
                        Text(
                            text = "· ${song.language}",
                            color = subColor,
                            fontSize = 13.sp
                        )
                    }
                    if (song.hasStems || song.dualTrackMv) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (focused) Color(0xFF1D9A40) else Color(0x3330D158))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "AI双轨",
                                color = if (focused) Color.White else Color(0xFF63E688),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (focused) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(AppleTvColors.AppleRed)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("点歌", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun AppleOnlineVideoCard(
    item: OnlineResult,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "onlineCardScale"
    )
    Column(
        modifier = Modifier
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f),
            shape = RoundedCornerShape(18.dp),
            color = Color(0x551C1C24),
            border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else AppleTvColors.GlassBorder),
            shadowElevation = if (focused) 20.dp else 6.dp
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (item.thumbnail.isNotBlank()) {
                    AsyncImage(
                        model = item.thumbnail,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppleTvColors.AppleRed)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("下载并点唱", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.title,
            color = if (focused) Color.White else AppleTvColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = item.uploader,
            color = AppleTvColors.TextSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AppleSingerAvatarCard(
    singer: SingerItem,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "singerScale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Surface(
            modifier = Modifier.size(134.dp),
            shape = CircleShape,
            color = Color(0x551C1C24),
            border = BorderStroke(if (focused) 3.dp else 1.dp, if (focused) Color.White else AppleTvColors.GlassBorder),
            shadowElevation = if (focused) 22.dp else 6.dp
        ) {
            if (singer.avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = singer.avatarUrl,
                    contentDescription = singer.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0x99FA2D48), Color(0x993A2A9A)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = singer.name.take(1),
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = singer.name,
            color = if (focused) Color.White else AppleTvColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = "${singer.songCount} 首",
            color = AppleTvColors.TextSecondary,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun AppleChartCard(
    playlist: CatalogPlaylist,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chartScale"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(124.dp)
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = if (focused) Color(0xEEFFFFFF) else AppleTvColors.GlassFill,
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else AppleTvColors.GlassBorder),
        shadowElevation = if (focused) 20.dp else 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (playlist.picture.isNotBlank()) {
                AsyncImage(
                    model = playlist.picture,
                    contentDescription = playlist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(92.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(Color(0x99FA2D48), Color(0x995E5CE6)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🏆", fontSize = 36.sp)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    color = if (focused) Color(0xFF0A0A0E) else Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${playlist.songCount} 首精选 · ${playlist.description.ifBlank { "热门 KTV 歌单" }}",
                    color = if (focused) Color(0xB30A0A0E) else AppleTvColors.TextSecondary,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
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
            Text("当前队列为空，去「点歌台」选几首歌吧", color = AppleTvColors.TextSecondary, fontSize = 22.sp)
        }
        return
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(queue, key = { _, it -> it.queueId }) { idx, item ->
            val coverUrl = if (item.song.hasCover) "$serverUrl/api/covers/${item.song.id}" else null
            AppleGlassCard(cornerRadius = 18.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (idx == 0) "下一首" else "${idx + 1}",
                            color = AppleTvColors.Champagne,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(62.dp)
                        )
                        if (coverUrl != null) {
                            AsyncImage(
                                model = coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }
                        Column {
                            Text(item.song.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(item.song.artist.ifBlank { "未知歌手" }, color = AppleTvColors.TextSecondary, fontSize = 15.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (idx > 0) {
                            AppleTvFocusButton(
                                text = "设为下一首",
                                accent = true,
                                fontSize = 15.sp,
                                padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
                                onClick = { onTop(item.queueId) }
                            )
                        }
                        AppleTvFocusButton(
                            text = "移除",
                            fontSize = 15.sp,
                            padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
                            onClick = { onRemove(item.queueId) }
                        )
                    }
                }
            }
        }
    }
}
