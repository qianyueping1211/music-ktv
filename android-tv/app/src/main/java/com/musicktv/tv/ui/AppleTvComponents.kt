package com.musicktv.tv.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/**
 * Unified Apple TV (tvOS 18) x KTV Stage design tokens.
 * Built for 10-foot living-room readability on Skyworth Android TV.
 */
object AppleTvColors {
    val DeepObsidian = Color(0xFF06060A)
    val SidebarGlass = Color(0xCC101018)
    val GlassFill = Color(0xA6181822)
    val GlassElevated = Color(0xCC222230)
    val GlassBorder = Color(0x28FFFFFF)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xA6EBEBF5)
    val TextMuted = Color(0x66EBEBF5)
    val AppleRed = Color(0xFFFA2D48)
    val AppleBlue = Color(0xFF0A84FF)
    val AppleGreen = Color(0xFF30D158)
    val Champagne = Color(0xFFFFD68A)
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
                Modifier.blur(72.dp)
            } else {
                Modifier
            }
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.3f)
                    .then(blurMod)
                    .alpha(0.32f)
            )
        }
        // Subtle KTV stage spotlight wash (Apple TV cinema ambient gradients)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0x3DFA2D48), Color.Transparent),
                        center = Offset(320f, 100f),
                        radius = 1050f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0x383A2A9A), Color.Transparent),
                        center = Offset(1640f, 900f),
                        radius = 1100f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xBB06060A),
                            Color(0x88080810),
                            Color(0xD806060A)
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
        shadowElevation = 16.dp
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
    fontSize: TextUnit = 16.sp,
    padding: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "tvFocusScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            focused -> Color.White
            accent -> AppleTvColors.AppleRed
            else -> Color(0x2BFFFFFF)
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
                fontSize = fontSize,
                maxLines = 1,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Authentic tvOS Sidebar Navigation Item.
 */
@Composable
fun AppleTvSidebarItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    badge: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "sidebarScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            focused -> Color.White
            selected -> Color(0x33FA2D48)
            else -> Color.Transparent
        },
        label = "sidebarBg"
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            focused -> Color(0xFF0A0A0E)
            selected -> Color.White
            else -> AppleTvColors.TextSecondary
        },
        label = "sidebarFg"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = if (selected && !focused) BorderStroke(1.dp, Color(0x55FA2D48)) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                androidx.compose.material3.Icon(icon, contentDescription = null, tint = fgColor, modifier = Modifier.size(20.dp))
                Text(
                    text = label, maxLines = 1,
                    color = fgColor,
                    fontSize = 16.sp,
                    fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium
                )
            }
            if (!badge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (focused) AppleTvColors.AppleRed else Color(0x38FFFFFF)
                ) {
                    Text(
                        text = badge,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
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
