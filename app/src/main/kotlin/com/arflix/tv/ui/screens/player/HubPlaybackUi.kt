package com.arflix.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.arflix.tv.R
import com.arflix.tv.ui.components.HubRed
import com.arflix.tv.ui.skin.LocalAccentColorOverride
import kotlinx.coroutines.delay

@Composable
internal fun TitleLoadingOverlay(
    title: String?, artwork: String?, onCancel: () -> Unit,
    detail: String? = null, progress: Float? = null
) {
    val accent = LocalAccentColorOverride.current ?: HubRed
    var showDetail by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(5000); showDetail = true }
    // Intercept taps without taking focus from the screen's Back handler.
    Box(Modifier.fillMaxSize().background(Color(0xFF08090D))
        .pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
        if (!artwork.isNullOrBlank()) {
            AsyncImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .62f)))
        }
        val shape = RoundedCornerShape(22.dp)
        Column(Modifier.padding(16.dp).widthIn(max = 340.dp).fillMaxWidth()
            .background(Color(0xF0121319), shape).border(1.dp, Color.White.copy(.12f), shape)
            .padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(46.dp), color = accent, strokeWidth = 4.dp,
                trackColor = Color.White.copy(.13f))
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.hub_loading_title), color = Color.White, fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (!title.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(title, color = Color(0xFFD0D1D8), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val status = listOfNotNull(detail?.takeIf { it.isNotBlank() },
                progress?.takeIf { it.isFinite() }?.let { "${(100 * it.coerceIn(0f, 1f)).toInt()}%" })
                .joinToString("  ·  ")
            if (showDetail && status.isNotBlank()) Text(status, Modifier.padding(top = 8.dp), color = Color.LightGray,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.Close, stringResource(R.string.cancel), tint = Color.White,
            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(14.dp)
                .size(48.dp).clip(CircleShape).background(Color.Black.copy(.56f)).clickable(onClick = onCancel).padding(12.dp))
    }
}

internal data class PlaybackAction(
    val icon: ImageVector, val label: String, val focus: FocusRequester, val click: () -> Unit
)

@Composable
internal fun HubPlaybackControls(
    title: String, subtitle: String, touch: Boolean, playing: Boolean,
    position: Long, duration: Long, tools: List<PlaybackAction>,
    playFocus: FocusRequester, timelineFocus: FocusRequester,
    onBack: () -> Unit, toggle: () -> Unit, skip: (Long) -> Unit,
    preview: (Long) -> Unit, commit: () -> Unit, cancelPreview: () -> Unit,
    onUp: () -> Unit, headerEnd: @Composable () -> Unit
) {
    val rewind = remember { FocusRequester() }
    val forward = remember { FocusRequester() }
    val transport = listOf(
        PlaybackAction(Icons.Default.Replay10, stringResource(R.string.player_cd_rewind), rewind) { skip(-10000L) },
        PlaybackAction(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            stringResource(if (playing) R.string.player_cd_pause else R.string.play), playFocus, toggle),
        PlaybackAction(Icons.Default.Forward10, stringResource(R.string.player_cd_forward), forward) { skip(10000L) }
    )
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(.8f), .35f to Color.Black.copy(.19f),
        .58f to Color.Black.copy(.19f), 1f to Color.Black.copy(.91f)
    )).safeDrawingPadding()) {
        val compact = maxHeight < 440.dp || maxWidth < 600.dp
        val edge = if (compact) 14.dp else 32.dp
        val labels = !compact && maxWidth >= (tools.size * 142 + 48).dp
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = edge, vertical = edge * .65f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (touch) Icon(Icons.Default.ArrowBack, stringResource(R.string.back), tint = Color.White,
                modifier = Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack).padding(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = if (compact) 18.sp else 26.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, color = Color.White.copy(.83f),
                    fontSize = if (compact) 13.sp else 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            headerEnd()
        }
        Row(Modifier.align(Alignment.Center).offset(y = if (compact) (-10).dp else (-12).dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 30.dp else 54.dp),
            verticalAlignment = Alignment.CenterVertically) {
            transport.forEachIndexed { index, action ->
                PlaybackButton(action, compact, primary = index == 1, transport = true,
                    left = transport.getOrNull(index - 1)?.focus, right = transport.getOrNull(index + 1)?.focus,
                    up = onUp, down = { timelineFocus.requestFocus() })
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = edge)
            .padding(bottom = if (compact) 4.dp else 14.dp)) {
            PlaybackTimeline(position, duration, timelineFocus, skip, preview, commit, cancelPreview,
                up = { playFocus.requestFocus() }, down = { tools.first().focus.requestFocus() })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                tools.forEachIndexed { index, action ->
                    PlaybackButton(action, compact, label = labels,
                        left = tools.getOrNull(index - 1)?.focus, right = tools.getOrNull(index + 1)?.focus,
                        up = { timelineFocus.requestFocus() }, down = {})
                }
            }
        }
    }
}

@Composable
private fun PlaybackButton(
    action: PlaybackAction, compact: Boolean, primary: Boolean = false,
    transport: Boolean = false, label: Boolean = false, left: FocusRequester?, right: FocusRequester?,
    up: () -> Unit, down: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val color = if (focused) Color.Black else Color.White
    val size = when {
        primary -> if (compact) 68.dp else 86.dp
        transport -> if (compact) 54.dp else 66.dp
        else -> 48.dp
    }
    Row(Modifier.height(size).then(if (label) Modifier else Modifier.width(size))
        .focusRequester(action.focus).onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                Key.DirectionLeft -> { left?.requestFocus(); true }
                Key.DirectionRight -> { right?.requestFocus(); true }
                Key.DirectionUp -> { up(); true }
                Key.DirectionDown -> { down(); true }
                else -> false
            }
        }
        .clip(CircleShape)
        .background(when { focused -> Color.White; primary -> Color.Black.copy(.48f); else -> Color.Transparent })
        .clickable(onClick = action.click).padding(horizontal = if (label) 10.dp else 0.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(action.icon, if (label) null else action.label, tint = color,
            modifier = Modifier.size(if (transport) size * .68f else 24.dp))
        if (label) Text(action.label, Modifier.padding(start = 7.dp), color = color, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlaybackTimeline(
    position: Long, duration: Long, focus: FocusRequester, skip: (Long) -> Unit,
    preview: (Long) -> Unit, commit: () -> Unit, cancelPreview: () -> Unit, up: () -> Unit, down: () -> Unit
) {
    val accent = LocalAccentColorOverride.current ?: HubRed
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val seekLabel = stringResource(R.string.hub_seek)
    var focused by remember { mutableStateOf(false) }
    val currentPreview by rememberUpdatedState(preview)
    val currentCommit by rememberUpdatedState(commit)
    val currentCancel by rememberUpdatedState(cancelPreview)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(position), color = Color.White, fontSize = 13.sp)
        BoxWithConstraints(Modifier.weight(1f).height(44.dp).focusRequester(focus)
            .onFocusChanged { if (focused && !it.isFocused) commit(); focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                    Key.DirectionLeft -> { skip(-10000L); true }
                    Key.DirectionRight -> { skip(10000L); true }
                    Key.Enter, Key.DirectionCenter -> { commit(); true }
                    Key.DirectionUp -> { up(); true }
                    Key.DirectionDown -> { down(); true }
                    else -> false
                }
            }.focusable().semantics {
                contentDescription = seekLabel
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (duration > 0) setProgress { preview((it.coerceIn(0f, 1f) * duration).toLong()); commit(); true }
            }
            .pointerInput(duration) {
                if (duration > 0) detectTapGestures {
                    currentPreview(((it.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                    currentCommit()
                }
            }
            .pointerInput(duration) {
                if (duration > 0) detectHorizontalDragGestures(
                    onDragEnd = { currentCommit() }, onDragCancel = { currentCancel() }
                ) { change, _ ->
                    currentPreview(((change.position.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                }
            }, contentAlignment = Alignment.CenterStart) {
            val diameter = if (focused) 19.dp else 13.dp
            Box(Modifier.fillMaxWidth().height(if (focused) 7.dp else 4.dp)
                .background(Color.White.copy(.38f), CircleShape)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(accent, CircleShape))
            }
            Box(Modifier.offset(x = (maxWidth - diameter) * fraction).size(diameter)
                .background(if (focused) Color.White else accent, CircleShape))
        }
        Text(formatTime(duration), color = Color.White, fontSize = 13.sp)
    }
}
