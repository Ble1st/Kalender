package de.ble1st.kalender.caldav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.SAXException

class CalDavXmlTest {

    @Test(expected = SAXException::class)
    fun `rejects XML with DOCTYPE declaration to prevent XXE`() {
        // Klassischer XXE-Payload: ohne Härtung würde &xxe; den Inhalt von /etc/passwd in den
        // geparsten href einschleusen. disallow-doctype-decl lehnt DOCTYPE komplett ab.
        val xml = """
            <?xml version="1.0"?>
            <!DOCTYPE d:multistatus [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:propstat><d:prop><d:current-user-principal><d:href>&xxe;</d:href></d:current-user-principal></d:prop></d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        CalDavXml.parseHrefProperty(xml, "current-user-principal")
    }

    @Test
    fun `parses current-user-principal href regardless of namespace prefix`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/remote.php/dav/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:current-user-principal>
                      <d:href>/remote.php/dav/principals/users/gerd/</d:href>
                    </d:current-user-principal>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val href = CalDavXml.parseHrefProperty(xml, "current-user-principal")
        assertEquals("/remote.php/dav/principals/users/gerd/", href)
    }

    @Test
    fun `parses calendar-home-set href with caldav namespace prefix`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav">
              <D:response>
                <D:href>/remote.php/dav/principals/users/gerd/</D:href>
                <D:propstat>
                  <D:prop>
                    <C:calendar-home-set>
                      <D:href>/remote.php/dav/calendars/gerd/</D:href>
                    </C:calendar-home-set>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val href = CalDavXml.parseHrefProperty(xml, "calendar-home-set")
        assertEquals("/remote.php/dav/calendars/gerd/", href)
    }

    @Test
    fun `parses calendar list and skips non-calendar collections`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/" xmlns:ic="http://apple.com/ns/ical/">
              <d:response>
                <d:href>/remote.php/dav/calendars/gerd/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection/></d:resourcetype>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/calendars/gerd/personal/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection/><cal:calendar/></d:resourcetype>
                    <d:displayname>Persönlich</d:displayname>
                    <cs:getctag>"12345"</cs:getctag>
                    <ic:calendar-color>#3B4291FF</ic:calendar-color>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val calendars = CalDavXml.parseCalendars(xml) { "https://example.com" + it }
        assertEquals(1, calendars.size)
        val calendar = calendars.first()
        assertEquals("https://example.com/remote.php/dav/calendars/gerd/personal/", calendar.url)
        assertEquals("Persönlich", calendar.displayName)
        assertEquals("\"12345\"", calendar.ctag)
        assertEquals(0xFF3B4291.toInt(), calendar.colorArgb)
    }

    @Test
    fun `parses object refs and only keeps ics resources`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/remote.php/dav/calendars/gerd/personal/</d:href>
                <d:propstat><d:prop><d:getetag/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/calendars/gerd/personal/event-1.ics</d:href>
                <d:propstat>
                  <d:prop><d:getetag>"abc123"</d:getetag></d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val refs = CalDavXml.parseObjectRefs(xml) { "https://example.com" + it }
        assertEquals(1, refs.size)
        assertEquals("https://example.com/remote.php/dav/calendars/gerd/personal/event-1.ics", refs.first().href)
        assertEquals("\"abc123\"", refs.first().etag)
    }

    @Test
    fun `returns null for missing property and empty list for blank input`() {
        assertNull(CalDavXml.parseHrefProperty("", "current-user-principal"))
        assertTrue(CalDavXml.parseCalendars("") { it }.isEmpty())
        assertTrue(CalDavXml.parseObjectRefs("") { it }.isEmpty())
    }
}
