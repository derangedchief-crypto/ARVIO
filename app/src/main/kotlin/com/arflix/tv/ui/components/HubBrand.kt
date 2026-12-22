package com.arflix.tv.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.arflix.tv.R
import com.arflix.tv.branding.AppBrand

val HubRed = Color(0xFFE20C19)

@Composable
fun HubLogo(modifier: Modifier = Modifier, stacked: Boolean = false) {
    val image = when {
        AppBrand.id.isNotBlank() -> R.drawable.arvio_loading_logo
        stacked -> R.drawable.hub_start
        else -> R.drawable.hub_wordmark
    }
    Image(painterResource(image), AppBrand.name, modifier, contentScale = ContentScale.Fit)
}

@Composable
fun HubWaves() {
    if (AppBrand.id.isBlank()) {
        Image(painterResource(R.drawable.hub_waves), null, Modifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds, alpha = 0.53f)
    }
}
