package com.ddc.wear.translate.cloud

import com.ddc.wear.translate.data.Language
import com.ddc.wear.translate.data.Languages
import java.net.URLEncoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The text in the target language, and the source language when Google had to detect it. */
data class Translated(val text: String, val detectedSource: String? = null)

/** Something that translates: Google Cloud, or a stand-in for tests and demos. */
interface TranslationEngine {
    /** @param source a language code, or null to have it detected. */
    suspend fun translate(text: String, source: String?, target: String): Translated

    /** Every language the engine handles, named in [displayLanguage] when it can. */
    suspend fun languages(displayLanguage: String): List<Language>
}

/**
 * Google Cloud Translation, "Basic" edition (v2): the neural models behind Google Translate,
 * reachable with a plain API key.
 * https://cloud.google.com/translate/docs/reference/rest/v2/translate
 */
class CloudTranslationEngine(private val cloud: GoogleCloud) : TranslationEngine {

    override suspend fun translate(text: String, source: String?, target: String): Translated {
        // Google answers "Bad language pair" when both sides are the same.
        if (source != null && Languages.normalize(source) == Languages.normalize(target)) {
            return Translated(text)
        }
        val body = buildJsonObject {
            put("q", buildJsonArray { add(JsonPrimitive(text)) })
            put("target", target)
            if (source != null) put("source", source)
            // Plain text in, plain text out (the default, "html", escapes apostrophes).
            put("format", "text")
        }
        val answer = cloud.post(CloudService.TRANSLATION, "/language/translate/v2", body)
        val first = ((answer["data"] as? JsonObject)?.get("translations") as? JsonArray)
            ?.firstOrNull() as? JsonObject
        val translated = first?.get("translatedText").string()
            ?: throw CloudException(CloudError.SERVER, CloudService.TRANSLATION, detail = "no translation in answer")
        val detected = first?.get("detectedSourceLanguage").string()?.let(Languages::normalize)
        return Translated(translated, detected)
    }

    override suspend fun languages(displayLanguage: String): List<Language> {
        val answer = try {
            cloud.get(
                CloudService.TRANSLATION,
                "/language/translate/v2/languages?target=${URLEncoder.encode(displayLanguage, "UTF-8")}",
            )
        } catch (e: CloudException) {
            // Google cannot name languages in every language: fall back to the bare codes.
            if (e.error != CloudError.BAD_REQUEST) throw e
            cloud.get(CloudService.TRANSLATION, "/language/translate/v2/languages")
        }
        val list = ((answer["data"] as? JsonObject)?.get("languages") as? JsonArray).orEmpty()
        val seen = HashSet<String>()
        return list.mapNotNull { item ->
            val entry = item as? JsonObject ?: return@mapNotNull null
            val code = entry["language"].string()?.let(Languages::normalize) ?: return@mapNotNull null
            if (!seen.add(code)) return@mapNotNull null
            Language(code, entry["name"].string().orEmpty())
        }
    }
}
