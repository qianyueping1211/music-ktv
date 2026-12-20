package com.musicktv.tv.ui

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.musicktv.tv.model.LrcLine
import com.musicktv.tv.model.Song
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Apple Music Sing (tvOS 18) split-stage layout for MP3 / audio karaoke playback:
 * - Fluid drifting aurora ambient background tinted by album art
 * - Left (~36%): Hero rounded artwork (or animated vinyl disc), song meta, KTV mode badge,
 *   live equalizer bars, glass progress bar, and Up Next pill
 * - Right (~64%): Smooth-scrolling multi-line lyrics with karaoke sweep highlight & intro cue
 */
@Composable
internal fun AppleMusicSingStage(
    song: Song,
    coverUrl: String?,
    lyrics: List<LrcLine>,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    modeLabel: String,
    pitchBadge: String,
    nextSongTitle: String?,
    ending: Boolean
) {
    Box(modifier = Modifier.fillMaxSize()) {
        FluidSingBackground(coverUrl = coverUrl, isPlaying = isPlaying)

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 52.dp, end = 48.dp, top = 36.dp, bottom = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(44.dp)
        ) {
            // Left Stage: Hero Artwork + Meta + Live Visualizer + Progress
            LeftNowPlayingColumn(
                modifier = Modifier
                    .weight(0.37f)
                    .fillMaxHeight(),
                song = song,
                coverUrl = coverUrl,
                positionMs = positionMs,
                durationMs = durationMs,
                isPlaying = isPlaying,
                modeLabel = modeLabel,
                pitchBadge = pitchBadge,
                nextSongTitle = nextSongTitle,
                ending = ending
            )

            // Right Stage: Apple Music Sing Scrolling Lyrics
            RightScrollingLyricsColumn(
                modifier = Modifier
                    .weight(0.63f)
                    .fillMaxHeight(),
                lyrics = lyrics,
                positionMs = positionMs,
                durationMs = durationMs,
                songTitle = song.title,
                songArtist = song.artist.ifBlank { "未知歌手" }
            )
        }
    }
}

@Composable
private fun FluidSingBackground(coverUrl: String?, isPlaying: Boolean) {
    val infinite = rememberInfiniteTransition(label = "singAmbient")
    val phaseA by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbPhaseA"
    )
    val phaseB by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 25000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbPhaseB"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbBreathe"
    )
    val playIntensity by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.55f,
        animationSpec = tween(700),
        label = "bgIntensity"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07070D))
    ) {
        if (!coverUrl.isNullOrBlank()) {
            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(84.dp)
            } else {
                Modifier
            }
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.38f)
                    .then(blurMod)
                    .alpha(0.38f * playIntensity)
            )
        }

        // Slowly drifting fluid aurora light orbs
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val orb1Center = Offset(
                x = w * (0.24f + 0.14f * cos(phaseA)),
                y = h * (0.30f + 0.16f * sin(phaseA))
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFA2D48).copy(alpha = 0.34f * playIntensity),
                        Color(0xFFB5179E).copy(alpha = 0.14f * playIntensity),
                        Color.Transparent
                    ),
                    center = orb1Center,
                    radius = w * 0.56f * breathe
                ),
                radius = w * 0.56f * breathe,
                center = orb1Center
            )

            val orb2Center = Offset(
                x = w * (0.76f + 0.13f * sin(phaseB)),
                y = h * (0.68f + 0.15f * cos(phaseB * 0.8f))
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF4F46E5).copy(alpha = 0.36f * playIntensity),
                        Color(0xFF0A84FF).copy(alpha = 0.15f * playIntensity),
                        Color.Transparent
                    ),
                    center = orb2Center,
                    radius = w * 0.60f
                ),
                radius = w * 0.60f,
                center = orb2Center
            )

            val orb3Center = Offset(
                x = w * (0.52f + 0.16f * cos(phaseB + 1.4f)),
                y = h * (0.20f + 0.12f * sin(phaseA + 0.9f))
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFF9F0A).copy(alpha = 0.16f * playIntensity),
                        Color.Transparent
                    ),
                    center = orb3Center,
                    radius = w * 0.42f * breathe
                ),
                radius = w * 0.42f * breathe,
                center = orb3Center
            )
        }

        // Cinema dark vignette for effortless lyric legibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x6606060A),
                            Color(0x3D080812),
                            Color(0x9906060A)
                        )
                    )
                )
        )
    }
}

@Composable
private fun LeftNowPlayingColumn(
    modifier: Modifier,
    song: Song,
    coverUrl: String?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    modeLabel: String,
    pitchBadge: String,
    nextSongTitle: String?,
    ending: Boolean
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        // Hero Artwork or Animated Vinyl Disc
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart
        ) {
            val artSize = (maxWidth * 0.78f).coerceIn(190.dp, 276.dp)
            Box(
                modifier = Modifier.size(artSize),
                contentAlignment = Alignment.Center
            ) {
                // Soft ambient halo behind artwork
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.12f)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0x4DFA2D48),
                                    Color(0x224F46E5),
                                    Color.Transparent
                                )
                            ),
                            shape = CircleShape
                        )
                )

                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .aspectRatio(1f),
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF14141F),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                    shadowElevation = 28.dp
                ) {
                    if (!coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = song.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AnimatedVinylFallback(
                            title = song.title,
                            isPlaying = isPlaying
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        // Song Title & Artist
        Text(
            text = song.title,
            color = Color.White,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        val subtitle = listOf(song.artist.ifBlank { "未知歌手" }, song.album)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        Text(
            text = subtitle,
            color = AppleTvColors.TextSecondary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(14.dp))

        // Mode Badge + Pitch Badge + Animated Equalizer Bars
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ApplePillBadge(
                text = if (isPlaying) modeLabel else "已暂停",
                color = if (isPlaying) Color(0xDDFA2D48) else Color(0x66FFFFFF)
            )
            if (pitchBadge.isNotBlank()) {
                ApplePillBadge(text = pitchBadge, textColor = AppleTvColors.Champagne)
            }
            Spacer(Modifier.width(4.dp))
            LiveEqualizerBars(isPlaying = isPlaying)
        }

        Spacer(Modifier.height(20.dp))

        // Apple TV Style Progress Bar + Timestamps
        val frac = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x2BFFFFFF))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(frac)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFFFA2D48), Color(0xFFFF8A9B), Color.White)
                        )
                    )
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(
            modifier = Modifier.fillMaxWidth(0.92f),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatSingTime(positionMs),
                color = AppleTvColors.TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = formatSingTime(durationMs),
                color = AppleTvColors.TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(18.dp))

        // Subtle Up Next / Hint Pill
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0x24FFFFFF),
            border = BorderStroke(1.dp, Color(0x1FFFFFFF))
        ) {
            Text(
                text = if (!nextSongTitle.isNullOrBlank()) {
                    "下一首 · $nextSongTitle"
                } else {
                    "确定键控制播放 · 返回键回首页"
                },
                color = if (ending) AppleTvColors.Champagne else AppleTvColors.TextSecondary,
                fontSize = 14.sp,
                fontWeight = if (ending) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun AnimatedVinylFallback(title: String, isPlaying: Boolean) {
    val infinite = rememberInfiniteTransition(label = "vinylSpin")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "vinylAngle"
    )
    val angle = if (isPlaying) spin else 0f
    val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF1F1629), Color(0xFF101322), Color(0xFF0A0A12))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize(0.84f)
                .rotate(angle)
        ) {
            val r = size.minDimension / 2f
            val c = center
            // Vinyl disc body
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF252532), Color(0xFF0E0E15), Color(0xFF1C1C26)),
                    center = c,
                    radius = r
                ),
                radius = r,
                center = c
            )
            // Subtle vinyl grooves
            listOf(0.88f, 0.76f, 0.64f, 0.52f).forEach { factor ->
                drawCircle(
                    color = Color(0x1AFFFFFF),
                    radius = r * factor,
                    center = c,
                    style = Stroke(width = 1.2f)
                )
            }
            // Specular highlight arc
            drawArc(
                color = Color(0x28FFFFFF),
                startAngle = -55f,
                sweepAngle = 50f,
                useCenter = false,
                style = Stroke(width = r * 0.14f, cap = StrokeCap.Round)
            )
            // Crimson center label
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFA2D48), Color(0xFFB01334)),
                    center = c,
                    radius = r * 0.34f
                ),
                radius = r * 0.34f,
                center = c
            )
            // Spindle hole
            drawCircle(
                color = Color(0xFF0C0C12),
                radius = r * 0.06f,
                center = c
            )
        }
        Text(
            text = initial,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun LiveEqualizerBars(isPlaying: Boolean) {
    val infinite = rememberInfiniteTransition(label = "eqBars")
    val barDurations = listOf(460, 620, 510, 700, 560)
    val barMin = listOf(0.22f, 0.30f, 0.18f, 0.28f, 0.20f)
    val barMax = listOf(0.95f, 0.78f, 1.00f, 0.85f, 0.72f)

    Row(
        modifier = Modifier.height(18.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        for (i in barDurations.indices) {
            val anim by infinite.animateFloat(
                initialValue = barMin[i],
                targetValue = barMax[i],
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = barDurations[i], easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "eqBar$i"
            )
            val heightFrac = if (isPlaying) anim else 0.22f
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight(heightFrac)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(AppleTvColors.Champagne, AppleTvColors.AppleRed)
                        )
                    )
            )
        }
    }
}

@Composable
private fun RightScrollingLyricsColumn(
    modifier: Modifier,
    lyrics: List<LrcLine>,
    positionMs: Long,
    durationMs: Long,
    songTitle: String,
    songArtist: String
) {
    if (lyrics.isEmpty()) {
        Column(
            modifier = modifier.padding(start = 12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = songTitle,
                color = Color.White,
                fontSize = 44.sp,
                lineHeight = 54.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = songArtist,
                color = AppleTvColors.Champagne,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(22.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0x22FFFFFF),
                border = BorderStroke(1.dp, Color(0x24FFFFFF))
            ) {
                Text(
                    text = "暂无同步歌词 · 可在手机点歌台在线搜索并一键匹配",
                    color = AppleTvColors.TextSecondary,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                )
            }
        }
        return
    }

    val activeIndex = lyrics.indexOfLast { it.timeMs <= positionMs }
    val firstLineMs = lyrics.firstOrNull()?.timeMs ?: 0L
    val introLeadMs = firstLineMs - positionMs
    val showIntroCue = activeIndex == -1 && introLeadMs in 1L..4000L

    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem(index = activeIndex, scrollOffset = 0)
        } else {
            listState.animateScrollToItem(index = 0, scrollOffset = 0)
        }
    }

    Box(modifier = modifier) {
        // Intro 3-2-1 countdown pill above first lyric
        if (showIntroCue) {
            val secLeft = ((introLeadMs + 999L) / 1000L).toInt().coerceIn(1, 4)
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 68.dp, start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (dot in 1..3) {
                    val lit = dot <= secLeft
                    Box(
                        modifier = Modifier
                            .size(if (lit) 12.dp else 9.dp)
                            .clip(CircleShape)
                            .background(if (lit) AppleTvColors.Champagne else Color(0x38FFFFFF))
                    )
                }
                Text(
                    text = "准备开唱",
                    color = AppleTvColors.Champagne,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Smooth edge-faded Apple Music Sing scrolling lyrics
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            contentPadding = PaddingValues(top = 136.dp, bottom = 260.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            0.14f to Color.Black,
                            0.84f to Color.Black,
                            1.00f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            itemsIndexed(lyrics) { idx, line ->
                val isActive = idx == activeIndex
                val isPast = activeIndex >= 0 && idx < activeIndex
                val distance = if (activeIndex >= 0) (idx - activeIndex) else idx

                val scale by animateFloatAsState(
                    targetValue = if (isActive) 1.03f else 1.0f,
                    animationSpec = spring(stiffness = Spring.StiffnessLow),
                    label = "lyricScale$idx"
                )

                if (isActive) {
                    val lineStart = line.timeMs
                    val lineEnd = lyrics.getOrNull(idx + 1)?.timeMs
                        ?: durationMs.takeIf { it > lineStart + 1000L }
                        ?: (lineStart + 4500L)
                    val span = (lineEnd - lineStart).coerceAtLeast(400L)
                    val progress = ((positionMs - lineStart).toFloat() / span.toFloat()).coerceIn(0.02f, 0.98f)
                    val softEdge = (progress + 0.10f).coerceAtMost(1f)
                    val sweepBrush = Brush.horizontalGradient(
                        0f to Color.White,
                        progress to Color(0xFFFFF4D6),
                        softEdge to Color(0x78FFFFFF),
                        1f to Color(0x78FFFFFF)
                    )
                    Text(
                        text = line.text,
                        style = TextStyle(
                            brush = sweepBrush,
                            fontSize = 38.sp,
                            lineHeight = 48.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                    )
                } else {
                    val textColor = when {
                        isPast -> Color(0x3DFFFFFF)
                        distance == 1 -> Color(0xB3FFFFFF)
                        distance == 2 -> Color(0x6EFFFFFF)
                        else -> Color(0x3BFFFFFF)
                    }
                    val fontSize = when {
                        isPast -> 24.sp
                        distance == 1 -> 28.sp
                        distance == 2 -> 25.sp
                        else -> 23.sp
                    }
                    Text(
                        text = line.text,
                        color = textColor,
                        fontSize = fontSize,
                        lineHeight = (fontSize.value + 10f).sp,
                        fontWeight = if (distance == 1) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

private fun formatSingTime(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(sec / 60L, sec % 60L)
}
