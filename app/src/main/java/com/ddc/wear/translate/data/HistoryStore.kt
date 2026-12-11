package com.ddc.wear.translate.data

import kotlinx.coroutines.flow.StateFlow

/** Past translations, newest first. Favourites survive "clear history". */
class HistoryStore(private val store: JsonStore<History>) {
    val state: StateFlow<History> get() = store.state

    val entries: List<Entry> get() = store.value.entries

    fun find(id: Long): Entry? = entries.firstOrNull { it.id == id }

    /**
     * Files a new translation at the top. Translating the same text again does not create a
     * duplicate: the old entry moves up and keeps its star.
     */
    fun record(entry: Entry, keepHistory: Boolean): Entry {
        val twin = entries.firstOrNull { it.sameRequestAs(entry) }
        val merged = entry.copy(starred = twin?.starred ?: entry.starred, inHistory = keepHistory)
        // With history turned off, only what is starred is written down.
        if (!keepHistory && !merged.starred) return merged
        store.update { history ->
            History(trim(listOf(merged) + history.entries.filterNot { it.id == twin?.id || it.id == merged.id }))
        }
        return merged
    }

    /** Stars or unstars; an entry that was never stored (history off) is stored on starring. */
    fun setStarred(entry: Entry, starred: Boolean): Entry {
        val updated = entry.copy(starred = starred)
        store.update { history ->
            val known = history.entries.any { it.id == entry.id }
            val list = when {
                known -> history.entries.map { if (it.id == entry.id) it.copy(starred = starred) else it }
                starred -> listOf(updated) + history.entries
                else -> history.entries
            }
            // Unstarred and no longer part of the history: nothing keeps it.
            History(list.filter { it.starred || it.inHistory })
        }
        return find(entry.id) ?: updated
    }

    fun delete(id: Long) {
        store.update { history -> History(history.entries.filterNot { it.id == id }) }
    }

    /** Removes an entry from the favourites or from the history, whichever list it was shown in. */
    fun remove(id: Long, fromFavourites: Boolean) {
        store.update { history ->
            History(
                history.entries.mapNotNull { entry ->
                    if (entry.id != id) return@mapNotNull entry
                    val left = if (fromFavourites) entry.copy(starred = false) else entry.copy(inHistory = false)
                    left.takeIf { it.starred || it.inHistory }
                },
            )
        }
    }

    fun clearHistory() {
        store.update { history ->
            History(history.entries.filter { it.starred }.map { it.copy(inHistory = false) })
        }
    }

    private fun trim(list: List<Entry>): List<Entry> {
        var plain = 0
        return list.filter { it.starred || plain++ < MAX_PLAIN }
    }

    private fun Entry.sameRequestAs(other: Entry) =
        targetLang == other.targetLang && sourceLang == other.sourceLang &&
            sourceText.trim() == other.sourceText.trim()

    private companion object {
        const val MAX_PLAIN = 100
    }
}
