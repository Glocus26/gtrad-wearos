package com.ddc.wear.translate.data

import com.ddc.wear.translate.FakeModels
import com.ddc.wear.translate.Immediate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OfflineLanguagesTest {

    private val models = FakeModels(onWatch = setOf("en", "fr"))
    private val offline = OfflineLanguages(models, Immediate)

    @Test
    fun supportedLanguages_useTheAppsCodes() {
        assertTrue("zh-CN" in offline.supported)
        assertTrue("fil" in offline.supported)
        assertTrue("he" in offline.supported)
        assertFalse("zh" in offline.supported)
        assertFalse("tl" in offline.supported)
    }

    @Test
    fun refresh_tellsWhatIsOnTheWatch() {
        assertEquals(ModelState.ABSENT, offline.state("fr"))

        offline.refresh()

        assertEquals(ModelState.READY, offline.state("fr"))
        assertEquals(ModelState.READY, offline.state("en"))
        assertEquals(ModelState.ABSENT, offline.state("es"))
    }

    @Test
    fun download_goesThroughDownloadingToReady() {
        val gate = CompletableDeferred<Unit>()
        models.gate = gate

        offline.download("es")
        assertEquals(ModelState.DOWNLOADING, offline.state("es"))
        // Asking twice changes nothing.
        offline.download("es")

        gate.complete(Unit)
        assertEquals(ModelState.READY, offline.state("es"))
        assertTrue("es" in models.onWatch)
    }

    @Test
    fun download_usesTheModelsOwnCode() {
        offline.download("zh-CN")
        offline.download("iw")

        assertTrue("zh" in models.onWatch)
        assertTrue("he" in models.onWatch)
        assertEquals(ModelState.READY, offline.state("zh-CN"))
        assertEquals(ModelState.READY, offline.state("he"))
    }

    @Test
    fun aFailedDownload_saysSo_andCanBeRetried() {
        models.failDownloads = true
        offline.download("es")
        assertEquals(ModelState.FAILED, offline.state("es"))

        // Looking again at what is on the watch does not hide the failure.
        offline.refresh()
        assertEquals(ModelState.FAILED, offline.state("es"))

        models.failDownloads = false
        offline.download("es")
        assertEquals(ModelState.READY, offline.state("es"))
    }

    @Test
    fun aLanguageWithoutModel_isIgnored() {
        offline.download("qqq")

        assertEquals(ModelState.ABSENT, offline.state("qqq"))
    }

    @Test
    fun delete_removesTheModel_butNeverEnglish() {
        offline.refresh()

        offline.delete("fr")
        offline.delete("en")

        assertEquals(ModelState.ABSENT, offline.state("fr"))
        assertFalse("fr" in models.onWatch)
        assertEquals(ModelState.READY, offline.state("en"))
        assertTrue("en" in models.onWatch)
    }

    @Test
    fun canTranslate_needsBothLanguages() = runBlocking {
        assertTrue(offline.canTranslate("fr", "en"))
        assertTrue(offline.canTranslate("en", "fr"))
        assertFalse(offline.canTranslate("fr", "es"))
        assertFalse(offline.canTranslate("es", "en"))
        // Detection: only the target can be known in advance.
        assertTrue(offline.canTranslate(null, "en"))
        assertFalse(offline.canTranslate(null, "es"))
    }

    @Test
    fun translate_usesTheModels() = runBlocking {
        val translated = offline.translate("Bonjour", "fr", "en")

        assertEquals("[fr>en] Bonjour", translated.text)
        assertNull(translated.detectedSource)
    }

    @Test
    fun translate_mapsTheCodes() = runBlocking {
        models.onWatch += "zh"

        assertEquals("[zh>en] 你好", offline.translate("你好", "zh-CN", "en").text)
    }

    @Test
    fun translate_detectsTheLanguage() = runBlocking {
        models.identified = "fr"

        val translated = offline.translate("Bonjour", null, "en")

        assertEquals("[fr>en] Bonjour", translated.text)
        assertEquals("fr", translated.detectedSource)
    }

    @Test
    fun translate_failsWhenTheLanguageIsUnknownOrMissing() = runBlocking {
        models.identified = null
        try {
            offline.translate("???", null, "en")
            fail("expected a failure")
        } catch (e: IllegalStateException) {
            // Expected: nothing to translate from.
        }

        models.identified = "de"
        try {
            offline.translate("Guten Tag", null, "en")
            fail("expected a failure")
        } catch (e: IllegalStateException) {
            // Expected: German is not on the watch.
        }
    }

    @Test
    fun sameLanguage_needsNoTranslation() = runBlocking {
        assertEquals("Hello", offline.translate("Hello", "en", "en").text)
        assertTrue(models.translated.isEmpty())
    }
}
