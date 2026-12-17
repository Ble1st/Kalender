package de.ble1st.kalender.caldav

import org.w3c.dom.Element
import java.net.URLDecoder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

/**
 * Namespace-unabhängiges Parsen von CalDAV-Multistatus-Antworten (RFC 4791), analog zu Galeries
 * `WebDavXml`: Server verwenden unterschiedliche Namespace-Präfixe (`D:`, `d:`, `cal:`, teils gar
 * keins), deshalb wird über [org.w3c.dom.Document.getElementsByTagNameNS] mit Wildcard-Namespace
 * nur nach dem lokalen Elementnamen gesucht.
 */
internal object CalDavXml {

    fun parseHrefProperty(xml: String, propertyLocalName: String): String? {
        if (xml.isBlank()) return null
        val document = parse(xml)
        val propEl = document.getElementsByTagNameNS("*", propertyLocalName).item(0) as? Element ?: return null
        val href = propEl.getElementsByTagNameNS("*", "href").item(0)?.textContent ?: return null
        return URLDecoder.decode(href, "UTF-8")
    }

    fun parseCalendars(xml: String, resolve: (String) -> String): List<CalDavCalendarInfo> {
        if (xml.isBlank()) return emptyList()
        val document = parse(xml)
        val responses = document.getElementsByTagNameNS("*", "response")
        val calendars = mutableListOf<CalDavCalendarInfo>()
        for (i in 0 until responses.length) {
            val responseEl = responses.item(i) as Element
            val resourceTypeEl = responseEl.getElementsByTagNameNS("*", "resourcetype").item(0) as? Element
                ?: continue
            val isCalendar = resourceTypeEl.getElementsByTagNameNS("*", "calendar").length > 0
            if (!isCalendar) continue

            val href = responseEl.getElementsByTagNameNS("*", "href").item(0)?.textContent ?: continue
            val decodedHref = URLDecoder.decode(href, "UTF-8")
            val displayName = responseEl.getElementsByTagNameNS("*", "displayname").item(0)?.textContent
                ?.takeIf { it.isNotBlank() }
                ?: decodedHref.trimEnd('/').substringAfterLast('/')
            val ctag = responseEl.getElementsByTagNameNS("*", "getctag").item(0)?.textContent
            val colorText = responseEl.getElementsByTagNameNS("*", "calendar-color").item(0)?.textContent
            val colorArgb = colorText?.let { parseCalendarColor(it) }

            calendars += CalDavCalendarInfo(
                url = resolve(decodedHref),
                displayName = displayName,
                colorArgb = colorArgb,
                ctag = ctag,
            )
        }
        return calendars
    }

    fun parseObjectRefs(xml: String, resolve: (String) -> String): List<CalDavObjectRef> {
        if (xml.isBlank()) return emptyList()
        val document = parse(xml)
        val responses = document.getElementsByTagNameNS("*", "response")
        val refs = mutableListOf<CalDavObjectRef>()
        for (i in 0 until responses.length) {
            val responseEl = responses.item(i) as Element
            val href = responseEl.getElementsByTagNameNS("*", "href").item(0)?.textContent ?: continue
            val decodedHref = URLDecoder.decode(href, "UTF-8")
            // Nur einzelne Kalenderobjekte, nicht die angefragte Sammlung selbst, die bei Depth:1
            // ebenfalls als eigener <response>-Eintrag zurückkommt.
            if (!decodedHref.endsWith(".ics")) continue
            val etag = responseEl.getElementsByTagNameNS("*", "getetag").item(0)?.textContent
            refs += CalDavObjectRef(href = resolve(decodedHref), etag = etag)
        }
        return refs
    }

    /** Akzeptiert sowohl "#RRGGBB" als auch das von Apple/Nextcloud verwendete "#RRGGBBAA". */
    private fun parseCalendarColor(text: String): Int? {
        val hex = text.trim().removePrefix("#")
        return when (hex.length) {
            6 -> ("FF$hex").toLongOrNull(16)?.toInt()
            8 -> {
                val rgb = hex.substring(0, 6)
                val alpha = hex.substring(6, 8)
                ("$alpha$rgb").toLongOrNull(16)?.toInt()
            }
            else -> null
        }
    }

    /**
     * XXE-Härtung: PROPFIND-Antworten kommen von einem fremden CalDAV-Server, deshalb wird
     * DOCTYPE komplett verboten und externe Entities/DTDs deaktiviert (Standard-Empfehlung gegen
     * XML External Entity-Angriffe – sonst könnte ein bösartiger Server über eine präparierte
     * Antwort lokale Dateien auslesen oder interne Netzwerkanfragen auslösen).
     */
    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isXIncludeAware = false
        isExpandEntityReferences = false
        // Die http://-Literale sind Feature-Namen der Parser-API, keine abgerufenen URLs – hier
        // wird nichts unverschlüsselt übertragen (NOSONAR, xml:S5332).
        trySetFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true)
        trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true) // NOSONAR
        trySetFeature("http://xml.org/sax/features/external-general-entities", false) // NOSONAR
        trySetFeature("http://xml.org/sax/features/external-parameter-entities", false) // NOSONAR
        trySetFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) // NOSONAR
    }.newDocumentBuilder().parse(xml.byteInputStream())

    /** Manche Parser-Implementierungen kennen einzelne Features nicht – das darf die Härtung der
     * übrigen Features nicht verhindern, deshalb pro Feature einzeln best-effort setzen. */
    private fun DocumentBuilderFactory.trySetFeature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // Feature vom Parser nicht unterstützt – die übrigen Härtungen bleiben aktiv.
        }
    }
}
