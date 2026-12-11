package com.ddc.wear.translate.data

import com.ddc.wear.translate.cloud.TranslationEngine
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The languages on offer, named in the watch's language and sorted. Starts from the built-in list
 * and switches to Google's own (more languages, Google's names) as soon as it could be fetched.
 */
class LanguageCatalog(
    private val cache: JsonStore<LanguageCache>,
    private val engine: () -> TranslationEngine,
    private val scope: CoroutineScope,
    private val locale: () -> Locale = { Locale.getDefault() },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _languages = MutableStateFlow(build())
    val languages: StateFlow<List<Language>> = _languages.asStateFlow()

    private var names: Map<String, String> = _languages.value.associate { it.code to it.name }
    private var refreshing: Job? = null

    /** The name of a language in the watch's language ("Anglais"). */
    fun name(code: String): String {
        val normalized = Languages.normalize(code)
        return names[normalized] ?: Languages.displayName(normalized, locale())
    }

    fun isKnown(code: String): Boolean = Languages.normalize(code) in names

    /**
     * Fetches Google's list when ours is missing, in another language, or a month old. Cheap to
     * call often; failures are silent (the current list keeps working).
     */
    fun refreshIfStale() {
        val cached = cache.value
        val fresh = cached.languages.isNotEmpty() &&
            cached.locale == localeTag() &&
            now() - cached.fetchedAt < MAX_AGE_MS
        if (fresh || refreshing?.isActive == true) return
        refreshing = scope.launch {
            try {
                val tag = localeTag()
                val fetched = engine().languages(locale().language.ifEmpty { "en" })
                if (fetched.isNotEmpty()) {
                    cache.update { LanguageCache(locale = tag, fetchedAt = now(), languages = fetched) }
                    publish()
                }
            } catch (e: Exception) {
                // No key yet, no network, quota...: keep what we have.
            }
        }
    }

    /** Call when the watch's language may have changed. */
    fun publish() {
        _languages.value = build()
        names = _languages.value.associate { it.code to it.name }
    }

    private fun localeTag(): String = locale().toLanguageTag()

    private fun build(): List<Language> {
        val locale = locale()
        val cached = cache.value
        val useCache = cached.languages.isNotEmpty() && cached.locale == locale.toLanguageTag()
        val list = if (useCache) {
            cached.languages.map { language ->
                val name = language.name.takeIf { it.isNotBlank() && it != language.code }
                    ?: Languages.displayName(language.code, locale)
                Language(language.code, name.replaceFirstChar { c -> if (c.isLowerCase()) c.titlecase(locale) else c.toString() })
            }
        } else {
            val codes = if (cached.languages.isNotEmpty()) cached.languages.map { it.code } else Languages.bundled
            codes.map { Language(it, Languages.displayName(it, locale)) }
        }
        return Languages.sorted(list.distinctBy { it.code }, locale)
    }

    private companion object {
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}
