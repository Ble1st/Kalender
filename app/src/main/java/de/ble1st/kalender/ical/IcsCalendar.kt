package de.ble1st.kalender.ical

import net.fortuna.ical4j.data.CalendarBuilder
import net.fortuna.ical4j.data.CalendarOutputter
import net.fortuna.ical4j.model.Calendar
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.Period
import net.fortuna.ical4j.model.Property
import net.fortuna.ical4j.model.component.VEvent
import net.fortuna.ical4j.model.property.CalScale
import net.fortuna.ical4j.model.property.Description
import net.fortuna.ical4j.model.property.DtEnd
import net.fortuna.ical4j.model.property.DtStamp
import net.fortuna.ical4j.model.property.DtStart
import net.fortuna.ical4j.model.property.Location
import net.fortuna.ical4j.model.property.ProdId
import net.fortuna.ical4j.model.property.RRule
import net.fortuna.ical4j.model.property.RecurrenceId
import net.fortuna.ical4j.model.property.Summary
import net.fortuna.ical4j.model.property.Uid
import net.fortuna.ical4j.model.property.Version
import net.fortuna.ical4j.transform.recurrence.Frequency
import java.io.StringReader
import java.io.StringWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.Temporal
import java.util.UUID

enum class RepeatRule { NONE, DAILY, WEEKLY, MONTHLY, YEARLY }

data class IcsIndexFields(val dtStartUtcMillis: Long, val dtEndUtcMillis: Long?, val isRecurring: Boolean)

data class IcsOccurrence(
    val uid: String,
    val title: String,
    val location: String?,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val allDay: Boolean,
)

/** Werte des Master-VEVENT für das Bearbeiten-Formular – bewusst getrennt von [IcsOccurrence]:
 * der Editor bearbeitet immer den Master, nie ein einzelnes aufgelöstes Vorkommen. [repeat] ist
 * eine grobe Näherung (nur FREQ, ohne BYDAY/COUNT/RDATE) – siehe [RepeatRule]-Einschränkung. */
data class IcsMasterInfo(
    val title: String,
    val location: String?,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val allDay: Boolean,
    val repeat: RepeatRule,
    val repeatUntilUtcMillis: Long?,
)

/**
 * Kapselt die gesamte RFC-5545-Interpretation (Parsen, Wiederholungs-/Ausnahme-Auflösung, Erzeugen
 * neuer Ressourcen) über ical4j – der Rest der App fasst nie selbst ein RRULE/EXDATE/RECURRENCE-ID
 * an. `rawIcs` kann ein Master-VEVENT allein oder einen Master plus mehrere Override-VEVENTs
 * (gleiche UID, mit RECURRENCE-ID) enthalten.
 */
object IcsCalendar {

    fun parse(rawIcs: String): Calendar = CalendarBuilder().build(StringReader(rawIcs))

    fun uidOf(rawIcs: String): String? = masterEvent(parse(rawIcs))?.uidValue()

    fun masterInfo(rawIcs: String): IcsMasterInfo? {
        val master = masterEvent(parse(rawIcs)) ?: return null
        val start = master.startTemporal() ?: return null
        val allDay = start is LocalDate
        val end = master.endTemporal() ?: start
        val recur = master.getProperty<RRule<*>>(Property.RRULE).orElse(null)?.recur
        val repeat = when (recur?.frequency) {
            Frequency.DAILY -> RepeatRule.DAILY
            Frequency.WEEKLY -> RepeatRule.WEEKLY
            Frequency.MONTHLY -> RepeatRule.MONTHLY
            Frequency.YEARLY -> RepeatRule.YEARLY
            else -> RepeatRule.NONE
        }
        // recur.until ist auf Temporal beschränkt (Recur<T extends Temporal>) – derselbe
        // toEpochMillisUtc()-Konverter wie für DTSTART/DTEND funktioniert deshalb hier ebenso.
        val repeatUntil = recur?.until?.toEpochMillisUtc()
        return IcsMasterInfo(
            title = master.summaryValue(),
            location = master.locationValue(),
            description = master.descriptionValue(),
            startUtcMillis = start.toEpochMillisUtc(),
            endUtcMillis = end.toEpochMillisUtc(),
            allDay = allDay,
            repeat = repeat,
            repeatUntilUtcMillis = repeatUntil,
        )
    }

    fun indexFields(rawIcs: String): IcsIndexFields {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar)
            ?: throw IllegalArgumentException("Kein VEVENT ohne RECURRENCE-ID gefunden")
        val start = master.startTemporal() ?: throw IllegalArgumentException("VEVENT ohne DTSTART")
        val end = master.endTemporal()
        val isRecurring = master.getProperty<RRule<*>>(Property.RRULE).orElse(null) != null ||
            events(calendar).size > 1
        return IcsIndexFields(start.toEpochMillisUtc(), end?.toEpochMillisUtc(), isRecurring)
    }

    /** Liefert alle Vorkommen im Zeitraum [rangeStartMillis, rangeEndMillis] (UTC-Millis,
     * überlappend), inklusive korrekt aufgelöster RECURRENCE-ID-Ausnahmen. */
    fun expandOccurrences(rawIcs: String, rangeStartMillis: Long, rangeEndMillis: Long): List<IcsOccurrence> {
        val calendar = parse(rawIcs)
        val allEvents = events(calendar)
        val master = allEvents.firstOrNull { it.recurrenceIdInstant() == null } ?: return emptyList()
        val overridesByOriginalInstant = allEvents
            .filter { it.recurrenceIdInstant() != null }
            .associateBy { it.recurrenceIdInstant()!! }

        val allDay = master.startTemporal() is LocalDate
        // Der Abfragezeitraum muss im selben konkreten Temporal-Typ wie DTSTART übergeben werden
        // (LocalDate für ganztägige Termine, sonst OffsetDateTime): calculateRecurrenceSet()
        // rechnet intern mit dem Typ des übergebenen Zeitraums, und FREQ=WEEKLY/MONTHLY/YEARLY
        // brauchen kalenderbasierte Einheiten, die z. B. Instant nicht unterstützt (RRULE-Berechnung
        // schlägt sonst mit UnsupportedTemporalTypeException fehl bzw. ClassCastException, da
        // Java-Generics zur Laufzeit gelöscht sind).
        val rangeStart: Temporal = if (allDay) rangeStartMillis.toUtcLocalDate() else rangeStartMillis.toUtcOffsetDateTime()
        val rangeEnd: Temporal = if (allDay) rangeEndMillis.toUtcLocalDate() else rangeEndMillis.toUtcOffsetDateTime()
        val queryPeriod = Period<Temporal>(rangeStart, rangeEnd)
        val consumed: List<Period<Temporal>> = master.getConsumedTime(queryPeriod)

        val occurrences = mutableListOf<IcsOccurrence>()
        val handledOverrideInstants = mutableSetOf<Long>()

        for (period in consumed) {
            val originalStartMillis = period.start.toEpochMillisUtc()
            val override = overridesByOriginalInstant[originalStartMillis]
            if (override != null) {
                handledOverrideInstants += originalStartMillis
                occurrences += override.toIcsOccurrence(allDay)
            } else {
                occurrences += IcsOccurrence(
                    uid = master.uidValue(),
                    title = master.summaryValue(),
                    location = master.locationValue(),
                    description = master.descriptionValue(),
                    startUtcMillis = period.start.toEpochMillisUtc(),
                    endUtcMillis = period.end.toEpochMillisUtc(),
                    allDay = allDay,
                )
            }
        }

        // Verschobene Einzeltermine: die neue Zeit liegt im sichtbaren Zeitraum, obwohl der
        // ursprüngliche Termin (RECURRENCE-ID) das nicht tut – sonst würde die Verschiebung nie
        // sichtbar werden.
        for (override in allEvents.filter { it.recurrenceIdInstant() != null }) {
            val originalMillis = override.recurrenceIdInstant()!!
            if (originalMillis in handledOverrideInstants) continue
            val occ = override.toIcsOccurrence(allDay)
            if (occ.startUtcMillis <= rangeEndMillis && occ.endUtcMillis >= rangeStartMillis) {
                occurrences += occ
            }
        }

        return occurrences
    }

    fun buildNewEventIcs(
        title: String,
        location: String?,
        description: String?,
        startUtcMillis: Long,
        endUtcMillis: Long,
        allDay: Boolean,
        repeat: RepeatRule,
        repeatUntilUtcMillis: Long?,
        uid: String = UUID.randomUUID().toString(),
    ): String {
        val vEvent = buildMasterEvent(uid, title, location, description, startUtcMillis, endUtcMillis, allDay, repeat, repeatUntilUtcMillis)
        val calendar = newVCalendar()
        calendar.add<Calendar>(vEvent)
        return calendar.toIcsText()
    }

    /** Ersetzt den Master-VEVENT einer bestehenden Ressource (Bearbeiten eines Termins) – etwaige
     * Override-VEVENTs für einzelne Ausnahmen bleiben unangetastet. */
    fun withUpdatedMaster(
        rawIcs: String,
        title: String,
        location: String?,
        description: String?,
        startUtcMillis: Long,
        endUtcMillis: Long,
        allDay: Boolean,
        repeat: RepeatRule,
        repeatUntilUtcMillis: Long?,
    ): String {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar) ?: throw IllegalArgumentException("Kein Master-VEVENT gefunden")
        val uid = master.uidValue()
        calendar.componentList.remove(master)
        val updated = buildMasterEvent(uid, title, location, description, startUtcMillis, endUtcMillis, allDay, repeat, repeatUntilUtcMillis)
        calendar.add<Calendar>(updated)
        return calendar.toIcsText()
    }

    private fun buildMasterEvent(
        uid: String,
        title: String,
        location: String?,
        description: String?,
        startUtcMillis: Long,
        endUtcMillis: Long,
        allDay: Boolean,
        repeat: RepeatRule,
        repeatUntilUtcMillis: Long?,
    ): VEvent {
        // ZonedDateTime statt Instant: RRULE-Berechnungen mit FREQ=WEEKLY/MONTHLY/YEARLY brauchen
        // kalenderbasierte Zeiteinheiten (Wochen/Monate/Jahre), die Instant nicht unterstützt
        // (Instant kennt nur exakte Dauer-Einheiten wie Sekunden/Tage) – das schlägt sonst zur
        // Laufzeit mit UnsupportedTemporalTypeException fehl.
        val start: Temporal = if (allDay) startUtcMillis.toUtcLocalDate() else startUtcMillis.toUtcOffsetDateTime()
        val end: Temporal = if (allDay) endUtcMillis.toUtcLocalDate() else endUtcMillis.toUtcOffsetDateTime()
        val vEvent = VEvent(start, end, title)
        vEvent.add<VEvent>(Uid(uid))
        vEvent.add<VEvent>(DtStamp())
        if (!location.isNullOrBlank()) vEvent.add<VEvent>(Location(location))
        if (!description.isNullOrBlank()) vEvent.add<VEvent>(Description(description))
        repeatRuleText(repeat, repeatUntilUtcMillis, allDay)?.let { vEvent.add<VEvent>(RRule<Temporal>(it)) }
        return vEvent
    }

    private fun newVCalendar(): Calendar {
        val calendar = Calendar()
        calendar.add<Calendar>(ProdId("-//ble1st//Kalender//DE"))
        calendar.add<Calendar>(Version().apply { value = Version.VALUE_2_0 })
        calendar.add<Calendar>(CalScale(CalScale.VALUE_GREGORIAN))
        return calendar
    }

    private fun Calendar.toIcsText(): String {
        val writer = StringWriter()
        CalendarOutputter().output(this, writer)
        return writer.toString()
    }

    private fun events(calendar: Calendar): List<VEvent> = calendar.getComponents<VEvent>(Component.VEVENT)

    private fun masterEvent(calendar: Calendar): VEvent? =
        events(calendar).firstOrNull { it.recurrenceIdInstant() == null }

    private fun VEvent.uidValue(): String =
        getProperty<Uid>(Property.UID).orElse(null)?.value ?: throw IllegalArgumentException("VEVENT ohne UID")

    private fun VEvent.summaryValue(): String =
        getProperty<Summary>(Property.SUMMARY).orElse(null)?.value ?: ""

    private fun VEvent.locationValue(): String? = getProperty<Location>(Property.LOCATION).orElse(null)?.value

    private fun VEvent.descriptionValue(): String? =
        getProperty<Description>(Property.DESCRIPTION).orElse(null)?.value

    private fun VEvent.startTemporal(): Temporal? =
        getProperty<DtStart<Temporal>>(Property.DTSTART).orElse(null)?.date

    private fun VEvent.endTemporal(): Temporal? =
        getProperty<DtEnd<Temporal>>(Property.DTEND).orElse(null)?.date

    private fun VEvent.recurrenceIdInstant(): Long? =
        getProperty<RecurrenceId<Temporal>>(Property.RECURRENCE_ID).orElse(null)?.date?.toEpochMillisUtc()

    private fun VEvent.toIcsOccurrence(allDay: Boolean): IcsOccurrence {
        val start = startTemporal()?.toEpochMillisUtc() ?: throw IllegalArgumentException("VEVENT ohne DTSTART")
        val end = endTemporal()?.toEpochMillisUtc() ?: start
        return IcsOccurrence(uidValue(), summaryValue(), locationValue(), descriptionValue(), start, end, allDay)
    }

    private fun repeatRuleText(repeat: RepeatRule, untilMillis: Long?, allDay: Boolean): String? {
        val freq = when (repeat) {
            RepeatRule.NONE -> return null
            RepeatRule.DAILY -> "DAILY"
            RepeatRule.WEEKLY -> "WEEKLY"
            RepeatRule.MONTHLY -> "MONTHLY"
            RepeatRule.YEARLY -> "YEARLY"
        }
        val untilPart = untilMillis?.let { millis ->
            if (allDay) {
                ";UNTIL=" + millis.toUtcLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE)
            } else {
                ";UNTIL=" + DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
                    .format(millis.toUtcInstant())
            }
        } ?: ""
        return "FREQ=$freq$untilPart"
    }
}

private fun Temporal.toEpochMillisUtc(): Long = when (this) {
    is LocalDate -> atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    is Instant -> toEpochMilli()
    else -> Instant.from(this).toEpochMilli()
}

private fun Long.toUtcInstant(): Instant = Instant.ofEpochMilli(this)

/** OffsetDateTime statt Instant, damit RRULE-Berechnungen mit FREQ=WEEKLY/MONTHLY/YEARLY
 * kalenderbasierte Zeiteinheiten nutzen können (Instant unterstützt nur exakte Dauer-Einheiten).
 * OffsetDateTime statt ZonedDateTime, weil ical4j eine ZonedDateTime mit ZoneOffset.UTC als
 * TZID="Z" serialisiert (keine gültige Zeitzonen-ID), was beim Rückparsen scheitert – der
 * numerische Offset einer OffsetDateTime wird dagegen sauber als "...Z"/"+00:00" ausgegeben. */
private fun Long.toUtcOffsetDateTime(): java.time.OffsetDateTime = Instant.ofEpochMilli(this).atOffset(ZoneOffset.UTC)
private fun Long.toUtcLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
