package com.musicktv.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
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

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun TvBrowseScreen(
    initialTab: String,
    initialQuery: String,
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
    onOnlineSingers: suspend () -> List<SingerItem>,
    onSingerSongs: suspend (String) -> List<CatalogPlaylistSong>,
    onLoadPlaylistSongs: suspend (String, Int) -> List<CatalogPlaylistSong>,
    onSearchOnline: suspend (String, String) -> List<OnlineResult>,
    onDownloadOnline: (OnlineResult) -> Unit,
    onDownloadChartSong: (CatalogPlaylistSong) -> Unit,
    onRetryTask: (String) -> Unit,
    onPriorityTask: (String, Boolean) -> Unit,
    onCancelTask: (String) -> Unit,
    onTopQueue: (String) -> Unit,
    onRemoveQueue: (String) -> Unit,
    onVoiceClick: () -> Unit,
    onHome: () -> Unit,
    onChangeServer: () -> Unit
) {
    val global = initialTab == "search"
    val rankings = initialTab == "rankings"
    val startTab = when { global -> "library"; rankings -> "charts"; else -> initialTab }
    var activeTab by remember { mutableStateOf(startTab) }
    val mediaTabs = listOf("online" to "点歌台", "charts" to "歌手点歌", "library" to "本地曲库", "audio" to "本地音频")
    val localMatches = remember(songs, initialQuery) {
        val words = initialQuery.trim().split(Regex("""\s+"""))
        if (!global) songs else songs.filter { song ->
            words.all { word -> song.title.contains(word, true) || song.artist.contains(word, true) ||
                song.initials.contains(word, true) || song.pinyin.contains(word, true) }
        }
    }
    val videos = remember(localMatches) { localMatches.filter { it.mediaType == "video" } }
    val audio = remember(localMatches) { localMatches.filter { it.mediaType == "audio" } }
    val singerGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    var enteredBoard by remember { mutableStateOf(false) }
    val chartGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    var selectedLetter by remember { mutableStateOf("全部") }
    var selectedLang by remember { mutableStateOf("全部") }
    var selectedArtistFilter by remember { mutableStateOf<String?>(null) }

    var onlineArtists by remember { mutableStateOf<List<SingerItem>?>(null) }
    var artistQuery by remember { mutableStateOf("") }
    val onlineGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val artists = remember(onlineArtists, artistQuery) {
        val q = artistQuery.trim()
        onlineArtists.orEmpty().filter { it.number.isNotBlank() && (it.name.contains(q, true) || it.pinyin.contains(q,true)) }
    }
    LaunchedEffect(artistQuery) { if (artists.isNotEmpty()) onlineGrid.scrollToItem(0) }
    LaunchedEffect(activeTab) {
        if (activeTab == "charts" && !rankings && !global && onlineArtists == null) onlineArtists = (onOnlineSingers() + singers.map { it.copy(number = "local:" + it.name) }).distinctBy { it.name }
    }
    var activeChart by remember { mutableStateOf<CatalogPlaylist?>(null) }
    var chartSongs by remember { mutableStateOf<List<CatalogPlaylistSong>>(emptyList()) }
    var loadingChart by remember { mutableStateOf(false) }

    var onlineQuery by remember { mutableStateOf(initialQuery) }
    val onlineSource = "auto"
    var onlineResults by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }
    var searchingOnline by remember { mutableStateOf(false) }

    var searched by remember { mutableStateOf(false) }
    val featured = remember(playlists) {
        val names = listOf("热歌榜", "情歌对唱榜", "经典老歌榜", "新歌榜")
        val ranks = playlists.filter { it.packageType == 4 }
        (names.mapNotNull { name -> ranks.find { it.name.startsWith(name) } } + ranks + playlists)
            .distinctBy { it.packageType to it.number }.take(4)
    }
    var pick by remember(featured) { mutableStateOf(0) }
    var suggestions by remember { mutableStateOf<List<CatalogPlaylistSong>>(emptyList()) }
    var loadingSuggestions by remember { mutableStateOf(false) }
    LaunchedEffect(featured, pick, activeTab) {
        if (activeTab == "online") {
            val chart = featured.getOrNull(pick) ?: return@LaunchedEffect
            loadingSuggestions = true
            suggestions = onLoadPlaylistSongs(chart.number, chart.packageType)
            loadingSuggestions = false
        }
    }
    BackHandler(activeTab == "online" && (onlineQuery.isNotEmpty() || searched)) {
        onlineQuery = ""
        onlineResults = emptyList()
        searched = false
    }
    val activeTaskCount = remember(tasks) { tasks.count { (it.autoQueue || it.type == "separate") && it.status in listOf("queued","running") } }
    val mobileUrl = "$serverUrl/m/"
    val sidebarQr = remember(mobileUrl) { generateQrBitmap(mobileUrl, 180) }
    var searchRequest by remember {
        mutableStateOf<Pair<String, String>?>(if (global) onlineSource to initialQuery else null)
    }

    val orderLabels = remember(roomState.current, roomState.queue) {
        buildMap<String, String> {
            roomState.queue.forEach { put(it.song.id, "已点") }
            roomState.current?.let { put(it.song.id, "演唱中") }
        }
    }
    val total = activeTaskCount + roomState.queue.size + (if (roomState.current != null) 1 else 0)
    val tabFocus = remember {
        listOf("home", "online", "library", "charts", "audio", "queue").associateWith { FocusRequester() }
    }
    var sidebarFocused by remember { mutableStateOf(false) }
    var pendingFocus by remember { mutableStateOf<String?>(null) }

    val chartBack = remember { FocusRequester() }
    fun leaveChart() {
        activeChart?.let { pendingFocus = "chart:${it.number}:${it.packageType}" }
        activeChart = null
    }
    fun leaveSinger() {
        selectedArtistFilter?.let { pendingFocus = "singer:$it" }
        selectedArtistFilter = null
    }
    // Request only from the mounted lazy item, once per navigation. Scrolling
    // it offscreen and back must not steal focus again.
    @Composable
    fun target(key: String): Modifier {
        val requester = remember(key) { FocusRequester() }
        if (pendingFocus == key) {
            LaunchedEffect(key) {
                requester.requestFocus()
                if (pendingFocus == key) pendingFocus = null
            }
        }
        return Modifier.focusRequester(requester)
    }
    var query by remember { mutableStateOf("") }
    val input = androidx.compose.ui.platform.LocalInputModeManager.current
    LaunchedEffect(Unit) {
        input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
        when {
            startTab == "singers" -> {
                val first = singers.firstOrNull()
                if (first == null) tabFocus.getValue("home").requestFocus()
                else pendingFocus = "singer:${first.name}"
            }
            !rankings -> tabFocus.getValue(startTab).requestFocus()
        }
    }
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
    BackHandler(activeTab == "charts" && activeChart != null) { leaveChart() }
    BackHandler(activeTab == "singers" && selectedArtistFilter != null) { leaveSinger() }
    LaunchedEffect(activeChart, activeTab) {
        if (activeTab != "charts") return@LaunchedEffect
        val chart = activeChart ?: return@LaunchedEffect
        chartSongs = if (rankings) onLoadPlaylistSongs(chart.number, chart.packageType) else onSingerSongs(chart.number)
        loadingChart = false
    }
    val letters = remember { listOf("全部") + ('A'..'Z').map { it.toString() } }
    val langs = remember { listOf("全部", "国语", "粤语", "英语") }

    fun countLabel(id: String): String = when (id) {
        "online" -> if (searched) onlineResults.size.toString() else "搜索"
        "library" -> videos.size.toString()
        "audio" -> audio.size.toString()
        else -> if (!global) onlineArtists?.size?.toString() ?: "歌手" else if (searched) onlineResults.size.toString() else "…"
    }
    fun switchTab(id: String) {
        pendingFocus = null
        activeChart = null
        selectedArtistFilter = null
        selectedLetter = "全部"
        selectedLang = "全部"
        query = ""
        activeTab = id
    }
    val filteredSongs = remember(activeTab, localMatches, selectedLetter, selectedLang, selectedArtistFilter, query) {
        val phrase = query.trim()
        val candidates = when (activeTab) {
            "library" -> videos
            "audio" -> audio
            else -> localMatches
        }
        candidates.filter { s ->
            val artistOk = activeTab != "singers" || selectedArtistFilter == null || s.artist.equals(selectedArtistFilter, ignoreCase = true)
            val langOk = selectedLang == "全部" || s.language.contains(selectedLang, ignoreCase = true)
            val letterOk = selectedLetter == "全部" ||
                s.initials.startsWith(selectedLetter, ignoreCase = true) ||
                s.title.startsWith(selectedLetter, ignoreCase = true) ||
                s.artist.startsWith(selectedLetter, ignoreCase = true)
            artistOk && langOk && letterOk && (phrase.isEmpty() ||
                s.title.contains(phrase, true) || s.artist.contains(phrase, true) || s.initials.contains(phrase, true) || s.pinyin.contains(phrase, true))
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
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            if (!global && !rankings) AppleGlassCard(
                modifier = Modifier
                    .width(224.dp)
                    .fillMaxHeight(),
                cornerRadius = 26.dp,
                fillColor = AppleTvColors.SidebarGlass
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { sidebarFocused = it.hasFocus }
                        .focusGroup()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        RoomMark()
                        AppleTvSidebarItem(icon = Icons.Filled.Home, label = "首页", selected = false,
                            modifier = Modifier.focusRequester(tabFocus.getValue("home")), onClick = onHome)
                        Spacer(Modifier.height(2.dp))
                        mediaTabs.forEach { (id, title) ->
                            AppleTvSidebarItem(
                                icon = when (id) {
                                    "library" -> Icons.Filled.PlayArrow
                                    "charts" -> Icons.Filled.Star
                                    else -> Icons.Filled.Favorite
                                },
                                label = title,
                                selected = !sidebarFocused && (activeTab == id),
                                modifier = Modifier
                                    .focusRequester(tabFocus.getValue(id))
                                    .onFocusChanged { if (it.hasFocus && activeTab != id) switchTab(id) },
                                badge = countLabel(id),
                                onClick = { switchTab(id) }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        AppleTvSidebarItem(
                            icon = Icons.Filled.List, label = "已点歌单",
                            selected = !sidebarFocused && activeTab == "queue",
                            modifier = Modifier
                                .focusRequester(tabFocus.getValue("queue"))
                                .onFocusChanged { if (it.hasFocus && activeTab != "queue") switchTab("queue") },
                            badge = total.takeIf { it > 0 }?.toString(), onClick = { switchTab("queue") }
                        )
                    }

                    // Sidebar Footer: Voice + QR + NAS switch
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppleTvFocusButton(
                            text = if (isListening) "结束聆听" else "语音点歌",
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
                                    Text("同一 Wi-Fi", color = AppleTvColors.TextMuted, fontSize = 11.sp)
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
                                text = "设置",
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
                if (global) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppleTvFocusButton("‹ 首页", onHome, padding = PaddingValues(14.dp, 9.dp))
                        Text("搜索  ·  $initialQuery", Modifier.weight(1f), fontSize = 21.sp,
                            fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        mediaTabs.forEach { (id, title) ->
                            AppleTvFocusButton("$title  ${countLabel(id)}", { switchTab(id) },
                                modifier = Modifier
                                    .focusRequester(tabFocus.getValue(id))
                                    .onFocusChanged { if (it.hasFocus && activeTab != id) switchTab(id) },
                                accent = activeTab == id, padding = PaddingValues(16.dp, 10.dp))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                val curSong = roomState.current?.song
                if (rankings) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        RoomMark()
                        Text("i歌霸精选榜单", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Color.White)
                        if (activeChart == null) {
                            Text("↑ 上键返回第一屏", color = AppleTvColors.TextSecondary, fontSize = 15.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                if (curSong != null && !global && !rankings) {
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
                                        text = if (nextTitle != null) "下一首：$nextTitle（共 ${roomState.queue.size} 首待唱）" else if (activeTaskCount > 0) "$activeTaskCount 首正在准备" else "当前无待唱歌曲，选一首接力吧",
                                        color = AppleTvColors.TextSecondary,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text("返回首页 · KTV 播放", color = AppleTvColors.TextSecondary, fontSize = 14.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                val content = when {
                    global && activeTab == "charts" -> "online"
                    activeTab == "audio" || (activeTab == "singers" && selectedArtistFilter != null) -> "library"
                    else -> activeTab
                }
                when (content) {
                    "library" -> {
                        if (!global) {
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

                        }
                        if (loading && songs.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("正在加载 NAS 曲库...", color = AppleTvColors.TextSecondary, fontSize = 22.sp)
                            }
                        } else if (filteredSongs.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(if (global) "本分类暂无匹配，试试其他页签" else "没有匹配的歌曲，试试切换语种或首字母", color = AppleTvColors.TextSecondary, fontSize = 22.sp)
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
                                gridItemsIndexed(filteredSongs, key = { _, song -> song.id }) { index, song ->
                                    AppleKtvSongRowCard(
                                        status = orderLabels[song.id],
                                        song = song,
                                        modifier = (if (index == 0 && activeTab == "singers") target("artistSong") else Modifier)
                                            .focusProperties { if (index % 2 == 0) left = tabFocus.getValue(if (activeTab == "singers") "home" else activeTab) },
                                        coverUrl = if (song.hasCover) "$serverUrl/api/covers/${song.id}" else null,
                                        onClick = { if (song.id !in orderLabels) onPickSong(song) }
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
                                state = singerGrid,
                                columns = GridCells.Fixed(4),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalArrangement = Arrangement.spacedBy(22.dp),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                gridItemsIndexed(singers, key = { _, it -> it.name }) { index, singer ->
                                    AppleSingerAvatarCard(
                                        singer = singer,
                                        modifier = target("singer:${singer.name}").focusProperties {
                                            if (index % 4 == 0) left = tabFocus.getValue("home")
                                        },
                                        onClick = {
                                            query = ""
                                            pendingFocus = "artistSong"
                                            selectedArtistFilter = singer.name
                                            selectedLetter = "全部"
                                            selectedLang = "全部"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    "charts" -> {
                        val curChart = activeChart
                        if (curChart == null && !rankings) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text("歌手点歌", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                OutlinedTextField(value = artistQuery, onValueChange = { artistQuery = it },
                                    modifier = Modifier.weight(1f), singleLine = true,
                                    placeholder = { Text("查找歌手或拼音首字母", color = AppleTvColors.TextSecondary) },
                                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White, focusedBorderColor = Color.White,
                                        unfocusedBorderColor = AppleTvColors.GlassBorder))
                                AppleTvFocusButton("按歌名搜", { activeTab = "online" }, padding = PaddingValues(16.dp, 9.dp))
                            }
                            Spacer(Modifier.height(16.dp))
                            if (artists.isEmpty()) {
                                Text(when {
                                    onlineArtists == null -> "正在读取 i歌霸歌手…"
                                    artistQuery.isNotBlank() -> "未找到歌手，请换个关键词"
                                    else -> "未读取到在线歌手，请更新 NAS 服务或按歌名搜索"
                                }, color = AppleTvColors.TextSecondary, fontSize = 18.sp)
                            } else {
                                LazyVerticalGrid(columns = GridCells.Fixed(4), state = onlineGrid,
                                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                    contentPadding = PaddingValues(8.dp), modifier = Modifier.fillMaxSize()) {
                                    gridItemsIndexed(artists, key = { _, it -> it.number }) { idx, artist ->
                                        AppleSingerAvatarCard(singer = artist,
                                            modifier = target("chart:${artist.number}:0").focusProperties {
                                                if (idx % 4 == 0) left = tabFocus.getValue("charts")
                                            },
                                            onClick = {
                                                onlineQuery = artist.name
                                                onlineResults = emptyList()
                                                searchRequest = onlineSource to artist.name
                                                activeTab = "online"
                                            })
                                    }
                                }
                            }
                        } else if (curChart == null) {
                            if (playlists.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        "将 igeba_catalog.db 放入 NAS data/catalog/ 目录即可解锁 70 个 KTV 榜单 · 按返回键回首页",
                                        color = AppleTvColors.TextSecondary,
                                        fontSize = 20.sp
                                    )
                                }
                            } else {
                                LazyVerticalGrid(
                                    state = chartGrid,
                                    columns = GridCells.Fixed(2),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(bottom = 32.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    gridItemsIndexed(ranked, key = { _, pl -> "${pl.number}_${pl.packageType}" }) { index, pl ->
                                        if (index == 0 && pendingFocus == null && !enteredBoard) {
                                            LaunchedEffect(Unit) {
                                                enteredBoard = true
                                                pendingFocus = "chart:${pl.number}:${pl.packageType}"
                                            }
                                        }
                                        AppleChartCard(
                                            playlist = pl,
                                            modifier = target("chart:${pl.number}:${pl.packageType}")
                                                .onPreviewKeyEvent { event ->
                                                    // Top row of the second screen: ↑ goes straight back to the first screen.
                                                    if (rankings && index < 2 && event.key == Key.DirectionUp) {
                                                        if (event.type == KeyEventType.KeyDown) onHome()
                                                        true
                                                    } else false
                                                },
                                            onClick = {
                                                pendingFocus = "chartSong"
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
                                    text = if (rankings) "← 返回榜单" else "← 返回歌手",
                                    modifier = Modifier.focusRequester(chartBack).focusProperties { if (!rankings) left = tabFocus.getValue("charts") },
                                    fontSize = 15.sp,
                                    padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
                                    onClick = { leaveChart() }
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            if (loadingChart || chartSongs.isEmpty()) {
                                LaunchedEffect(curChart) { chartBack.requestFocus() }
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(if (loadingChart) "正在加载曲目…" else "暂无曲目，请返回重试", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
                                }
                            } else {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(bottom = 32.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsIndexed(chartSongs, key = { i, s -> "${s.number}:$i" }) { idx, cs ->
                                        val primary = (if (idx == 0) target("chartSong") else Modifier)
                                            .focusProperties { left = if (rankings) chartBack else tabFocus.getValue("charts") }
                                        var rowFocused by remember { mutableStateOf(false) }
                                        AppleGlassCard(modifier = Modifier.onFocusChanged { rowFocused = it.hasFocus }.focusGroup(),
                                            cornerRadius = 18.dp,
                                            fillColor = if (rowFocused) Color(0x55EA3864) else AppleTvColors.GlassFill) {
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
                                                        Text(cs.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(
                                                            listOf(cs.artist, cs.language).filter { it.isNotBlank() }.joinToString(" · "),
                                                            color = AppleTvColors.TextSecondary,
                                                            fontSize = 14.sp
                                                        )
                                                    }
                                                }
                                                val local = cs.localSongId.isNotBlank() && cs.localMediaType != "audio"
                                                val status = orderLabels[cs.localSongId]
                                                // Keep the primary action in one column, even when a row has no alternate.
                                                AppleTvFocusButton(
                                                    modifier = primary.width(124.dp),
                                                    text = when {
                                                        status != null -> status
                                                        !local -> "下载并点唱"
                                                        cs.localMediaType == "video" -> "本地 MV"
                                                        cs.localMediaType == "audio" -> "本地音频"
                                                        else -> "本地点唱"
                                                    },
                                                    accent = status == null, fontSize = 15.sp,
                                                    padding = PaddingValues(10.dp, 9.dp),
                                                    onClick = {
                                                        if (status != null) Unit else if (local) onPickSongId(cs.localSongId, cs.title)
                                                        else onDownloadChartSong(cs)
                                                    }
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                if (cs.localMediaType == "audio") {
                                                    AppleTvFocusButton("本地音频", { if (status == null) onPickSongId(cs.localSongId,cs.title) },
                                                        fontSize = 14.sp, padding = PaddingValues(8.dp,9.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "online" -> {
                        fun clearSearch() {
                            onlineResults = emptyList()
                            searched = false
                            searchRequest = null
                        }
                        fun submit(term: String) {
                            if (term.isBlank()) return
                            onlineQuery = term
                            onlineResults = emptyList()
                            searchRequest = onlineSource to term
                        }
                        CloudStage(
                            orderLabel = { orderLabels[it] },
                            global = global, query = onlineQuery, results = onlineResults,
                            searching = searchingOnline, searched = searched, charts = featured,
                            index = pick, songs = suggestions, loading = loadingSuggestions,
                            singers = singers, tasks = tasks, playing = curSong != null,
                            onText = { onlineQuery = it; clearSearch() },

                            onSearch = ::submit, onChart = { pick = it },
                            onSong = { song ->
                                if (song.localSongId.isNotBlank() && song.localMediaType != "audio") onPickSongId(song.localSongId, song.title)
                                else onDownloadChartSong(song)
                            },
                            onDownload = { if (it.localSongId.isNotBlank()) onPickSongId(it.localSongId, it.title) else onDownloadOnline(it) }
                        )
                    }

                    "queue" -> {
                        var history by remember { mutableStateOf(false) }
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppleTvFocusButton("未唱 · ${roomState.queue.size}", { history = false }, accent = !history)
                            AppleTvFocusButton("已唱 · ${roomState.history.size}", { history = true }, accent = history)
                            Text(if (history) "最近演唱 · 最多 30 首" else "准备中 · $activeTaskCount 首",
                                color = AppleTvColors.TextSecondary, fontSize = 16.sp)
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        if (history) {
                            if (roomState.history.isEmpty()) {
                                Text("还没有已唱歌曲", color = AppleTvColors.TextSecondary, fontSize = 20.sp)
                            } else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
                                items(roomState.history, key = { it.queueId }) { entry ->
                                    val song = entry.song
                                    AppleKtvSongRowCard(
                                        status = orderLabels[song.id], song = song,
                                        coverUrl = if (song.hasCover) "$serverUrl/api/covers/${song.id}" else null,
                                        onClick = { if (song.id !in orderLabels) onPickSong(song) }
                                    )
                                }
                            }
                        } else TvQueueList(
                            serverUrl = serverUrl,
                            current = roomState.current,
                            tasks = tasks,
                            onCancel = onCancelTask,
                            onRetry = onRetryTask,
                            onPriority = onPriorityTask,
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
    status: String?,
    song: Song,
    coverUrl: String?,
    modifier: Modifier = Modifier,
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
        modifier = modifier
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
                                text = if (song.dualTrackMv) "双音轨" else "伴奏就绪",
                                color = if (focused) Color.White else Color(0xFF63E688),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (focused || status != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (status == null) AppleTvColors.AppleRed else Color(0xFF51515D))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(status ?: "点歌", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun coverBrush(name: String): Brush {
    val hue = (name.hashCode() and 0x7fffffff) % 360
    return Brush.linearGradient(listOf(Color.hsv(hue.toFloat(), .66f, .88f),
        Color.hsv(((hue + 50) % 360).toFloat(), .78f, .52f)))
}

@Composable
private fun AppleSingerAvatarCard(
    singer: SingerItem,
    modifier: Modifier = Modifier,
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
        modifier = modifier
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
            Box(Modifier.fillMaxSize().background(coverBrush(singer.name)), contentAlignment = Alignment.Center) {
                Text(singer.name.take(1), color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Bold)
                if (singer.avatarUrl.isNotBlank()) AsyncImage(
                    model = singer.avatarUrl, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
    modifier: Modifier = Modifier,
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
        modifier = modifier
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
            Box(Modifier.size(92.dp).clip(RoundedCornerShape(16.dp))
                .background(coverBrush(playlist.name)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(playlist.name.take(2), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Text("K T V", color = Color.White.copy(.82f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (playlist.picture.isNotBlank()) AsyncImage(
                    model = playlist.picture, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
internal fun TvQueueList(
    serverUrl: String,
    current: QueueItem?,
    tasks: List<TaskItem>,
    onPriority: (String, Boolean) -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    queue: List<QueueItem>,
    onTop: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val orders = tasks.filter { it.autoQueue || it.type == "separate" }
    val active = orders.filter { it.status == "running" || it.status == "queued" }
    val failed = orders.distinctBy { it.type to it.title }.filter { it.status == "failed" && it.updatedAt > System.currentTimeMillis() - 30 * 60_000L }.take(3)
    if (queue.isEmpty() && active.isEmpty() && failed.isEmpty()) {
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
        items(active.sortedBy { it.status == "queued" }, key = { "task-" + it.id }) { task ->
            val queued = task.status == "queued"
            val converting = task.type == "separate" || listOf("分离", "编码", "合成", "转码", "模型", "封装").any { it in task.message }
            val stage = when {
                queued -> "排队中"
                task.progress == 99 && task.message == "正在入库" -> "入库中"
                converting -> "转换中"
                else -> "下载中"
            }
            val tint = if (converting) AppleTvColors.Champagne else Color(0xFF80CCFF)
            AppleGlassCard(cornerRadius = 18.dp) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stage, color = tint, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(task.title, color = Color.White, fontSize = 19.sp, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(task.message, color = AppleTvColors.TextSecondary, fontSize = 14.sp, maxLines = 1)
                        if (!queued) {
                            Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .15f))) {
                                Box(Modifier.fillMaxWidth(task.progress.coerceIn(0, 100) / 100f).height(4.dp).background(tint))
                            }
                        }
                    }
                    if (!queued) Text("${task.progress}%", color = tint, fontSize = 16.sp)
                    if (task.autoQueue) {
                        AppleTvFocusButton(if (task.priority) "取消优先" else "优先唱",
                            { onPriority(task.id, !task.priority) }, accent = task.priority, padding = PaddingValues(16.dp, 9.dp))
                    }
                    AppleTvFocusButton("取消", { onCancel(task.id) }, padding = PaddingValues(18.dp, 9.dp))
                }
            }
        }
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
                                text = "优先唱",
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
        items(failed, key = { "failed-" + it.id }) { task ->
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("处理失败 · ${task.title}    ${task.message}", color = Color(0xFFFFA3AE),
                    fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 2)
                AppleTvFocusButton("重试", { onRetry(task.id) })
            }
        }
    }
}
