package com.ddc.wear.translate.data

import com.ddc.wear.translate.store
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageChoiceTest {
    private var device = "fr"
    private val settings = store(Settings.serializer(), Settings())
    private val choice = LanguageChoice(settings) { device }

    private val pair get() = settings.value.source to settings.value.target

    @Test
    fun firstLaunch_fromTheWatchLanguageIntoEnglish() {
        choice.ensureDefaults()
        assertEquals("fr" to "en", pair)
    }

    @Test
    fun firstLaunch_onAnEnglishWatch_intoSpanish() {
        device = "en"
        choice.ensureDefaults()
        assertEquals("en" to "es", pair)
    }

    @Test
    fun defaults_doNotOverrideAChoice() {
        settings.update { it.copy(source = "de", target = "it") }
        choice.ensureDefaults()
        assertEquals("de" to "it", pair)
    }

    @Test
    fun swap_exchangesBothSides() {
        settings.update { it.copy(source = "fr", target = "en") }
        choice.swap()
        assertEquals("en" to "fr", pair)
    }

    @Test
    fun swap_fromDetect_usesTheDetectedLanguage() {
        settings.update { it.copy(source = Languages.AUTO, target = "en") }
        choice.swap(detected = "ja")
        assertEquals("en" to "ja", pair)
    }

    @Test
    fun swap_fromDetect_withNothingDetected_fallsBackOnTheWatchLanguage() {
        settings.update { it.copy(source = Languages.AUTO, target = "en") }
        choice.swap()
        assertEquals("en" to "fr", pair)

        // ... unless that is the language already on the other side.
        settings.update { it.copy(source = Languages.AUTO, target = "fr") }
        choice.swap()
        assertEquals("fr" to "en", pair)
    }

    @Test
    fun choosingTheOtherSidesLanguage_swaps() {
        settings.update { it.copy(source = "fr", target = "en") }

        choice.setSource("en")
        assertEquals("en" to "fr", pair)

        choice.setTarget("en")
        assertEquals("fr" to "en", pair)
    }

    @Test
    fun choosingTheTargetAsSource_fromDetect_picksAnotherTarget() {
        settings.update { it.copy(source = Languages.AUTO, target = "en") }

        choice.setSource("en")

        assertEquals("en" to "fr", pair)
    }

    @Test
    fun recentLanguages_newestFirst_fiveAtMost_withoutDetect() {
        settings.update { it.copy(source = "fr", target = "en") }
        listOf("de", "it", "es", "ja", "pt", "de").forEach(choice::setTarget)
        choice.setSource(Languages.AUTO)

        assertEquals(listOf("de", "pt", "ja", "es", "it"), settings.value.recent)
        assertEquals(Languages.AUTO, settings.value.source)
    }
}
