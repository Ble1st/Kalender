package de.ble1st.kalender.data

import de.ble1st.kalender.data.db.CalendarObjectEntity
import de.ble1st.kalender.ical.IcsCalendar
import net.fortuna.ical4j.model.Calendar

/**
 * Hält geparste iCalendar-Ressourcen, damit nicht jeder Neuaufbau einer Ansicht jede Serie erneut
 * parst. Der Schlüssel enthält Inhalt, ETag und lokale Änderungszeit – jede Änderung am Objekt
 * erzwingt ein neues Parsen. Nicht parsebare Ressourcen werden ebenfalls gemerkt (als null).
 */
class ParsedIcsCache(private val maxEntries: Int = 500) {

    private data class Entry(val fingerprint: Long, val calendar: Calendar?)

    private val entries = object : LinkedHashMap<Long, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Entry>?): Boolean = size > maxEntries
    }

    @Volatile
    var parseCount: Int = 0
        private set

    fun get(obj: CalendarObjectEntity): Calendar? {
        val fingerprint = fingerprint(obj)
        synchronized(entries) {
            entries[obj.id]?.takeIf { it.fingerprint == fingerprint }?.let { return it.calendar }
        }
        val parsed = runCatching { IcsCalendar.parse(obj.rawIcs) }.getOrNull()
        synchronized(entries) {
            parseCount++
            entries[obj.id] = Entry(fingerprint, parsed)
        }
        return parsed
    }

    private fun fingerprint(obj: CalendarObjectEntity): Long {
        var result = obj.rawIcs.hashCode().toLong()
        result = 31 * result + obj.rawIcs.length
        result = 31 * result + (obj.etag?.hashCode() ?: 0)
        result = 31 * result + obj.updatedAtLocal
        return result
    }
}
