package com.ddc.wear.translate.data

import com.ddc.wear.translate.store
import com.ddc.wear.translate.tempDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiKeysTest {
    private val typed = "AIzaSyA1234567890abcdefghijklmnopqrstuv"
    private val builtIn = "AIzaSyB1234567890abcdefghijklmnopqrstuv"

    @Test
    fun noKeyAnywhere() {
        val keys = ApiKeys(store(Settings.serializer(), Settings()), "")

        assertEquals("", keys.key.value)
        assertEquals(KeySource.NONE, keys.source)
    }

    @Test
    fun builtInKey_isUsed_untilOneIsTyped() {
        val keys = ApiKeys(store(Settings.serializer(), Settings()), " $builtIn ")
        assertEquals(builtIn, keys.key.value)
        assertEquals(KeySource.BUILT_IN, keys.source)

        // A tiny keyboard and a long key: spaces sneak in.
        keys.setTyped(" AIzaSyA1234567890 abcdefghijklmnopqrstuv\n")
        assertEquals(typed, keys.key.value)
        assertEquals(KeySource.TYPED, keys.source)

        keys.setTyped(null)
        assertEquals(builtIn, keys.key.value)
        assertEquals(KeySource.BUILT_IN, keys.source)
    }

    @Test
    fun typedKey_survivesARestart_andIsNotStoredAsIs() {
        val dir = tempDir()
        val settings = store(Settings.serializer(), Settings(), dir)
        ApiKeys(settings, "").setTyped(typed)

        assertTrue(settings.value.apiKeyCipher.isNotEmpty())
        assertFalse(settings.value.apiKeyCipher == typed)
        assertEquals(typed, ApiKeys(store(Settings.serializer(), Settings(), dir), "").key.value)
    }

    @Test
    fun aKeyThatCannotBeOpened_countsAsMissing() {
        // Sealed by the keystore of another watch (or of this one before a reset).
        val settings = store(Settings.serializer(), Settings(apiKeyCipher = "k:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        val keys = ApiKeys(settings, builtIn)

        assertEquals(builtIn, keys.key.value)
        assertEquals(KeySource.BUILT_IN, keys.source)
    }

    @Test
    fun shapeOfAGoogleKey() {
        assertTrue(ApiKeys.looksValid(typed))
        assertTrue(ApiKeys.looksValid("AIzaSy-_34567890abcdefghijklmnopqrstuv1"))
        assertFalse(ApiKeys.looksValid(typed.dropLast(1)))
        assertFalse(ApiKeys.looksValid(typed + "x"))
        assertFalse(ApiKeys.looksValid("ya29." + typed.drop(5)))
        assertFalse(ApiKeys.looksValid(""))
    }
}
