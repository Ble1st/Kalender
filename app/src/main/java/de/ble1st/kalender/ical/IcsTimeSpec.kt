package de.ble1st.kalender.ical

import net.fortuna.ical4j.model.Parameter
import net.fortuna.ical4j.model.ParameterList
import net.fortuna.ical4j.model.TimeZoneRegistry
import net.fortuna.ical4j.model.TimeZoneRegistryFactory
import net.fortuna.ical4j.model.component.VTimeZone
import net.fortuna.ical4j.model.parameter.TzId
import net.fortuna.ical4j.model.parameter.Value
import net.fortuna.ical4j.model.property.DateProperty
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.Temporal

internal const val DAY_MILLIS = 86_400_000L

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
private val LOCAL_DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
private val UTC_DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

/**
 * Wie ein Zeitwert (DTSTART, DTEND, EXDATE, RECURRENCE-ID) geschrieben wird. Werte werden als Text
 * mit expliziten Parametern erzeugt statt über ical4j-Temporal-Konstruktoren: so steht im Ergebnis
 * garantiert der echte TZID-Name ("Europe/Berlin") und nie eine interne ical4j-Zonen-ID.
 *
 * "Wall" = Uhrzeit an der Wand in der Zeitzone des Termins. Verschiebungen (Serie bearbeiten,
 * EXDATE mitziehen) rechnen in Wall-Zeit, damit 09:00 auch nach der Zeitumstellung 09:00 bleibt.
 */
internal sealed interface TimeSpec {
    /** Ganztägig (VALUE=DATE). Millis-Konvention: UTC-Mitternacht des Datums. */
    data object Date : TimeSpec

    /** UTC ("…Z"). Wall-Zeit wird in [displayZone] interpretiert. */
    data class Utc(val displayZone: ZoneId) : TimeSpec

    /** Ohne Zeitzone ("floating"): gilt in der jeweiligen Gerätezeitzone. */
    data class Floating(val zone: ZoneId) : TimeSpec

    /** Mit TZID. [zone] rechnet Millis <-> Wall-Zeit, [tzid] wird unverändert geschrieben. */
    data class Zoned(val tzid: String, val zone: ZoneId) : TimeSpec
}

internal val TimeSpec.isDate: Boolean get() = this is TimeSpec.Date

internal fun TimeSpec.params(): ParameterList = when (this) {
    TimeSpec.Date -> ParameterList(listOf<Parameter>(Value.DATE))
    is TimeSpec.Zoned -> ParameterList(listOf<Parameter>(TzId(tzid)))
    else -> ParameterList()
}

internal fun TimeSpec.wallOfMillis(millis: Long): LocalDateTime = when (this) {
    TimeSpec.Date -> millis.utcDate().atStartOfDay()
    is TimeSpec.Utc -> Instant.ofEpochMilli(millis).atZone(displayZone).toLocalDateTime()
    is TimeSpec.Floating -> Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
    is TimeSpec.Zoned -> Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
}

internal fun TimeSpec.millisOfWall(wall: LocalDateTime): Long = when (this) {
    TimeSpec.Date -> wall.toLocalDate().utcMidnightMillis()
    is TimeSpec.Utc -> wall.atZone(displayZone).toInstant().toEpochMilli()
    is TimeSpec.Floating -> wall.atZone(zone).toInstant().toEpochMilli()
    is TimeSpec.Zoned -> wall.atZone(zone).toInstant().toEpochMilli()
}

/** Wall-Zeit eines von ical4j gelesenen Werts, bezogen auf diese Spezifikation. */
internal fun TimeSpec.wallOf(temporal: Temporal): LocalDateTime = when (temporal) {
    is LocalDate -> temporal.atStartOfDay()
    is LocalDateTime -> temporal
    else -> wallOfMillis(Instant.from(temporal).toEpochMilli())
}

internal fun TimeSpec.formatWall(wall: LocalDateTime): String = when (this) {
    TimeSpec.Date -> wall.toLocalDate().format(DATE_FORMAT)
    is TimeSpec.Utc -> UTC_DATE_TIME_FORMAT.format(wall.atZone(displayZone).toInstant())
    is TimeSpec.Floating, is TimeSpec.Zoned -> wall.withNano(0).format(LOCAL_DATE_TIME_FORMAT)
}

internal fun TimeSpec.formatMillis(millis: Long): String = formatWall(wallOfMillis(millis))

/** UNTIL muss laut RFC 5545 bei DTSTART mit TZID oder in UTC selbst in UTC stehen. */
internal fun TimeSpec.formatUntil(millis: Long): String = when (this) {
    TimeSpec.Date -> millis.utcDate().format(DATE_FORMAT)
    is TimeSpec.Floating -> formatMillis(millis)
    is TimeSpec.Utc, is TimeSpec.Zoned -> UTC_DATE_TIME_FORMAT.format(Instant.ofEpochMilli(millis))
}

internal fun specOf(property: DateProperty<Temporal>, displayZone: ZoneId): TimeSpec {
    val temporal = property.date
    val tzid = property.getParameter<TzId>(Parameter.TZID).orElse(null)?.value
    return when {
        temporal is LocalDate -> TimeSpec.Date
        tzid != null -> TimeSpec.Zoned(tzid, (temporal as? ZonedDateTime)?.zone ?: globalZoneOrNull(tzid) ?: displayZone)
        temporal is LocalDateTime -> TimeSpec.Floating(displayZone)
        else -> TimeSpec.Utc(displayZone)
    }
}

/** Neue getimte Termine bekommen die Gerätezeitzone als TZID, sofern ical4j dafür eine VTIMEZONE
 * liefern kann – sonst UTC, damit kein Server an einer unbekannten TZID scheitert. */
internal fun newTimedSpec(zone: ZoneId): TimeSpec {
    if (zone.normalized() is ZoneOffset) return TimeSpec.Utc(zone)
    return if (IcsTimeZones.vTimeZone(zone.id) != null) TimeSpec.Zoned(zone.id, zone) else TimeSpec.Utc(zone)
}

internal fun Temporal.toEpochMillis(fallbackZone: ZoneId): Long = when (this) {
    is LocalDate -> utcMidnightMillis()
    is LocalDateTime -> atZone(fallbackZone).toInstant().toEpochMilli()
    else -> Instant.from(this).toEpochMilli()
}

internal fun LocalDate.utcMidnightMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private fun globalZoneOrNull(tzid: String): ZoneId? = runCatching { TimeZoneRegistry.getGlobalZoneId(tzid) }.getOrNull()

internal object IcsTimeZones {
    private val registry: TimeZoneRegistry? by lazy {
        runCatching { TimeZoneRegistryFactory.getInstance().createRegistry() }.getOrNull()
    }

    @Synchronized
    fun vTimeZone(tzid: String): VTimeZone? = runCatching { registry?.getTimeZone(tzid)?.vTimeZone }.getOrNull()
}
