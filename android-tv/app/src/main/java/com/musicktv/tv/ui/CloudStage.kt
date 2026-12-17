package com.musicktv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.musicktv.tv.model.*

private val palette = listOf(
    Color(0xFFE73A60) to Color(0xFF671047), Color(0xFF9161EF) to Color(0xFF382273),
    Color(0xFFDE8143) to Color(0xFF783339), Color(0xFF168EBC) to Color(0xFF1E326C)
)

@Composable
private fun Choice(modifier: Modifier, selected: Boolean = false, onClick: () -> Unit,
                   content: @Composable BoxScope.(Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.025f else 1f, label = "focus")
    val shape = RoundedCornerShape(15.dp)
    Box(modifier.scale(scale).clip(shape)
        .background(if (focused) Color.White else Color(0x16FFFFFF))
        .border(if (focused || selected) 2.dp else 0.dp,
            if (focused || selected) Color.White else Color.Transparent, shape)
        .clickable(source, indication = null, onClick = onClick)) { content(focused) }
}

@Composable
internal fun CloudStage(
    orderLabel: (String) -> String?,
    global: Boolean, query: String, results: List<OnlineResult>, searching: Boolean, searched: Boolean,
    charts: List<CatalogPlaylist>, index: Int, songs: List<CatalogPlaylistSong>, loading: Boolean,
    singers: List<SingerItem>, tasks: List<TaskItem>, playing: Boolean,
    onText: (String) -> Unit, onSearch: (String) -> Unit,
    onChart: (Int) -> Unit, onSong: (CatalogPlaylistSong) -> Unit, onDownload: (OnlineResult) -> Unit
) {
    val focus = LocalFocusManager.current
    val pending = tasks.filter { it.status == "running" || it.status == "queued" }.map { it.title }.toSet()
    val grid = rememberLazyGridState()
    LaunchedEffect(index, searched, results) { grid.scrollToItem(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("点歌台", modifier = Modifier.weight(1f), color = Color.White,
            fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("优先匹配本地 MV", color = AppleTvColors.TextSecondary, fontSize = 14.sp)
        }
        if (!global) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(value = query, onValueChange = onText, modifier = Modifier.weight(1f),
                singleLine = true, shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Color.White) },
                placeholder = { Text("搜歌名、歌手或拼音首字母",
                    color = AppleTvColors.TextSecondary, maxLines = 1) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    onSearch.invoke(query)
                    focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                }),
                colors = TextFieldDefaults.colors(focusedContainerColor = Color(0x443F526C),
                    unfocusedContainerColor = Color(0x1FFFFFFF), focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White, focusedIndicatorColor = Color.White,
                    unfocusedIndicatorColor = Color.Transparent, cursorColor = Color.White))
            if (query.isNotEmpty()) AppleTvFocusButton("清空", { onText("") }, padding = PaddingValues(12.dp,10.dp))
            AppleTvFocusButton("搜索", { onSearch(query) }, accent = true, padding = PaddingValues(21.dp,12.dp))
        }
        if (!global && !searched && !searching && charts.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                charts.forEachIndexed { i, chart ->
                    val (a,b) = palette[i % palette.size]
                    val name = chart.name.substringBefore("（").substringBefore("(").removeSuffix("榜")
                    Choice(Modifier.weight(1f).height(if (playing) 55.dp else 82.dp), i == index, { onChart(i) }) { focused ->
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(Brush.linearGradient(listOf(a,b)))
                            val disc = Offset(size.width*.9f, size.height*.25f)
                            for (n in 1..12) drawCircle(Color.White.copy(.17f), n*size.width*.042f, disc, style = Stroke(1.dp.toPx()))
                            drawCircle(Color.White.copy(.4f),size.width*.09f,disc)
                            if (focused) drawRect(Color.White.copy(.22f))
                        }
                        Text(name, Modifier.align(Alignment.BottomStart).padding(12.dp), color = Color.White,
                            fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (i == index) Icon(Icons.Default.Check, "当前榜单", Modifier.align(Alignment.TopEnd)
                            .padding(7.dp).size(17.dp), tint = Color.White)
                    }
                }
            }
        }
        val hint = when {
            searching -> "正在搜索…"
            searched && results.isEmpty() -> "没有匹配的歌曲，换个关键词试试"
            searched -> "搜索结果  ·  ${results.size} 首"
            loading -> "正在读取榜单…"
            songs.isEmpty() -> "按歌手搜索"
            else -> charts.getOrNull(index)?.name?.substringBefore("（") ?: "精选歌曲"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(hint, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!searching && (results.isNotEmpty() || songs.isNotEmpty()))
                Text("确认点歌  ·  已点歌单查看进度",
                    color = AppleTvColors.TextSecondary, fontSize = 13.sp)
        }
        LazyVerticalGrid(columns = GridCells.Fixed(2), state = grid, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(5.dp), horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                searching -> Unit
                searched -> itemsIndexed(results) { i, item ->
                    val origin = when {
                    item.localMediaType == "audio" -> "本地音频"
                    item.dualTrackMv -> "本地 MV · 双音轨"
                    item.localSongId.isNotBlank() -> "本地 MV"
                    item.source == "bilibili" -> "B站"
                    item.source == "youtube" -> "YouTube"
                    else -> "i歌霸 MV"
                }
                CloudSong(i, item.title, listOf(item.uploader, origin).filter { it.isNotBlank() }.joinToString(" · "), item.thumbnail, item.localSongId.isBlank() && item.title in pending, false, orderLabel(item.localSongId)) { onDownload(item) }
                }
                loading -> Unit
                songs.isNotEmpty() -> itemsIndexed(songs) { i, song ->
                    CloudSong(i, song.title, song.artist, null, song.localMediaType != "video" && song.title in pending, song.localMediaType == "video", orderLabel(song.localSongId)) { onSong(song) }
                }
                else -> itemsIndexed(singers.take(12)) { i, singer ->
                    CloudSong(i, singer.name, "搜索歌曲", singer.avatarUrl, false, false, null) { onSearch(singer.name) }
                }
            }
        }
    }
}

@Composable
private fun CloudSong(i: Int, title: String, artist: String, image: String?, pending: Boolean, local: Boolean, status: String?, choose: () -> Unit) {
    Choice(Modifier.fillMaxWidth().height(73.dp), onClick = { if (!pending && status == null) choose() }) { focused ->
        val ink = if (focused) Color(0xFF101018) else Color.White
        Row(Modifier.fillMaxSize().padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                .background(palette[i % palette.size].second), contentAlignment = Alignment.Center) {
                Text((i+1).toString().padStart(2,'0'), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (!image.isNullOrBlank()) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (local) "$artist  ·  本地" else artist, color = ink.copy(.71f), fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (status != null) Text(status, color = Color.White, fontSize = 14.sp, modifier = Modifier.background(Color(0xFF555560), RoundedCornerShape(12.dp)).padding(9.dp))
            else if (pending) Text("准备中", color = ink, fontSize = 13.sp)
            else Icon(Icons.Default.Add, "点歌", tint = if (focused) AppleTvColors.AppleRed else Color.White)
        }
    }
}
