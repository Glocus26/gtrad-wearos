package com.ddc.wear.translate.romanize

import com.atilika.kuromoji.ipadic.Tokenizer

/** One word of a Japanese sentence, as the dictionary reads it. */
data class Morpheme(
    val surface: String,
    /** In katakana, as it is said ("トーキョー"); null or "*" when the dictionary does not know. */
    val pronunciation: String?,
    val partOfSpeech: String = "",
    val subPartOfSpeech: String = "",
)

/** Cuts Japanese into words and tells how each is pronounced. */
interface JapaneseReader {
    /** Loads what reading needs; cheap once done. */
    fun load()

    /** The words of [text], or null when Japanese cannot be read on this watch. */
    fun read(text: String): List<Morpheme>?
}

/**
 * Kuromoji with the IPA dictionary: about 30 MB once in memory, loaded on first use (a second
 * or two on a watch) and kept for as long as the app runs.
 */
class KuromojiReader : JapaneseReader {
    @Volatile
    private var tokenizer: Tokenizer? = null

    @Volatile
    private var unavailable = false

    override fun load() {
        tokenizer()
    }

    private fun tokenizer(): Tokenizer? {
        tokenizer?.let { return it }
        if (unavailable) return null
        return synchronized(this) {
            tokenizer ?: try {
                Tokenizer().also { tokenizer = it }
            } catch (e: Exception) {
                unavailable = true
                null
            } catch (e: OutOfMemoryError) {
                // Not worth the app: Japanese simply goes without its romanization.
                unavailable = true
                null
            }
        }
    }

    override fun read(text: String): List<Morpheme>? = tokenizer()?.tokenize(text)?.map {
        Morpheme(it.surface, it.pronunciation, it.partOfSpeechLevel1, it.partOfSpeechLevel2)
    }
}
