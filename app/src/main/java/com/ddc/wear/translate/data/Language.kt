package com.ddc.wear.translate.data

import java.text.Collator
import java.util.Locale
import kotlinx.serialization.Serializable

/** A language of Google Translate, identified by its Cloud Translation code ("fr", "zh-CN"...). */
@Serializable
data class Language(val code: String, val name: String)

object Languages {
    /** Pseudo-code of the source side: let Google detect the language. */
    const val AUTO = "auto"

    /**
     * The languages offered until the real list has been fetched from Google (which needs the API
     * key and a connection). Once fetched, Google's own list replaces this one.
     */
    val bundled: List<String> = listOf(
        "af", "sq", "am", "ar", "hy", "as", "ay", "az", "bm", "eu", "be", "bn", "bho", "bs", "bg",
        "ca", "ceb", "zh-CN", "zh-TW", "co", "hr", "cs", "da", "dv", "doi", "nl", "en", "eo", "et",
        "ee", "fil", "fi", "fr", "fy", "gl", "ka", "de", "el", "gn", "gu", "ht", "ha", "haw", "he",
        "hi", "hmn", "hu", "is", "ig", "ilo", "id", "ga", "it", "ja", "jv", "kn", "kk", "km", "rw",
        "gom", "ko", "kri", "ku", "ckb", "ky", "lo", "la", "lv", "ln", "lt", "lg", "lb", "mk", "mai",
        "mg", "ms", "ml", "mt", "mi", "mr", "mni-Mtei", "lus", "mn", "my", "ne", "no", "ny", "or",
        "om", "ps", "fa", "pl", "pt", "pa", "qu", "ro", "ru", "sm", "sa", "gd", "nso", "sr", "st",
        "sn", "sd", "si", "sk", "sl", "so", "es", "su", "sw", "sv", "tg", "ta", "tt", "te", "th",
        "ti", "ts", "tr", "tk", "ak", "uk", "ur", "ug", "uz", "vi", "cy", "xh", "yi", "yo", "zu",
    )

    /** Old codes that Google still accepts and sometimes still lists next to the current one. */
    private val aliases = mapOf("iw" to "he", "jw" to "jv", "zh" to "zh-CN", "tl" to "fil")

    fun normalize(code: String): String = aliases[code] ?: code

    /** The tag ICU knows the language under, when it differs from Google's code. */
    private val icuTags = mapOf(
        "zh-CN" to "zh-Hans",
        "zh-TW" to "zh-Hant",
        "mni-Mtei" to "mni",
        "no" to "nb",
    )

    /**
     * The name of a language in [locale], capitalised like a list entry. Google's own names are
     * preferred when available; this is the fallback, built from the system's language data.
     */
    fun displayName(code: String, locale: Locale): String {
        val tag = icuTags[code] ?: code
        val name = Locale.forLanguageTag(tag).getDisplayName(locale)
        if (name.isBlank() || name.equals(tag, ignoreCase = true)) return code
        return name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    }

    /** The translation language matching the watch's own language. */
    fun deviceLanguage(locale: Locale = Locale.getDefault()): String = when (locale.language) {
        "zh" -> if (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
        "iw", "he" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        "nb", "nn" -> "no"
        "tl" -> "fil"
        "" -> "en"
        else -> locale.language
    }

    /** Sorts languages by name, the way a native reader of [locale] expects. */
    fun sorted(languages: List<Language>, locale: Locale): List<Language> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        return languages.sortedWith { a, b -> collator.compare(a.name, b.name) }
    }

    /**
     * Speech recognition and synthesis want a region ("fr-FR"), which translation codes do not
     * carry. This is the most common region of each language.
     */
    private val speechRegions = mapOf(
        "af" to "af-ZA", "sq" to "sq-AL", "am" to "am-ET", "ar" to "ar-SA", "hy" to "hy-AM",
        "az" to "az-AZ", "eu" to "eu-ES", "be" to "be-BY", "bn" to "bn-BD", "bs" to "bs-BA",
        "bg" to "bg-BG", "my" to "my-MM", "ca" to "ca-ES", "zh-CN" to "zh-CN", "zh-TW" to "zh-TW",
        "yue" to "yue-HK", "hr" to "hr-HR", "cs" to "cs-CZ", "da" to "da-DK", "nl" to "nl-NL",
        "en" to "en-US", "et" to "et-EE", "fil" to "fil-PH", "fi" to "fi-FI", "fr" to "fr-FR",
        "fr-CA" to "fr-CA", "gl" to "gl-ES", "ka" to "ka-GE", "de" to "de-DE", "el" to "el-GR",
        "gu" to "gu-IN", "ha" to "ha-NG", "he" to "he-IL", "hi" to "hi-IN", "hu" to "hu-HU",
        "is" to "is-IS", "id" to "id-ID", "ga" to "ga-IE", "it" to "it-IT", "ja" to "ja-JP",
        "jv" to "jv-ID", "kn" to "kn-IN", "kk" to "kk-KZ", "km" to "km-KH", "rw" to "rw-RW",
        "ko" to "ko-KR", "lo" to "lo-LA", "lv" to "lv-LV", "lt" to "lt-LT", "mk" to "mk-MK",
        "ms" to "ms-MY", "ml" to "ml-IN", "mt" to "mt-MT", "mr" to "mr-IN", "mn" to "mn-MN",
        "ne" to "ne-NP", "no" to "nb-NO", "fa" to "fa-IR", "pl" to "pl-PL", "pt" to "pt-BR",
        "pt-PT" to "pt-PT", "pa" to "pa-IN", "ro" to "ro-RO", "ru" to "ru-RU", "sr" to "sr-RS",
        "si" to "si-LK", "sk" to "sk-SK", "sl" to "sl-SI", "so" to "so-SO", "es" to "es-ES",
        "su" to "su-ID", "sw" to "sw-KE", "sv" to "sv-SE", "ta" to "ta-IN", "te" to "te-IN",
        "th" to "th-TH", "tr" to "tr-TR", "uk" to "uk-UA", "ur" to "ur-PK", "uz" to "uz-UZ",
        "vi" to "vi-VN", "cy" to "cy-GB", "xh" to "xh-ZA", "yo" to "yo-NG", "zu" to "zu-ZA",
        "st" to "st-ZA", "ts" to "ts-ZA", "nso" to "nso-ZA", "ss" to "ss-ZA", "tn" to "tn-ZA",
        "ve" to "ve-ZA", "or" to "or-IN", "as" to "as-IN", "sd" to "sd-IN", "ps" to "ps-AF",
        "ky" to "ky-KG", "tg" to "tg-TJ", "tk" to "tk-TM", "lb" to "lb-LU", "ig" to "ig-NG",
    )

    /**
     * BCP-47 tag for the speech services of the watch (recognition and text-to-speech). When the
     * watch itself is set to a regional variant of the language, that variant wins: a Canadian
     * watch dictates in fr-CA.
     */
    fun speechTag(code: String, device: Locale = Locale.getDefault()): String {
        val normalized = normalize(code)
        if (deviceLanguage(device) == normalized && device.country.isNotEmpty() && !normalized.contains('-')) {
            return "${device.language.let { if (it == "iw") "he" else if (it == "in") "id" else it }}-${device.country}"
        }
        return speechRegions[normalized] ?: normalized
    }

    /** Language tag understood by Cloud Speech-to-Text. */
    fun cloudSpeechTag(code: String, device: Locale = Locale.getDefault()): String = when (normalize(code)) {
        "zh-CN" -> "cmn-Hans-CN"
        "zh-TW" -> "cmn-Hant-TW"
        "yue" -> "yue-Hant-HK"
        else -> speechTag(code, device)
    }

    /** Language tag understood by Cloud Text-to-Speech. */
    fun cloudVoiceTag(code: String, device: Locale = Locale.getDefault()): String = when (normalize(code)) {
        "zh-CN" -> "cmn-CN"
        "zh-TW" -> "cmn-TW"
        "yue" -> "yue-HK"
        else -> speechTag(code, device)
    }

    /** Two or three letters standing for the language where there is no room for its name. */
    fun shortLabel(code: String): String = when (code) {
        AUTO -> "A"
        "zh-CN" -> "ZH"
        "zh-TW" -> "ZH-T"
        else -> code.substringBefore('-').uppercase(Locale.ROOT)
    }
}
