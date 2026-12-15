package com.musicktv.tv.ui

import android.os.Build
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

object AppleTvColors {
    val DeepObsidian = Color(0xFF07070B)
    val GlassFill = Color(0x991C1C24)
    val GlassBorder = Color(0x2EFFFFFF)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0x99EBEBF5)
    val AppleRed = Color(0xFFFA2D48)
    val AppleBlue = Color(0xFF0A84FF)
    val AppleGreen = Color(0xFF30D158)
}

@Composable
fun AppleAmbientBackground(coverUrl: String?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleTvColors.DeepObsidian)
    ) {
        if (!coverUrl.isNullOrBlank()) {
            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(64.dp)
            } else {
                Modifier
            }
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.25f)
                    .then(blurMod)
                    .alpha(0.42f)
            )
        }
        // Layered Apple Music Sing radial cinema scrims
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0x45FA2D48), Color.Transparent),
                        center = Offset(220f, 120f),
                        radius = 900f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0x3D0A84FF), Color.Transparent),
                        center = Offset(1680f, 920f),
                        radius = 980f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xAA07070B),
                            Color(0x880B0B12),
                            Color(0xCC07070B)
                        )
                    )
                )
        )
    }
}

@Composable
fun AppleGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    fillColor: Color = AppleTvColors.GlassFill,
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = fillColor,
        border = BorderStroke(1.dp, AppleTvColors.GlassBorder),
        shadowElevation = 18.dp
    ) {
        Box(content = content)
    }
}

@Composable
fun AppleTvFocusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    padding: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "tvFocusScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            focused -> Color.White
            accent -> AppleTvColors.AppleRed
            else -> Color(0x33FFFFFF)
        },
        label = "tvFocusBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (focused) Color(0xFF0A0A0E) else Color.White,
        label = "tvFocusText"
    )

    Surface(
        modifier = modifier
            .scale(scale)
            .focusable(interactionSource = interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = if (focused) BorderStroke(2.dp, Color.White) else BorderStroke(1.dp, AppleTvColors.GlassBorder),
        shadowElevation = if (focused) 20.dp else 4.dp
    ) {
        Box(
            modifier = Modifier.padding(padding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = textColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun ApplePillBadge(
    text: String,
    color: Color = Color(0x28FFFFFF),
    textColor: Color = AppleTvColors.TextPrimary
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color,
        border = BorderStroke(0.8.dp, AppleTvColors.GlassBorder)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}
