package com.ddc.wear.translate.romanize

import android.icu.text.BreakIterator
import android.icu.text.Transliterator
import android.icu.util.ULocale
import com.ddc.wear.translate.data.Languages
import java.lang.Character.UnicodeScript
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Writes text of another script in Latin letters ("こんにちは" → "Kon'nichiwa"), the line Google
 * Translate shows under a translation into Japanese, Arabic, Russian...
 */
interface Romanizer {
    /**
     * [text], written in [language], in Latin letters; null when it already is, or when its
     * script cannot be romanized. Never throws.
     */
    suspend fun romanize(text: String, language: String): String?

    /** Gets ready for [language] in the background, so that its first romanization is quick. */
    fun prepare(language: String) {}
}

/**
 * Romanization on the watch itself, without a connection: the transliteration rules of ICU (part
 * of Android) for most scripts, pinyin word by word for Chinese, and a dictionary for Japanese,
 * whose kanji cannot be read without one.
 *
 * Scripts that do not write short vowels (Arabic, Hebrew) come out as their consonants:
 * approximate, but still a help to read them aloud.
 */
class ScriptRomanizer(
    private val scope: CoroutineScope,
    private val japanese: JapaneseReader = KuromojiReader(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Romanizer {

    private val transliterators = ConcurrentHashMap<String, Transliterator>()

    /** The last romanizations, so that going back to a translation does not redo the work. */
    private val cache = object : LinkedHashMap<String, String>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > CACHE_SIZE
    }

    override suspend fun romanize(text: String, language: String): String? {
        if (text.isBlank() || !Scripts.hasForeignLetters(text)) return null
        val key = "$language\u0000$text"
        synchronized(cache) { cache[key]?.let { return it.ifEmpty { null } } }
        val result = withContext(dispatcher) {
            try {
                compute(text, Languages.normalize(language))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        synchronized(cache) { cache[key] = result.orEmpty() }
        return result
    }

    override fun prepare(language: String) {
        if (Languages.normalize(language) == "ja") scope.launch(dispatcher) { japanese.load() }
    }

    private fun compute(text: String, language: String): String? {
        val script = Scripts.dominant(text)
        val raw = when {
            language == "ja" || script == UnicodeScript.HIRAGANA || script == UnicodeScript.KATAKANA ->
                japanese(text) ?: return null
            // Pinyin is Mandarin: it would mislead for Cantonese.
            language == "yue" -> return null
            script == UnicodeScript.HAN -> chinese(text)
            else -> transliterate(rulesFor(language, script), text)
        }
        return Scripts.tidy(raw, original = text, greek = language == "el")
    }

    private fun rulesFor(language: String, script: UnicodeScript?): String = when (script) {
        // Without their (unwritten) vowels, ICU's scholarly letters only get in the way.
        UnicodeScript.ARABIC, UnicodeScript.HEBREW, UnicodeScript.SYRIAC, UnicodeScript.THAANA,
        UnicodeScript.THAI -> "Any-Latin; Latin-ASCII"
        // The national systems ("Zdravstvuyte", not ISO's "Zdravstvujte"), close to Google's.
        UnicodeScript.CYRILLIC, UnicodeScript.GREEK, UnicodeScript.GEORGIAN, UnicodeScript.ARMENIAN ->
            NATIONAL[language]?.let { "$it; Any-Latin" } ?: "Any-Latin"
        else -> "Any-Latin"
    }

    /** Chinese is written without spaces: cut it into words, so that pinyin reads "nǐhǎo". */
    private fun chinese(text: String): String {
        val words = BreakIterator.getWordInstance(ULocale.CHINESE)
        words.setText(text)
        val pieces = mutableListOf<Piece>()
        var start = words.first()
        var end = words.next()
        while (end != BreakIterator.DONE) {
            val piece = text.substring(start, end)
            pieces += if (piece.any(Char::isLetterOrDigit)) {
                Piece(transliterate("Han-Latin; Any-Latin", piece).replace(" ", ""), word = true)
            } else {
                Piece(piece, word = false)
            }
            start = end
            end = words.next()
        }
        return join(pieces)
    }

    /** Japanese, read word by word with the dictionary, in Hepburn ("Tōkyō", "desu"). */
    private fun japanese(text: String): String? {
        val morphemes = japanese.read(text) ?: return null
        val pieces = mutableListOf<Piece>()
        var previous: Morpheme? = null
        for (m in morphemes) {
            val word = m.surface.any(Char::isLetterOrDigit)
            if (!word) {
                pieces += Piece(m.surface, word = false)
                previous = null
                continue
            }
            // As pronounced: the particle は is "wa", を is "o", and 東京 is "Tōkyō".
            val kana = (m.pronunciation?.takeUnless { it.isBlank() || it == "*" } ?: m.surface).replace('ヲ', 'オ')
            val latin = transliterate("Any-Latin", kana)
            pieces += Piece(latin, word = true, glued = previous != null && gluesTo(m, previous))
            previous = m
        }
        return join(pieces)
    }

    /** Endings and helpers written as one word with what they follow: "nomitai", "shiteimasu". */
    private fun gluesTo(m: Morpheme, previous: Morpheme): Boolean = when {
        m.partOfSpeech == AUXILIARY -> previous.partOfSpeech in setOf(VERB, AUXILIARY, ADJECTIVE)
        m.partOfSpeech == PARTICLE && m.subPartOfSpeech == CONJUNCTIVE -> m.surface == "て" || m.surface == "で"
        m.partOfSpeech == VERB -> m.subPartOfSpeech == NON_INDEPENDENT || m.subPartOfSpeech == SUFFIX
        else -> false
    }

    private fun transliterate(rules: String, text: String): String {
        val transliterator = transliterators.getOrPut(rules) {
            try {
                Transliterator.getInstance(rules)
            } catch (e: IllegalArgumentException) {
                // A system without these particular rules: the generic ones always exist.
                Transliterator.getInstance("Any-Latin")
            }
        }
        // ICU transliterators are not meant to be shared between threads.
        return synchronized(transliterator) { transliterator.transliterate(text) }
    }

    /** Words separated by spaces (unless [Piece.glued]), punctuation and spaces kept as they are. */
    private fun join(pieces: List<Piece>): String = buildString {
        var lastWasWord = false
        for (piece in pieces) {
            if (piece.word && lastWasWord && !piece.glued) append(' ')
            append(piece.text)
            lastWasWord = piece.word
        }
    }

    private class Piece(val text: String, val word: Boolean, val glued: Boolean = false)

    private companion object {
        const val CACHE_SIZE = 64

        // Parts of speech of the IPA dictionary.
        const val VERB = "動詞"
        const val ADJECTIVE = "形容詞"
        const val AUXILIARY = "助動詞"
        const val PARTICLE = "助詞"
        const val CONJUNCTIVE = "接続助詞"
        const val NON_INDEPENDENT = "非自立"
        const val SUFFIX = "接尾"

        val NATIONAL = mapOf(
            "ru" to "Russian-Latin/BGN",
            "uk" to "Ukrainian-Latin/BGN",
            "be" to "Belarusian-Latin/BGN",
            "bg" to "Bulgarian-Latin/BGN",
            "sr" to "Serbian-Latin/BGN",
            "mk" to "Macedonian-Latin/BGN",
            "kk" to "Kazakh-Latin/BGN",
            "ky" to "Kirghiz-Latin/BGN",
            "mn" to "Mongolian-Latin/BGN",
            "el" to "Greek-Latin/BGN",
            "ka" to "Georgian-Latin/BGN",
            "hy" to "Armenian-Latin/BGN",
        )
    }
}

/** What the text is written in, and the clean-up of what the transliteration left behind. */
internal object Scripts {
    private val neutral = setOf(UnicodeScript.LATIN, UnicodeScript.COMMON, UnicodeScript.INHERITED, UnicodeScript.UNKNOWN)

    private fun script(codePoint: Int): UnicodeScript =
        try {
            UnicodeScript.of(codePoint)
        } catch (e: IllegalArgumentException) {
            UnicodeScript.UNKNOWN
        }

    private fun isForeignLetter(codePoint: Int) = Character.isLetter(codePoint) && script(codePoint) !in neutral

    /** True when [text] has letters of a script other than Latin. */
    fun hasForeignLetters(text: String): Boolean = text.codePoints().anyMatch(::isForeignLetter)

    /** The script most of the non-Latin letters of [text] belong to; any kana makes it Japanese. */
    fun dominant(text: String): UnicodeScript? {
        val counts = HashMap<UnicodeScript, Int>()
        text.codePoints().filter(::isForeignLetter).forEach { counts.merge(script(it), 1, Int::plus) }
        counts.keys.firstOrNull { it == UnicodeScript.HIRAGANA || it == UnicodeScript.KATAKANA }?.let { return it }
        return counts.maxByOrNull { it.value }?.key
    }

    /** Punctuation of other scripts, in its Latin form. */
    private val punctuation = mapOf(
        '，' to ",", '、' to ",", '。' to ".", '．' to ".", '？' to "?", '！' to "!", '：' to ":", '；' to ";",
        '「' to "\"", '」' to "\"", '『' to "\"", '』' to "\"", '（' to "(", '）' to ")", '〜' to "~", '～' to "~",
        '・' to " ", '　' to " ", '…' to "...",
        '،' to ",", '؟' to "?", '؛' to ";", '۔' to ".", '٫' to ",", '٬' to " ",
        '।' to ".", '॥' to ".", '።' to ".", '፣' to ",", '፤' to ";", '፧' to "?", '։' to ".",
        '՞' to "", '՜' to "", '՛' to "", '·' to "", '◌' to "", 'ʺ' to "", 'ʹ' to "'", 'ـ' to "",
    )

    private val spaceBeforeMark = Regex("\\s+([,.?!:;)])")
    private val noSpaceAfterMark = Regex("([,.?!:;])(?=\\p{L})")
    private val spaces = Regex("[ \\t]+")
    private val sentenceStart = Regex("(^|[.?!]\\s+)(\\p{Ll})")

    /**
     * Turns what ICU produced into a line worth showing, or null when it is not one: still mostly
     * foreign (a script ICU cannot romanize, such as Lao or Khmer), or the same as [original].
     */
    fun tidy(romanized: String, original: String, greek: Boolean = false): String? {
        val text = buildString {
            // ICU leaves accents as separate marks ("e" + "´"): one character each reads better.
            for (c in Normalizer.normalize(romanized, Normalizer.Form.NFC)) {
                when {
                    greek && (c == ';' || c == ';') -> append('?')
                    c in '！'..'～' && c.isLetterOrDigit() -> append((c - 0xFEE0).toChar())
                    else -> append(punctuation[c] ?: c.toString())
                }
            }
        }
        val letters = text.codePoints().filter(Character::isLetter).count()
        val foreign = text.codePoints().filter(::isForeignLetter).count()
        if (letters == 0L || foreign * 10 > letters) return null

        val latin = buildString { text.codePoints().forEach { if (!isForeignLetter(it)) appendCodePoint(it) } }
            .replace(spaceBeforeMark, "$1")
            .replace(noSpaceAfterMark, "$1 ")
            .replace(spaces, " ")
            .trim()
            .replace(sentenceStart) { it.groupValues[1] + it.groupValues[2].uppercase() }
        return latin.takeIf { it.isNotEmpty() && it != original.trim() }
    }
}
