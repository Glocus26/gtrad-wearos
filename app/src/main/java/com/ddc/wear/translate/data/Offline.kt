package com.ddc.wear.translate.data

import com.ddc.wear.translate.cloud.Translated
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Google's on-device translation models (ML Kit), behind an interface so that tests and the demo
 * can stand in for them. Codes are ML Kit's own: "fr", "zh", "he", "tl".
 */
interface OfflineModels {
    /** Every language that has a model. */
    val supported: Set<String>

    suspend fun downloaded(): Set<String>

    /** Returns once the model is on the watch; throws when it could not be fetched. */
    suspend fun download(code: String)

    suspend fun delete(code: String)

    /** Both models must be on the watch. */
    suspend fun translate(text: String, source: String, target: String): String

    /** The language [text] is written in, or null when that cannot be told. */
    suspend fun identify(text: String): String?
}

enum class ModelState { ABSENT, DOWNLOADING, READY, FAILED }

/**
 * The languages that can be translated without a connection: which ones are on the watch,
 * fetching and removing them, and translating with them.
 *
 * Codes are those of the rest of the app (Google Translate's: "zh-CN", "fil").
 */
class OfflineLanguages(
    private val models: OfflineModels,
    private val scope: CoroutineScope,
) : OfflineEngine {

    /** Every language with a model, in the app's codes. */
    val supported: Set<String> = models.supported.map(::fromModel).toSet()

    private val _states = MutableStateFlow<Map<String, ModelState>>(emptyMap())

    /** Languages missing from the map are [ModelState.ABSENT]. */
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    private var loaded = false

    fun state(code: String): ModelState = _states.value[Languages.normalize(code)] ?: ModelState.ABSENT

    /** Looks at what is on the watch. Cheap; called whenever the list is about to be shown. */
    fun refresh() {
        scope.launch { load() }
    }

    private suspend fun load() {
        val onWatch = attempt { models.downloaded() }?.map(::fromModel)?.toSet() ?: return
        loaded = true
        _states.update { current ->
            // What is being fetched (or just failed) keeps its state; the rest is what the watch says.
            val kept = current.filter { (code, state) ->
                code !in onWatch && (state == ModelState.DOWNLOADING || state == ModelState.FAILED)
            }
            kept + onWatch.associateWith { ModelState.READY }
        }
    }

    fun download(code: String) {
        val language = Languages.normalize(code)
        val model = toModel(language) ?: return
        if (state(language) == ModelState.DOWNLOADING || state(language) == ModelState.READY) return
        _states.update { it + (language to ModelState.DOWNLOADING) }
        scope.launch {
            val done = attempt { models.download(model) } != null
            _states.update { it + (language to if (done) ModelState.READY else ModelState.FAILED) }
        }
    }

    fun delete(code: String) {
        val language = Languages.normalize(code)
        val model = toModel(language) ?: return
        if (language in BUILT_IN) return
        _states.update { it - language }
        scope.launch {
            attempt { models.delete(model) }
            load()
        }
    }

    override suspend fun canTranslate(source: String?, target: String): Boolean {
        if (!loaded) load()
        // With "detect", the language is only known once the text is: translate() has the last word.
        return state(target) == ModelState.READY && (source == null || state(source) == ModelState.READY)
    }

    override suspend fun translate(text: String, source: String?, target: String): Translated {
        if (!loaded) load()
        val from = source?.let(Languages::normalize)
            ?: models.identify(text)?.let(::fromModel)
            ?: throw IllegalStateException("language not recognised")
        val to = Languages.normalize(target)
        check(state(from) == ModelState.READY && state(to) == ModelState.READY) { "model missing" }
        val translated = if (from == to) text else models.translate(text, toModel(from)!!, toModel(to)!!)
        return Translated(translated, detectedSource = from.takeIf { source == null })
    }

    private fun toModel(code: String): String? = (APP_TO_MODEL[code] ?: code).takeIf { it in models.supported }

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        /** Needs no download: every model translates to and from English. */
        val BUILT_IN = setOf("en")

        private val APP_TO_MODEL = mapOf("zh-CN" to "zh", "fil" to "tl")
        private val MODEL_TO_APP = APP_TO_MODEL.entries.associate { (app, model) -> model to app }

        fun fromModel(code: String): String = MODEL_TO_APP[code] ?: Languages.normalize(code)
    }
}
