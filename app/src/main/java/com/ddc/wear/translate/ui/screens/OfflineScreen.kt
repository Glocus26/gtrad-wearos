package com.ddc.wear.translate.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.R
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.data.ModelState
import com.ddc.wear.translate.data.OfflineLanguages
import com.ddc.wear.translate.ui.components.CaptionItem
import com.ddc.wear.translate.ui.components.HeaderItem
import com.ddc.wear.translate.ui.components.ListScreen
import com.ddc.wear.translate.ui.components.itemModifier

/** One language of the offline list. */
data class OfflineRow(
    val code: String,
    val name: String,
    val state: ModelState,
    /** English: part of every model, neither downloaded nor removed. */
    val builtIn: Boolean = false,
)

/**
 * The languages that can be kept on the watch, to translate without a connection: tap one to
 * download it, tap it again to remove it.
 */
@Composable
fun OfflineScreen(container: AppContainer) {
    val offline = container.offline ?: return
    val states by offline.states.collectAsStateWithLifecycle()
    val languages by container.catalog.languages.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<OfflineRow?>(null) }

    LaunchedEffect(offline) { offline.refresh() }

    // The order is settled once, when the screen opens (the languages in use first): a row must
    // not run away from under the finger the moment its download starts.
    val settings = container.settings.value
    val order = remember(languages, states.isEmpty()) {
        val preferred = (listOf(settings.source, settings.target) + settings.recent).map(Languages::normalize)
        languages
            .filter { Languages.normalize(it.code) in offline.supported }
            .distinctBy { Languages.normalize(it.code) }
            .sortedBy { language ->
                val code = Languages.normalize(language.code)
                when {
                    offline.state(code) == ModelState.READY && code !in OfflineLanguages.BUILT_IN -> 0
                    code in preferred -> 1
                    else -> 2
                }
            }
    }
    val rows = order.map { language ->
        val code = Languages.normalize(language.code)
        OfflineRow(code, language.name, states[code] ?: ModelState.ABSENT, builtIn = code in OfflineLanguages.BUILT_IN)
    }

    OfflineContent(
        rows = rows,
        onTap = { row ->
            when (row.state) {
                ModelState.ABSENT, ModelState.FAILED -> offline.download(row.code)
                ModelState.READY -> if (!row.builtIn) removing = row
                ModelState.DOWNLOADING -> Unit
            }
        },
    )

    // Kept while the dialog fades out, so that its title does not go blank.
    var lastRemoving by remember { mutableStateOf<OfflineRow?>(null) }
    removing?.let { lastRemoving = it }
    AlertDialog(
        visible = removing != null,
        onDismissRequest = { removing = null },
        icon = { DangerIcon(R.drawable.ic_delete) },
        title = {
            Text(stringResource(R.string.offline_remove_title, lastRemoving?.name.orEmpty()), textAlign = TextAlign.Center)
        },
        text = { Text(stringResource(R.string.offline_remove_text), textAlign = TextAlign.Center) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    removing?.let { offline.delete(it.code) }
                    removing = null
                },
                colors = dangerColors(),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { removing = null }) },
    )
}

@Composable
fun OfflineContent(rows: List<OfflineRow>, onTap: (OfflineRow) -> Unit) {
    ListScreen { spec ->
        item(key = "title") { HeaderItem(spec, stringResource(R.string.offline_languages)) }
        item(key = "hint") { CaptionItem(spec, stringResource(R.string.offline_hint)) }
        items(rows.size, key = { rows[it].code }) { index ->
            val row = rows[index]
            OfflineLanguageRow(spec, row) { onTap(row) }
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.OfflineLanguageRow(spec: TransformationSpec, row: OfflineRow, onClick: () -> Unit) {
    val ready = row.state == ModelState.READY
    val status = when {
        row.builtIn && ready -> stringResource(R.string.offline_built_in)
        ready -> stringResource(R.string.offline_ready)
        row.state == ModelState.DOWNLOADING -> stringResource(R.string.offline_downloading)
        row.state == ModelState.FAILED -> stringResource(R.string.offline_failed)
        else -> null
    }
    val download = stringResource(R.string.offline_download, row.name)
    Button(
        onClick = onClick,
        modifier = itemModifier(spec).then(
            if (row.state == ModelState.ABSENT) Modifier.semantics { contentDescription = download } else Modifier,
        ),
        // What is on the watch stands out; the rest waits quietly.
        colors = if (ready) ButtonDefaults.filledVariantButtonColors() else ButtonDefaults.filledTonalButtonColors(),
        transformation = SurfaceTransformation(spec),
        icon = {
            when (row.state) {
                ModelState.DOWNLOADING ->
                    CircularProgressIndicator(modifier = Modifier.size(ButtonDefaults.IconSize), strokeWidth = 3.dp)
                else -> Icon(
                    painter = painterResource(
                        when (row.state) {
                            ModelState.READY -> R.drawable.ic_download_done
                            ModelState.FAILED -> R.drawable.ic_error
                            else -> R.drawable.ic_download
                        },
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                    tint = if (row.state == ModelState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        secondaryLabel = status?.let { text ->
            {
                Text(
                    text = text,
                    color = if (row.state == ModelState.FAILED) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        label = { Text(text = row.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}
