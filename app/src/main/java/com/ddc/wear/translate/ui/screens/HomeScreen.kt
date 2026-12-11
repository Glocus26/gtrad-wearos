package com.ddc.wear.translate.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.R
import com.ddc.wear.translate.data.Entry
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.ui.components.ActionItem
import com.ddc.wear.translate.ui.components.EntryCard
import com.ddc.wear.translate.ui.components.ListScreen
import com.ddc.wear.translate.ui.components.SubHeaderItem
import com.ddc.wear.translate.ui.components.plainItem
import com.ddc.wear.translate.ui.util.rememberTextInput

/** The first screen: the two languages, and the three ways to start (talk, type, converse). */
@Composable
fun HomeScreen(
    container: AppContainer,
    onVoice: () -> Unit,
    onTranslateText: (String) -> Unit,
    onConversation: () -> Unit,
    onPickSource: () -> Unit,
    onPickTarget: () -> Unit,
    onOpenEntry: (Entry) -> Unit,
    onHistory: () -> Unit,
    onFavourites: () -> Unit,
    onSettings: () -> Unit,
    keyboardRequested: Boolean = false,
    onKeyboardRequestHandled: () -> Unit = {},
) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val history by container.history.state.collectAsStateWithLifecycle()
    // Read so that names follow the list fetched from Google.
    val languages by container.catalog.languages.collectAsStateWithLifecycle()

    val typePrompt = stringResource(R.string.type_prompt)
    val openKeyboard = rememberTextInput(onTranslateText)

    // The tile's keyboard shortcut.
    LaunchedEffect(keyboardRequested) {
        if (keyboardRequested) {
            onKeyboardRequestHandled()
            openKeyboard(typePrompt)
        }
    }

    val lastDetected = (container.translator.result.collectAsStateWithLifecycle().value as? com.ddc.wear.translate.data.ResultState.Done)
        ?.entry?.takeIf { it.detected }?.sourceLang

    HomeContent(
        sourceName = if (settings.source == Languages.AUTO) {
            stringResource(R.string.detect_short)
        } else {
            languages.let { container.catalog.name(settings.source) }
        },
        targetName = languages.let { container.catalog.name(settings.target) },
        recent = history.entries.filter { it.inHistory }.take(3),
        hasFavourites = history.entries.any { it.starred },
        onVoice = onVoice,
        onKeyboard = { openKeyboard(typePrompt) },
        onConversation = onConversation,
        onPickSource = onPickSource,
        onPickTarget = onPickTarget,
        onSwap = { container.choice.swap(lastDetected) },
        onOpenEntry = onOpenEntry,
        onHistory = onHistory,
        onFavourites = onFavourites,
        onSettings = onSettings,
    )
}

@Composable
fun HomeContent(
    sourceName: String,
    targetName: String,
    recent: List<Entry>,
    hasFavourites: Boolean,
    onVoice: () -> Unit,
    onKeyboard: () -> Unit,
    onConversation: () -> Unit,
    onPickSource: () -> Unit,
    onPickTarget: () -> Unit,
    onSwap: () -> Unit,
    onOpenEntry: (Entry) -> Unit,
    onHistory: () -> Unit,
    onFavourites: () -> Unit,
    onSettings: () -> Unit,
) {
    val speakLabel = stringResource(R.string.action_speak)
    val typeLabel = stringResource(R.string.action_type)
    val conversationLabel = stringResource(R.string.conversation)
    val swapLabel = stringResource(R.string.action_swap)
    val largeScreen = LocalConfiguration.current.screenWidthDp >= 225

    ListScreen { spec ->
        item(key = "brand") {
            Row(
                // Pushed down to where a round screen is wide enough for the longest name
                // ("Google Traduction"): higher up, the bezel cuts into the logo.
                modifier = plainItem(spec).padding(top = 10.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.logo_translate),
                    contentDescription = null,
                    modifier = Modifier.height(15.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(stringResource(R.string.brand_google)) }
                        append(' ')
                        append(stringResource(R.string.brand_product))
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }

        item(key = "languages") {
            Row(
                // Larger screens leave this row higher up, where a round screen is narrower.
                modifier = plainItem(spec).padding(horizontal = if (largeScreen) 14.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LanguagePill(sourceName, onPickSource, Modifier.weight(1f))
                IconButton(
                    onClick = onSwap,
                    modifier = Modifier.size(28.dp).semantics { contentDescription = swapLabel },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_swap_horiz),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LanguagePill(targetName, onPickTarget, Modifier.weight(1f))
            }
        }

        item(key = "actions") {
            Row(
                modifier = plainItem(spec).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onKeyboard,
                    modifier = Modifier.size(44.dp).semantics { contentDescription = typeLabel },
                    shapes = IconButtonDefaults.animatedShapes(),
                ) {
                    Icon(painterResource(R.drawable.ic_keyboard), contentDescription = null, modifier = Modifier.size(22.dp))
                }
                FilledIconButton(
                    onClick = onVoice,
                    modifier = Modifier.size(60.dp).semantics { contentDescription = speakLabel },
                    shapes = IconButtonDefaults.animatedShapes(),
                ) {
                    Icon(painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.size(30.dp))
                }
                FilledTonalIconButton(
                    onClick = onConversation,
                    modifier = Modifier.size(44.dp).semantics { contentDescription = conversationLabel },
                    shapes = IconButtonDefaults.animatedShapes(),
                ) {
                    Icon(painterResource(R.drawable.ic_forum), contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
        }

        if (recent.isNotEmpty()) {
            item(key = "recent-header") { SubHeaderItem(spec, stringResource(R.string.recent)) }
            items(recent.size, key = { recent[it].id }) { index ->
                val entry = recent[index]
                EntryCard(
                    entry = entry,
                    onClick = { onOpenEntry(entry) },
                    modifier = Modifier.transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                )
            }
            item(key = "history") {
                ActionItem(spec, stringResource(R.string.history), onHistory, icon = R.drawable.ic_history)
            }
        }
        if (hasFavourites) {
            item(key = "favourites") {
                ActionItem(spec, stringResource(R.string.favourites), onFavourites, icon = R.drawable.ic_star_filled)
            }
        }
        item(key = "settings") {
            ActionItem(spec, stringResource(R.string.settings), onSettings, icon = R.drawable.ic_settings)
        }
    }
}

/**
 * One side of the language pair: a compact tonal pill showing the language's name, in letters as
 * large as the name allows ("Thai" and "Chinese (Simplified)" both have to fit).
 */
@Composable
private fun LanguagePill(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        colors = ButtonDefaults.filledTonalButtonColors(),
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        val style = MaterialTheme.typography.labelMedium.copy(
            color = LocalContentColor.current,
            textAlign = TextAlign.Center,
            lineHeight = 1.15.em,
        )
        BasicText(
            text = name,
            modifier = Modifier.fillMaxWidth(),
            style = style,
            // One word stays on one line (and shrinks); several words may take two.
            maxLines = if (name.trim().contains(' ')) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
        )
    }
}
