package com.musicktv.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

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

    var useIgeba by remember { mutableStateOf(initialTab == "online" || playlists.isNotEmpty()) }
    var onlineQuery by remember { mutableStateOf("") }
    var onlineResults by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }
    var searchingOnline by remember { mutableStateOf(false) }
    val activeTaskCount = remember(tasks) { tasks.count { it.status == "queued" || it.status == "running" } }
    val scope = rememberCoroutineScope()

    val initialFocus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var searched by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { initialFocus.requestFocus() }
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
    val letters = remember {
        listOf("全部", "A", "B", "C", "D", "E", "F", "G", "H", "J", "K", "L", "M", "N", "P", "Q", "R", "S", "T", "W", "X", "Y", "Z")
    }
    val langs = remember { listOf("全部", "国语", "粤语", "英语") }

    val filteredSongs = remember(songs, selectedLetter, selectedLang, selectedArtistFilter, query) {
        songs.filter { s ->
            val artistOk = selectedArtistFilter == null || s.artist.equals(selectedArtistFilter, ignoreCase = true)
            val langOk = selectedLang == "全部" || s.language.contains(selectedLang, ignoreCase = true)
            val letterOk = selectedLetter == "全部" ||
                s.initials.startsWith(selectedLetter, ignoreCase = true) ||
                s.title.startsWith(selectedLetter, ignoreCase = true) ||
                s.artist.startsWith(selectedLetter, ignoreCase = true)
            val phrase = query.trim()
            artistOk && langOk && letterOk && (phrase.isEmpty() ||
                s.title.contains(phrase, true) || s.artist.contains(phrase, true) || s.initials.contains(phrase, true))
        }
    }

    val ranked = remember(playlists) { playlists.sortedByDescending { it.packageType } }
    val activeCover = roomState.current?.song?.takeIf { it.hasCover }?.let { "$serverUrl/api/covers/${it.id}" }

    Box(modifier = Modifier.fillMaxSize()) {
        AppleAmbientBackground(coverUrl = activeCover)


        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 42.dp, vertical = 26.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RoomMark()
                val current = roomState.current
                Text(if (current == null) "点歌台" else "在唱  ${current.song.title}   ·   下一首  ${roomState.queue.firstOrNull()?.song?.title ?: "待点歌"}",
                    modifier = Modifier.weight(1f), color = AppleTvColors.TextSecondary, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                AppleTvFocusButton(if (current == null) "回首页" else "回演唱", onBackToPlayer,
                    padding = PaddingValues(14.dp, 8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val tabs = listOf("library" to "曲库", "singers" to "歌手", "charts" to "榜单",
                    "online" to if (activeTaskCount > 0) "在线 · $activeTaskCount" else "在线搜歌",
                    "queue" to "已点 ${roomState.queue.size}")
                tabs.forEach { (tab, title) ->
                    AppleTvFocusButton(title, {
                        selectedArtistFilter = null
                        if (tab == "charts") activeChart = null
                        activeTab = tab
                    }, modifier = if (tab == initialTab) Modifier.focusRequester(initialFocus) else Modifier,
                        accent = tab == activeTab, padding = PaddingValues(13.dp, 8.dp))
                }
                Spacer(Modifier.weight(1f))
                AppleTvFocusButton(if (isListening) "结束" else "语音", onVoiceClick, padding = PaddingValues(12.dp, 8.dp))
                AppleTvFocusButton("刷新", onRefresh, padding = PaddingValues(12.dp, 8.dp))
                AppleTvFocusButton("设置", onChangeServer, padding = PaddingValues(12.dp, 8.dp))
            }
            Spacer(Modifier.height(14.dp))

            when (activeTab) {
                "library" -> {
                    OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text(selectedArtistFilter?.let { "$it · 搜索歌名" } ?: "输入歌名、歌手、拼音首字母", color = AppleTvColors.TextSecondary) },
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White, unfocusedBorderColor = AppleTvColors.GlassBorder),
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        langs.forEach { lg ->
                            AppleTvFocusButton(
                                text = lg,
                                accent = selectedLang == lg,
                                onClick = { selectedLang = lg },
                                padding = PaddingValues(horizontal = 13.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(letters) { letter ->
                                AppleTvFocusButton(
                                    text = letter,
                                    accent = selectedLetter == letter,
                                    onClick = { selectedLetter = letter },
                                    padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (loading && songs.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("正在加载 NAS 曲库...", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
                        }
                    } else if (filteredSongs.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("没有匹配的歌曲，试试切换语种或首字母", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
                        }
                    } else {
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
                }

                "singers" -> {
                    if (singers.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(if (loading) "正在加载歌手…" else "本地还没有歌手，试试在线搜歌", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(6),
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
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
                        if (playlists.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    "尚未挂载离线榜单库：将 igeba_catalog.db 放入 NAS data/catalog/ 并重启服务即可解锁 70 个 KTV 榜单",
                                    color = AppleTvColors.TextSecondary,
                                    fontSize = 18.sp
                                )
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(4),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                contentPadding = PaddingValues(bottom = 36.dp),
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
                                text = "${curChart.name} · ${curChart.songCount} 首",
                                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = AppleTvColors.TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            AppleTvFocusButton(
                                text = "← 返回榜单列表",
                                onClick = { activeChart = null },
                                padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        if (loadingChart || chartSongs.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(if (loadingChart) "正在加载榜单…" else "暂无曲目，请返回重试", color = AppleTvColors.TextSecondary, fontSize = 18.sp)
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 32.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(chartSongs, key = { _, s -> s.number }) { idx, cs ->
                                    AppleGlassCard(cornerRadius = 16.dp) {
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
                                                    color = if (idx < 3) Color(0xFFFFB678) else AppleTvColors.TextSecondary,
                                                    fontSize = 16.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.width(30.dp)
                                                )
                                                Column {
                                                    Text(cs.title, color = AppleTvColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                                    Text(
                                                        listOf(cs.artist, cs.language).filter { it.isNotBlank() }.joinToString(" · "),
                                                        color = AppleTvColors.TextSecondary,
                                                        fontSize = 13.sp
                                                    )
                                                }
                                            }
                                            if (cs.localSongId.isNotBlank()) {
                                                AppleTvFocusButton(
                                                    text = "本地点唱",
                                                    accent = true,
                                                    onClick = { onPickSongId(cs.localSongId, cs.title) },
                                                    padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                                )
                                            } else {
                                                AppleTvFocusButton(
                                                    text = "i歌霸点唱",
                                                    onClick = { onDownloadChartSong(cs, true) },
                                                    padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                                )
                                                AppleTvFocusButton(
                                                    text = "B站点唱",
                                                    onClick = { onDownloadChartSong(cs, false) },
                                                    padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                                )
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
                        // Online Search Input Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = onlineQuery,
                                onValueChange = { onlineQuery = it; searched = false; onlineResults = emptyList() },
                                readOnly = searchingOnline,
                                singleLine = true,
                                placeholder = { Text("输入歌名或歌手", color = AppleTvColors.TextSecondary) },
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color.White,
                                    unfocusedBorderColor = AppleTvColors.GlassBorder
                                )
                            )
                            AppleTvFocusButton(
                                text = if (useIgeba) "歌源 · i歌霸" else "歌源 · B站",
                                onClick = { if (!searchingOnline) { useIgeba = !useIgeba; onlineResults = emptyList(); searched = false } },
                                padding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                            )
                            AppleTvFocusButton(
                                text = if (searchingOnline) "搜索中..." else "搜索",
                                accent = true,
                                onClick = {
                                    if (!searchingOnline && onlineQuery.isNotBlank()) {
                                        searched = true
                                        searchingOnline = true
                                        scope.launch {
                                            onlineResults = onSearchOnline(onlineQuery, if (useIgeba) "igeba" else "bilibili")
                                            searchingOnline = false
                                        }
                                    }
                                },
                                padding = PaddingValues(horizontal = 22.dp, vertical = 14.dp)
                            )
                        }

                        // Active Download & AI Separation Tasks Panel
                        val visibleTasks = tasks.filter { it.status != "cancelled" && it.status != "completed" }.take(2)
                        if (visibleTasks.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            AppleGlassCard(cornerRadius = 18.dp, fillColor = Color(0xAA181822)) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 10.dp),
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
                                                    fontSize = 14.sp,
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
                                                    onClick = { onCancelTask(t.id) },
                                                    padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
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
                                    text = if (searchingOnline) "正在搜索曲库..." else if (searched) "未找到歌曲，请换个关键词或检查歌源" else "输入歌名或歌手，选中歌曲即可下载并点唱",
                                    color = AppleTvColors.TextSecondary,
                                    fontSize = 19.sp
                                )
                            }
                        } else if (useIgeba) {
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
                                columns = GridCells.Fixed(4),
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
        VoiceBannerOverlay(voiceBanner, isListening)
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
        targetValue = if (focused) 1.06f else 1.0f,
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
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xCCFA2D48))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("下载并点唱", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.title,
            color = if (focused) Color.White else AppleTvColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = item.uploader,
            color = AppleTvColors.TextSecondary,
            fontSize = 12.sp,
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
        targetValue = if (focused) 1.09f else 1.0f,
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
            modifier = Modifier.size(116.dp),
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
                        .background(Brush.linearGradient(listOf(Color(0x99FA2D48), Color(0x990A84FF)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = singer.name.take(1),
                        fontSize = 40.sp,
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
            fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = "${singer.songCount} 首",
            color = AppleTvColors.TextSecondary,
            fontSize = 12.sp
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
        targetValue = if (focused) 1.06f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chartScale"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = if (focused) Color(0xCC282836) else AppleTvColors.GlassFill,
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else AppleTvColors.GlassBorder),
        shadowElevation = if (focused) 20.dp else 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (playlist.picture.isNotBlank()) {
                AsyncImage(
                    model = playlist.picture,
                    contentDescription = playlist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(86.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(Color(0x99FA2D48), Color(0x995E5CE6)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🏆", fontSize = 32.sp)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${playlist.songCount} 首精选",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 13.sp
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
                            text = if (song.mediaType == "video") "MV" else "♪",
                            fontSize = 44.sp,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }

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
                            text = song.language.ifBlank { if (song.mediaType == "video") "MV" else "MP3" },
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
            Text("当前队列为空，去「曲库」选几首歌吧", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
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
                            text = if (idx == 0) "下一首" else "${idx + 1}",
                            color = if (idx == 0) AppleTvColors.AppleGreen else AppleTvColors.TextSecondary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(58.dp)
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
                                text = "设为下一首",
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
