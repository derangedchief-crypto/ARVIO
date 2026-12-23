package com.arflix.tv.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.arflix.tv.R
import com.arflix.tv.branding.AppBrand

val HubRed = Color(0xFFE20C19)
val HubPanel = Color(0xFF171921)
val HubSurface = Color(0xFF0B0C11)

@Composable
fun HubHeaderArt() {
    if (AppBrand.id.isNotBlank()) return
    Box(Modifier.fillMaxWidth().height(190.dp)) {
        Image(painterResource(R.drawable.hub_header), null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, alpha = .42f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color.Transparent, com.arflix.tv.ui.theme.appBackgroundDark())
        )))
    }
}

@Composable
fun HubNoticeLogo() {
    HubLogo(Modifier.size(175.dp, 40.dp))
}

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
fun HubBackdrop(sunset: Boolean = false, activation: Boolean = false) {
    if (AppBrand.id.isNotBlank()) return
    Box(Modifier.fillMaxSize().background(HubSurface)) {
        val frame = if (activation) Modifier.fillMaxWidth().fillMaxHeight(.42f) else Modifier.fillMaxSize()
        Image(painterResource(if (sunset) R.drawable.hub_sunset else R.drawable.hub_dunes),
            null, frame, contentScale = ContentScale.Crop)
        val shade = if (activation) Brush.verticalGradient(
            0f to HubSurface.copy(alpha = .15f), .46f to HubSurface.copy(alpha = .15f), 1f to HubSurface
        ) else Brush.verticalGradient(
            0f to HubSurface.copy(alpha = .74f),
            .45f to HubSurface.copy(alpha = .78f),
            1f to HubSurface.copy(alpha = .98f)
        )
        Box(frame.background(shade))
    }
}
