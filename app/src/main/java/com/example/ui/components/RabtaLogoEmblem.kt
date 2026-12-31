package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.RabtaGold

/**
 * Official Rabta final logo, shown whole and uncut: the full square logo
 * (crescent, Rabta, SMS • CALL, رابطہ) fits inside its box with nothing
 * cropped by a circle or padding.
 */
@Composable
fun RabtaLogoEmblem(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val corner = (size.value * 0.22f).dp
    Box(
        modifier = modifier
            .size(size)
            .background(Color.White, RoundedCornerShape(corner))
            .border(
                width = 1.dp,
                color = RabtaGold.copy(alpha = 0.55f),
                shape = RoundedCornerShape(corner)
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.rabta_brand_icon),
            contentDescription = "Rabta Official Logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding((size.value * 0.04f).dp)
        )
    }
}
