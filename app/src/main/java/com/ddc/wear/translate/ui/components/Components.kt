package com.ddc.wear.translate.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonColors
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.ddc.wear.translate.R
import com.ddc.wear.translate.data.Entry
import com.ddc.wear.translate.data.Languages

/**
 * A scrolling screen in the Material 3 Expressive style: a [TransformingLazyColumn] whose items
 * scale and morph near the screen edges, with an optional edge-hugging button for the screen's
 * one main action.
 */
@Composable
fun ListScreen(
    modifier: Modifier = Modifier,
    listState: TransformingLazyColumnState = rememberTransformingLazyColumnState(),
    edgeButton: (@Composable BoxScope.() -> Unit)? = null,
    content: TransformingLazyColumnScope.(TransformationSpec) -> Unit,
) {
    val spec = rememberTransformationSpec()
    if (edgeButton != null) {
        ScreenScaffold(scrollState = listState, edgeButton = edgeButton, modifier = modifier) { contentPadding ->
            TransformingLazyColumn(state = listState, contentPadding = contentPadding) { content(spec) }
        }
    } else {
        ScreenScaffold(scrollState = listState, modifier = modifier) { contentPadding ->
            TransformingLazyColumn(state = listState, contentPadding = contentPadding) { content(spec) }
        }
    }
}

/** Standard modifier for a full-width list item taking part in the scroll transformation. */
@Composable
fun TransformingLazyColumnItemScope.itemModifier(spec: TransformationSpec): Modifier =
    Modifier
        .fillMaxWidth()
        .transformedHeight(this, spec)
        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)

/**
 * Modifier for list content that is not a Material surface (plain text, rows of icons): it
 * shrinks and fades near the screen edges exactly like the buttons around it.
 *
 * @param clip false for content that does not fill the row (a chat bubble on one side): the
 * rounded outline of the row would otherwise cut into it
 */
@Composable
fun TransformingLazyColumnItemScope.plainItem(spec: TransformationSpec, clip: Boolean = true): Modifier {
    val transformation = SurfaceTransformation(spec)
    return Modifier
        .fillMaxWidth()
        .transformedHeight(this, spec)
        .graphicsLayer {
            with(transformation) {
                applyContainerTransformation()
                applyContentTransformation()
            }
            if (!clip) this.clip = false
        }
}

@Composable
fun TransformingLazyColumnItemScope.HeaderItem(spec: TransformationSpec, text: String) {
    ListHeader(
        modifier = Modifier
            .fillMaxWidth()
            .transformedHeight(this, spec)
            .minimumVerticalContentPadding(
                top = ListHeaderDefaults.minimumTopListContentPadding,
                bottom = ListHeaderDefaults.minimumBottomListContentPadding,
            ),
        transformation = SurfaceTransformation(spec),
    ) {
        Text(text = text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun TransformingLazyColumnItemScope.SubHeaderItem(spec: TransformationSpec, text: String) {
    ListSubHeader(
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
    ) {
        Text(text = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Full-width pill button with an optional leading icon and secondary line. */
@Composable
fun TransformingLazyColumnItemScope.ActionItem(
    spec: TransformationSpec,
    label: String,
    onClick: () -> Unit,
    @DrawableRes icon: Int? = null,
    secondaryLabel: String? = null,
    secondaryColor: Color = Color.Unspecified,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    enabled: Boolean = true,
    labelMaxLines: Int = 3,
) {
    Button(
        onClick = onClick,
        modifier = itemModifier(spec),
        enabled = enabled,
        colors = colors,
        transformation = SurfaceTransformation(spec),
        icon = icon?.let { id ->
            { Icon(painterResource(id), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize)) }
        },
        secondaryLabel = secondaryLabel?.let { text ->
            { Text(text = text, color = secondaryColor, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        },
        label = { Text(text = label, maxLines = labelMaxLines, overflow = TextOverflow.Ellipsis) },
    )
}

/** An on/off setting. */
@Composable
fun TransformingLazyColumnItemScope.SwitchItem(
    spec: TransformationSpec,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    secondaryLabel: String? = null,
) {
    SwitchButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = itemModifier(spec),
        transformation = SurfaceTransformation(spec),
        secondaryLabel = secondaryLabel?.let { text ->
            { Text(text = text, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        },
        label = { Text(text = label, maxLines = 3, overflow = TextOverflow.Ellipsis) },
    )
}

/** Small centred explanatory text inside a list. */
@Composable
fun TransformingLazyColumnItemScope.CaptionItem(spec: TransformationSpec, text: String, color: Color = Color.Unspecified) {
    Text(
        text = text,
        modifier = plainItem(spec).padding(horizontal = 12.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color,
        textAlign = TextAlign.Center,
    )
}

/** Icon, title and optional explanation, for empty and error states. */
@Composable
fun StateMessage(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(28.dp), tint = iconTint)
        Spacer(Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (body != null) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * One past translation: the original in small print, the translation below it, and the two
 * languages. Used on the home screen, in the history and in the favourites.
 */
@Composable
fun EntryCard(
    entry: Entry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    transformation: SurfaceTransformation? = null,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        onLongClick = onLongClick,
        colors = CardDefaults.cardColors(),
        transformation = transformation,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${Languages.shortLabel(entry.sourceLang)} → ${Languages.shortLabel(entry.targetLang)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (entry.offline) {
                Icon(
                    painter = painterResource(R.drawable.ic_cloud_off),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
            }
            if (entry.starred) {
                Icon(
                    painter = painterResource(R.drawable.ic_star_filled),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        Text(
            text = entry.sourceText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = entry.translatedText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Keeps the display awake while the calling composable is on screen. */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
