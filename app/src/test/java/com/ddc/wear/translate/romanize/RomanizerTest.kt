package com.ddc.wear.translate.romanize

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Romanization runs on Android's own ICU (and Kuromoji for Japanese): Robolectric provides it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class RomanizerTest {

    private val romanizer = ScriptRomanizer(CoroutineScope(Dispatchers.Unconfined), dispatcher = Dispatchers.Unconfined)

    private fun romanize(text: String, language: String) = runBlocking { romanizer.romanize(text, language) }

    /** Latin letters, spaces and punctuation only. */
    private fun assertLatin(text: String?) {
        assertNotNull(text)
        assertTrue("not all Latin: $text", text!!.codePoints().allMatch { !Character.isLetter(it) || Character.UnicodeScript.of(it) == Character.UnicodeScript.LATIN })
    }

    @Test
    fun latinScripts_needNoRomanization() {
        assertNull(romanize("Where is the train station?", "en"))
        assertNull(romanize("Où se trouve la gare ?", "fr"))
        assertNull(romanize("Wo ist der Bahnhof? Straße", "de"))
        assertNull(romanize("Nerede? Çok güzel", "tr"))
        assertNull(romanize("", "ja"))
    }

    @Test
    fun japanese_isReadWithItsKanji_inHepburn() {
        assertEquals("Kon'nichiwa, tōkyō eki wa doko desu ka?", romanize("こんにちは、東京駅はどこですか？", "ja"))
        assertEquals("Arigatō gozaimasu.", romanize("ありがとうございます。", "ja"))
        // Endings join their verb; を is said "o".
        assertEquals("Kōhī o nomitaidesu.", romanize("コーヒーを飲みたいです。", "ja"))
        assertEquals("Nihongo o benkyō shiteimasu.", romanize("日本語を勉強しています。", "ja"))
    }

    @Test
    fun chinese_isPinyinWithTones_wordByWord() {
        val pinyin = romanize("你好，火车站在哪里？", "zh-CN")
        assertLatin(pinyin)
        assertTrue(pinyin, pinyin!!.startsWith("Nǐhǎo, huǒchē"))
        assertTrue(pinyin, pinyin.endsWith("nǎlǐ?"))
        assertLatin(romanize("謝謝你", "zh-TW"))
        // Pinyin is Mandarin: Cantonese gets none rather than a wrong one.
        assertNull(romanize("你好", "yue"))
    }

    @Test
    fun cyrillicAndGreek_followTheNationalSystems() {
        assertEquals("Zdravstvuyte, gde vokzal?", romanize("Здравствуйте, где вокзал?", "ru"))
        assertEquals("Dyakuyu, bud' laska.", romanize("Дякую, будь ласка.", "uk"))
        // The Greek question mark is a semicolon.
        assertEquals("Kaliméra, poú ínai o stathmós?", romanize("Καλημέρα, πού είναι ο σταθμός;", "el"))
    }

    @Test
    fun otherScripts_comeOutInLatinLetters() {
        assertEquals("Annyeonghaseyo?", romanize("안녕하세요?", "ko"))
        assertLatin(romanize("नमस्ते, रेलवे स्टेशन कहाँ है?", "hi"))
        assertLatin(romanize("გამარჯობა", "ka"))
        assertLatin(romanize("Բարեւ, որտե՞ղ է կայարանը", "hy"))
        assertLatin(romanize("สวัสดีครับ", "th"))
        // Arabic and Hebrew write no short vowels: the consonants, without scholarly marks.
        assertEquals("Mrhba, kyf halk?", romanize("مرحبا، كيف حالك؟", "ar"))
        assertLatin(romanize("שלום, איפה תחנת הרכבת?", "he"))
        assertLatin(romanize("سلام، ایستگاه قطار کجاست؟", "fa"))
    }

    @Test
    fun scriptsWithoutRules_getNothing() {
        // ICU has no Lao or Khmer rules: better nothing than the same text again.
        assertNull(romanize("ສະບາຍດີ", "lo"))
        assertNull(romanize("សួស្តី", "km"))
    }

    @Test
    fun theScriptDecides_notTheLanguageCode() {
        // A Russian name in an English sentence still gets its Latin line.
        assertLatin(romanize("Москва", "en"))
        // Kana are Japanese whatever the code says.
        assertEquals("Arigatō", romanize("ありがとう", "auto"))
    }
}
