package com.ddc.wear.translate.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.BuildConfig
import com.ddc.wear.translate.R
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.cloud.check
import com.ddc.wear.translate.data.ApiKeys
import com.ddc.wear.translate.data.KeySource
import com.ddc.wear.translate.data.Settings
import com.ddc.wear.translate.data.VoiceInput
import com.ddc.wear.translate.data.VoiceOutput
import com.ddc.wear.translate.ui.components.ActionItem
import com.ddc.wear.translate.ui.components.CaptionItem
import com.ddc.wear.translate.ui.components.HeaderItem
import com.ddc.wear.translate.ui.components.ListScreen
import com.ddc.wear.translate.ui.components.StateMessage
import com.ddc.wear.translate.ui.components.SubHeaderItem
import com.ddc.wear.translate.ui.components.SwitchItem
import com.ddc.wear.translate.ui.components.itemModifier
import com.ddc.wear.translate.ui.components.plainItem
import com.ddc.wear.translate.ui.util.apiName
import com.ddc.wear.translate.ui.util.cloudMessage
import com.ddc.wear.translate.ui.util.rememberPhoneInput
import com.ddc.wear.translate.ui.util.rememberTextInput
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    onVoiceInput: () -> Unit,
    onVoiceOutput: () -> Unit,
    onApiKey: () -> Unit,
    onOffline: (() -> Unit)? = null,
) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val key by container.apiKeys.key.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }

    SettingsContent(
        settings = settings,
        keySource = key.let { container.apiKeys.source },
        version = BuildConfig.VERSION_NAME,
        onChange = { change -> container.settings.update(change) },
        onVoiceInput = onVoiceInput,
        onVoiceOutput = onVoiceOutput,
        onApiKey = onApiKey,
        onOffline = onOffline,
        onClearHistory = { confirmClear = true },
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
fun SettingsContent(
    settings: Settings,
    keySource: KeySource,
    version: String,
    onChange: ((Settings) -> Settings) -> Unit,
    onVoiceInput: () -> Unit,
    onVoiceOutput: () -> Unit,
    onApiKey: () -> Unit,
    onOffline: (() -> Unit)?,
    onClearHistory: () -> Unit,
) {
    ListScreen { spec ->
        item(key = "title") { HeaderItem(spec, stringResource(R.string.settings)) }

        item(key = "voice-header") { SubHeaderItem(spec, stringResource(R.string.settings_voice)) }
        item(key = "auto-speak") {
            SwitchItem(
                spec = spec,
                label = stringResource(R.string.setting_auto_speak),
                checked = settings.autoSpeak,
                onCheckedChange = { value -> onChange { it.copy(autoSpeak = value) } },
                secondaryLabel = stringResource(R.string.setting_auto_speak_hint),
            )
        }
        item(key = "slow") {
            SwitchItem(
                spec = spec,
                label = stringResource(R.string.setting_slow_speech),
                checked = settings.slowSpeech,
                onCheckedChange = { value -> onChange { it.copy(slowSpeech = value) } },
            )
        }
        item(key = "voice-out") {
            ActionItem(
                spec = spec,
                label = stringResource(R.string.voice_output_setting),
                onClick = onVoiceOutput,
                icon = R.drawable.ic_record_voice_over,
                secondaryLabel = stringResource(settings.voiceOutput.label()),
            )
        }
        item(key = "voice-in") {
            ActionItem(
                spec = spec,
                label = stringResource(R.string.voice_input_setting),
                onClick = onVoiceInput,
                icon = R.drawable.ic_mic,
                secondaryLabel = stringResource(settings.voiceInput.label()),
            )
        }

        item(key = "general-header") { SubHeaderItem(spec, stringResource(R.string.settings_general)) }
        item(key = "haptics") {
            SwitchItem(
                spec = spec,
                label = stringResource(R.string.setting_haptics),
                checked = settings.haptics,
                onCheckedChange = { value -> onChange { it.copy(haptics = value) } },
            )
        }
        item(key = "keep-history") {
            SwitchItem(
                spec = spec,
                label = stringResource(R.string.setting_keep_history),
                checked = settings.keepHistory,
                onCheckedChange = { value -> onChange { it.copy(keepHistory = value) } },
            )
        }
        item(key = "clear") {
            ActionItem(spec, stringResource(R.string.clear_history), onClearHistory, icon = R.drawable.ic_delete_sweep)
        }
        if (onOffline != null) {
            item(key = "offline") {
                ActionItem(spec, stringResource(R.string.offline_languages), onOffline, icon = R.drawable.ic_download)
            }
        }
        item(key = "key") {
            ActionItem(
                spec = spec,
                label = stringResource(R.string.api_key),
                onClick = onApiKey,
                icon = R.drawable.ic_key,
                secondaryLabel = stringResource(keySource.label()),
            )
        }

        item(key = "about") {
            CaptionItem(spec, stringResource(R.string.about, version))
        }
    }
}

private fun VoiceInput.label(): Int = when (this) {
    VoiceInput.AUTO -> R.string.option_auto
    VoiceInput.WATCH -> R.string.option_watch
    VoiceInput.DIALOG -> R.string.option_dialog
    VoiceInput.CLOUD -> R.string.option_cloud
}

private fun VoiceOutput.label(): Int = when (this) {
    VoiceOutput.AUTO -> R.string.option_auto
    VoiceOutput.WATCH -> R.string.option_watch
    VoiceOutput.CLOUD -> R.string.option_cloud
}

private fun KeySource.label(): Int = when (this) {
    KeySource.NONE -> R.string.key_none
    KeySource.BUILT_IN -> R.string.key_built_in
    KeySource.TYPED -> R.string.key_typed
}

/** One of several: a title and a list of radio buttons, each with a line of explanation. */
data class Option(val label: String, val hint: String, val selected: Boolean, val onSelect: () -> Unit)

@Composable
fun OptionsContent(title: String, options: List<Option>, footnote: String? = null) {
    ListScreen { spec ->
        item(key = "title") { HeaderItem(spec, title) }
        items(options.size, key = { it }) { index ->
            val option = options[index]
            RadioButton(
                selected = option.selected,
                onSelect = option.onSelect,
                modifier = itemModifier(spec),
                transformation = SurfaceTransformation(spec),
                secondaryLabel = { Text(option.hint, maxLines = 4, overflow = TextOverflow.Ellipsis) },
                label = { Text(option.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            )
        }
        if (footnote != null) item(key = "footnote") { CaptionItem(spec, footnote) }
    }
}

@Composable
fun VoiceInputScreen(container: AppContainer) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    @Composable
    fun option(mode: VoiceInput, label: Int, hint: Int) = Option(
        label = stringResource(label),
        hint = stringResource(hint),
        selected = settings.voiceInput == mode,
        onSelect = { container.settings.update { it.copy(voiceInput = mode) } },
    )
    OptionsContent(
        title = stringResource(R.string.voice_input_setting),
        options = listOf(
            option(VoiceInput.AUTO, R.string.option_auto, R.string.voice_input_auto_hint),
            option(VoiceInput.WATCH, R.string.option_watch, R.string.voice_input_watch_hint),
            option(VoiceInput.DIALOG, R.string.option_dialog, R.string.voice_input_dialog_hint),
            option(VoiceInput.CLOUD, R.string.option_cloud, R.string.voice_input_cloud_hint),
        ),
        footnote = stringResource(R.string.cloud_speech_footnote, CloudService.SPEECH.apiName()),
    )
}

@Composable
fun VoiceOutputScreen(container: AppContainer) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    @Composable
    fun option(mode: VoiceOutput, label: Int, hint: Int) = Option(
        label = stringResource(label),
        hint = stringResource(hint),
        selected = settings.voiceOutput == mode,
        onSelect = { container.settings.update { it.copy(voiceOutput = mode) } },
    )
    OptionsContent(
        title = stringResource(R.string.voice_output_setting),
        options = listOf(
            option(VoiceOutput.AUTO, R.string.option_auto, R.string.voice_output_auto_hint),
            option(VoiceOutput.WATCH, R.string.option_watch, R.string.voice_output_watch_hint),
            option(VoiceOutput.CLOUD, R.string.option_cloud, R.string.voice_output_cloud_hint),
        ),
        footnote = stringResource(R.string.cloud_speech_footnote, CloudService.VOICE.apiName()),
    )
}

/** What testing the key found out about each service; absent = not tested yet. */
data class KeyTest(val running: Boolean = false, val results: Map<CloudService, CloudError?> = emptyMap())

/** Shows which API key is in use, lets the user type another one and test it. */
@Composable
fun ApiKeyScreen(container: AppContainer) {
    val key by container.apiKeys.key.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var test by remember { mutableStateOf(KeyTest()) }

    fun runTest() {
        if (!container.cloud.hasKey) return
        test = KeyTest(running = true)
        scope.launch {
            val results = LinkedHashMap<CloudService, CloudError?>()
            for (service in CloudService.entries) {
                results[service] = container.cloud.check(service)
                test = KeyTest(running = service != CloudService.entries.last(), results = results.toMap())
            }
            if (results[CloudService.TRANSLATION] == null) container.catalog.refreshIfStale()
        }
    }

    // Typing a key tests it straight away: that is the whole point of typing it.
    var typedNow by remember { mutableStateOf(false) }
    val typeKey = rememberTextInput { text ->
        container.apiKeys.setTyped(text)
        typedNow = true
    }
    LaunchedEffect(typedNow, key) {
        if (typedNow) {
            typedNow = false
            runTest()
        }
    }
    val prompt = stringResource(R.string.api_key)
    var confirmRemove by remember { mutableStateOf(false) }

    // Pasting on the phone: what comes back replaces the key only if it looks like one, so that
    // a slip there cannot cost the key already in place.
    var phone by remember { mutableStateOf(PhoneEntry.IDLE) }
    val askPhone = rememberPhoneInput(
        pageUrl = BuildConfig.KEY_PAGE_URL,
        onText = { text ->
            if (ApiKeys.looksValid(text)) {
                phone = PhoneEntry.IDLE
                container.apiKeys.setTyped(text)
                typedNow = true
            } else {
                phone = PhoneEntry.NOT_A_KEY
            }
        },
        onFailure = { phone = PhoneEntry.FAILED },
    )

    ApiKeyContent(
        keySource = key.let { container.apiKeys.source },
        maskedKey = mask(key),
        wellFormed = key.isBlank() || ApiKeys.looksValid(key),
        test = test,
        onType = { typeKey(prompt) },
        onTest = { runTest() },
        onRemove = { confirmRemove = true },
        phone = phone,
        onPhone = if (BuildConfig.KEY_PAGE_URL.isEmpty()) null else ({
            phone = PhoneEntry.WAITING
            askPhone()
        }),
    )

    // Forty characters typed on a watch are not to be lost to a slip of the finger.
    AlertDialog(
        visible = confirmRemove,
        onDismissRequest = { confirmRemove = false },
        icon = { DangerIcon(R.drawable.ic_delete) },
        title = { Text(stringResource(R.string.key_remove_title), textAlign = TextAlign.Center) },
        text = { Text(stringResource(R.string.key_remove_text), textAlign = TextAlign.Center) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    container.apiKeys.setTyped(null)
                    test = KeyTest()
                    confirmRemove = false
                },
                colors = dangerColors(),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { confirmRemove = false }) },
    )
}

private fun mask(key: String): String =
    if (key.length < 12) key.take(4) + "…" else key.take(6) + "…" + key.takeLast(4)

@Composable
fun ApiKeyContent(
    keySource: KeySource,
    maskedKey: String,
    wellFormed: Boolean,
    test: KeyTest,
    onType: () -> Unit,
    onTest: () -> Unit,
    onRemove: () -> Unit,
    phone: PhoneEntry = PhoneEntry.IDLE,
    /** Null when the key cannot be entered on the phone. */
    onPhone: (() -> Unit)? = null,
) {
    val listState = rememberTransformingLazyColumnState()
    // The verdict of a test appears above the button that started it: bring it into view.
    LaunchedEffect(test.running, test.results.size) {
        if (test.running || test.results.isNotEmpty()) listState.animateScrollToItem(1)
    }

    ListScreen(listState = listState) { spec ->
        item(key = "title") { HeaderItem(spec, stringResource(R.string.api_key)) }
        item(key = "status") {
            StateMessage(
                icon = R.drawable.ic_key,
                title = stringResource(
                    when (keySource) {
                        KeySource.NONE -> R.string.key_status_none
                        KeySource.BUILT_IN -> R.string.key_status_built_in
                        KeySource.TYPED -> R.string.key_status_typed
                    },
                ),
                body = if (keySource == KeySource.NONE) stringResource(R.string.key_status_none_body) else maskedKey,
                iconTint = if (keySource == KeySource.NONE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                modifier = plainItem(spec),
            )
        }
        if (!wellFormed) {
            item(key = "malformed") {
                CaptionItem(spec, stringResource(R.string.key_malformed), color = MaterialTheme.colorScheme.error)
            }
        }

        // One line per Google service, as the test goes along.
        test.results.forEach { (service, error) ->
            item(key = "test-${service.name}") {
                Row(
                    modifier = plainItem(spec).padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(if (error == null) R.drawable.ic_check else R.drawable.ic_close),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (error == null) {
                            stringResource(service.label())
                        } else {
                            stringResource(R.string.service_problem, stringResource(service.label()), cloudMessage(error, service).title)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (test.running) {
            item(key = "testing") {
                Row(modifier = plainItem(spec).padding(vertical = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 3.dp)
                }
            }
        }
        // The first failure, in full: it says what to do in the Cloud console.
        test.results.entries.firstOrNull { it.value != null }?.let { (service, error) ->
            item(key = "advice") { CaptionItem(spec, cloudMessage(error!!, service).body) }
        }

        // The phone comes first: forty characters are pasted there, and typed here.
        val needed = keySource == KeySource.NONE
        if (onPhone != null) {
            item(key = "phone") {
                ActionItem(
                    spec = spec,
                    label = stringResource(R.string.key_on_phone),
                    onClick = onPhone,
                    icon = R.drawable.ic_key,
                    colors = if (needed) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                )
            }
            phoneNote(phone)?.let { (text, isError) ->
                item(key = "phone-note") {
                    CaptionItem(
                        spec,
                        stringResource(text),
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "type") {
            ActionItem(
                spec = spec,
                label = stringResource(if (keySource == KeySource.TYPED) R.string.key_replace else R.string.key_type),
                onClick = onType,
                icon = R.drawable.ic_keyboard,
                colors = if (needed && onPhone == null) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
            )
        }
        if (keySource != KeySource.NONE) {
            item(key = "test") {
                ActionItem(spec, stringResource(R.string.key_test), onTest, icon = R.drawable.ic_refresh, enabled = !test.running)
            }
        }
        if (keySource == KeySource.TYPED) {
            item(key = "remove") {
                ActionItem(
                    spec = spec,
                    label = stringResource(R.string.key_remove),
                    onClick = onRemove,
                    icon = R.drawable.ic_delete,
                    colors = ButtonDefaults.outlinedButtonColors(),
                )
            }
        }
        item(key = "help") { CaptionItem(spec, stringResource(R.string.key_help)) }
    }
}

/** Where entering the key on the phone stands. */
enum class PhoneEntry { IDLE, WAITING, FAILED, NOT_A_KEY }

/** The line under the phone button, and whether it reports a problem. */
private fun phoneNote(phone: PhoneEntry): Pair<Int, Boolean>? = when (phone) {
    PhoneEntry.IDLE -> null
    PhoneEntry.WAITING -> R.string.key_phone_waiting to false
    PhoneEntry.FAILED -> R.string.key_phone_failed to true
    PhoneEntry.NOT_A_KEY -> R.string.key_malformed to true
}

private fun CloudService.label(): Int = when (this) {
    CloudService.TRANSLATION -> R.string.service_translation
    CloudService.SPEECH -> R.string.service_speech
    CloudService.VOICE -> R.string.service_voice
}
