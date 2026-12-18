package com.ddc.wear.translate.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonColors
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.R
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.data.Request
import com.ddc.wear.translate.speech.VoiceState
import com.ddc.wear.translate.ui.components.KeepScreenOn
import com.ddc.wear.translate.ui.components.StateMessage
import com.ddc.wear.translate.ui.components.plainItem
import com.ddc.wear.translate.ui.util.cloudMessage
import com.ddc.wear.translate.ui.util.rememberVoiceStarter
import com.ddc.wear.translate.ui.util.voiceMessage
import kotlinx.coroutines.launch

/** One thing said in a conversation, and what it means in the other language. */
data class Turn(
    val id: Long,
    /** True when said in the first language (the watch owner's, on the left). */
    val first: Boolean,
    val original: String,
    val translation: String? = null,
    /** The translation in Latin letters, when it is written in another script. */
    val romanized: String? = null,
    val failure: CloudException? = null,
)

/**
 * Two people, two languages, one watch: each side has its microphone button. What is said is
 * translated, shown and read aloud in the other language.
 */
@Composable
fun ConversationScreen(container: AppContainer) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val speaking by container.speaker.speaking.collectAsStateWithLifecycle()
    val languages by container.catalog.languages.collectAsStateWithLifecycle()
    val firstLanguage = container.dictationLanguage(settings.source)
    val secondLanguage = settings.target

    val capture = remember { container.newVoiceCapture() }
    val start = rememberVoiceStarter(capture)
    val voice by capture.state.collectAsStateWithLifecycle()
    val turns = remember { mutableStateListOf<Turn>() }
    var listeningFirst by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    DisposableEffect(capture) {
        onDispose {
            capture.cancel()
            container.speaker.stop()
        }
    }

    fun replace(id: Long, change: (Turn) -> Turn) {
        val index = turns.indexOfFirst { it.id == id }
        if (index >= 0) turns[index] = change(turns[index])
    }

    fun listen(first: Boolean) {
        val busy = voice is VoiceState.Listening || voice is VoiceState.Dialog
        if (busy && listeningFirst == first) {
            // Second tap on the same side: "I am done talking".
            capture.stop()
            return
        }
        container.speaker.stop()
        if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val from = if (first) firstLanguage else secondLanguage
        val into = if (first) secondLanguage else firstLanguage
        listeningFirst = first
        start(from) { text ->
            val id = System.nanoTime()
            turns += Turn(id, first, text)
            scope.launch {
                try {
                    val entry = container.translator.translate(Request(text, from, into))
                    replace(id) { it.copy(translation = entry.translatedText) }
                    if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    // A conversation is spoken: always read the translation to the other person.
                    container.speaker.speak(entry.translatedText, into)
                    container.romanizer.romanize(entry.translatedText, into)?.let { latin ->
                        replace(id) { it.copy(romanized = latin) }
                    }
                } catch (e: CloudException) {
                    replace(id) { it.copy(failure = e) }
                }
            }
        }
    }

    ConversationContent(
        firstLabel = Languages.shortLabel(firstLanguage),
        secondLabel = Languages.shortLabel(secondLanguage),
        firstName = languages.let { container.catalog.name(firstLanguage) },
        secondName = languages.let { container.catalog.name(secondLanguage) },
        turns = turns,
        voice = voice,
        listeningFirst = listeningFirst,
        speakingText = speaking,
        onFirst = { listen(true) },
        onSecond = { listen(false) },
        onTurn = { turn ->
            val text = turn.translation
            if (text != null) {
                if (speaking == text) {
                    container.speaker.stop()
                } else {
                    container.speaker.speak(text, if (turn.first) secondLanguage else firstLanguage)
                }
            }
        },
    )
}

@Composable
fun ConversationContent(
    firstLabel: String,
    secondLabel: String,
    firstName: String,
    secondName: String,
    turns: List<Turn>,
    voice: VoiceState,
    listeningFirst: Boolean?,
    speakingText: String?,
    onFirst: () -> Unit,
    onSecond: () -> Unit,
    onTurn: (Turn) -> Unit,
) {
    KeepScreenOn()
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val listening = voice as? VoiceState.Listening
    val failed = voice as? VoiceState.Failed
    val active = listening != null || voice is VoiceState.Dialog

    // Keep the latest words in view: all the way down, whatever the height of the last bubble.
    val rows = turns.size + (if (listening != null) 1 else 0) + (if (failed != null) 1 else 0)
    val last = turns.lastOrNull()
    LaunchedEffect(rows, listening?.partial, listening?.processing, last?.translation, last?.romanized, last?.failure) {
        if (rows > 0) {
            listState.scrollToItem(rows - 1)
            listState.scrollBy(10_000f)
        }
    }

    // No clock: like the listening screen, this one is all about what is being said.
    ScreenScaffold(scrollState = listState, timeText = {}) { contentPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            TransformingLazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = contentPadding.calculateTopPadding(),
                    // Room for the two microphones.
                    bottom = 70.dp,
                ),
                // Like a chat: what is new appears at the bottom, where a round screen is wide.
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
            ) {
                if (turns.isEmpty() && listening == null && failed == null) {
                    item(key = "empty") {
                        StateMessage(
                            icon = R.drawable.ic_forum,
                            title = "$firstName  ·  $secondName",
                            body = stringResource(R.string.conversation_hint),
                            modifier = plainItem(spec),
                        )
                    }
                }
                items(turns.size, key = { turns[it].id }) { index ->
                    val turn = turns[index]
                    TurnBubble(
                        turn = turn,
                        speaking = turn.translation != null && speakingText == turn.translation,
                        onClick = { onTurn(turn) },
                        modifier = plainItem(spec, clip = false),
                    )
                }
                if (listening != null) {
                    item(key = "listening") {
                        val hint = when {
                            listening.processing -> stringResource(R.string.voice_processing)
                            listening.partial.isNotBlank() -> listening.partial
                            listening.ready -> stringResource(R.string.voice_speak_now)
                            else -> stringResource(R.string.voice_starting)
                        }
                        Text(
                            text = hint,
                            modifier = plainItem(spec).padding(horizontal = 14.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (listeningFirst == false) TextAlign.End else TextAlign.Start,
                        )
                    }
                }
                if (failed != null) {
                    item(key = "failed") {
                        val cloud = failed.cloud
                        val message = if (cloud != null) {
                            cloudMessage(cloud.error, cloud.service)
                        } else {
                            voiceMessage(failed.error, if (listeningFirst == false) secondName else firstName)
                        }
                        Text(
                            text = "${message.title}. ${message.body}",
                            modifier = plainItem(spec).padding(horizontal = 14.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // The conversation fades out where the round screen gets too narrow for it...
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(34.dp)
                    .background(Brush.verticalGradient(0f to Color.Black, 0.3f to Color.Black, 1f to Color.Transparent)),
            )
            // ...and behind the microphones.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(78.dp)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black, 1f to Color.Black)),
            )
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SideButton(
                    label = firstLabel,
                    description = stringResource(R.string.speak_in, firstName),
                    listening = active && listeningFirst == true,
                    colors = ButtonDefaults.buttonColors(),
                    onClick = onFirst,
                )
                SideButton(
                    label = secondLabel,
                    description = stringResource(R.string.speak_in, secondName),
                    listening = active && listeningFirst == false,
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    onClick = onSecond,
                )
            }
        }
    }
}

@Composable
private fun SideButton(
    label: String,
    description: String,
    listening: Boolean,
    colors: ButtonColors,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.width(62.dp).height(44.dp).semantics { contentDescription = description },
        colors = colors,
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(if (listening) R.drawable.ic_stop else R.drawable.ic_mic),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(2.dp))
            Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** What was said (small) and its translation, on the side of whoever said it. */
@Composable
private fun TurnBubble(turn: Turn, speaking: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val container = if (turn.first) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    val content = if (turn.first) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    // Full width, told apart by their colour: a bubble pushed to one side of a round screen
    // loses its corner (and its first words) to the bezel.
    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(container)
                .clickable(enabled = turn.translation != null, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = turn.original,
                style = MaterialTheme.typography.bodySmall,
                color = content.copy(alpha = 0.72f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val failure = turn.failure
            when {
                turn.translation != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = turn.translation,
                            style = MaterialTheme.typography.bodyLarge,
                            color = content,
                            modifier = Modifier.weight(1f),
                        )
                        if (speaking) {
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                painter = painterResource(R.drawable.ic_volume_up),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = content,
                            )
                        }
                    }
                    if (turn.romanized != null) {
                        Text(
                            text = turn.romanized,
                            style = MaterialTheme.typography.bodySmall,
                            color = content.copy(alpha = 0.78f),
                        )
                    }
                }
                failure != null -> Text(
                    text = cloudMessage(failure.error, failure.service).title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                else -> CircularProgressIndicator(modifier = Modifier.padding(top = 4.dp).size(16.dp), strokeWidth = 2.dp)
            }
        }
    }
}
