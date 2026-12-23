package com.arflix.tv.ui.screens.profile

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import com.arflix.tv.ui.components.HubLogo
import com.arflix.tv.ui.components.HubWaves
import com.arflix.tv.ui.components.HubRed
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.data.model.Profile
import com.arflix.tv.ui.components.ProfileAvatarVisual
import com.arflix.tv.ui.components.Toast
import com.arflix.tv.ui.theme.appBackgroundDark
import com.arflix.tv.util.LocalDeviceType
import com.arflix.tv.util.PinUtil
import kotlinx.coroutines.delay

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ProfileSelectionScreen(
    viewModel: ProfileViewModel = hiltViewModel(),
    onProfileSelected: () -> Unit,
    onShowAddProfile: () -> Unit,
    onConnectCloud: () -> Unit = {},
    isCloudConnected: Boolean = false
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Create focus requesters for each profile slot (max 5 profiles + 1 add button)
    val focusRequesters = remember { List(6) { FocusRequester() } }

    // Guard against Enter key events from previous screen (TV only — touch devices don't need this)
    val isTouchDevice = LocalDeviceType.current.isTouchDevice()
    var isReadyForInput by remember { mutableStateOf(isTouchDevice) }

    val density = LocalDensity.current
    val verticalCenterOffsetDp = 0.dp
    val verticalCenterOffsetPx = with(density) { verticalCenterOffsetDp.toPx() }

    // Coordinate tracking & 3-step transition states
    var rootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val avatarCoordinatesMap = remember { mutableMapOf<String, LayoutCoordinates>() }
    var transitionProfile by remember { mutableStateOf<Profile?>(null) }
    var initialDeltaOffset by remember { mutableStateOf(Offset.Zero) }
    var isTransitioning by remember { mutableStateOf(false) }
    var selectionStart by remember { mutableStateOf(uiState.selectionGeneration) }

    val transitionProgress by animateFloatAsState(
        targetValue = if (isTransitioning) 1f else 0f,
        animationSpec = tween(
            durationMillis = 230,
            easing = FastOutSlowInEasing
        ),
        label = "profile_transition_progress"
    )

    fun startTransitionForProfile(profile: Profile) {
        val coords = avatarCoordinatesMap[profile.id]
        val root = rootCoordinates
        if (coords != null && root != null && root.isAttached && coords.isAttached) {
            val avatarCenterInRoot = root.localPositionOf(coords, Offset(coords.size.width / 2f, coords.size.height / 2f))
            val rootCenter = Offset(root.size.width / 2f, root.size.height / 2f + verticalCenterOffsetPx)
            initialDeltaOffset = Offset(
                x = avatarCenterInRoot.x - rootCenter.x,
                y = avatarCenterInRoot.y - rootCenter.y
            )
        } else {
            initialDeltaOffset = Offset.Zero
        }
        selectionStart = uiState.selectionGeneration
        transitionProfile = profile
        isTransitioning = true
    }

    // Allow focus to settle before accepting a new remote action.
    LaunchedEffect(uiState.showAddDialog, uiState.editingProfile) {
        if (!isTouchDevice && !uiState.showAddDialog && uiState.editingProfile == null) {
            isReadyForInput = false
            androidx.compose.runtime.withFrameNanos { }
            isReadyForInput = true
        }
    }

    // The animation covers work; only a completed selection can release navigation.
    LaunchedEffect(isTransitioning, uiState.selectionGeneration, uiState.isSwitchingProfile, uiState.activeProfile?.id) {
        if (
            isTransitioning &&
            uiState.selectionGeneration > selectionStart &&
            !uiState.isSwitchingProfile &&
            uiState.activeProfile?.id == transitionProfile?.id &&
            !uiState.isManageMode &&
            !uiState.showPinDialog
        ) {
            onProfileSelected()
        }
    }

    // Request focus on the first available item (profile or add button)
    LaunchedEffect(uiState.isLoading) {
        if (!uiState.isLoading) {
            androidx.compose.runtime.withFrameNanos { }
            val targetIndex = if (uiState.profiles.isNotEmpty()) {
                uiState.activeProfile?.let { active ->
                    uiState.profiles.indexOfFirst { it.id == active.id }.takeIf { it >= 0 }
                } ?: 0
            } else {
                0 // Focus on Add Profile button
            }
            try {
                focusRequesters.getOrNull(targetIndex)?.requestFocus()
            } catch (e: IllegalStateException) {
                delay(100)
                try {
                    focusRequesters.getOrNull(targetIndex)?.requestFocus()
                } catch (e2: IllegalStateException) {
                    // Give up silently
                }
            }
        }
    }

    val handleProfileClick: (Profile) -> Unit = { profile ->
        if (!uiState.isSwitchingProfile && !isTransitioning && (isTouchDevice || isReadyForInput)) {
            if (uiState.isManageMode) {
                viewModel.showEditDialog(profile)
            } else if (profile.isLocked && !profile.pin.isNullOrEmpty()) {
                viewModel.selectProfileWithLockCheck(profile)
            } else {
                startTransitionForProfile(profile)
                viewModel.selectProfile(profile)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackgroundDark())
            .onGloballyPositioned { rootCoordinates = it },
        contentAlignment = Alignment.Center
    ) {
        val canAct = isReadyForInput && !uiState.isSwitchingProfile && !isTransitioning
        ProfilePicker(
            uiState, focusRequesters, isCloudConnected,
            transitionId = transitionProfile?.id,
            modifier = Modifier.graphicsLayer { alpha = (1f - transitionProgress * 2.5f).coerceIn(0f, 1f) },
            onChoose = handleProfileClick,
            onPreload = viewModel::preloadForProfile,
            onPosition = { id, coords -> avatarCoordinatesMap[id] = coords },
            onAdd = { if (canAct) viewModel.showAddDialog() },
            onManage = { if (canAct) viewModel.toggleManageMode() },
            onCloud = { if (canAct) onConnectCloud() }
        )

        // ── 3-Step Profile Selection Transition Overlay ──
        if (transitionProfile != null) {
            val targetScale = if (isTouchDevice) 1.85f else 1.70f
            val currentScale = lerp(1f, targetScale, transitionProgress)
            val currentOffsetX = lerp(initialDeltaOffset.x, 0f, transitionProgress)
            val currentOffsetY = lerp(initialDeltaOffset.y, 0f, transitionProgress)
            val avatarBaseSize = if (isTouchDevice) 90.dp else 120.dp

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(y = verticalCenterOffsetDp),
                contentAlignment = Alignment.Center
            ) {
                // The enlarged profile card: centered directly at (0, 0)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .graphicsLayer {
                            translationX = currentOffsetX
                            translationY = currentOffsetY
                            scaleX = currentScale
                            scaleY = currentScale
                        }
                        .size(avatarBaseSize)
                        .clip(RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    ProfileAvatarVisual(
                        profile = transitionProfile!!,
                        letterFontSize = 48.sp,
                        iconPadding = 12.dp
                    )
                }

                // Loading ring: appears only if loading is still in progress once the card is centered
                val showSpinner by produceState(initialValue = false, key1 = isTransitioning, key2 = uiState.isSwitchingProfile) {
                    if (isTransitioning && uiState.isSwitchingProfile) {
                        delay(200) // Smooth delay so instantaneous cached data doesn't flash the spinner
                        value = isTransitioning && uiState.isSwitchingProfile
                    } else {
                        value = false
                    }
                }

                val spinnerAlpha by animateFloatAsState(
                    targetValue = if (transitionProgress >= 0.95f && showSpinner) 1f else 0f,
                    animationSpec = tween(220),
                    label = "spinner_alpha"
                )

                if (spinnerAlpha > 0f) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset(y = (avatarBaseSize * targetScale / 2) + 26.dp)
                            .size(26.dp)
                            .graphicsLayer { alpha = spinnerAlpha },
                        color = Color.White.copy(alpha = 0.85f),
                        strokeWidth = 2.5.dp,
                        trackColor = Color.White.copy(alpha = 0.12f)
                    )
                }
            }
        }

        // Add Profile Dialog
        if (uiState.showAddDialog) {
            AddProfileDialog(
                isKidsProfile = uiState.isKidsProfile,
                onKidsProfileChange = viewModel::setKidsProfile,
                name = uiState.newProfileName,
                onNameChange = { viewModel.setNewProfileName(it) },
                selectedColorIndex = uiState.selectedColorIndex,
                onColorSelected = { viewModel.setSelectedColorIndex(it) },
                selectedAvatarId = uiState.selectedAvatarId,
                onAvatarSelected = { viewModel.setSelectedAvatarId(it) },
                selectedAvatarImageUri = uiState.selectedAvatarImageUri,
                useCustomAvatarImage = uiState.useCustomAvatarImage,
                onAvatarImageSelected = { viewModel.setSelectedAvatarImage(it) },
                onRemoveAvatarImage = { viewModel.removeSelectedAvatarImage() },
                onConfirm = { viewModel.createProfile() },
                onDismiss = { viewModel.hideAddDialog() }
            )
        }

        // Edit Profile Dialog
        uiState.editingProfile?.let { profile ->
            EditProfileDialog(
                isKidsProfile = uiState.isKidsProfile,
                onKidsProfileChange = viewModel::setKidsProfile,
                profile = profile,
                name = uiState.newProfileName,
                onNameChange = { viewModel.setNewProfileName(it) },
                selectedColorIndex = uiState.selectedColorIndex,
                onColorSelected = { viewModel.setSelectedColorIndex(it) },
                selectedAvatarId = uiState.selectedAvatarId,
                onAvatarSelected = { viewModel.setSelectedAvatarId(it) },
                selectedAvatarImageUri = uiState.selectedAvatarImageUri,
                useCustomAvatarImage = uiState.useCustomAvatarImage,
                onAvatarImageSelected = { viewModel.setSelectedAvatarImage(it) },
                onRemoveAvatarImage = { viewModel.removeSelectedAvatarImage() },
                onConfirm = { viewModel.updateProfile() },
                onDelete = { viewModel.deleteProfile(profile); viewModel.hideEditDialog() },
                onDismiss = { viewModel.hideEditDialog() },
                onShowPinSetup = { viewModel.showPinSetupDialog() },
                onRemovePin = { viewModel.removeProfilePin() }
            )
        }

        // Toast Notification
        Toast(
            message = uiState.toastMessage ?: "",
            type = uiState.toastType,
            isVisible = uiState.showToast,
            onDismiss = { viewModel.dismissToast() }
        )

        // PIN Entry Dialog
        if (uiState.showPinDialog) {
            if (uiState.pinDialogMode == "verify") {
                PinEntryDialog(
                    title = uiState.pendingProfileForPin?.name ?: stringResource(R.string.enter_pin_to_unlock),
                    onPinConfirmed = { pin ->
                        val pending = uiState.pendingProfileForPin
                        if (uiState.pinContext == "select" && pending != null && PinUtil.verifyPin(pin, pending.pin)) {
                            startTransitionForProfile(pending)
                        }
                        viewModel.verifyPinAndSelectProfile(pin)
                    },
                    onDismiss = { viewModel.hidePinDialog() },
                    isSetup = false,
                    pinError = uiState.pinError
                )
            } else if (uiState.pinDialogMode == "setup") {
                PinEntryDialog(
                    title = stringResource(R.string.set_profile_pin),
                    onPinConfirmed = { pin -> viewModel.setupProfilePin(pin) },
                    onDismiss = { viewModel.hidePinDialog() },
                    isSetup = true
                )
            }
        }
    }
}

@Composable
internal fun ProfilePicker(
    state: ProfileUiState,
    requesters: List<FocusRequester>,
    cloudConnected: Boolean,
    transitionId: String? = null,
    modifier: Modifier = Modifier,
    onChoose: (Profile) -> Unit,
    onPreload: (Profile) -> Unit = {},
    onPosition: (String, LayoutCoordinates) -> Unit = { _, _ -> },
    onAdd: () -> Unit,
    onManage: () -> Unit,
    onCloud: () -> Unit = {}
) {
    val context = LocalContext.current
    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF08090D))) {
        val phone = maxWidth < 650.dp && maxHeight > maxWidth
        val compact = maxHeight < 450.dp
        val manage = state.isManageMode
        val pair = state.profiles.size in 1..2 && !manage
        val stacked = phone && pair
        val side = maxWidth * when { phone -> .054f; manage -> .065f; else -> .082f }
        val gap = maxWidth * if (phone) .045f else .019f
        val canAdd = state.profiles.size < 5 && !manage
        val available = maxWidth - side * 2
        val slots = maxOf(if (pair) 3 else 4, state.profiles.size)
        val width = if (stacked) available else if (phone) (available - gap) / 2 else
            ((available - gap * (slots - 1 + if (canAdd) 1 else 0)) / (slots + if (canAdd) .49f else 0f))
                .coerceAtMost(maxHeight * if (pair) .39f else .32f)
        val height = if (stacked) (maxHeight * .205f).coerceIn(128.dp, 210.dp)
            else width * when { pair -> 1.08f; phone || manage -> 1.17f; else -> 1.27f }
        val screenHeight = maxHeight
        val screenWidth = maxWidth
        if (com.arflix.tv.branding.AppBrand.id.isBlank()) {
            Image(painterResource(R.drawable.hub_profiles), null, Modifier.fillMaxSize(),
                contentScale = if (phone) ContentScale.Crop else ContentScale.FillBounds,
                alignment = Alignment.BottomEnd)
        } else {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Color(0xFF171A24), Color(0xFF07080B)))))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = screenWidth * .046f)
                .height(screenHeight * if (phone) .11f else .12f),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                HubLogo(Modifier.width(screenWidth * if (phone) .425f else .152f))
                if (!phone) {
                    val clock by produceState("") {
                        while (true) {
                            val now = System.currentTimeMillis()
                            value = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(now))
                            delay(60000L - now % 60000L)
                        }
                    }
                    Text(clock, color = Color.White, fontSize = 15.sp)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = side),
                horizontalAlignment = if (pair && !phone) Alignment.CenterHorizontally else Alignment.Start) {
                Spacer(Modifier.height(screenHeight * if (phone && !stacked) .012f else .055f))
                Text(stringResource(if (manage) R.string.manage_profiles else R.string.whos_watching),
                    fontSize = if (phone) 28.sp else (screenHeight.value * .075f).coerceIn(24f, 56f).sp,
                    color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(screenHeight * if (phone) .032f else .076f))
                if (state.isLoading) {
                    Text(stringResource(R.string.loading_profile), color = Color.White, modifier = Modifier.height(height))
                } else {
                    val columns = if (stacked) 1 else if (phone) 2 else 5
                    val profiles = state.profiles
                    val count = profiles.size + if (canAdd && !phone) 1 else 0
                    repeat((count + columns - 1) / columns) { line ->
                        if (line > 0) Spacer(Modifier.height(gap))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap,
                            if (pair) Alignment.CenterHorizontally else Alignment.Start)) {
                            for (index in line * columns until minOf(count, (line + 1) * columns)) {
                                val profile = profiles.getOrNull(index)
                                if (profile == null) {
                                    PickerButton(stringResource(R.string.add), onAdd,
                                        Modifier.size(width * .49f, height).focusRequester(requesters[index]), true)
                                } else {
                                    val scene = when {
                                        profile.isKidsProfile -> R.drawable.hub_portrait_3
                                        index % 3 == 0 -> R.drawable.hub_portrait_0
                                        index % 3 == 1 -> R.drawable.hub_portrait_1
                                        else -> R.drawable.hub_portrait_2
                                    }
                                    PortraitCard(profile, width, height, scene, manage,
                                        lastUsed = !manage && state.activeProfile?.id == profile.id,
                                        stacked = stacked,
                                        modifier = Modifier.focusRequester(requesters[index])
                                            .graphicsLayer { alpha = if (transitionId == profile.id) 0f else 1f },
                                        onPosition = { onPosition(profile.id, it) },
                                        onFocus = { onPreload(profile) }, onChoose = { onChoose(profile) })
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(screenHeight * when { compact || manage -> .025f; phone -> .04f; else -> .075f }))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PickerButton(stringResource(if (manage) R.string.done else R.string.manage_profiles),
                        onManage, if (phone) Modifier.weight(1f) else Modifier)
                    if (phone && canAdd) PickerButton("+ " + stringResource(R.string.add), onAdd,
                        Modifier.width(available * .32f).focusRequester(requesters[state.profiles.size]))
                    if (!phone && !cloudConnected) PickerButton(stringResource(R.string.connect_to_cloud), onCloud)
                }
                if (phone && !cloudConnected) {
                    Spacer(Modifier.height(screenHeight * if (stacked) .055f else .015f))
                    Row(Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onCloud).padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Cloud, null, Modifier.size(20.dp), tint = Color.White)
                        Spacer(Modifier.width(9.dp))
                        Text(stringResource(R.string.connect_to_cloud), color = Color.White, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PickerButton(label: String, click: () -> Unit, modifier: Modifier = Modifier, tile: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (tile) 13.dp else 7.dp)
    Box(modifier.then(if (tile) Modifier else Modifier.height(44.dp))
        .onFocusChanged { focused = it.isFocused }
        .clip(shape).background(if (focused) HubRed else if (tile) Color(0xFF1B1D26) else Color(0xFF292D37))
        .border(if (focused) 3.dp else 1.dp,
            if (focused) Color.White else if (tile) Color(0xFF48454A) else Color.Transparent, shape)
        .clickable(onClick = click).padding(horizontal = if (tile) 0.dp else 14.dp),
        contentAlignment = Alignment.Center) {
        if (tile) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Add, null, Modifier.size(32.dp), tint = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.add), color = Color.White, fontSize = 15.sp)
        } else Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun PortraitCard(
    profile: Profile, width: Dp, height: Dp, scene: Int, manage: Boolean, lastUsed: Boolean,
    stacked: Boolean, modifier: Modifier, onPosition: (LayoutCoordinates) -> Unit, onFocus: () -> Unit, onChoose: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(13.dp)
    Column(modifier.width(width).onFocusChanged {
        if (it.isFocused && !focused) onFocus()
        focused = it.isFocused
    }.clickable(onClick = onChoose)) {
        Box(Modifier.size(width, height).onGloballyPositioned(onPosition)
            .clip(shape).border(3.dp, if (focused) Color.White else Color.Transparent, shape)) {
            if (stacked) {
                Image(painterResource(scene), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                    listOf(Color(0xF2090B12), Color(0xB5090B12), Color(0x22090B12)))))
                Box(Modifier.align(Alignment.CenterEnd).padding(end = width * .045f)
                    .size(minOf(height * .76f, width * .38f)).clip(androidx.compose.foundation.shape.CircleShape)) {
                    if (profile.avatarImageVersion <= 0L && profile.avatarId > 0) {
                        com.arflix.tv.ui.components.AvatarIcon(profile.avatarId, Modifier.padding(8.dp))
                    } else {
                        ProfileAvatarVisual(profile, iconPadding = 8.dp)
                    }
                }
            } else ProfileAvatarVisual(profile, iconPadding = width * .12f, portraitScene = scene)
            if (!stacked) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Transparent, .5f to Color.Transparent, 1f to Color(0xF4070910))))
            }
            if (lastUsed) Text(stringResource(R.string.profile_last_used).uppercase(),
                modifier = Modifier.padding(12.dp).background(HubRed, RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
            Row(Modifier.align(if (stacked) Alignment.CenterStart else Alignment.BottomStart)
                .fillMaxWidth(if (stacked) .58f else 1f).padding(width * if (stacked) .05f else .09f),
                verticalAlignment = Alignment.CenterVertically) {
                Text(profile.name, modifier = Modifier.weight(1f), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = Color.White,
                    fontSize = (width.value * .116f).coerceIn(14f, 24f).sp, fontWeight = FontWeight.Bold)
                if (profile.isLocked) Icon(Icons.Default.Lock, null, Modifier.size(18.dp), tint = Color.White)
            }
        }
        if (manage) {
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.profile_edit_title), modifier = Modifier.fillMaxWidth()
                .background(if (focused) HubRed else Color(0xFF292D37), RoundedCornerShape(7.dp))
                .padding(vertical = 10.dp), textAlign = TextAlign.Center, color = Color.White, fontSize = 14.sp)
        }
    }
}
