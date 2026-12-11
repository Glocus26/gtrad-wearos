package com.ddc.wear.translate.data

import com.ddc.wear.translate.FakeSpeaker
import com.ddc.wear.translate.Immediate
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.cloud.Translated
import com.ddc.wear.translate.demo.FakeEngine
import com.ddc.wear.translate.store
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TranslatorTest {
    private val engine = FakeEngine()
    private val speaker = FakeSpeaker()
    private val settings = store(Settings.serializer(), Settings(source = "fr", target = "en"), name = "settings.json")
    private val history = HistoryStore(store(History.serializer(), History()))
    private var online = true
    private var offline: OfflineEngine? = null
    private var clock = 1_000L

    private val translator = Translator(
        engine = { engine },
        history = history,
        settings = settings,
        speaker = { speaker },
        scope = Immediate,
        offline = { offline },
        isOnline = { online },
        now = { clock },
    )

    private class Pocket(val pairs: Set<Pair<String?, String>>) : OfflineEngine {
        var calls = 0
        override suspend fun canTranslate(source: String?, target: String) = (source to target) in pairs
        override suspend fun translate(text: String, source: String?, target: String): Translated {
            calls++
            return Translated("offline: $text")
        }
    }

    @Test
    fun submit_translates_files_andReadsAloud() {
        translator.submit(Request("  Merci beaucoup  ", "fr", "en"))

        val done = translator.result.value as ResultState.Done
        assertEquals("Thank you very much", done.entry.translatedText)
        assertEquals("Merci beaucoup", done.entry.sourceText)
        assertEquals("fr", done.entry.sourceLang)
        assertFalse(done.entry.detected)
        assertEquals(listOf(done.entry), history.entries)
        assertEquals(listOf("Thank you very much" to "en"), speaker.spoken)
    }

    @Test
    fun submit_withAutoSpeakOff_staysSilent() {
        settings.update { it.copy(autoSpeak = false) }

        translator.submit(Request("Merci beaucoup", "fr", "en"))

        assertTrue(translator.result.value is ResultState.Done)
        assertTrue(speaker.spoken.isEmpty())
    }

    @Test
    fun detectedLanguage_isKeptWithTheEntry() {
        translator.submit(Request("Thank you very much", Languages.AUTO, "fr"))

        val entry = (translator.result.value as ResultState.Done).entry
        assertEquals("en", entry.sourceLang)
        assertTrue(entry.detected)
        assertEquals("Merci beaucoup", entry.translatedText)
    }

    @Test
    fun failure_isShown_andRetryTriesAgain() {
        engine.failure = CloudError.NETWORK
        translator.submit(Request("Merci beaucoup", "fr", "en"))

        val failed = translator.result.value as ResultState.Failed
        assertEquals(CloudError.NETWORK, failed.error)
        assertEquals(CloudService.TRANSLATION, failed.service)
        assertTrue(history.entries.isEmpty())
        assertTrue(speaker.spoken.isEmpty())

        engine.failure = null
        translator.retry()

        assertEquals("Thank you very much", (translator.result.value as ResultState.Done).entry.translatedText)
    }

    @Test
    fun veryLongText_isCutToGooglesLimit() {
        translator.submit(Request("a".repeat(6_000), "fr", "en"))

        assertEquals(Translator.MAX_LENGTH, translator.result.value!!.request.text.length)
    }

    @Test
    fun star_andUnstar_followTheHistory() {
        translator.submit(Request("Merci beaucoup", "fr", "en"))

        translator.toggleStar()
        assertTrue((translator.result.value as ResultState.Done).entry.starred)
        assertTrue(history.entries.single().starred)

        translator.toggleStar()
        assertFalse((translator.result.value as ResultState.Done).entry.starred)
    }

    @Test
    fun entriesGetDistinctIds_evenWithinTheSameMillisecond() = runBlocking {
        val first = translator.translate(Request("Merci beaucoup", "fr", "en"))
        val second = translator.translate(Request("Combien ça coûte ?", "fr", "en"))

        assertTrue(second.id > first.id)
        assertEquals(2, history.entries.size)
    }

    @Test
    fun historyOff_translatesWithoutKeeping() = runBlocking {
        settings.update { it.copy(keepHistory = false) }

        val entry = translator.translate(Request("Merci beaucoup", "fr", "en"))

        assertEquals("Thank you very much", entry.translatedText)
        assertTrue(history.entries.isEmpty())
    }

    @Test
    fun show_putsAnOldEntryBackOnScreen_withoutTranslatingAgain() {
        val entry = Entry(5, "fr", "en", "Bonjour", "Hello")
        engine.failure = CloudError.NETWORK

        translator.show(entry)

        assertEquals(entry, (translator.result.value as ResultState.Done).entry)
        assertEquals(Request("Bonjour", "fr", "en"), translator.result.value!!.request)
    }

    // ───────────────────────────── Offline (v2) ─────────────────────────────

    @Test
    fun offline_isUsedWhenThereIsNoConnection() = runBlocking {
        val pocket = Pocket(setOf("fr" to "en"))
        offline = pocket
        online = false

        val entry = translator.translate(Request("Bonjour", "fr", "en"))

        assertEquals("offline: Bonjour", entry.translatedText)
        assertTrue(entry.offline)
    }

    @Test
    fun online_googleComesFirst() = runBlocking {
        val pocket = Pocket(setOf("fr" to "en"))
        offline = pocket

        val entry = translator.translate(Request("Merci beaucoup", "fr", "en"))

        assertEquals("Thank you very much", entry.translatedText)
        assertFalse(entry.offline)
        assertEquals(0, pocket.calls)
    }

    @Test
    fun whenGoogleFails_theWatchTranslates_ifItCan() = runBlocking {
        offline = Pocket(setOf("fr" to "en"))
        engine.failure = CloudError.NETWORK

        assertTrue(translator.translate(Request("Bonjour", "fr", "en")).offline)

        // A pair the watch does not have: Google's error is the one reported.
        try {
            translator.translate(Request("Bonjour", "fr", "ja"))
            fail("expected a CloudException")
        } catch (e: CloudException) {
            assertEquals(CloudError.NETWORK, e.error)
        }
    }

    @Test
    fun anOfflineEngineThatFails_leavesItToGoogle() = runBlocking {
        offline = object : OfflineEngine {
            override suspend fun canTranslate(source: String?, target: String) = true
            override suspend fun translate(text: String, source: String?, target: String): Translated =
                throw IllegalStateException("model missing")
        }
        online = false

        // No connection according to the watch, yet Google answers: its translation is used.
        assertFalse(translator.translate(Request("Merci beaucoup", "fr", "en")).offline)

        // And when Google does not answer either, its error is the one reported.
        engine.failure = CloudError.NETWORK
        try {
            translator.translate(Request("Bonjour", "fr", "en"))
            fail("expected a CloudException")
        } catch (e: CloudException) {
            assertEquals(CloudError.NETWORK, e.error)
        }
    }

    @Test
    fun noOfflineEngine_noConnection_reportsTheNetwork() {
        online = false
        engine.failure = CloudError.NETWORK

        translator.submit(Request("Bonjour", "fr", "en"))

        assertEquals(CloudError.NETWORK, (translator.result.value as ResultState.Failed).error)
        assertNull(offline)
    }
}
