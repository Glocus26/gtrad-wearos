package com.ddc.wear.translate.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.R
import com.ddc.wear.translate.data.Entry
import com.ddc.wear.translate.ui.components.ActionItem
import com.ddc.wear.translate.ui.components.CaptionItem
import com.ddc.wear.translate.ui.components.EntryCard
import com.ddc.wear.translate.ui.components.HeaderItem
import com.ddc.wear.translate.ui.components.ListScreen
import com.ddc.wear.translate.ui.components.StateMessage
import com.ddc.wear.translate.ui.components.plainItem

/** Past translations, or only the starred ones when [favourites] is set. */
@Composable
fun HistoryScreen(container: AppContainer, favourites: Boolean, onOpen: (Entry) -> Unit) {
    val history by container.history.state.collectAsStateWithLifecycle()
    val entries = history.entries.filter { if (favourites) it.starred else it.inHistory }

    var toRemove by remember { mutableStateOf<Entry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    HistoryContent(
        favourites = favourites,
        entries = entries,
        onOpen = onOpen,
        onLongClick = { toRemove = it },
        onClear = { confirmClear = true },
    )

    val removing = toRemove
    AlertDialog(
        visible = removing != null,
        onDismissRequest = { toRemove = null },
        icon = { DangerIcon(R.drawable.ic_delete) },
        title = {
            Text(
                text = stringResource(if (favourites) R.string.remove_favourite_title else R.string.remove_entry_title),
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Text(text = removing?.sourceText.orEmpty(), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    removing?.let { container.history.remove(it.id, fromFavourites = favourites) }
                    container.translator.refreshFromHistory()
                    toRemove = null
                },
                colors = dangerColors(),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { toRemove = null }) },
    )

    AlertDialog(
        visible = confirmClear,
        onDismissRequest = { confirmClear = false },
        icon = { DangerIcon(R.drawable.ic_delete_sweep) },
        title = { Text(stringResource(R.string.clear_history_title), textAlign = TextAlign.Center) },
        text = { Text(stringResource(R.string.clear_history_text), textAlign = TextAlign.Center) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    container.history.clearHistory()
                    container.translator.refreshFromHistory()
                    confirmClear = false
                },
                colors = dangerColors(),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { confirmClear = false }) },
    )
}

@Composable
fun HistoryContent(
    favourites: Boolean,
    entries: List<Entry>,
    onOpen: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    onClear: () -> Unit,
) {
    ListScreen { spec ->
        item(key = "title") {
            HeaderItem(spec, stringResource(if (favourites) R.string.favourites else R.string.history))
        }
        if (entries.isEmpty()) {
            item(key = "empty") {
                StateMessage(
                    icon = if (favourites) R.drawable.ic_star else R.drawable.ic_history,
                    title = stringResource(if (favourites) R.string.favourites_empty else R.string.history_empty),
                    body = stringResource(if (favourites) R.string.favourites_empty_body else R.string.history_empty_body),
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = plainItem(spec),
                )
            }
        }
        items(entries.size, key = { entries[it].id }) { index ->
            val entry = entries[index]
            EntryCard(
                entry = entry,
                onClick = { onOpen(entry) },
                onLongClick = { onLongClick(entry) },
                modifier = Modifier.transformedHeight(this, spec).animateItem(),
                transformation = SurfaceTransformation(spec),
            )
        }
        if (entries.isNotEmpty()) {
            item(key = "hint") { CaptionItem(spec, stringResource(R.string.long_press_to_remove)) }
            if (!favourites) {
                item(key = "clear") {
                    ActionItem(
                        spec = spec,
                        label = stringResource(R.string.clear_history),
                        onClick = onClear,
                        icon = R.drawable.ic_delete_sweep,
                        colors = ButtonDefaults.outlinedButtonColors(),
                    )
                }
            }
        }
    }
}

@Composable
internal fun DangerIcon(icon: Int) {
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        tint = MaterialTheme.colorScheme.error,
    )
}

@Composable
internal fun dangerColors() = IconButtonDefaults.filledIconButtonColors(
    containerColor = MaterialTheme.colorScheme.error,
    contentColor = MaterialTheme.colorScheme.onError,
)
