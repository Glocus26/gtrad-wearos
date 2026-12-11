package com.ddc.wear.translate.data

import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
}

/**
 * A small value kept in memory and mirrored to a JSON file. The file is read once, when the store
 * is created (a few kilobytes: quicker than drawing the first frame); writes happen in the
 * background, in order, and replace the file atomically.
 */
class JsonStore<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    default: T,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val _state = MutableStateFlow(read() ?: default)
    val state: StateFlow<T> = _state.asStateFlow()
    val value: T get() = _state.value

    private val writing = Mutex()

    fun update(transform: (T) -> T) {
        val before = _state.value
        _state.update(transform)
        if (_state.value != before) save()
    }

    private fun read(): T? = try {
        if (file.exists()) AppJson.decodeFromString(serializer, file.readText()) else null
    } catch (e: Exception) {
        // Unreadable or from an incompatible version: start afresh rather than crash at launch.
        null
    }

    private fun save() {
        scope.launch(io) {
            writing.withLock {
                try {
                    val text = AppJson.encodeToString(serializer, _state.value)
                    val temp = File(file.parentFile, file.name + ".tmp")
                    file.parentFile?.mkdirs()
                    temp.writeText(text)
                    if (!temp.renameTo(file)) {
                        file.writeText(text)
                        temp.delete()
                    }
                } catch (e: Exception) {
                    // Storage full or unavailable: the value stays in memory for this session.
                }
            }
        }
    }
}
