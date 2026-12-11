package com.ddc.wear.translate.data

import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.cloud.Translated
import com.ddc.wear.translate.cloud.TranslationEngine
import com.ddc.wear.translate.speech.Speaker
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the user asked for: [source] may be [Languages.AUTO]. */
data class Request(val text: String, val source: String, val target: String)

/** What the result screen shows. */
sealed interface ResultState {
    val request: Request

    data class Loading(override val request: Request) : ResultState
    data class Done(override val request: Request, val entry: Entry) : ResultState
    data class Failed(override val request: Request, val error: CloudError, val service: CloudService) : ResultState
}

/** Translation on the watch itself, for when Google's servers cannot be reached. */
interface OfflineEngine {
    /** True when this pair can be translated right now without a connection. */
    suspend fun canTranslate(source: String?, target: String): Boolean

    suspend fun translate(text: String, source: String?, target: String): Translated
}

/**
 * Runs translations, files them in the history and holds the one on screen. Lives as long as the
 * app, so a translation started on one screen is still there when the next one opens.
 */
class Translator(
    private val engine: () -> TranslationEngine,
    private val history: HistoryStore,
    private val settings: JsonStore<Settings>,
    private val speaker: () -> Speaker,
    private val scope: CoroutineScope,
    private val offline: () -> OfflineEngine? = { null },
    private val isOnline: () -> Boolean = { true },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _result = MutableStateFlow<ResultState?>(null)
    val result: StateFlow<ResultState?> = _result.asStateFlow()

    private var job: Job? = null
    private var lastId = 0L

    /** Translates [request] for the result screen, then reads it aloud if asked to. */
    fun submit(request: Request, speak: Boolean = settings.value.autoSpeak) {
        job?.cancel()
        speaker().stop()
        val clean = request.copy(text = request.text.trim().take(MAX_LENGTH))
        _result.value = ResultState.Loading(clean)
        job = scope.launch {
            try {
                val entry = translate(clean)
                _result.value = ResultState.Done(clean, entry)
                if (speak) speaker().speak(entry.translatedText, entry.targetLang)
            } catch (e: CloudException) {
                _result.value = ResultState.Failed(clean, e.error, e.service)
            }
        }
    }

    /** Translates and files the result. Throws [CloudException]. */
    suspend fun translate(request: Request): Entry {
        val source = request.source.takeUnless { it == Languages.AUTO || it.isBlank() }
        val local = offline()
        /** The watch's own translation, or null when it has none to offer for this request. */
        suspend fun onWatch(): Translated? = try {
            if (local != null && local.canTranslate(source, request.target)) {
                local.translate(request.text, source, request.target)
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        // Without a connection the watch goes first: no point waiting for a timeout.
        var usedOffline = false
        val early = if (isOnline()) null else onWatch()
        val translated = early?.also { usedOffline = true } ?: try {
            engine().translate(request.text, source, request.target)
        } catch (e: CloudException) {
            // Whatever went wrong with Google, a translation made on the watch beats none.
            val rescue = (if (isOnline()) onWatch() else null) ?: throw e
            usedOffline = true
            rescue
        }
        lastId = maxOf(lastId + 1, now())
        val entry = Entry(
            id = lastId,
            sourceLang = source ?: translated.detectedSource ?: Languages.AUTO,
            targetLang = request.target,
            sourceText = request.text,
            translatedText = translated.text,
            detected = source == null,
            offline = usedOffline,
            time = now(),
        )
        return history.record(entry, keepHistory = settings.value.keepHistory)
    }

    /** Puts an entry of the history back on the result screen. */
    fun show(entry: Entry) {
        job?.cancel()
        speaker().stop()
        _result.value = ResultState.Done(Request(entry.sourceText, entry.sourceLang, entry.targetLang), entry)
    }

    fun retry() {
        (_result.value as? ResultState.Failed)?.let { submit(it.request) }
    }

    fun toggleStar() {
        val done = _result.value as? ResultState.Done ?: return
        _result.value = done.copy(entry = history.setStarred(done.entry, !done.entry.starred))
    }

    /** Keeps the screen in step when the entry it shows is changed or removed elsewhere. */
    fun refreshFromHistory() {
        val done = _result.value as? ResultState.Done ?: return
        history.find(done.entry.id)?.let { _result.value = done.copy(entry = it) }
    }

    companion object {
        /** Far beyond anything dictated to a watch; keeps a runaway paste within Google's limits. */
        const val MAX_LENGTH = 5000
    }
}

/** Language choices, kept in the settings. */
class LanguageChoice(private val settings: JsonStore<Settings>, private val deviceLanguage: () -> String) {

    /** Picks sensible languages on first launch: the watch's language, into English. */
    fun ensureDefaults() {
        settings.update { current ->
            if (current.source.isNotBlank() && current.target.isNotBlank()) return@update current
            val device = deviceLanguage()
            current.copy(
                source = current.source.ifBlank { device },
                target = current.target.ifBlank { if (device == "en") "es" else "en" },
            )
        }
    }

    fun setSource(code: String) {
        settings.update { current ->
            // Choosing the target as source means "the other way round".
            val target = if (code == current.target) fallbackOther(code, current.source) else current.target
            current.copy(source = code, target = target, recent = remember(current.recent, code))
        }
    }

    fun setTarget(code: String) {
        settings.update { current ->
            val source = if (code == current.source) fallbackOther(code, current.target) else current.source
            current.copy(source = source, target = code, recent = remember(current.recent, code))
        }
    }

    /** Exchanges both sides. With "detect", the detected language (if known) becomes the target. */
    fun swap(detected: String? = null) {
        settings.update { current ->
            val newTarget = if (current.source == Languages.AUTO) {
                detected?.takeIf { it != Languages.AUTO } ?: fallbackOther(current.target, deviceLanguage())
            } else {
                current.source
            }
            current.copy(source = current.target, target = newTarget)
        }
    }

    private fun fallbackOther(taken: String, preferred: String): String {
        val candidates = listOf(preferred, deviceLanguage(), "en", "es", "fr")
        return candidates.first { it != taken && it != Languages.AUTO && it.isNotBlank() }
    }

    private fun remember(recent: List<String>, code: String): List<String> =
        if (code == Languages.AUTO) recent else (listOf(code) + recent.filterNot { it == code }).take(MAX_RECENT)

    private companion object {
        const val MAX_RECENT = 5
    }
}
