package com.ddc.wear.translate.speech

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.cloud.GoogleCloud
import com.ddc.wear.translate.cloud.string
import com.ddc.wear.translate.data.Languages
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What a microphone session reports, in order. */
sealed interface VoiceEvent {
    /** The microphone is open. */
    data object Ready : VoiceEvent

    /** How loud the voice is right now, from 0 to 1. */
    data class Level(val level: Float) : VoiceEvent

    /** What has been understood so far. */
    data class Partial(val text: String) : VoiceEvent

    /** The user stopped talking; the final text is on its way. */
    data object Processing : VoiceEvent

    data class Final(val text: String) : VoiceEvent
    data class Failed(val error: VoiceError, val cloud: CloudException? = null) : VoiceEvent
}

enum class VoiceError {
    /** Nothing was said, or nothing understood. */
    NO_SPEECH,
    NO_PERMISSION,
    NETWORK,
    /** The recogniser does not handle this language. */
    LANGUAGE,
    /** There is no recogniser, or it refused to start. */
    UNAVAILABLE,
    /** Google Cloud Speech-to-Text answered with an error (see the attached exception). */
    CLOUD,
    OTHER,
}

/** Turns speech into text. Collecting [listen] opens the microphone; cancelling closes it. */
interface VoiceEngine {
    fun isAvailable(): Boolean

    /**
     * @param language a translation language code ("fr", "zh-CN")
     * @param stop emits when the user says they are done, to get the result without waiting for
     * a silence
     */
    fun listen(language: String, stop: Flow<Unit>): Flow<VoiceEvent>
}

/** The speech recogniser built into the watch (Google's, on a Pixel Watch). */
class WatchVoiceEngine(private val context: Context) : VoiceEngine {

    override fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    override fun listen(language: String, stop: Flow<Unit>): Flow<VoiceEvent> = callbackFlow {
        val recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            trySend(VoiceEvent.Failed(VoiceError.UNAVAILABLE))
            close()
            return@callbackFlow
        }
        var heard = ""
        var finished = false

        fun finish(event: VoiceEvent) {
            if (finished) return
            finished = true
            trySend(event)
            close()
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                trySend(VoiceEvent.Ready)
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) {
                // Google's recogniser reports roughly -2 dB (silence) to 10 dB (loud voice).
                trySend(VoiceEvent.Level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                if (!finished) trySend(VoiceEvent.Processing)
            }

            override fun onError(error: Int) {
                // "No match" after words were already shown: keep those words.
                val soft = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (soft && heard.isNotBlank()) finish(VoiceEvent.Final(heard)) else finish(VoiceEvent.Failed(errorOf(error)))
            }

            override fun onResults(results: Bundle?) {
                val text = results?.best().orEmpty().ifBlank { heard }
                finish(if (text.isBlank()) VoiceEvent.Failed(VoiceError.NO_SPEECH) else VoiceEvent.Final(text))
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.best().orEmpty()
                if (text.isNotBlank()) {
                    heard = text
                    trySend(VoiceEvent.Partial(text))
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val tag = Languages.speechTag(language)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        try {
            recognizer.startListening(intent)
        } catch (e: SecurityException) {
            finish(VoiceEvent.Failed(VoiceError.NO_PERMISSION))
        } catch (e: Exception) {
            finish(VoiceEvent.Failed(VoiceError.UNAVAILABLE))
        }

        val stopper = launch {
            stop.first()
            if (!finished) {
                trySend(VoiceEvent.Processing)
                runCatching { recognizer.stopListening() }
            }
        }
        awaitClose {
            stopper.cancel()
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }
    }.flowOn(Dispatchers.Main.immediate)

    private fun Bundle.best(): String? =
        getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()

    private fun errorOf(code: Int): VoiceError = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceError.NO_SPEECH
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceError.NO_PERMISSION
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> VoiceError.NETWORK
        ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> VoiceError.LANGUAGE
        else -> VoiceError.OTHER
    }

    private companion object {
        // SpeechRecognizer.ERROR_LANGUAGE_* exist from API 31; the values are stable.
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}

/**
 * Google Cloud Speech-to-Text: records the microphone here, sends the audio once the user stops
 * talking. Handles every language of the API with the same key as the translation, so it backs
 * up the watch's recogniser for the languages that one lacks.
 * https://cloud.google.com/speech-to-text/docs/reference/rest/v1/speech/recognize
 */
class CloudVoiceEngine(
    private val cloud: GoogleCloud,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : VoiceEngine {

    override fun isAvailable(): Boolean = cloud.hasKey

    @SuppressLint("MissingPermission") // checked by the screen before listening starts
    override fun listen(language: String, stop: Flow<Unit>): Flow<VoiceEvent> = flow {
        val stopped = AtomicBoolean(false)
        val audio: ByteArray? = kotlinx.coroutines.coroutineScope {
            val stopper = launch { stop.first(); stopped.set(true) }
            try {
                record(stopped) { emit(it) }
            } finally {
                stopper.cancel()
            }
        }
        if (audio == null) return@flow

        emit(VoiceEvent.Processing)
        val body = buildJsonObject {
            putJsonObject("config") {
                put("encoding", "LINEAR16")
                put("sampleRateHertz", SAMPLE_RATE)
                put("languageCode", Languages.cloudSpeechTag(language))
                put("enableAutomaticPunctuation", true)
                put("maxAlternatives", 1)
            }
            putJsonObject("audio") { put("content", Base64.encodeToString(audio, Base64.NO_WRAP)) }
        }
        val event = try {
            val answer = cloud.post(CloudService.SPEECH, "/v1/speech:recognize", body)
            val text = (answer["results"] as? JsonArray).orEmpty().joinToString(" ") { result ->
                (((result as? JsonObject)?.get("alternatives") as? JsonArray)?.firstOrNull() as? JsonObject)
                    ?.get("transcript").string().orEmpty().trim()
            }.trim()
            if (text.isEmpty()) VoiceEvent.Failed(VoiceError.NO_SPEECH) else VoiceEvent.Final(text)
        } catch (e: CloudException) {
            VoiceEvent.Failed(VoiceError.CLOUD, e)
        }
        emit(event)
    }.flowOn(io)

    /** Records until a silence follows speech; null when a failure was already reported. */
    @SuppressLint("MissingPermission")
    private suspend fun record(stopped: AtomicBoolean, emit: suspend (VoiceEvent) -> Unit): ByteArray? {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, SAMPLE_RATE * 2),
            )
        } catch (e: SecurityException) {
            emit(VoiceEvent.Failed(VoiceError.NO_PERMISSION))
            return null
        } catch (e: Exception) {
            emit(VoiceEvent.Failed(VoiceError.UNAVAILABLE))
            return null
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            emit(VoiceEvent.Failed(VoiceError.UNAVAILABLE))
            return null
        }

        val pcm = ByteArrayOutputStream()
        val chunk = ShortArray(SAMPLE_RATE / 10) // 100 ms
        val detector = SilenceDetector()
        try {
            recorder.startRecording()
            emit(VoiceEvent.Ready)
            while (currentCoroutineContext().isActive) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read <= 0) break
                for (i in 0 until read) {
                    pcm.write(chunk[i].toInt() and 0xFF)
                    pcm.write((chunk[i].toInt() shr 8) and 0xFF)
                }
                val verdict = detector.feed(chunk, read)
                emit(VoiceEvent.Level(detector.level))
                if (verdict == SilenceDetector.Verdict.NOTHING_SAID && !stopped.get()) {
                    emit(VoiceEvent.Failed(VoiceError.NO_SPEECH))
                    return null
                }
                if (verdict != SilenceDetector.Verdict.KEEP_GOING || stopped.get()) break
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        if (!detector.heardSpeech) {
            emit(VoiceEvent.Failed(VoiceError.NO_SPEECH))
            return null
        }
        return pcm.toByteArray()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
    }
}

/**
 * Decides when someone has finished talking, from 100 ms slices of 16-bit audio: speech is what
 * rises clearly above the room's own noise, and the end is a silence after speech.
 */
class SilenceDetector(
    private val sliceMillis: Int = 100,
    private val endSilenceMillis: Int = 1_400,
    private val giveUpMillis: Int = 7_000,
    private val maxMillis: Int = 30_000,
) {
    enum class Verdict { KEEP_GOING, DONE, NOTHING_SAID }

    var heardSpeech = false
        private set

    /** Loudness of the last slice, 0..1, for the animation. */
    var level = 0f
        private set

    private var elapsed = 0
    private var silence = 0
    private var loudSlices = 0
    private var noise = 0.0
    private var noiseSlices = 0

    fun feed(samples: ShortArray, count: Int): Verdict {
        var sum = 0.0
        for (i in 0 until count) sum += samples[i].toDouble() * samples[i]
        val rms = sqrt(sum / count.coerceAtLeast(1))
        level = ((20 * log10(rms.coerceAtLeast(1.0)) - 32) / 45).toFloat().coerceIn(0f, 1f)
        elapsed += sliceMillis

        // The first 300 ms give the level of the room.
        if (noiseSlices < 3) {
            noise = (noise * noiseSlices + rms) / (noiseSlices + 1)
            noiseSlices++
        }
        // Capped: someone who talks from the very first instant must not pass for "the room".
        val loud = rms > maxOf(SPEECH_FLOOR, noise.coerceAtMost(NOISE_CEILING) * 2.5)
        if (loud) {
            loudSlices++
            silence = 0
            if (loudSlices >= 2) heardSpeech = true
        } else {
            loudSlices = 0
            silence += sliceMillis
        }

        return when {
            elapsed >= maxMillis -> Verdict.DONE
            heardSpeech && silence >= endSilenceMillis -> Verdict.DONE
            !heardSpeech && elapsed >= giveUpMillis -> Verdict.NOTHING_SAID
            else -> Verdict.KEEP_GOING
        }
    }

    private companion object {
        /** RMS below which 16-bit audio is not speech, however quiet the room. */
        const val SPEECH_FLOOR = 500.0
        const val NOISE_CEILING = 1_200.0
    }
}
