package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.RabtaGold
import com.example.ui.theme.RabtaGoldDark
import com.example.ui.theme.RabtaGoldLight
import com.example.ui.theme.RabtaGreenPrimary
import com.example.ui.theme.RabtaRgbRingColors

/**
 * Displays the official Rabta final logo inside a metallic gold circular border
 * surrounded by a smooth, crisp RGB gradient glow ring with adaptive padding so
 * the full logo remains visible without cropping or distortion.
 */
@Composable
fun RabtaLogoEmblem(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val ringWidth = (size.value * 0.06f).coerceAtLeast(2f).dp
    val goldWidth = (size.value * 0.055f).coerceAtLeast(1.8f).dp
    val innerPad = (size.value * 0.15f).coerceAtLeast(3f).dp

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        // Soft outer RGB ambient glow + crisp RGB gradient ring
        Canvas(modifier = Modifier.fillMaxSize()) {
            val outerStroke = ringWidth.toPx()
            drawCircle(
                brush = Brush.sweepGradient(RabtaRgbRingColors),
                radius = (this.size.minDimension / 2f) - outerStroke,
                style = Stroke(width = outerStroke * 1.4f),
                alpha = 0.28f
            )
            drawCircle(
                brush = Brush.sweepGradient(RabtaRgbRingColors),
                radius = (this.size.minDimension / 2f) - outerStroke,
                style = Stroke(width = outerStroke)
            )
        }

        // Metallic Gold circular border + white backdrop + uncropped logo
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(ringWidth * 1.3f)
                .clip(CircleShape)
                .background(Color.White)
                .border(
                    width = goldWidth,
                    brush = Brush.linearGradient(
                        colors = listOf(RabtaGoldLight, RabtaGold, RabtaGoldDark, RabtaGoldLight)
                    ),
                    shape = CircleShape
                )
                .padding(innerPad),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.rabta_brand_icon),
                contentDescription = "Rabta Official Emblem",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
