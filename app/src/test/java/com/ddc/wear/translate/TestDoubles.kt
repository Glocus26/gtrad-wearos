package com.ddc.wear.translate

import com.ddc.wear.translate.data.JsonStore
import com.ddc.wear.translate.data.OfflineModels
import com.ddc.wear.translate.speech.SpeakProblem
import com.ddc.wear.translate.speech.Speaker
import com.ddc.wear.translate.speech.VoiceEngine
import com.ddc.wear.translate.speech.VoiceEvent
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.KSerializer

/** A speaker that only remembers what it was asked to say. */
class FakeSpeaker : Speaker {
    override val speaking = MutableStateFlow<String?>(null)
    override val problems = MutableSharedFlow<SpeakProblem>(extraBufferCapacity = 4)

    /** Text to language, in the order asked. */
    val spoken = mutableListOf<Pair<String, String>>()
    var stops = 0

    override fun speak(text: String, language: String) {
        spoken += text to language
        speaking.value = text
    }

    override fun stop() {
        stops++
        speaking.value = null
    }
}

/**
 * A microphone that follows a script: reports [events] in order, then, when [waitForStop] is
 * set, holds on until the user says they are done before giving [afterStop].
 */
class FakeVoiceEngine(
    var available: Boolean = true,
    var events: List<VoiceEvent> = emptyList(),
    var waitForStop: Boolean = false,
    var afterStop: List<VoiceEvent> = emptyList(),
    /** Never finishes: the microphone stays open until cancelled. */
    var hang: Boolean = false,
) : VoiceEngine {
    val languages = mutableListOf<String>()
    var cancelled = 0

    override fun isAvailable(): Boolean = available

    override fun listen(language: String, stop: Flow<Unit>): Flow<VoiceEvent> = flow {
        languages += language
        events.forEach { emit(it) }
        if (waitForStop) {
            stop.first()
            afterStop.forEach { emit(it) }
        }
        if (hang) {
            try {
                awaitCancellation()
            } finally {
                cancelled++
            }
        }
    }
}

/** Pretend on-device models: "downloads" are instant unless told to wait or to fail. */
class FakeModels(
    override val supported: Set<String> = setOf("en", "fr", "es", "de", "it", "ja", "zh", "tl", "he"),
    onWatch: Set<String> = setOf("en"),
) : OfflineModels {
    val onWatch = onWatch.toMutableSet()
    var failDownloads = false

    /** When set, downloads wait here until it is completed. */
    var gate: CompletableDeferred<Unit>? = null
    var identified: String? = "fr"

    /** Text, source and target of everything translated. */
    val translated = mutableListOf<Triple<String, String, String>>()

    override suspend fun downloaded(): Set<String> = onWatch.toSet()

    override suspend fun download(code: String) {
        gate?.await()
        if (failDownloads) throw IOException("no connection")
        onWatch += code
    }

    override suspend fun delete(code: String) {
        onWatch -= code
    }

    override suspend fun translate(text: String, source: String, target: String): String {
        check(source in onWatch && target in onWatch) { "model missing" }
        translated += Triple(text, source, target)
        return "[$source>$target] $text"
    }

    override suspend fun identify(text: String): String? = identified
}

/** Everything runs where it is called: no threads, no waiting. */
val Immediate = CoroutineScope(Dispatchers.Unconfined)

fun tempDir(): File = Files.createTempDirectory("translate-test").toFile().apply { deleteOnExit() }

fun <T> store(serializer: KSerializer<T>, default: T, dir: File = tempDir(), name: String = "store.json"): JsonStore<T> =
    JsonStore(File(dir, name), serializer, default, Immediate, Dispatchers.Unconfined)
