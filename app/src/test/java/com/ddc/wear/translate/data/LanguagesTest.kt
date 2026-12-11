package com.ddc.wear.translate.data

import com.ddc.wear.translate.Immediate
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.demo.FakeEngine
import com.ddc.wear.translate.store
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {

    @Test
    fun oldCodes_areBroughtUpToDate() {
        assertEquals("he", Languages.normalize("iw"))
        assertEquals("jv", Languages.normalize("jw"))
        assertEquals("zh-CN", Languages.normalize("zh"))
        assertEquals("fil", Languages.normalize("tl"))
        assertEquals("fr", Languages.normalize("fr"))
    }

    @Test
    fun bundledList_hasNoDuplicate_andOnlyCurrentCodes() {
        assertEquals(Languages.bundled.size, Languages.bundled.toSet().size)
        assertTrue(Languages.bundled.all { Languages.normalize(it) == it })
        assertTrue(Languages.bundled.size > 130)
    }

    @Test
    fun names_areInTheWatchLanguage_andCapitalised() {
        assertEquals("Anglais", Languages.displayName("en", Locale.FRENCH))
        assertEquals("French", Languages.displayName("fr", Locale.ENGLISH))
        assertTrue(Languages.displayName("zh-CN", Locale.ENGLISH).contains("Chinese"))
        assertTrue(Languages.displayName("zh-TW", Locale.FRENCH).startsWith("Chinois"))
        // A code the system has no name for is shown as it is rather than blank.
        assertEquals("qqq", Languages.displayName("qqq", Locale.ENGLISH))
    }

    @Test
    fun watchLanguage_asATranslationLanguage() {
        assertEquals("fr", Languages.deviceLanguage(Locale.CANADA_FRENCH))
        assertEquals("zh-CN", Languages.deviceLanguage(Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh-TW", Languages.deviceLanguage(Locale.TRADITIONAL_CHINESE))
        assertEquals("zh-TW", Languages.deviceLanguage(Locale.forLanguageTag("zh-Hant-HK")))
        assertEquals("no", Languages.deviceLanguage(Locale.forLanguageTag("nb-NO")))
        assertEquals("he", Languages.deviceLanguage(Locale.forLanguageTag("he-IL")))
        assertEquals("id", Languages.deviceLanguage(Locale.forLanguageTag("id-ID")))
        assertEquals("en", Languages.deviceLanguage(Locale.ROOT))
    }

    @Test
    fun speech_wantsARegion() {
        val france = Locale.FRANCE
        assertEquals("en-US", Languages.speechTag("en", france))
        assertEquals("ja-JP", Languages.speechTag("ja", france))
        assertEquals("pt-BR", Languages.speechTag("pt", france))
        assertEquals("he-IL", Languages.speechTag("iw", france))
        assertEquals("zh-CN", Languages.speechTag("zh-CN", france))
        // No usual region known: the bare code.
        assertEquals("haw", Languages.speechTag("haw", france))
    }

    @Test
    fun speech_inTheWatchOwnLanguage_usesTheWatchRegion() {
        assertEquals("fr-CA", Languages.speechTag("fr", Locale.CANADA_FRENCH))
        assertEquals("en-GB", Languages.speechTag("en", Locale.UK))
        assertEquals("fr-FR", Languages.speechTag("fr", Locale.UK))
        // A watch in a language without country keeps the usual region.
        assertEquals("fr-FR", Languages.speechTag("fr", Locale.FRENCH))
    }

    @Test
    fun cloudSpeech_andCloudVoices_haveTheirOwnChinese() {
        assertEquals("cmn-Hans-CN", Languages.cloudSpeechTag("zh-CN", Locale.FRANCE))
        assertEquals("cmn-Hant-TW", Languages.cloudSpeechTag("zh-TW", Locale.FRANCE))
        assertEquals("cmn-CN", Languages.cloudVoiceTag("zh", Locale.FRANCE))
        assertEquals("de-DE", Languages.cloudSpeechTag("de", Locale.FRANCE))
        assertEquals("de-DE", Languages.cloudVoiceTag("de", Locale.FRANCE))
    }

    @Test
    fun shortLabels() {
        assertEquals("FR", Languages.shortLabel("fr"))
        assertEquals("ZH", Languages.shortLabel("zh-CN"))
        assertEquals("ZH-T", Languages.shortLabel("zh-TW"))
        assertEquals("MNI", Languages.shortLabel("mni-Mtei"))
        assertEquals("A", Languages.shortLabel(Languages.AUTO))
    }

    @Test
    fun sorting_followsTheLanguageOfTheWatch() {
        val sorted = Languages.sorted(
            listOf(Language("es", "Espagnol"), Language("et", "Estonien"), Language("en", "Anglais"), Language("el", "Écossais")),
            Locale.FRENCH,
        )
        // "É" sorts with "E", not after "Z".
        assertEquals(listOf("Anglais", "Écossais", "Espagnol", "Estonien"), sorted.map { it.name })
    }

    // ───────────────────────────── Catalogue ─────────────────────────────

    private fun catalog(engine: FakeEngine, locale: () -> Locale, now: () -> Long = { 0L }) = LanguageCatalog(
        cache = store(LanguageCache.serializer(), LanguageCache()),
        engine = { engine },
        scope = Immediate,
        locale = locale,
        now = now,
    )

    @Test
    fun catalog_startsWithTheBundledList_sortedByName() {
        val catalog = catalog(FakeEngine(), { Locale.FRENCH })

        assertEquals(Languages.bundled.size, catalog.languages.value.size)
        assertEquals("Afrikaans", catalog.languages.value.first().name)
        assertEquals("Anglais", catalog.name("en"))
        assertEquals("Hébreu", catalog.name("iw"))
        assertTrue(catalog.isKnown("ja"))
        assertFalse(catalog.isKnown("qqq"))
    }

    @Test
    fun catalog_takesGooglesList_andKeepsItForAMonth() {
        var clock = 0L
        var calls = 0
        val engine = FakeEngine()
        val counting = object : com.ddc.wear.translate.cloud.TranslationEngine by engine {
            override suspend fun languages(displayLanguage: String): List<Language> {
                calls++
                return listOf(Language("en", "anglais"), Language("qqq", ""), Language("fr", "français"))
            }
        }
        val catalog = LanguageCatalog(store(LanguageCache.serializer(), LanguageCache()), { counting }, Immediate, { Locale.FRENCH }, { clock })

        catalog.refreshIfStale()

        assertEquals(listOf("Anglais", "Français", "Qqq"), catalog.languages.value.map { it.name })
        assertTrue(catalog.isKnown("qqq"))

        // Fresh: not asked again; a month later: asked again.
        clock += 29L * 24 * 60 * 60 * 1000
        catalog.refreshIfStale()
        assertEquals(1, calls)
        clock += 2L * 24 * 60 * 60 * 1000
        catalog.refreshIfStale()
        assertEquals(2, calls)
    }

    @Test
    fun catalog_whenGoogleCannotBeReached_keepsWorking() {
        val engine = FakeEngine().apply { failure = CloudError.NETWORK }
        val catalog = catalog(engine, { Locale.ENGLISH })

        catalog.refreshIfStale()

        assertEquals(Languages.bundled.size, catalog.languages.value.size)
        assertEquals("French", catalog.name("fr"))
    }

    @Test
    fun catalog_followsTheWatchLanguage() {
        var locale = Locale.FRENCH
        val catalog = catalog(FakeEngine(), { locale })
        assertEquals("Allemand", catalog.name("de"))

        locale = Locale.ENGLISH
        catalog.publish()

        assertEquals("German", catalog.name("de"))
    }
}
