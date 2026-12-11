package com.ddc.wear.translate.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.cloud.GoogleCloud
import com.ddc.wear.translate.cloud.string
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.data.Settings
import com.ddc.wear.translate.data.VoiceOutput
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Why nothing (or nothing audible) came out of the speaker. */
sealed interface SpeakProblem {
    /** Neither the watch nor Google Cloud has a voice for this language. */
    data class NoVoice(val language: String) : SpeakProblem

    /** The media volume of the watch is at zero. */
    data object Muted : SpeakProblem

    /** Google Cloud Text-to-Speech was needed and answered with an error. */
    data class Cloud(val exception: CloudException) : SpeakProblem
}

/** Reads text aloud. */
interface Speaker {
    /** The text being read right now, or null. */
    val speaking: StateFlow<String?>

    /** Things worth telling the user, as they happen. */
    val problems: SharedFlow<SpeakProblem>

    fun speak(text: String, language: String)
    fun stop()

    /** Gets the voices ready, so that the first sentence does not wait for them. */
    fun warmUp() = Unit
}

/**
 * The voices of the watch (Google's text-to-speech engine on a Pixel Watch), with Google Cloud
 * Text-to-Speech for the languages the watch has no voice for.
 * https://cloud.google.com/text-to-speech/docs/reference/rest/v1/text/synthesize
 */
class WatchSpeaker(
    private val context: Context,
    private val cloud: GoogleCloud,
    private val settings: () -> Settings,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : Speaker {
    private val _speaking = MutableStateFlow<String?>(null)
    override val speaking: StateFlow<String?> = _speaking.asStateFlow()

    private val _problems = MutableSharedFlow<SpeakProblem>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val problems: SharedFlow<SpeakProblem> = _problems.asSharedFlow()

    private var engine: CompletableDeferred<TextToSpeech?>? = null

    /** The watch's engine once it has started. */
    @Volatile
    private var ready: TextToSpeech? = null
    private var player: MediaPlayer? = null
    private var job: Job? = null

    /** Counts sentences: a callback about an older one must not touch the state. */
    @Volatile
    private var utterance = 0

    override fun warmUp() {
        engine()
    }

    override fun speak(text: String, language: String) {
        stop()
        if (text.isBlank()) return
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            _problems.tryEmit(SpeakProblem.Muted)
        }
        val current = settings()
        _speaking.value = text
        job = scope.launch {
            val tts = if (current.voiceOutput == VoiceOutput.CLOUD) null else withTimeoutOrNull(ENGINE_TIMEOUT_MS) { engine().await() }
            val locale = Locale.forLanguageTag(Languages.speechTag(language))
            val watchHasVoice = tts != null &&
                runCatching { tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)

            when {
                watchHasVoice && sayWithWatch(tts, text, locale, current.slowSpeech) -> Unit
                current.voiceOutput != VoiceOutput.WATCH && cloud.hasKey -> sayWithCloud(text, language, current.slowSpeech)
                else -> {
                    _speaking.value = null
                    _problems.tryEmit(SpeakProblem.NoVoice(language))
                }
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        utterance++
        ready?.let { runCatching { it.stop() } }
        releasePlayer()
        _speaking.value = null
    }

    private fun engine(): CompletableDeferred<TextToSpeech?> {
        engine?.let { return it }
        val starting = CompletableDeferred<TextToSpeech?>()
        engine = starting
        var tts: TextToSpeech? = null
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                val created = tts
                if (status == TextToSpeech.SUCCESS && created != null) {
                    created.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    ready = created
                    starting.complete(created)
                } else {
                    starting.complete(null)
                }
            }
        } catch (e: Exception) {
            starting.complete(null)
        }
        return starting
    }

    /** False when the watch's engine turned the sentence down after all. */
    private fun sayWithWatch(tts: TextToSpeech, text: String, locale: Locale, slow: Boolean): Boolean {
        val id = "u${++utterance}"
        val mine = utterance
        return try {
            if (tts.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) return false
            tts.setSpeechRate(if (slow) SLOW_RATE else 1f)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) = finished()

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finished()

                override fun onError(utteranceId: String?, errorCode: Int) = finished()

                override fun onStop(utteranceId: String?, interrupted: Boolean) = finished()

                private fun finished() {
                    if (utterance == mine) _speaking.value = null
                }
            })
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) == TextToSpeech.SUCCESS
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun sayWithCloud(text: String, language: String, slow: Boolean) {
        val mine = ++utterance
        val body = buildJsonObject {
            putJsonObject("input") { put("text", text) }
            putJsonObject("voice") { put("languageCode", Languages.cloudVoiceTag(language)) }
            putJsonObject("audioConfig") {
                put("audioEncoding", "MP3")
                put("speakingRate", if (slow) SLOW_RATE.toDouble() else 1.0)
            }
        }
        val file = try {
            val answer = cloud.post(CloudService.VOICE, "/v1/text:synthesize", body)
            val encoded = answer["audioContent"].string().orEmpty()
            if (encoded.isEmpty()) null else withContext(io) {
                File(context.cacheDir, "speech.mp3").apply { writeBytes(Base64.decode(encoded, Base64.DEFAULT)) }
            }
        } catch (e: CloudException) {
            if (utterance == mine) {
                _speaking.value = null
                // "Bad request" here means Google has no voice for this language either.
                _problems.tryEmit(
                    if (e.error == CloudError.BAD_REQUEST) SpeakProblem.NoVoice(language) else SpeakProblem.Cloud(e),
                )
            }
            return
        }
        if (utterance != mine) return
        if (file == null) {
            _speaking.value = null
            _problems.tryEmit(SpeakProblem.NoVoice(language))
            return
        }
        try {
            val created = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener { if (utterance == mine) { releasePlayer(); _speaking.value = null } }
                setOnErrorListener { _, _, _ -> if (utterance == mine) { releasePlayer(); _speaking.value = null }; true }
                prepare()
            }
            player = created
            created.start()
        } catch (e: Exception) {
            releasePlayer()
            _speaking.value = null
            _problems.tryEmit(SpeakProblem.NoVoice(language))
        }
    }

    private fun releasePlayer() {
        player?.let { runCatching { it.release() } }
        player = null
    }

    private companion object {
        const val SLOW_RATE = 0.65f
        const val ENGINE_TIMEOUT_MS = 4_000L
    }
}
