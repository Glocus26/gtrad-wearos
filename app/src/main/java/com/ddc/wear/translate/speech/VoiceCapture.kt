package com.ddc.wear.translate.speech

import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.data.VoiceInput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the listening screen shows. */
sealed interface VoiceState {
    data object Idle : VoiceState

    data class Listening(
        val language: String,
        /** False until the microphone is really open. */
        val ready: Boolean = false,
        val partial: String = "",
        val level: Float = 0f,
        /** The user is done; the text is being worked out. */
        val processing: Boolean = false,
    ) : VoiceState

    /** The system's voice window is (to be) shown: only a screen can open it. */
    data class Dialog(val language: String) : VoiceState

    data class Failed(val language: String, val error: VoiceError, val cloud: CloudException? = null) : VoiceState
}

/** The ways of hearing the user, in the order they are tried. */
enum class VoiceRoute { WATCH, DIALOG, CLOUD }

/**
 * One microphone session at a time, through whichever recogniser works: the watch's own, the
 * system's voice window, or Google Cloud. In automatic mode a route that cannot do the job
 * (no recogniser, language not handled) hands over to the next one without the user noticing
 * more than a short delay.
 */
class VoiceCapture(
    private val watch: VoiceEngine,
    private val cloud: VoiceEngine,
    private val dialogAvailable: () -> Boolean,
    private val mode: () -> VoiceInput,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private var job: Job? = null
    private val stopSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var dialogAnswer: CompletableDeferred<String?>? = null

    /** The routes [start] would take now, in order. */
    fun routes(): List<VoiceRoute> = when (mode()) {
        VoiceInput.WATCH -> listOf(VoiceRoute.WATCH)
        VoiceInput.DIALOG -> listOf(VoiceRoute.DIALOG)
        VoiceInput.CLOUD -> listOf(VoiceRoute.CLOUD)
        VoiceInput.AUTO -> buildList {
            if (watch.isAvailable()) add(VoiceRoute.WATCH)
            if (dialogAvailable()) add(VoiceRoute.DIALOG)
            if (cloud.isAvailable()) add(VoiceRoute.CLOUD)
        }
    }

    /** True when the first route records the microphone itself and so needs the permission. */
    fun needsMicrophonePermission(): Boolean = routes().firstOrNull().let { it == VoiceRoute.WATCH || it == VoiceRoute.CLOUD }

    fun start(language: String, onResult: (String) -> Unit) {
        cancel()
        val plan = routes()
        _state.value = VoiceState.Listening(language)
        job = scope.launch {
            var failure = VoiceState.Failed(language, VoiceError.UNAVAILABLE)
            var index = 0
            while (index < plan.size) {
                val route = plan[index]
                val outcome = when (route) {
                    VoiceRoute.WATCH -> run(watch, language)
                    VoiceRoute.CLOUD -> run(cloud, language)
                    VoiceRoute.DIALOG -> askDialog(language)
                }
                when (outcome) {
                    is Outcome.Text -> {
                        _state.value = VoiceState.Idle
                        onResult(outcome.text)
                        return@launch
                    }
                    Outcome.Cancelled -> {
                        _state.value = VoiceState.Idle
                        return@launch
                    }
                    is Outcome.Failure -> {
                        failure = VoiceState.Failed(language, outcome.error, outcome.cloud)
                        // Only failures of the route itself are worth another route: silence,
                        // a refused permission or a dead network would fail there just the same.
                        val routeFailed = outcome.error == VoiceError.UNAVAILABLE ||
                            outcome.error == VoiceError.LANGUAGE || outcome.error == VoiceError.OTHER
                        if (!routeFailed) break
                        index++
                        // The system window uses the watch's recogniser: no better with languages.
                        if (outcome.error == VoiceError.LANGUAGE && plan.getOrNull(index) == VoiceRoute.DIALOG) index++
                        if (index < plan.size) _state.value = VoiceState.Listening(language)
                    }
                }
            }
            _state.value = failure
        }
    }

    /** "I have finished talking": ends the recording and delivers what was said. */
    fun stop() {
        stopSignal.tryEmit(Unit)
    }

    fun cancel() {
        job?.cancel()
        job = null
        dialogAnswer?.complete(null)
        dialogAnswer = null
        _state.value = VoiceState.Idle
    }

    /** Called by the screen once the system voice window has closed; null when it was dismissed. */
    fun onDialogResult(text: String?) {
        dialogAnswer?.complete(text?.trim()?.takeIf { it.isNotEmpty() })
    }

    /** Called by the screen when the microphone permission was refused. */
    fun onPermissionDenied(language: String) {
        cancel()
        _state.value = VoiceState.Failed(language, VoiceError.NO_PERMISSION)
    }

    /** Called by the screen when the system voice window could not be opened. */
    fun onDialogUnavailable() {
        dialogAnswer?.completeExceptionally(NoVoiceWindow())
    }

    /** Not a CancellationException (which is an IllegalStateException): must not look like one. */
    private class NoVoiceWindow : Exception()

    private sealed interface Outcome {
        data class Text(val text: String) : Outcome
        data class Failure(val error: VoiceError, val cloud: CloudException? = null) : Outcome
        data object Cancelled : Outcome
    }

    private suspend fun run(engine: VoiceEngine, language: String): Outcome {
        var outcome: Outcome = Outcome.Failure(VoiceError.OTHER)
        engine.listen(language, stopSignal).collect { event ->
            when (event) {
                VoiceEvent.Ready -> update { it.copy(ready = true) }
                is VoiceEvent.Level -> update { it.copy(ready = true, level = event.level) }
                is VoiceEvent.Partial -> update { it.copy(ready = true, partial = event.text) }
                VoiceEvent.Processing -> update { it.copy(processing = true, level = 0f) }
                is VoiceEvent.Final -> outcome = Outcome.Text(event.text)
                is VoiceEvent.Failed -> outcome = Outcome.Failure(event.error, event.cloud)
            }
        }
        return outcome
    }

    private suspend fun askDialog(language: String): Outcome {
        val answer = CompletableDeferred<String?>()
        dialogAnswer = answer
        _state.value = VoiceState.Dialog(language)
        return try {
            val text = answer.await()
            if (text == null) Outcome.Cancelled else Outcome.Text(text)
        } catch (e: NoVoiceWindow) {
            Outcome.Failure(VoiceError.UNAVAILABLE)
        } finally {
            dialogAnswer = null
        }
    }

    private inline fun update(change: (VoiceState.Listening) -> VoiceState.Listening) {
        (_state.value as? VoiceState.Listening)?.let { _state.value = change(it) }
    }
}
