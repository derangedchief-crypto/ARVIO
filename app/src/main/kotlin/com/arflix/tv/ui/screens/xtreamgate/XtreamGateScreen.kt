package com.arflix.tv.ui.screens.xtreamgate

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.ui.theme.AccentWhite
import com.arflix.tv.ui.theme.ArcticBlack
import com.arflix.tv.ui.theme.BorderLight
import com.arflix.tv.ui.theme.Cyan
import com.arflix.tv.ui.theme.Pink
import com.arflix.tv.ui.theme.Purple
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextTertiary
import com.arflix.tv.ui.theme.appBackgroundDark
import com.arflix.tv.ui.components.HubLogo
import com.arflix.tv.ui.components.HubRed
import com.arflix.tv.ui.components.HubBackdrop

/**
 * Set to true to re-enable the "Skip for now" opt-out on the Xtream gate.
 *
 * Keep the entire skip block behind this flag rather than commenting out only the
 * label: a `Box` that still carries `Modifier.clickable` renders no content but is
 * still an invisible tap target on touch and still takes D-pad focus on TV, so the
 * user can trigger skip by accident and focus appears to vanish.
 */
private const val SHOW_SKIP_BUTTON = false

/**
 * Mandatory Xtream login step for Extreme TV Network — the first of the two
 * onboarding screens shown on first launch (Xtream, then Jellyfin). The user signs in
 * here and then proceeds to the Jellyfin step. The Xtream host itself is fixed (see
 * FIXED_XTREAM_HOST_URL in SettingsScreen.kt / the matching constant in
 * XtreamGateViewModel) and is never shown as an editable field here.
 *
 * The "Skip for now" opt-out is currently disabled via [SHOW_SKIP_BUTTON]; the
 * [onSkip] callback is kept so the navigation graph wiring stays intact if the
 * opt-out is restored. Note that hiding the button is not enforcement — verify that
 * BACK press and any other caller of [XtreamGateViewModel.skip] cannot bypass the
 * gate either.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun XtreamGateScreen(
    viewModel: XtreamGateViewModel = hiltViewModel(),
    allowTrial: Boolean = true,
    onLoginSuccess: () -> Unit = {},
    onSkip: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    if(uiState.renewalRequested){
        com.arflix.tv.ui.components.RenewalCheckoutScreen(viewModel.renewalCheckout,
            onRenewed={viewModel.completeRenewal(onLoginSuccess)},onCancel=viewModel::cancelRenewal)
        return
    }
    if(allowTrial&&com.arflix.tv.branding.AppBrand.id.isNotBlank()){
        val trialViewModel: com.arflix.tv.trials.TrialSignupViewModel=hiltViewModel()
        val trial by trialViewModel.uiState.collectAsStateWithLifecycle()
        val lifecycleOwner=LocalLifecycleOwner.current
        LaunchedEffect(lifecycleOwner,trialViewModel){
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
                while(isActive){trialViewModel.refreshOffer();delay(30_000)}
            }
        }
        val activateTrial={trial.activationCode?.let { code ->
            if(!viewModel.uiState.value.isSubmitting){trialViewModel.handoffStarted();viewModel.onActivationCodeChange(code);viewModel.submit { trialViewModel.activationCompleted();onLoginSuccess() }}
        };Unit}
        LaunchedEffect(trial.activationCode,trial.handoffAttempted,uiState.isSubmitting){
            if(trial.activationCode!=null&&!trial.handoffAttempted&&!uiState.isSubmitting&&uiState.activationCode.isBlank())activateTrial()
        }
        XtreamGateContent(uiState,viewModel::onActivationCodeChange,onSubmit={viewModel.submit(onSuccess=onLoginSuccess)},onSkip={viewModel.skip(onSkip=onSkip)},trialContent={
            TrialSignupSection(trial,uiState.isSubmitting,trialViewModel::open,trialViewModel::firstName,trialViewModel::phone,onStart={if(!uiState.isSubmitting){viewModel.onActivationCodeChange("");trialViewModel.start()}},onRetry=trialViewModel::retry,onActivate=activateTrial)
        })
        return
    }
    XtreamGateContent(uiState, viewModel::onActivationCodeChange,
        onSubmit = { viewModel.submit(onSuccess = onLoginSuccess) },
        onSkip = { viewModel.skip(onSkip = onSkip) })
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun XtreamGateContent(
    uiState: XtreamGateUiState,
    onActivationCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onSkip: () -> Unit = {},
    trialContent: (@Composable ()->Unit)? = null,
) {
    var focusedField by remember { mutableStateOf("activation") }
    val activationFocusRequester = remember { FocusRequester() }
    val buttonFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val submitActivation = {
        if (!uiState.isSubmitting) {
            keyboardController?.hide()
            focusManager.clearFocus(force = true)
            onSubmit()
        }
    }

    LaunchedEffect(Unit) {
        activationFocusRequester.requestFocus()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF07080B))) {
        val wide = maxWidth >= 760.dp
        if (wide && com.arflix.tv.branding.AppBrand.id.isBlank()) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(com.arflix.tv.R.drawable.hub_activation),
                null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds
            )
        } else {
            HubBackdrop(artwork = com.arflix.tv.R.drawable.hub_sunset, activation = maxHeight > maxWidth)
        }
        val inset = if (wide) maxWidth * .063f else 24.dp
        val formWidth = if (wide) maxWidth * .38f else 420.dp
        val headerHeight = if (wide) maxHeight * .12f else 30.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = inset, vertical = 26.dp),
            contentAlignment = if (wide) Alignment.TopStart else Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = formWidth)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                HubLogo(Modifier.padding(top = if (wide) 10.dp else 0.dp)
                    .width(if (wide) formWidth * .5f else 209.dp).height(48.dp))
                Spacer(headerHeight)

                Text(
                    text = if (wide) "Activate your TV" else "Activate your device",
                    fontSize = if (wide) 38.sp else 31.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(10.dp)

                Text(
                    text = if (SHOW_SKIP_BUTTON) {
                        "Enter the six-digit code supplied with your subscription, or skip for now."
                    } else {
                        "Enter the six-digit code supplied with your subscription to continue."
                    },
                    fontSize = 16.sp,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(28.dp)

                if (uiState.errorMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF3D1515))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = uiState.errorMessage!!,
                            fontSize = 13.sp,
                            color = Color(0xFFFFADB0)
                        )
                    }
                    Spacer(20.dp)
                }

                Text("Activation code", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(10.dp)
                GateTextField(
                    value = uiState.activationCode,
                    onValueChange = onActivationCodeChange,
                    placeholder = "• • • • • •",
                    keyboardType = KeyboardType.Number,
                    isActivationCode = true,
                    imeAction = ImeAction.Done,
                    keyboardActions = KeyboardActions(
                        onDone = { submitActivation() }
                    ),
                    onRequestKeyboard = { keyboardController?.show() },
                    isFocused = focusedField == "activation",
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(activationFocusRequester)
                        .onFocusChanged { if (it.isFocused) focusedField = "activation" }
                )

                Spacer(24.dp)

                GateButton(
                    onClick = submitActivation,
                    text = when {
                        !uiState.isSubmitting -> "Activate"
                        !uiState.progressText.isNullOrBlank() -> uiState.progressText!!
                        else -> "Signing in…"
                    },
                    isFocused = focusedField == "button",
                    enabled = !uiState.isSubmitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(buttonFocusRequester)
                        .onFocusChanged { if (it.isFocused) focusedField = "button" }
                )

                // Skip opt-out: fully removed from the layout (no spacer, no invisible
                // hit target, no focusable node) while SHOW_SKIP_BUTTON is false.
                trialContent?.invoke()
                if (SHOW_SKIP_BUTTON) {
                    Spacer(16.dp)

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !uiState.isSubmitting) {
                                keyboardController?.hide()
                                onSkip()
                            }
                            .padding(vertical = 8.dp, horizontal = 12.dp)
                    ) {
                        Text(
                            text = "Skip for now",
                            fontSize = 13.sp,
                            color = Color.White.copy(
                                alpha = if (uiState.isSubmitting) 0.3f else 0.55f
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun Spacer(height: androidx.compose.ui.unit.Dp) {
    Box(modifier = Modifier.height(height))
}

@Composable
internal fun GateTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    onRequestKeyboard: () -> Unit = {},
    isPassword: Boolean = false,
    isActivationCode: Boolean = false,
    isFocused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val backgroundColor = Color(0xFF15161C)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (isFocused) {
                    Modifier.background(
                        Brush.linearGradient(colors = listOf(Cyan, Purple, Pink)),
                        RoundedCornerShape(12.dp)
                    )
                } else {
                    Modifier.background(BorderLight, RoundedCornerShape(12.dp))
                }
            )
            .padding(2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(backgroundColor)
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            textStyle = TextStyle(
                fontSize = if (isActivationCode) 23.sp else 15.sp,
                color = TextPrimary,
                fontWeight = if (isActivationCode) FontWeight.SemiBold else FontWeight.Normal,
                letterSpacing = if (isActivationCode) 24.sp else 0.sp,
                textAlign = if (isActivationCode) TextAlign.Center else TextAlign.Start,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            keyboardActions = keyboardActions,
            singleLine = true,
            cursorBrush = SolidColor(HubRed),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (isActivationCode) Alignment.Center else Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = if (isActivationCode) "••••••" else placeholder,
                            letterSpacing = if (isActivationCode) 24.sp else 0.sp,
                            fontSize = if (isActivationCode) 20.sp else 15.sp,
                            color = TextTertiary,
                            textAlign = if (isActivationCode) TextAlign.Center else TextAlign.Start,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    innerTextField()
                }
            }
        )
    }
}

@Composable
internal fun GateButton(
    onClick: () -> Unit,
    text: String,
    isFocused: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val focusedBackground = AccentWhite
    val focusedText = ArcticBlack
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (isFocused) {
                    Modifier.background(focusedBackground)
                } else {
                    Modifier.background(if (enabled) HubRed else Color(0xFF292A32), RoundedCornerShape(12.dp))
                }
            )
            // Plain touch-clickable — androidx.tv.material3.Button's tap handling
            // is tuned for D-pad focus and can be unreliable on touch/mobile.
            // clickable owns keyboard focus too. An extra focusable before it
            // creates an outer target that can take the first activation press.
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isFocused) focusedText else TextPrimary
        )
    }
}
