package com.ddc.wear.translate.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.R
import com.ddc.wear.translate.speech.VoiceError
import com.ddc.wear.translate.speech.VoiceState
import com.ddc.wear.translate.ui.components.ActionItem
import com.ddc.wear.translate.ui.components.KeepScreenOn
import com.ddc.wear.translate.ui.components.ListScreen
import com.ddc.wear.translate.ui.components.StateMessage
import com.ddc.wear.translate.ui.components.plainItem
import com.ddc.wear.translate.ui.util.cloudMessage
import com.ddc.wear.translate.ui.util.rememberTextInput
import com.ddc.wear.translate.ui.util.rememberVoiceStarter
import com.ddc.wear.translate.ui.util.voiceMessage

/**
 * Listens to the user in [language] and hands the text over. Opens the microphone as soon as it
 * appears; tapping the microphone ends the sentence without waiting for a silence.
 */
@Composable
fun ListenScreen(
    container: AppContainer,
    language: String,
    onText: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val capture = remember { container.newVoiceCapture() }
    val context = LocalContext.current
    // The button of the "microphone refused" message asks again; when Android no longer shows
    // its question (refused twice), the permission can only be changed in the settings.
    var askedByHand by remember { mutableStateOf(false) }
    val start = rememberVoiceStarter(capture) { atOnce ->
        if (askedByHand && atOnce) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        askedByHand = false
    }
    val state by capture.state.collectAsStateWithLifecycle()
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val currentOnText by rememberUpdatedState(onText)
    val haptics = LocalHapticFeedback.current

    val deliver: (String) -> Unit = remember {
        { text ->
            if (container.settings.value.haptics) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            currentOnText(text)
        }
    }
    LaunchedEffect(language) { start(language, deliver) }
    DisposableEffect(capture) { onDispose { capture.cancel() } }

    val typePrompt = stringResource(R.string.type_prompt)
    val keyboard = rememberTextInput { text -> currentOnText(text) }

    ListenContent(
        state = state,
        languageName = container.catalog.name(language),
        onStop = {
            if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            capture.stop()
        },
        onRetry = { start(language, deliver) },
        onKeyboard = {
            capture.cancel()
            keyboard(typePrompt)
        },
        onAppSettings = {
            askedByHand = true
            start(language, deliver)
        },
        onOpenSettings = onOpenSettings,
    )
}

@Composable
fun ListenContent(
    state: VoiceState,
    languageName: String,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onKeyboard: () -> Unit,
    onAppSettings: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    when (state) {
        is VoiceState.Failed -> ListenFailure(state, languageName, onRetry, onKeyboard, onAppSettings, onOpenSettings)
        else -> Listening(state as? VoiceState.Listening, languageName, onStop)
    }
}

@Composable
private fun Listening(state: VoiceState.Listening?, languageName: String, onStop: () -> Unit) {
    KeepScreenOn()
    val ready = state?.ready == true
    val processing = state?.processing == true
    val partial = state?.partial.orEmpty()
    val stopLabel = stringResource(R.string.action_done_speaking)

    // No clock here: the whole screen is about what is being said.
    ScreenScaffold(timeText = {}) {
        Box(modifier = Modifier.fillMaxSize()) {
            Text(
                text = languageName,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.dp, start = 44.dp, end = 44.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            val hint = when {
                processing -> stringResource(R.string.voice_processing)
                ready -> stringResource(R.string.voice_speak_now)
                else -> stringResource(R.string.voice_starting)
            }
            Text(
                // Long dictations: the end is what matters, it is what is being said.
                text = if (partial.isBlank()) hint else partial.tail(110),
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 22.dp, bottom = 44.dp),
                style = when {
                    partial.length > 70 -> MaterialTheme.typography.bodyMedium
                    partial.length > 34 -> MaterialTheme.typography.bodyLarge
                    else -> MaterialTheme.typography.titleMedium
                },
                color = if (partial.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )

            Box(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).size(64.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (processing) {
                    CircularProgressIndicator(modifier = Modifier.size(44.dp))
                } else {
                    VoiceHalo(level = state?.level ?: 0f, active = ready)
                    FilledIconButton(
                        onClick = onStop,
                        modifier = Modifier.size(48.dp).semantics { contentDescription = stopLabel },
                        enabled = ready,
                        shapes = IconButtonDefaults.animatedShapes(),
                    ) {
                        Icon(painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.size(26.dp))
                    }
                }
            }
        }
    }
}

/** The ring around the microphone: it breathes while waiting and swells with the voice. */
@Composable
private fun VoiceHalo(level: Float, active: Boolean) {
    val breathing by rememberInfiniteTransition(label = "halo").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "breath",
    )
    val swell by animateFloatAsState(
        targetValue = if (active) level else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "level",
    )
    val color = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                val scale = 1.08f + 0.06f * breathing + 0.28f * swell
                scaleX = scale
                scaleY = scale
                alpha = if (active) 0.22f + 0.2f * swell else 0.12f
            }
            .background(color, CircleShape),
    )
}

@Composable
private fun ListenFailure(
    state: VoiceState.Failed,
    languageName: String,
    onRetry: () -> Unit,
    onKeyboard: () -> Unit,
    onAppSettings: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val cloud = state.cloud
    val message = if (cloud != null) cloudMessage(cloud.error, cloud.service) else voiceMessage(state.error, languageName)
    ListScreen(
        edgeButton = {
            EdgeButton(onClick = onRetry) {
                Icon(painterResource(R.drawable.ic_mic), contentDescription = stringResource(R.string.retry))
            }
        },
    ) { spec ->
        item(key = "message") {
            StateMessage(
                icon = message.icon,
                title = message.title,
                body = message.body,
                iconTint = MaterialTheme.colorScheme.error,
                modifier = plainItem(spec),
            )
        }
        if (state.error == VoiceError.NO_PERMISSION) {
            item(key = "permission") {
                ActionItem(spec, stringResource(R.string.open_app_settings), onAppSettings, icon = R.drawable.ic_settings)
            }
        }
        if (state.error == VoiceError.LANGUAGE || state.error == VoiceError.UNAVAILABLE || cloud != null) {
            item(key = "settings") {
                ActionItem(spec, stringResource(R.string.voice_input_setting), onOpenSettings, icon = R.drawable.ic_settings)
            }
        }
        item(key = "keyboard") {
            ActionItem(
                spec = spec,
                label = stringResource(R.string.action_type),
                onClick = onKeyboard,
                icon = R.drawable.ic_keyboard,
                colors = ButtonDefaults.filledTonalButtonColors(),
            )
        }
    }
}

private fun String.tail(max: Int): String = if (length <= max) this else "…" + takeLast(max).substringAfter(' ')
