package com.ddc.wear.translate.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.R
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.data.ResultState
import com.ddc.wear.translate.speech.SpeakProblem
import com.ddc.wear.translate.ui.components.ActionItem
import com.ddc.wear.translate.ui.components.CaptionItem
import com.ddc.wear.translate.ui.components.KeepScreenOn
import com.ddc.wear.translate.ui.components.ListScreen
import com.ddc.wear.translate.ui.components.StateMessage
import com.ddc.wear.translate.ui.components.plainItem
import com.ddc.wear.translate.ui.util.Message
import com.ddc.wear.translate.ui.util.cloudMessage
import com.ddc.wear.translate.ui.util.rememberTextInput
import kotlinx.coroutines.delay

/** The translation: original, result, and what can be done with it. */
@Composable
fun ResultScreen(
    container: AppContainer,
    onNewVoice: () -> Unit,
    onReply: (hear: String, into: String) -> Unit,
    onFullScreen: () -> Unit,
    onApiKey: () -> Unit,
    onBack: () -> Unit,
) {
    val state by container.translator.result.collectAsStateWithLifecycle()
    val speaking by container.speaker.speaking.collectAsStateWithLifecycle()
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val languages by container.catalog.languages.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current

    val current = state
    if (current == null) {
        // Nothing to show (the process was restarted on this screen): back to the start.
        LaunchedEffect(Unit) { onBack() }
        return
    }

    // A small tap on the wrist when the translation arrives.
    var wasLoading by remember { mutableStateOf(current is ResultState.Loading) }
    LaunchedEffect(current) {
        if (wasLoading && current is ResultState.Done && settings.haptics) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        }
        wasLoading = current is ResultState.Loading
    }

    // What the speaker could not do, shown for a few seconds.
    var problem by remember { mutableStateOf<SpeakProblem?>(null) }
    LaunchedEffect(Unit) { container.speaker.problems.collect { problem = it } }
    LaunchedEffect(problem) {
        if (problem != null) {
            delay(6_000)
            problem = null
        }
    }

    val edit = rememberTextInput { text ->
        container.translator.submit(current.request.copy(text = text))
    }
    val editPrompt = stringResource(R.string.type_prompt)

    fun name(code: String) = languages.let {
        if (code == Languages.AUTO) "" else container.catalog.name(code)
    }

    val entry = (current as? ResultState.Done)?.entry
    val romanized by produceState<String?>(null, entry?.translatedText, entry?.targetLang) {
        value = entry?.let { container.romanizer.romanize(it.translatedText, it.targetLang) }
    }
    val sourceCode = entry?.sourceLang ?: current.request.source
    val problemText = when (val p = problem) {
        null -> null
        SpeakProblem.Muted -> stringResource(R.string.speak_muted)
        is SpeakProblem.NoVoice -> stringResource(R.string.speak_no_voice, name(p.language))
        is SpeakProblem.Cloud -> cloudMessage(p.exception.error, p.exception.service).let { "${it.title}. ${it.body}" }
    }

    ResultContent(
        state = current,
        sourceName = if (sourceCode == Languages.AUTO) stringResource(R.string.detecting) else name(sourceCode),
        targetName = name(current.request.target),
        speakingText = speaking,
        problem = problemText,
        onSpeak = {
            entry?.let {
                if (speaking == it.translatedText) container.speaker.stop() else container.speaker.speak(it.translatedText, it.targetLang)
            }
        },
        onSpeakSource = {
            entry?.takeIf { it.sourceLang != Languages.AUTO }?.let {
                if (speaking == it.sourceText) container.speaker.stop() else container.speaker.speak(it.sourceText, it.sourceLang)
            }
        },
        onStar = { container.translator.toggleStar() },
        onFullScreen = onFullScreen,
        onEdit = { edit(editPrompt) },
        onRetry = { container.translator.retry() },
        onNewVoice = onNewVoice,
        onReply = { entry?.takeIf { it.sourceLang != Languages.AUTO }?.let { onReply(it.targetLang, it.sourceLang) } },
        onApiKey = onApiKey,
        romanized = romanized,
    )
}

@Composable
fun ResultContent(
    state: ResultState,
    sourceName: String,
    targetName: String,
    speakingText: String?,
    problem: String?,
    onSpeak: () -> Unit,
    onSpeakSource: () -> Unit,
    onStar: () -> Unit,
    onFullScreen: () -> Unit,
    onEdit: () -> Unit,
    onRetry: () -> Unit,
    onNewVoice: () -> Unit,
    onReply: () -> Unit,
    onApiKey: () -> Unit,
    /** The translation in Latin letters, when it is written in another script. */
    romanized: String? = null,
) {
    val entry = (state as? ResultState.Done)?.entry
    val failure = state as? ResultState.Failed
    val failureMessage: Message? = failure?.let { cloudMessage(it.error, it.service) }
    val newLabel = stringResource(R.string.new_translation)

    ListScreen(
        edgeButton = {
            if (failure != null && failure.error != CloudError.NO_KEY && failure.error != CloudError.INVALID_KEY) {
                EdgeButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            } else {
                EdgeButton(onClick = onNewVoice, modifier = Modifier.semantics { contentDescription = newLabel }) {
                    Icon(painterResource(R.drawable.ic_mic), contentDescription = null)
                }
            }
        },
    ) { spec ->
        item(key = "source") {
            Card(
                onClick = onEdit,
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                transformation = SurfaceTransformation(spec),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (entry?.detected == true) stringResource(R.string.detected_language, sourceName) else sourceName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_edit),
                        contentDescription = stringResource(R.string.action_edit),
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = state.request.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        when {
            entry != null -> {
                item(key = "translation") {
                    Card(
                        onClick = onSpeak,
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = targetName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (entry.offline) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_cloud_off),
                                    contentDescription = stringResource(R.string.offline_translation),
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Text(
                            text = entry.translatedText,
                            style = if (entry.translatedText.length > 90) {
                                MaterialTheme.typography.bodyLarge
                            } else {
                                MaterialTheme.typography.titleMedium
                            },
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (romanized != null) {
                            Text(
                                text = romanized,
                                modifier = Modifier.padding(top = 2.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                        }
                    }
                }
                item(key = "actions") {
                    val speaking = speakingText == entry.translatedText
                    Row(
                        modifier = plainItem(spec).padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = onStar,
                            modifier = Modifier.size(44.dp),
                            shapes = IconButtonDefaults.animatedShapes(),
                        ) {
                            Icon(
                                painter = painterResource(if (entry.starred) R.drawable.ic_star_filled else R.drawable.ic_star),
                                contentDescription = stringResource(if (entry.starred) R.string.action_unstar else R.string.action_star),
                                modifier = Modifier.size(22.dp),
                                tint = if (entry.starred) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        FilledIconButton(
                            onClick = onSpeak,
                            modifier = Modifier.size(52.dp),
                            shapes = IconButtonDefaults.animatedShapes(),
                        ) {
                            Icon(
                                painter = painterResource(if (speaking) R.drawable.ic_stop else R.drawable.ic_volume_up),
                                contentDescription = stringResource(if (speaking) R.string.action_stop else R.string.action_listen),
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onFullScreen,
                            modifier = Modifier.size(44.dp),
                            shapes = IconButtonDefaults.animatedShapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_fullscreen),
                                contentDescription = stringResource(R.string.action_show),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                if (problem != null) {
                    item(key = "problem") { CaptionItem(spec, problem, color = MaterialTheme.colorScheme.error) }
                }
                if (entry.sourceLang != Languages.AUTO && entry.sourceLang != entry.targetLang) {
                    item(key = "reply") {
                        ActionItem(
                            spec = spec,
                            label = stringResource(R.string.action_reply),
                            onClick = onReply,
                            icon = R.drawable.ic_reply,
                            secondaryLabel = targetName,
                        )
                    }
                    item(key = "speak-source") {
                        ActionItem(
                            spec = spec,
                            label = stringResource(if (speakingText == entry.sourceText) R.string.action_stop else R.string.listen_original),
                            onClick = onSpeakSource,
                            icon = if (speakingText == entry.sourceText) R.drawable.ic_stop else R.drawable.ic_volume_up,
                            secondaryLabel = sourceName,
                        )
                    }
                }
            }

            failure != null && failureMessage != null -> {
                item(key = "failure") {
                    StateMessage(
                        icon = failureMessage.icon,
                        title = failureMessage.title,
                        body = failureMessage.body,
                        iconTint = MaterialTheme.colorScheme.error,
                        modifier = plainItem(spec),
                    )
                }
                if (failure.error == CloudError.NO_KEY || failure.error == CloudError.INVALID_KEY ||
                    failure.error == CloudError.KEY_RESTRICTED
                ) {
                    item(key = "key") {
                        ActionItem(spec, stringResource(R.string.api_key), onApiKey, icon = R.drawable.ic_key)
                    }
                }
            }

            else -> {
                item(key = "loading") {
                    Row(
                        modifier = plainItem(spec).padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.translating, targetName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The translation alone, as large as the screen allows, to hold out to the person you are
 * talking to. Short sentences fill the screen; long ones scroll.
 */
@Composable
fun FullScreenText(container: AppContainer, onBack: () -> Unit) {
    val state by container.translator.result.collectAsStateWithLifecycle()
    val text = (state as? ResultState.Done)?.entry?.translatedText
    if (text == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    FullScreenTextContent(text)
}

private const val FULL_SCREEN_MAX_SP = 46
private const val FULL_SCREEN_MIN_SP = 12
private val WHITESPACE = Regex("\\s+")

@Composable
fun FullScreenTextContent(text: String) {
    KeepScreenOn()
    val style = MaterialTheme.typography.displaySmall.copy(
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
    )
    if (text.length <= 120) {
        ScreenScaffold(timeText = {}) {
            // The square that fits inside the round screen.
            val inset = (LocalConfiguration.current.screenWidthDp * 0.146f).dp
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().padding(inset),
                contentAlignment = Alignment.Center,
            ) {
                val measurer = rememberTextMeasurer()
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val fitted = remember(text, width, height, style) {
                    fun sized(size: Int) = style.copy(fontSize = size.sp, lineHeight = (size * 1.14f).sp)
                    // A word cut in two is worse than smaller letters; scripts written without
                    // spaces break anywhere anyway.
                    val words = text.split(WHITESPACE).filter { word ->
                        word.isNotEmpty() && word.length <= 18 && word.none { Character.isIdeographic(it.code) }
                    }
                    val size = (FULL_SCREEN_MAX_SP downTo FULL_SCREEN_MIN_SP step 2).firstOrNull { candidate ->
                        val candidateStyle = sized(candidate)
                        words.all { measurer.measure(it, candidateStyle, softWrap = false, maxLines = 1).size.width <= width } &&
                            measurer.measure(text, candidateStyle, constraints = Constraints(maxWidth = width)).size.height <= height
                    } ?: FULL_SCREEN_MIN_SP
                    sized(size)
                }
                BasicText(text = text, style = fitted)
            }
        }
    } else {
        val scroll = rememberScrollState()
        val focus = remember { FocusRequester() }
        ScreenScaffold(scrollState = scroll, timeText = {}) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // The crown scrolls, as everywhere else in the app.
                    .requestFocusOnHierarchyActive()
                    .rotaryScrollable(RotaryScrollableDefaults.behavior(scroll), focus)
                    .verticalScroll(scroll),
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    text = text,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 44.dp),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
