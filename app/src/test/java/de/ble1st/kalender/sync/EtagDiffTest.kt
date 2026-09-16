package de.ble1st.kalender.sync

import de.ble1st.kalender.caldav.CalDavObjectRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EtagDiffTest {

    @Test
    fun `unchanged etag is neither fetched nor deleted`() {
        val local = mapOf("a.ics" to "\"1\"")
        val remote = listOf(CalDavObjectRef("a.ics", "\"1\""))

        val diff = EtagDiff.compute(local, remote)

        assertTrue(diff.toFetch.isEmpty())
        assertTrue(diff.toDeleteHrefs.isEmpty())
    }

    @Test
    fun `changed etag is queued for fetch`() {
        val local = mapOf("a.ics" to "\"1\"")
        val remote = listOf(CalDavObjectRef("a.ics", "\"2\""))

        val diff = EtagDiff.compute(local, remote)

        assertEquals(listOf(CalDavObjectRef("a.ics", "\"2\"")), diff.toFetch)
        assertTrue(diff.toDeleteHrefs.isEmpty())
    }

    @Test
    fun `new remote object with no local counterpart is queued for fetch`() {
        val diff = EtagDiff.compute(emptyMap(), listOf(CalDavObjectRef("new.ics", "\"1\"")))

        assertEquals(1, diff.toFetch.size)
        assertEquals("new.ics", diff.toFetch.first().href)
    }

    @Test
    fun `local object missing from remote listing is queued for deletion`() {
        val local = mapOf("gone.ics" to "\"1\"")

        val diff = EtagDiff.compute(local, emptyList())

        assertTrue(diff.toFetch.isEmpty())
        assertEquals(listOf("gone.ics"), diff.toDeleteHrefs)
    }

    @Test
    fun `mixed scenario computes fetch and delete sets independently`() {
        val local = mapOf(
            "unchanged.ics" to "\"1\"",
            "changed.ics" to "\"1\"",
            "removed.ics" to "\"1\"",
        )
        val remote = listOf(
            CalDavObjectRef("unchanged.ics", "\"1\""),
            CalDavObjectRef("changed.ics", "\"2\""),
            CalDavObjectRef("new.ics", "\"1\""),
        )

        val diff = EtagDiff.compute(local, remote)

        assertEquals(setOf("changed.ics", "new.ics"), diff.toFetch.map { it.href }.toSet())
        assertEquals(listOf("removed.ics"), diff.toDeleteHrefs)
    }
}
