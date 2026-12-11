package com.ddc.wear.translate.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.R
import com.ddc.wear.translate.data.Language
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.ui.components.ActionItem
import com.ddc.wear.translate.ui.components.CaptionItem
import com.ddc.wear.translate.ui.components.HeaderItem
import com.ddc.wear.translate.ui.components.ListScreen
import com.ddc.wear.translate.ui.components.SubHeaderItem
import com.ddc.wear.translate.ui.components.itemModifier
import com.ddc.wear.translate.ui.util.rememberTextInput
import java.text.Normalizer

/** Chooses the language to translate from ([forSource]) or into. */
@Composable
fun LanguagePickerScreen(container: AppContainer, forSource: Boolean, onDone: () -> Unit) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val languages by container.catalog.languages.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val search = rememberTextInput { query = it }
    val searchPrompt = stringResource(R.string.search_language)

    LanguagePickerContent(
        forSource = forSource,
        selected = if (forSource) settings.source else settings.target,
        recent = settings.recent.mapNotNull { code -> languages.firstOrNull { it.code == code } },
        languages = languages,
        query = query,
        onSearch = { search(searchPrompt) },
        onClearSearch = { query = "" },
        onChoose = { code ->
            if (forSource) container.choice.setSource(code) else container.choice.setTarget(code)
            onDone()
        },
    )
}

@Composable
fun LanguagePickerContent(
    forSource: Boolean,
    selected: String,
    recent: List<Language>,
    languages: List<Language>,
    query: String,
    onSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onChoose: (String) -> Unit,
) {
    val matches = remember(languages, query) {
        if (query.isBlank()) languages else languages.filter { it.matches(query) }
    }

    ListScreen { spec ->
        item(key = "title") {
            HeaderItem(spec, stringResource(if (forSource) R.string.translate_from else R.string.translate_to))
        }

        if (query.isBlank()) {
            item(key = "search") {
                ActionItem(spec, stringResource(R.string.search), onSearch, icon = R.drawable.ic_keyboard)
            }
            if (forSource) {
                item(key = "auto") {
                    LanguageRow(
                        spec = spec,
                        name = stringResource(R.string.detect_language),
                        selected = selected == Languages.AUTO,
                        onSelect = { onChoose(Languages.AUTO) },
                        icon = R.drawable.ic_auto_awesome,
                    )
                }
            }
            if (recent.isNotEmpty()) {
                item(key = "recent-header") { SubHeaderItem(spec, stringResource(R.string.recent_languages)) }
                items(recent.size, key = { "recent-${recent[it].code}" }) { index ->
                    val language = recent[index]
                    LanguageRow(spec, language.name, language.code == selected, { onChoose(language.code) })
                }
            }
            item(key = "all-header") { SubHeaderItem(spec, stringResource(R.string.all_languages)) }
        } else {
            item(key = "query") {
                ActionItem(
                    spec = spec,
                    label = "« $query »",
                    onClick = onClearSearch,
                    icon = R.drawable.ic_close,
                    secondaryLabel = stringResource(R.string.clear_search),
                    colors = ButtonDefaults.outlinedButtonColors(),
                )
            }
            if (matches.isEmpty()) {
                item(key = "none") { CaptionItem(spec, stringResource(R.string.no_language_found)) }
            }
        }

        items(matches.size, key = { matches[it].code }) { index ->
            val language = matches[index]
            LanguageRow(spec, language.name, language.code == selected, { onChoose(language.code) })
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.LanguageRow(
    spec: TransformationSpec,
    name: String,
    selected: Boolean,
    onSelect: () -> Unit,
    icon: Int? = null,
) {
    RadioButton(
        selected = selected,
        onSelect = onSelect,
        modifier = itemModifier(spec),
        transformation = SurfaceTransformation(spec),
        icon = icon?.let { id ->
            { Icon(painterResource(id), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize)) }
        },
        label = { Text(text = name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** "francais" finds "Français", "chin" finds both Chinese; accents and case do not matter. */
private fun Language.matches(query: String): Boolean {
    val wanted = query.fold()
    return name.fold().split(' ', '(', ')', '-').any { it.startsWith(wanted) } ||
        name.fold().contains(wanted) && wanted.length >= 3 ||
        code.equals(query.trim(), ignoreCase = true)
}

private fun String.fold(): String =
    Normalizer.normalize(trim().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
