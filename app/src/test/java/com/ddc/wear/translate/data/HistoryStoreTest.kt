package com.ddc.wear.translate.data

import com.ddc.wear.translate.Immediate
import com.ddc.wear.translate.store
import com.ddc.wear.translate.tempDir
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryStoreTest {
    private val history = HistoryStore(store(History.serializer(), History()))

    private fun entry(id: Long, text: String = "text $id", target: String = "en", starred: Boolean = false) =
        Entry(id = id, sourceLang = "fr", targetLang = target, sourceText = text, translatedText = "[$target] $text", time = id, starred = starred)

    @Test
    fun newestFirst() {
        history.record(entry(1), keepHistory = true)
        history.record(entry(2), keepHistory = true)

        assertEquals(listOf(2L, 1L), history.entries.map { it.id })
    }

    @Test
    fun sameTextAgain_movesUp_andKeepsItsStar() {
        history.record(entry(1, "Bonjour"), keepHistory = true)
        history.setStarred(history.find(1)!!, true)
        history.record(entry(2, "Merci"), keepHistory = true)

        val again = history.record(entry(3, "Bonjour "), keepHistory = true)

        assertTrue(again.starred)
        assertEquals(listOf(3L, 2L), history.entries.map { it.id })
    }

    @Test
    fun sameTextToAnotherLanguage_isAnotherEntry() {
        history.record(entry(1, "Bonjour", target = "en"), keepHistory = true)
        history.record(entry(2, "Bonjour", target = "es"), keepHistory = true)

        assertEquals(2, history.entries.size)
    }

    @Test
    fun historyOff_nothingIsWritten_unlessStarred() {
        val plain = history.record(entry(1), keepHistory = false)

        assertFalse(plain.inHistory)
        assertTrue(history.entries.isEmpty())

        // Starring it afterwards keeps it, in the favourites only.
        val starred = history.setStarred(plain, true)
        assertTrue(starred.starred)
        assertEquals(listOf(1L), history.entries.map { it.id })
        assertFalse(history.entries.single().inHistory)

        // And unstarring lets it go.
        history.setStarred(starred, false)
        assertTrue(history.entries.isEmpty())
    }

    @Test
    fun clearHistory_keepsFavourites_outOfTheHistory() {
        history.record(entry(1), keepHistory = true)
        history.record(entry(2, starred = true), keepHistory = true)

        history.clearHistory()

        assertEquals(listOf(2L), history.entries.map { it.id })
        assertFalse(history.entries.single().inHistory)
        assertTrue(history.entries.single().starred)
    }

    @Test
    fun remove_fromHistory_keepsAStarredEntryInFavourites() {
        history.record(entry(1, starred = true), keepHistory = true)
        history.record(entry(2), keepHistory = true)

        history.remove(1, fromFavourites = false)
        history.remove(2, fromFavourites = false)

        assertEquals(listOf(1L), history.entries.map { it.id })
        assertFalse(history.find(1)!!.inHistory)
        assertNull(history.find(2))
    }

    @Test
    fun remove_fromFavourites_keepsItInTheHistory() {
        history.record(entry(1, starred = true), keepHistory = true)

        history.remove(1, fromFavourites = true)

        assertFalse(history.find(1)!!.starred)
        assertTrue(history.find(1)!!.inHistory)

        // Removed from both: gone.
        history.remove(1, fromFavourites = false)
        assertNull(history.find(1))
    }

    @Test
    fun atMostAHundredPlainEntries_favouritesDoNotCount() {
        history.record(entry(1, starred = true), keepHistory = true)
        for (id in 2L..120L) history.record(entry(id), keepHistory = true)

        assertEquals(101, history.entries.size)
        assertEquals(120L, history.entries.first().id)
        // The oldest plain ones went; the old favourite stayed.
        assertNull(history.find(2))
        assertTrue(history.find(1)!!.starred)
    }

    @Test
    fun survivesARestart() {
        val dir = tempDir()
        HistoryStore(store(History.serializer(), History(), dir)).record(entry(7, "Bonjour"), keepHistory = true)

        val reopened = HistoryStore(JsonStore(File(dir, "store.json"), History.serializer(), History(), Immediate, Dispatchers.Unconfined))

        assertEquals("Bonjour", reopened.find(7)!!.sourceText)
    }

    @Test
    fun unreadableFile_startsAfresh() {
        val dir = tempDir()
        File(dir, "store.json").writeText("{ not json")

        assertTrue(HistoryStore(store(History.serializer(), History(), dir)).entries.isEmpty())
    }
}
