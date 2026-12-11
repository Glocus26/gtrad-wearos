package com.ddc.wear.translate.data

import kotlinx.serialization.Serializable

/** One translation, as kept in the history and shown on the result screen. */
@Serializable
data class Entry(
    val id: Long,
    /** The language of [sourceText]: the one chosen, or the one Google detected. */
    val sourceLang: String,
    val targetLang: String,
    val sourceText: String,
    val translatedText: String,
    /** True when the source language was detected by Google rather than chosen. */
    val detected: Boolean = false,
    /** True when it was translated on the watch, without Google's servers. */
    val offline: Boolean = false,
    val time: Long = 0,
    val starred: Boolean = false,
    /** False once the history was cleared: a starred entry then lives on in the favourites only. */
    val inHistory: Boolean = true,
)

/** How speech is turned into text. */
@Serializable
enum class VoiceInput {
    /** The watch's recogniser, then its dialog, then Google Cloud, whichever works. */
    AUTO,
    /** The recogniser of the watch, inside the app. */
    WATCH,
    /** The system's own voice-input window. */
    DIALOG,
    /** Google Cloud Speech-to-Text (same API key; every language). */
    CLOUD,
}

/** Which voice reads translations aloud. */
@Serializable
enum class VoiceOutput {
    /** The watch's voices, and Google Cloud for the languages it lacks. */
    AUTO,
    WATCH,
    CLOUD,
}

@Serializable
data class Settings(
    /** Source language, [Languages.AUTO] to detect it; empty until the first launch picked one. */
    val source: String = "",
    val target: String = "",
    /** Most recently used languages, newest first. */
    val recent: List<String> = emptyList(),
    val autoSpeak: Boolean = true,
    val slowSpeech: Boolean = false,
    val voiceInput: VoiceInput = VoiceInput.AUTO,
    val voiceOutput: VoiceOutput = VoiceOutput.AUTO,
    val haptics: Boolean = true,
    val keepHistory: Boolean = true,
    /** API key typed on the watch, encrypted with the Android Keystore (see KeyVault). */
    val apiKeyCipher: String = "",
)

/** The list of languages as last fetched from Google, with names in [locale]. */
@Serializable
data class LanguageCache(
    val locale: String = "",
    val fetchedAt: Long = 0,
    val languages: List<Language> = emptyList(),
)

@Serializable
data class History(val entries: List<Entry> = emptyList())
