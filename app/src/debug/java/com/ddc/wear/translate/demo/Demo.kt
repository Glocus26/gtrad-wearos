package com.ddc.wear.translate.demo

import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.cloud.Translated
import com.ddc.wear.translate.cloud.TranslationEngine
import com.ddc.wear.translate.data.Entry
import com.ddc.wear.translate.data.Language
import com.ddc.wear.translate.data.Languages
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * A pretend Google Translate for screenshots, tests and trying the app without an API key: it
 * knows a handful of sentences and answers like the real service does.
 */
class FakeEngine(
    private val delayMillis: Long = 0,
    private val displayLocale: () -> Locale = { Locale.getDefault() },
) : TranslationEngine {

    /** When set, every call fails with it. */
    @Volatile
    var failure: CloudError? = null

    override suspend fun translate(text: String, source: String?, target: String): Translated {
        if (delayMillis > 0) delay(delayMillis)
        failure?.let { throw CloudException(it, CloudService.TRANSLATION) }
        val key = text.trim().lowercase().trimEnd('.', '!', '?', ' ')
        val phrase = PHRASES.firstOrNull { sentence -> sentence.values.any { it.lowercase().trimEnd('.', '!', '?', ' ') == key } }
        val detected = phrase?.entries?.firstOrNull { it.value.lowercase().trimEnd('.', '!', '?', ' ') == key }?.key
        val from = source ?: detected ?: "en"
        val translated = phrase?.get(target) ?: "[$target] $text"
        return Translated(translated, detectedSource = if (source == null) from else null)
    }

    override suspend fun languages(displayLanguage: String): List<Language> {
        failure?.let { throw CloudException(it, CloudService.TRANSLATION) }
        return Languages.bundled.map { Language(it, Languages.displayName(it, displayLocale())) }
    }

    companion object {
        val PHRASES: List<Map<String, String>> = listOf(
            mapOf(
                "fr" to "Où se trouve la gare ?",
                "en" to "Where is the train station?",
                "es" to "¿Dónde está la estación de tren?",
                "de" to "Wo ist der Bahnhof?",
                "it" to "Dov'è la stazione ferroviaria?",
                "ja" to "駅はどこですか？",
            ),
            mapOf(
                "fr" to "Bonjour, je voudrais un café s'il vous plaît",
                "en" to "Hello, I would like a coffee please",
                "es" to "Hola, quisiera un café por favor",
                "de" to "Hallo, ich hätte gerne einen Kaffee",
                "it" to "Buongiorno, vorrei un caffè per favore",
                "ja" to "こんにちは、コーヒーをお願いします",
            ),
            mapOf(
                "fr" to "Combien ça coûte ?",
                "en" to "How much does it cost?",
                "es" to "¿Cuánto cuesta?",
                "de" to "Wie viel kostet das?",
                "it" to "Quanto costa?",
                "ja" to "いくらですか？",
            ),
            mapOf(
                "fr" to "C'est à environ dix minutes à pied",
                "en" to "It's about ten minutes on foot",
                "es" to "Está a unos diez minutos a pie",
                "de" to "Es sind etwa zehn Minuten zu Fuß",
                "it" to "Sono circa dieci minuti a piedi",
                "ja" to "徒歩で約10分です",
            ),
            mapOf(
                "fr" to "Merci beaucoup",
                "en" to "Thank you very much",
                "es" to "Muchas gracias",
                "de" to "Vielen Dank",
                "it" to "Grazie mille",
                "ja" to "どうもありがとうございます",
            ),
            mapOf(
                "fr" to "Pouvez-vous m'aider ?",
                "en" to "Can you help me?",
                "es" to "¿Puede ayudarme?",
                "de" to "Können Sie mir helfen?",
                "it" to "Può aiutarmi?",
                "ja" to "手伝っていただけますか？",
            ),
            mapOf(
                "fr" to "L'addition, s'il vous plaît",
                "en" to "The bill, please",
                "es" to "La cuenta, por favor",
                "de" to "Die Rechnung, bitte",
                "it" to "Il conto, per favore",
                "ja" to "お会計をお願いします",
            ),
        )

        fun phrase(index: Int, language: String): String = PHRASES[index].getValue(language)
    }
}

object Demo {
    /** Turns the running app into its demo: pretend translations and a history to look at. */
    fun install(container: AppContainer) {
        container.demoEngine.value = FakeEngine(delayMillis = 450, displayLocale = container.locale)
        if (container.history.entries.isEmpty()) seed(container)
    }

    fun seed(container: AppContainer, now: Long = System.currentTimeMillis()) {
        val rows = listOf(
            Triple(4, "es", false),
            Triple(2, "en", true),
            Triple(1, "en", false),
            Triple(0, "en", true),
        )
        rows.reversed().forEachIndexed { index, (phrase, target, starred) ->
            val entry = Entry(
                id = now - (rows.size - index) * 60_000L,
                sourceLang = "fr",
                targetLang = target,
                sourceText = FakeEngine.phrase(phrase, "fr"),
                translatedText = FakeEngine.phrase(phrase, target),
                time = now - (rows.size - index) * 60_000L,
                starred = starred,
            )
            container.history.record(entry, keepHistory = true)
        }
    }
}
