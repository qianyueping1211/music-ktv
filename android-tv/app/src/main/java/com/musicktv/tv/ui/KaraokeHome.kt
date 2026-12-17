package com.musicktv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

@Composable
internal fun RoomMark() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Image(
            painter = androidx.compose.ui.res.painterResource(com.musicktv.tv.R.mipmap.ic_music_ktv),
            contentDescription = null,
            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
        )
        Text("Music KTV", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StageArt() {
    Canvas(Modifier.fillMaxSize()) {
        val h = size.height
        val mic = Offset(size.width * .76f, h * .41f)
        drawCircle(Brush.radialGradient(listOf(Color(0x96FFA779), Color.Transparent), mic, h), h, mic)
        repeat(4) { i ->
            drawCircle(Color.White.copy(alpha = .14f), h * (.37f + i * .12f), mic, style = Stroke(1.dp.toPx()))
        }
        repeat(68) { i ->
            val x = size.width * (.40f + i * .009f)
            val y = h * (.71f + .08f * sin(i * .14f))
            val len = h * (.073f + .049f * sin(i * .48f) + .02f * sin(i * 1.75f))
            drawLine(Color(0x55FFFFFF), Offset(x, y - len), Offset(x, y + len), h * .011f, StrokeCap.Round)
        }
        rotate(34f, mic) {
            val r = h * .222f
            val handle = Path().apply {
                moveTo(mic.x - r*.61f, mic.y + r*.60f)
                lineTo(mic.x + r*.61f, mic.y + r*.60f)
                lineTo(mic.x + r*.26f, mic.y + r*3.4f)
                lineTo(mic.x - r*.26f, mic.y + r*3.4f)
                close()
            }
            drawPath(handle, Brush.horizontalGradient(listOf(Color(0xFF42134B), Color(0xFFFFB8C4),
                Color(0xFF9C3971), Color(0xFF331343)), mic.x - r*.55f, mic.x + r*.45f))
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFF5A7C8), Color(0xFF471444)),
                mic - Offset(r*.32f,r*.56f), r*1.6f), r, mic)
            for (i in -10..10) for (j in -10..10) {
                if (i*i+j*j < 102) drawCircle(Color(0x880E082A), r*.032f, mic + Offset(i*r*.093f, j*r*.093f))
            }
            drawLine(Color(0xFF6E2654), mic - Offset(r,0f), mic + Offset(r,0f), r*.16f, StrokeCap.Round)
            drawLine(Color(0xFFFFDFE8), mic - Offset(r,r*.04f), mic + Offset(r,-r*.04f), r*.055f)
        }
    }
}

@Composable
private fun Tile(modifier: Modifier, colors: List<Color>, click: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.025f else 1f, tween(150), label = "tile")
    val shape = RoundedCornerShape(22.dp)
    Box(modifier.scale(scale).clip(shape).background(Brush.linearGradient(colors))
        .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Color(0x28FFFFFF), shape)
        .clickable(source, indication = null, onClick = click), content = content)
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun KaraokeHome(
    currentTitle: String?, previewTitle: String?, preparing: Boolean, queueCount: Int, onPlayer: () -> Unit,
    serverUrl: String, connected: Boolean, isListening: Boolean, voiceBanner: String?,
    searchText: String, onText: (String) -> Unit, videoCount: Int, audioCount: Int,
    singers: Int, charts: Int, onOpen: (String) -> Unit,
    onVoiceClick: () -> Unit, onChangeServer: () -> Unit
) {
    val first = remember { FocusRequester() }
    val firstCategory = remember { FocusRequester() }
    val input = androidx.compose.ui.platform.LocalInputModeManager.current
    val searchFocus = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val editing by interaction.collectIsFocusedAsState()
    val submit = { if (searchText.isBlank()) searchFocus.requestFocus() else onOpen("search") }
    val qr = remember(serverUrl) { generateQrBitmap("$serverUrl/m/", 432) }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var initialFocus by remember { mutableStateOf(true) }
    LaunchedEffect(windowFocused) {
        if (!windowFocused || !initialFocus) return@LaunchedEffect
        input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
        androidx.compose.runtime.withFrameNanos { }
        first.requestFocus()
        initialFocus = false
    }
    Box(Modifier.fillMaxSize().focusProperties { enter = { first } }.focusGroup()) {
        AppleAmbientBackground(null)
        Column(Modifier.fillMaxSize().padding(horizontal = 38.dp, vertical = 23.dp),
            verticalArrangement = Arrangement.spacedBy(17.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RoomMark()
                BasicTextField(
                    value = searchText, onValueChange = onText, singleLine = true,
                    interactionSource = interaction, textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp).focusRequester(searchFocus)
                        .background(Color.White.copy(.10f), RoundedCornerShape(24.dp))
                        .border(2.dp, if (editing) Color.White else Color.Transparent, RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    decorationBox = { field ->
                        Box {
                            if (searchText.isEmpty()) Text("搜歌名、歌手或拼音", color = Color(0xFFCDCBD6), fontSize = 16.sp, maxLines = 1)
                            field()
                        }
                    }
                )
                AppleTvFocusButton("搜索", { submit() }, accent = true, modifier = Modifier.padding(end = 12.dp),
                    padding = PaddingValues(16.dp, 8.dp))
                AppleTvFocusButton("已点歌单 · $queueCount", { onOpen("queue") },
                    modifier = Modifier.padding(end = 12.dp), padding = PaddingValues(15.dp, 8.dp))
                Text(if (connected) "已连接" else "连接中", color = if (connected) Color(0xFF80F3C6) else Color.White,
                    fontSize = 14.sp, modifier = Modifier.padding(end = 14.dp))
                AppleTvFocusButton("连接设置", onChangeServer, padding = PaddingValues(12.dp, 8.dp))
                Spacer(Modifier.width(8.dp))
                UpdateButton(serverUrl)
            }
            Row(Modifier.weight(1.65f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Tile(Modifier.weight(2.55f).fillMaxHeight().focusRequester(first).focusProperties { down = firstCategory; up = searchFocus },
                    listOf(Color(0xFF871455), Color(0xFFEA385F), Color(0xFF5328A4)), onPlayer) {
                    StageArt()
                    Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(.68f).padding(start = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("K A R A O K E", color = Color(0xFFFFD3DF), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("KTV 播放", color = Color.White, fontWeight = FontWeight.Black, fontSize = 43.sp)
                        Text(when {
                            currentTitle != null -> "回到舞台  ·  $currentTitle"
                            preparing -> "正在准备曲目…"
                            previewTitle != null -> "确认开唱  ·  $previewTitle"
                            else -> "去榜单选一首歌  ›"
                        }, color = Color.White, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                AppleGlassCard(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                        if (qr != null) Image(qr, "手机扫码点歌", Modifier.weight(1f).aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp)).background(Color.White).padding(7.dp))
                        Text("手机扫码点歌", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text("连接同一 Wi-Fi", color = AppleTvColors.TextSecondary, fontSize = 13.sp)
                    }
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val titles = listOf("本地曲库", "在线 MV", "本地音频", "歌手点歌", "语音点歌")
                val subtitles = listOf("$videoCount 首 MV", "按歌手选歌", "$audioCount 首歌曲", "$singers 位歌手", "说出想唱的歌")
                val tones = listOf(0xFF9058E4,0xFFF6734A,0xFF308BD8,0xFFE63770,0xFF149C93)
                titles.forEachIndexed { index, title ->
                    val tone = Color(tones[index])
                    Tile(Modifier.weight(1f).fillMaxHeight()
                        .then(if (index == 0) Modifier.focusRequester(firstCategory) else Modifier)
                        .focusProperties { up = first }.onPreviewKeyEvent {
                        if (it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) {
                            onOpen("rankings")
                            true
                        } else false
                    }, listOf(tone.copy(alpha = .58f), Color(0xFF171622)), {
                        when (index) {
                            0 -> onOpen("library")
                            1 -> onOpen("charts")
                            2 -> onOpen("audio")
                            3 -> onOpen("singers")
                            else -> onVoiceClick()
                        }
                    }) {
                        Canvas(Modifier.align(Alignment.TopEnd).padding(14.dp).size(42.dp)) {
                            val u = size.width / 10
                            val ink = Color.White.copy(.75f)
                            when (index) {
                                3 -> {
                                    drawCircle(ink, 2.25f*u, Offset(5*u,3*u))
                                    drawArc(ink, 180f, 180f, true, Offset(u,6*u), Size(8*u,7*u))
                                }
                                0 -> {
                                    drawRoundRect(ink, Offset(u,2*u), Size(8*u,6*u), androidx.compose.ui.geometry.CornerRadius(u), style = Stroke(.8f*u))
                                    drawPath(Path().apply { moveTo(4*u,3.4f*u); lineTo(6.8f*u,5*u); lineTo(4*u,6.6f*u); close() }, ink)
                                }
                                2 -> {
                                    drawCircle(ink,4*u,style = Stroke(1.3f*u))
                                    drawCircle(ink,1.2f*u)
                                }
                                else -> listOf(3,6,8,5,2).forEachIndexed { i, v ->
                                    val x = (i*2+1)*u
                                    drawLine(ink, Offset(x, if (index == 1) 9*u else (5+v*.5f)*u),
                                        Offset(x, if (index == 1) (9-v)*u else (5-v*.5f)*u), 1.3f*u, StrokeCap.Round)
                                }
                            }
                        }
                        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text(subtitles[index], color = Color(0xCCFFFFFF), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                AppleTvFocusButton("↓   第二屏   ·   i歌霸精选榜单   $charts", { onOpen("rankings") },
                    fontSize = 14.sp, padding = PaddingValues(20.dp, 6.dp))
            }
        }
        VoiceBannerOverlay(voiceBanner, isListening)
    }
}
