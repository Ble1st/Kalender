package de.ble1st.kalender.caldav

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

class CalDavAuthException(message: String) : IOException(message)

/** Ein vom Server gelieferter href verwies auf einen anderen Host/ein anderes Schema als den
 * konfigurierten CalDAV-Server – die Anfrage wird abgelehnt statt Basic-Auth-Zugangsdaten an einen
 * fremden Host zu senden (z. B. falls ein manipulierter/kompromittierter Server absolute hrefs auf
 * einen Angreifer-Host liefert). */
class CalDavUntrustedHostException(message: String) : IOException(message)

/** Server-Adresse nutzt http:// statt https://. Kalender spricht ausschließlich TLS: die
 * Network-Security-Config (res/xml/network_security_config.xml) verbietet Klartext ohnehin
 * plattformweit, ein früherer "Trotzdem fortfahren"-Dialog lief deshalb nur ins Leere (Audit
 * 2026-09-23, M6). Diese Ausnahme macht den Grund vor dem ersten Netzwerkversuch klar sichtbar. */
class CalDavCleartextBlockedException :
    IOException("Unverschlüsseltes HTTP wird nicht unterstützt – bitte eine https://-Adresse verwenden.")

class CalDavConflictException(message: String) : IOException(message)

data class CalDavConfig(
    val serverUrl: String,
    val username: String,
    val password: String,
)

data class CalDavDiscovery(
    val principalUrl: String,
    val calendarHomeSetUrl: String,
    val calendars: List<CalDavCalendarInfo>,
)

data class CalDavCalendarInfo(
    val url: String,
    val displayName: String,
    val colorArgb: Int?,
    val ctag: String?,
)

data class CalDavObjectRef(val href: String, val etag: String?)

/** Die neue ETag nach einem PUT, falls der Server sie mitliefert – sonst muss die Sync-Engine
 * nach dem Upload ein GET nachholen, um die aktuelle ETag zu erfahren. */
data class CalDavPutResult(val etag: String?)

/**
 * CalDAV-Client (RFC 4791) auf Basis von OkHttp – gleiches Grundmuster wie Galeries
 * `WebDavClient`/`WebDavXml`: Basic Auth über [Credentials.basic], kein eigener TrustManager (TLS
 * kommt von der Plattform), ausschließlich HTTPS (siehe [CalDavCleartextBlockedException]).
 */
class CalDavClient(private val config: CalDavConfig) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val baseUrl: HttpUrl = run {
        val normalized = if (config.serverUrl.endsWith("/")) config.serverUrl else "${config.serverUrl}/"
        normalized.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Ungültige Server-Adresse: ${config.serverUrl}")
    }

    init {
        if (baseUrl.scheme != "https") {
            throw CalDavCleartextBlockedException()
        }
    }

    /** Löst [url] gegen [baseUrl] auf und lässt danach nur denselben Host+Schema wie den
     * konfigurierten Server zu – jeder aufgelöste href läuft hierüber, bevor requestBuilder() den
     * Basic-Auth-Header anhängt, damit ein Server niemals per href-Antwort die Zugangsdaten an
     * einen fremden Host umleiten kann. */
    private fun absolute(url: String): HttpUrl {
        val resolved = url.toHttpUrlOrNull() ?: baseUrl.resolve(url)
            ?: throw IOException("Konnte Pfad nicht auflösen: $url")
        if (resolved.scheme != baseUrl.scheme || resolved.host != baseUrl.host) {
            throw CalDavUntrustedHostException(
                "Server verwies auf einen fremden Host (${resolved.scheme}://${resolved.host}) – Anfrage abgelehnt",
            )
        }
        return resolved
    }

    private fun requestBuilder(url: HttpUrl): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", Credentials.basic(config.username, config.password))

    suspend fun testConnection(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { discoverPrincipal() }.map { }
    }

    suspend fun discover(): Result<CalDavDiscovery> = withContext(Dispatchers.IO) {
        runCatching {
            val principalUrl = discoverPrincipal()
            val homeSetUrl = discoverCalendarHomeSet(principalUrl)
            val calendars = listCalendars(homeSetUrl)
            CalDavDiscovery(principalUrl, homeSetUrl, calendars)
        }
    }

    private fun discoverPrincipal(): String {
        val request = requestBuilder(baseUrl)
            .method("PROPFIND", xmlBody(PROPFIND_CURRENT_USER_PRINCIPAL))
            .header("Depth", "0")
            .build()
        client.newCall(request).execute().use { response ->
            checkMultistatus(response)
            val href = CalDavXml.parseHrefProperty(response.body?.string().orEmpty(), "current-user-principal")
                ?: throw IOException("Server nennt keinen current-user-principal")
            return absolute(href).toString()
        }
    }

    private fun discoverCalendarHomeSet(principalUrl: String): String {
        val request = requestBuilder(absolute(principalUrl))
            .method("PROPFIND", xmlBody(PROPFIND_CALENDAR_HOME_SET))
            .header("Depth", "0")
            .build()
        client.newCall(request).execute().use { response ->
            checkMultistatus(response)
            val href = CalDavXml.parseHrefProperty(response.body?.string().orEmpty(), "calendar-home-set")
                ?: throw IOException("Server nennt kein calendar-home-set")
            return absolute(href).toString()
        }
    }

    private fun listCalendars(homeSetUrl: String): List<CalDavCalendarInfo> {
        val request = requestBuilder(absolute(homeSetUrl))
            .method("PROPFIND", xmlBody(PROPFIND_CALENDAR_LIST))
            .header("Depth", "1")
            .build()
        client.newCall(request).execute().use { response ->
            checkMultistatus(response)
            return CalDavXml.parseCalendars(response.body?.string().orEmpty()) { absolute(it).toString() }
        }
    }

    suspend fun listObjects(calendarUrl: String): Result<List<CalDavObjectRef>> = withContext(Dispatchers.IO) {
        runCatching {
            val request = requestBuilder(absolute(calendarUrl))
                .method("PROPFIND", xmlBody(PROPFIND_OBJECT_REFS))
                .header("Depth", "1")
                .build()
            client.newCall(request).execute().use { response ->
                checkMultistatus(response)
                CalDavXml.parseObjectRefs(response.body?.string().orEmpty()) { absolute(it).toString() }
            }
        }
    }

    suspend fun getObject(href: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val request = requestBuilder(absolute(href)).get().build()
            client.newCall(request).execute().use { response ->
                if (response.code == 401) throw CalDavAuthException("Anmeldung abgelehnt (401)")
                if (!response.isSuccessful) throw IOException("GET fehlgeschlagen: HTTP ${response.code}")
                response.body?.string() ?: throw IOException("Leere Antwort")
            }
        }
    }

    /** [ifMatchEtag] = null bedeutet "neu anlegen" (`If-None-Match: *`); sonst wird die zuletzt
     * bekannte ETag als Bedingung mitgeschickt – weicht der Server ab (412 Precondition Failed),
     * hat ihn zwischenzeitlich jemand anders geändert (Konflikt). */
    suspend fun putObject(href: String, ics: String, ifMatchEtag: String?): Result<CalDavPutResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = ics.toRequestBody(ICS_MEDIA_TYPE)
                val builder = requestBuilder(absolute(href)).put(body)
                if (ifMatchEtag != null) {
                    builder.header("If-Match", ifMatchEtag)
                } else {
                    builder.header("If-None-Match", "*")
                }
                client.newCall(builder.build()).execute().use { response ->
                    if (response.code == 401) throw CalDavAuthException("Anmeldung abgelehnt (401)")
                    if (response.code == 412) throw CalDavConflictException("Server-Version wurde zwischenzeitlich geändert")
                    if (!response.isSuccessful) throw IOException("PUT fehlgeschlagen: HTTP ${response.code}")
                    CalDavPutResult(etag = response.header("ETag"))
                }
            }
        }

    suspend fun deleteObject(href: String, ifMatchEtag: String?): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = requestBuilder(absolute(href)).delete()
            if (ifMatchEtag != null) builder.header("If-Match", ifMatchEtag)
            client.newCall(builder.build()).execute().use { response ->
                if (response.code == 401) throw CalDavAuthException("Anmeldung abgelehnt (401)")
                if (response.code == 412) throw CalDavConflictException("Server-Version wurde zwischenzeitlich geändert")
                if (!response.isSuccessful && response.code != 404) {
                    throw IOException("DELETE fehlgeschlagen: HTTP ${response.code}")
                }
            }
        }
    }

    private fun checkMultistatus(response: Response) {
        if (response.code == 401) throw CalDavAuthException("Anmeldung abgelehnt (401)")
        if (response.code != 207) throw IOException("Unerwarteter Status: HTTP ${response.code}")
    }

    private fun xmlBody(xml: String): RequestBody = xml.toRequestBody(XML_MEDIA_TYPE)

    private companion object {
        val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaTypeOrNull()
        val ICS_MEDIA_TYPE = "text/calendar; charset=utf-8".toMediaTypeOrNull()

        const val PROPFIND_CURRENT_USER_PRINCIPAL = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:current-user-principal/>
  </D:prop>
</D:propfind>"""

        const val PROPFIND_CALENDAR_HOME_SET = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav">
  <D:prop>
    <C:calendar-home-set/>
  </D:prop>
</D:propfind>"""

        const val PROPFIND_CALENDAR_LIST = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav" xmlns:CS="http://calendarserver.org/ns/" xmlns:IC="http://apple.com/ns/ical/">
  <D:prop>
    <D:resourcetype/>
    <D:displayname/>
    <CS:getctag/>
    <IC:calendar-color/>
  </D:prop>
</D:propfind>"""

        const val PROPFIND_OBJECT_REFS = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:getetag/>
  </D:prop>
</D:propfind>"""
    }
}
