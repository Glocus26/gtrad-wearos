package com.ddc.wear.translate.complication

import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import com.ddc.wear.translate.TranslateApplication
import com.ddc.wear.translate.tile.TileContent
import com.ddc.wear.translate.tile.TranslateTileService
import com.ddc.wear.translate.ui.PIXEL_WATCH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the tile and the complication say, in the real application (no stand-ins). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PIXEL_WATCH)
class ShortcutsTest {

    private val application: TranslateApplication = ApplicationProvider.getApplicationContext()
    private val service = Robolectric.buildService(TranslateComplicationService::class.java).create().get()

    private fun text(data: Any?): String = when (data) {
        is ShortTextComplicationData -> data.text.getTextAt(application.resources, java.time.Instant.EPOCH).toString()
        is LongTextComplicationData -> data.text.getTextAt(application.resources, java.time.Instant.EPOCH).toString()
        else -> ""
    }

    @Test
    fun complication_everySupportedType() {
        val short = service.build(ComplicationType.SHORT_TEXT, "fr", "en", null)
        assertTrue(short is ShortTextComplicationData)
        assertEquals("EN", text(short))
        assertNotNull((short as ShortTextComplicationData).monochromaticImage)

        val long = service.build(ComplicationType.LONG_TEXT, "fr", "en", null)
        assertTrue(long is LongTextComplicationData)
        assertEquals("French → English", text(long))

        assertTrue(service.build(ComplicationType.MONOCHROMATIC_IMAGE, "fr", "en", null) is MonochromaticImageComplicationData)
        assertTrue(service.build(ComplicationType.SMALL_IMAGE, "fr", "en", null) is SmallImageComplicationData)
        assertNull(service.build(ComplicationType.RANGED_VALUE, "fr", "en", null))
    }

    @Test
    fun complication_withDetection() {
        assertEquals("Detect → English", text(service.build(ComplicationType.LONG_TEXT, "auto", "en", null)))
        assertEquals("ZH", text(service.build(ComplicationType.SHORT_TEXT, "en", "zh-CN", null)))
    }

    @Test
    fun complication_preview() {
        for (type in listOf(ComplicationType.SHORT_TEXT, ComplicationType.LONG_TEXT, ComplicationType.MONOCHROMATIC_IMAGE, ComplicationType.SMALL_IMAGE)) {
            assertNotNull(type.name, service.getPreviewData(type))
        }
    }

    @Test
    fun tile_namesTheLanguagePair() {
        val settings = application.container.settings
        settings.update { it.copy(source = "fr", target = "en") }
        assertEquals(TileContent("French", "English"), TranslateTileService.content(application))
        assertEquals("French → English", TranslateTileService.content(application).title)

        settings.update { it.copy(source = "auto", target = "es") }
        assertEquals(TileContent("Detect", "Spanish"), TranslateTileService.content(application))

        // Names that would not fit the top of a round screen give way to the codes.
        settings.update { it.copy(source = "zh-CN", target = "pt") }
        assertEquals(TileContent("ZH", "PT"), TranslateTileService.content(application))
    }
}
