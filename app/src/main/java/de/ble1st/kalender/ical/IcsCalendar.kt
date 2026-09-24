package de.ble1st.kalender.ical

import net.fortuna.ical4j.data.CalendarBuilder
import net.fortuna.ical4j.data.CalendarOutputter
import net.fortuna.ical4j.model.Calendar
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.ComponentList
import net.fortuna.ical4j.model.Parameter
import net.fortuna.ical4j.model.Period
import net.fortuna.ical4j.model.Property
import net.fortuna.ical4j.model.component.CalendarComponent
import net.fortuna.ical4j.model.component.VAlarm
import net.fortuna.ical4j.model.component.VEvent
import net.fortuna.ical4j.model.component.VTimeZone
import net.fortuna.ical4j.model.parameter.Related
import net.fortuna.ical4j.model.property.Action
import net.fortuna.ical4j.model.property.CalScale
import net.fortuna.ical4j.model.property.Description
import net.fortuna.ical4j.model.property.DtEnd
import net.fortuna.ical4j.model.property.DtStamp
import net.fortuna.ical4j.model.property.DtStart
import net.fortuna.ical4j.model.property.ExDate
import net.fortuna.ical4j.model.property.LastModified
import net.fortuna.ical4j.model.property.Location
import net.fortuna.ical4j.model.property.ProdId
import net.fortuna.ical4j.model.property.RRule
import net.fortuna.ical4j.model.property.RecurrenceId
import net.fortuna.ical4j.model.property.Sequence
import net.fortuna.ical4j.model.property.Status
import net.fortuna.ical4j.model.property.Summary
import net.fortuna.ical4j.model.property.Trigger
import net.fortuna.ical4j.model.property.Uid
import net.fortuna.ical4j.model.property.Version
import net.fortuna.ical4j.transform.recurrence.Frequency
import java.io.StringReader
import java.io.StringWriter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.Temporal
import java.util.UUID
import net.fortuna.ical4j.model.property.TzId as TzIdProperty

enum class RepeatRule { NONE, DAILY, WEEKLY, MONTHLY, YEARLY }

data class IcsIndexFields(val dtStartUtcMillis: Long, val dtEndUtcMillis: Long?, val isRecurring: Boolean)

/**
 * Zeitkonvention in der ganzen App: getimte Termine sind echte Zeitpunkte (Epoch-Millis).
 * Ganztägige Termine tragen ihr Datum als UTC-Mitternacht, das Ende exklusiv (Tag nach dem letzten
 * Tag) – ein Ganztagstermin am 1. Juni bleibt so in jeder Gerätezeitzone der 1. Juni.
 */
data class IcsOccurrence(
    val uid: String,
    val title: String,
    val location: String?,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val allDay: Boolean,
    /** Ursprünglicher Beginn dieses Vorkommens (RECURRENCE-ID); null bei Einzelterminen. */
    val instanceMillis: Long? = null,
    val reminderMinutes: List<Int> = emptyList(),
)

/** Formularwerte eines Termins bzw. eines einzelnen Vorkommens. [repeat] ist eine Näherung (nur
 * FREQ); die übrigen RRULE-Teile bleiben beim Speichern erhalten, solange die Wiederholung im
 * Formular nicht geändert wird. */
data class IcsMasterInfo(
    val title: String,
    val location: String?,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val allDay: Boolean,
    val repeat: RepeatRule,
    val repeatUntilUtcMillis: Long?,
    val reminderMinutes: Int? = null,
    val isRecurring: Boolean = false,
)

data class EventDraft(
    val title: String,
    val location: String?,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val allDay: Boolean,
    val repeat: RepeatRule = RepeatRule.NONE,
    val repeatUntilUtcMillis: Long? = null,
    val reminderMinutes: Int? = null,
    /** false = RRULE samt INTERVAL/BYDAY/COUNT/EXDATE unangetastet lassen. */
    val recurrenceChanged: Boolean = true,
    /** false = vorhandene VALARMs unangetastet lassen. */
    val reminderChanged: Boolean = true,
)

data class IcsImportItem(val uid: String, val rawIcs: String)

/**
 * Kapselt die gesamte RFC-5545-Interpretation über ical4j – der Rest der App fasst nie selbst ein
 * RRULE/EXDATE/RECURRENCE-ID an. `rawIcs` enthält einen Master-VEVENT plus eventuelle
 * Override-VEVENTs (gleiche UID, mit RECURRENCE-ID). Bearbeitungen ändern den bestehenden VEVENT
 * in place, damit nicht dargestellte Eigenschaften (Teilnehmer, BYDAY, Alarme …) erhalten bleiben.
 */
object IcsCalendar {

    fun parse(rawIcs: String): Calendar = CalendarBuilder().build(StringReader(rawIcs))

    fun uidOf(rawIcs: String): String? = masterEvent(parse(rawIcs))?.uidOrNull()

    fun masterInfo(rawIcs: String, zone: ZoneId = ZoneId.systemDefault()): IcsMasterInfo? {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar) ?: return null
        val start = master.startTemporal() ?: return null
        val allDay = start is LocalDate
        val startMillis = start.toEpochMillis(zone)
        val recur = master.rrule()?.recur
        return IcsMasterInfo(
            title = master.summaryValue(),
            location = master.locationValue(),
            description = master.descriptionValue(),
            startUtcMillis = startMillis,
            endUtcMillis = master.endMillis(startMillis, allDay, zone),
            allDay = allDay,
            repeat = recur?.frequency.toRepeatRule(),
            repeatUntilUtcMillis = recur?.until?.toEpochMillis(zone),
            reminderMinutes = master.reminderMinutes().firstOrNull(),
            isRecurring = isRecurring(calendar, master),
        )
    }

    /** Formularwerte für genau ein Vorkommen einer Serie (Override, falls vorhanden). */
    fun occurrenceInfo(rawIcs: String, instanceMillis: Long, zone: ZoneId = ZoneId.systemDefault()): IcsMasterInfo? {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar) ?: return null
        val masterInfo = masterInfo(rawIcs, zone) ?: return null
        val override = overrides(calendar).firstOrNull { it.recurrenceIdTemporal()?.toEpochMillis(zone) == instanceMillis }
        if (override == null) {
            val duration = masterInfo.endUtcMillis - masterInfo.startUtcMillis
            return masterInfo.copy(startUtcMillis = instanceMillis, endUtcMillis = instanceMillis + duration)
        }
        val start = override.startTemporal() ?: return null
        val allDay = start is LocalDate
        val startMillis = start.toEpochMillis(zone)
        return masterInfo.copy(
            title = override.summaryValue().ifBlank { master.summaryValue() },
            location = override.locationValue(),
            description = override.descriptionValue(),
            startUtcMillis = startMillis,
            endUtcMillis = override.endMillis(startMillis, allDay, zone),
            allDay = allDay,
            reminderMinutes = override.reminderMinutes().firstOrNull(),
        )
    }

    fun indexFields(rawIcs: String, zone: ZoneId = ZoneId.systemDefault()): IcsIndexFields {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar) ?: throw IllegalArgumentException("Kein VEVENT ohne RECURRENCE-ID gefunden")
        val start = master.startTemporal() ?: throw IllegalArgumentException("VEVENT ohne DTSTART")
        val startMillis = start.toEpochMillis(zone)
        return IcsIndexFields(startMillis, master.endMillis(startMillis, start is LocalDate, zone), isRecurring(calendar, master))
    }

    fun expandOccurrences(
        rawIcs: String,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<IcsOccurrence> = expandOccurrences(parse(rawIcs), rangeStartMillis, rangeEndMillis, zone)

    /**
     * Alle Vorkommen, die den Zeitraum [rangeStartMillis, rangeEndMillis] überlappen, inklusive
     * RECURRENCE-ID-Ausnahmen; abgesagte (STATUS:CANCELLED) werden ausgeblendet. Ganztägige Termine
     * werden gegen die Kalendertage verglichen, die der Zeitraum in [zone] berührt.
     */
    fun expandOccurrences(calendar: Calendar, rangeStartMillis: Long, rangeEndMillis: Long, zone: ZoneId): List<IcsOccurrence> {
        val master = masterEvent(calendar) ?: return emptyList()
        if (master.isCancelled()) return emptyList()
        val masterStart = master.startTemporal() ?: return emptyList()
        val allDay = masterStart is LocalDate
        val overrides = overrides(calendar)
        val overridesByInstance = overrides.associateBy { it.recurrenceIdTemporal()!!.toEpochMillis(zone) }
        val recurring = isRecurring(calendar, master)
        val masterReminders = master.reminderMinutes()

        val queryPeriod = Period<Temporal>(
            rangeBoundary(masterStart, rangeStartMillis, zone, isEnd = false),
            rangeBoundary(masterStart, rangeEndMillis, zone, isEnd = true),
        )
        val occurrences = mutableListOf<IcsOccurrence>()
        val handledInstances = mutableSetOf<Long>()

        for (period in master.getConsumedTime(queryPeriod)) {
            val instance = period.start.toEpochMillis(zone)
            val override = overridesByInstance[instance]
            if (override != null) {
                handledInstances += instance
                override.toOccurrence(instance, zone)?.let { occurrences += it }
            } else {
                occurrences += IcsOccurrence(
                    uid = master.uidValue(),
                    title = master.summaryValue(),
                    location = master.locationValue(),
                    description = master.descriptionValue(),
                    startUtcMillis = instance,
                    endUtcMillis = period.end.toEpochMillis(zone),
                    allDay = allDay,
                    instanceMillis = if (recurring) instance else null,
                    reminderMinutes = masterReminders,
                )
            }
        }

        // Verschobene Einzeltermine, deren neue Zeit im Zeitraum liegt, obwohl die ursprüngliche nicht.
        for ((instance, override) in overridesByInstance) {
            if (instance in handledInstances) continue
            override.toOccurrence(instance, zone)?.let { occurrences += it }
        }

        return occurrences.filter { it.overlaps(rangeStartMillis, rangeEndMillis, zone) }
    }

    fun buildNewEventIcs(draft: EventDraft, uid: String = UUID.randomUUID().toString(), zone: ZoneId = ZoneId.systemDefault()): String {
        val spec = if (draft.allDay) TimeSpec.Date else newTimedSpec(zone)
        val event = VEvent(false)
        event.add<VEvent>(Uid(uid))
        event.touch(bumpSequence = false)
        event.applyText(draft)
        event.applyTimes(spec, draft.startUtcMillis, draft.endUtcMillis)
        repeatRuleText(draft.repeat, draft.repeatUntilUtcMillis, spec)?.let { event.add<VEvent>(RRule<Temporal>(it)) }
        event.setReminder(draft.reminderMinutes, draft.title)
        val calendar = newVCalendar()
        calendar.add<Calendar>(event)
        calendar.ensureVTimeZone(spec)
        return calendar.toIcsText()
    }

    /** Ändert die ganze Serie bzw. einen Einzeltermin. Verschiebt sich der Beginn, wandern EXDATEs
     * und RECURRENCE-IDs in Wall-Zeit mit, damit ausgelassene/verschobene Termine erhalten bleiben. */
    fun withUpdatedMaster(rawIcs: String, draft: EventDraft, zone: ZoneId = ZoneId.systemDefault()): String {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar) ?: throw IllegalArgumentException("Kein Master-VEVENT gefunden")
        val oldStartProperty = master.startProperty() ?: throw IllegalArgumentException("VEVENT ohne DTSTART")
        val oldSpec = specOf(oldStartProperty, zone)
        val newSpec = when {
            draft.allDay -> TimeSpec.Date
            oldSpec is TimeSpec.Zoned || oldSpec is TimeSpec.Floating -> oldSpec
            else -> newTimedSpec(zone)
        }
        val delta = Duration.between(oldSpec.wallOf(oldStartProperty.date), newSpec.wallOfMillis(draft.startUtcMillis))
        val oldRRule = master.rrule()

        master.applyText(draft)
        master.applyTimes(newSpec, draft.startUtcMillis, draft.endUtcMillis)

        var recurrenceRemoved = false
        if (draft.recurrenceChanged) {
            if (draft.repeat == RepeatRule.NONE) {
                master.removeAll<VEvent>(Property.RRULE, Property.RDATE, Property.EXDATE)
                calendar.removeComponentsIf { it is VEvent && it.recurrenceIdTemporal() != null }
                recurrenceRemoved = true
            } else {
                val keepDetails = oldRRule != null && oldRRule.recur.frequency.toRepeatRule() == draft.repeat
                val parts = if (keepDetails && oldRRule != null) recurParts(oldRRule.value) else linkedMapOf("FREQ" to draft.repeat.name)
                val until = draft.repeatUntilUtcMillis
                if (until != null) {
                    parts.remove("COUNT")
                    parts["UNTIL"] = newSpec.formatUntil(until)
                } else {
                    parts.remove("UNTIL")
                }
                master.replace<VEvent>(RRule<Temporal>(joinRecurParts(parts)))
            }
        } else if (oldRRule != null && oldSpec::class != newSpec::class) {
            val oldUntil = oldRRule.recur.until
            if (oldUntil != null) {
                val parts = recurParts(oldRRule.value)
                parts["UNTIL"] = newSpec.formatUntil(convertUntil(oldUntil, newSpec, zone))
                master.replace<VEvent>(RRule<Temporal>(joinRecurParts(parts)))
            }
        }

        if (!recurrenceRemoved && (delta != Duration.ZERO || oldSpec::class != newSpec::class)) {
            val exWalls = master.exDates().flatMap { ex -> ex.dates.map { oldSpec.wallOf(it).plus(delta) } }
            master.removeAll<VEvent>(Property.EXDATE)
            if (exWalls.isNotEmpty()) {
                master.add<VEvent>(ExDate<Temporal>(newSpec.params(), exWalls.joinToString(",") { newSpec.formatWall(it) }))
            }
            for (override in overrides(calendar)) {
                val wall = oldSpec.wallOf(override.recurrenceIdTemporal()!!).plus(delta)
                override.replace<VEvent>(RecurrenceId<Temporal>(newSpec.params(), newSpec.formatWall(wall)))
            }
        }

        if (draft.reminderChanged) master.setReminder(draft.reminderMinutes, draft.title)
        master.touch(bumpSequence = true)
        calendar.ensureVTimeZone(newSpec)
        return calendar.toIcsText()
    }

    /** „Nur dieser Termin“: legt einen RECURRENCE-ID-Override an bzw. ändert den vorhandenen. */
    fun withOccurrenceOverride(rawIcs: String, instanceMillis: Long, draft: EventDraft, zone: ZoneId = ZoneId.systemDefault()): String {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar) ?: throw IllegalArgumentException("Kein Master-VEVENT gefunden")
        val masterSpec = specOf(master.startProperty() ?: throw IllegalArgumentException("VEVENT ohne DTSTART"), zone)
        val existing = overrides(calendar).firstOrNull { it.recurrenceIdTemporal()!!.toEpochMillis(zone) == instanceMillis }
        val target = existing ?: master.copy().also { copy ->
            copy.removeAll<VEvent>(
                Property.RRULE, Property.RDATE, Property.EXDATE, Property.RECURRENCE_ID, Property.SEQUENCE,
            )
            copy.add<VEvent>(RecurrenceId<Temporal>(masterSpec.params(), masterSpec.formatMillis(instanceMillis)))
        }
        val spec = when {
            draft.allDay -> TimeSpec.Date
            masterSpec is TimeSpec.Zoned || masterSpec is TimeSpec.Floating -> masterSpec
            else -> newTimedSpec(zone)
        }
        target.applyText(draft)
        target.applyTimes(spec, draft.startUtcMillis, draft.endUtcMillis)
        if (draft.reminderChanged) target.setReminder(draft.reminderMinutes, draft.title)
        target.touch(bumpSequence = true)
        if (existing == null) calendar.add<Calendar>(target)
        calendar.ensureVTimeZone(spec)
        return calendar.toIcsText()
    }

    /** „Nur diesen Termin löschen“: EXDATE am Master, ein eventueller Override entfällt. */
    fun withOccurrenceRemoved(rawIcs: String, instanceMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val calendar = parse(rawIcs)
        val master = masterEvent(calendar) ?: throw IllegalArgumentException("Kein Master-VEVENT gefunden")
        val masterSpec = specOf(master.startProperty() ?: throw IllegalArgumentException("VEVENT ohne DTSTART"), zone)
        calendar.removeComponentsIf { component ->
            component is VEvent && component.recurrenceIdTemporal()?.toEpochMillis(zone) == instanceMillis
        }
        master.add<VEvent>(ExDate<Temporal>(masterSpec.params(), masterSpec.formatMillis(instanceMillis)))
        master.touch(bumpSequence = true)
        return calendar.toIcsText()
    }

    /** Zerlegt eine ICS-Datei in eine Ressource pro UID (so, wie CalDAV sie speichert). Einträge
     * ohne auswertbaren Master-VEVENT werden übersprungen. */
    fun splitForImport(icsText: String): List<IcsImportItem> {
        val calendar = parse(icsText)
        val timeZones = calendar.getComponents<VTimeZone>(Component.VTIMEZONE)
        val groups = LinkedHashMap<String, MutableList<VEvent>>()
        for (event in events(calendar)) {
            val uid = event.uidOrNull() ?: UUID.randomUUID().toString().also { event.add<VEvent>(Uid(it)) }
            groups.getOrPut(uid) { mutableListOf() } += event
        }
        return groups.mapNotNull { (uid, groupEvents) ->
            val master = groupEvents.firstOrNull { it.recurrenceIdTemporal() == null } ?: return@mapNotNull null
            if (master.startTemporal() == null) return@mapNotNull null
            val resource = newVCalendar()
            val eventText = groupEvents.joinToString("") { it.toString() }
            timeZones.filter { tz -> tz.tzidValue()?.let { eventText.contains("TZID=$it") || eventText.contains("TZID=\"$it\"") } == true }
                .forEach { resource.add<Calendar>(it) }
            groupEvents.forEach { resource.add<Calendar>(it) }
            IcsImportItem(uid, resource.toIcsText())
        }
    }

    fun mergeForExport(rawIcsList: List<String>): String {
        val merged = newVCalendar()
        val seenTzids = mutableSetOf<String>()
        for (raw in rawIcsList) {
            val calendar = runCatching { parse(raw) }.getOrNull() ?: continue
            calendar.getComponents<VTimeZone>(Component.VTIMEZONE).forEach { tz ->
                val tzid = tz.tzidValue()
                if (tzid != null && seenTzids.add(tzid)) merged.add<Calendar>(tz)
            }
            events(calendar).forEach { merged.add<Calendar>(it) }
        }
        return merged.toIcsText()
    }

    private fun rangeBoundary(template: Temporal, millis: Long, zone: ZoneId, isEnd: Boolean): Temporal {
        val instant = Instant.ofEpochMilli(millis)
        return when (template) {
            // Exklusives Periodenende: +1 Tag, damit der letzte berührte Kalendertag mitzählt.
            is LocalDate -> instant.atZone(zone).toLocalDate().let { if (isEnd) it.plusDays(1) else it }
            is ZonedDateTime -> instant.atZone(template.zone)
            is LocalDateTime -> instant.atZone(zone).toLocalDateTime()
            is OffsetDateTime -> instant.atOffset(template.offset)
            else -> instant.atOffset(ZoneOffset.UTC)
        }
    }

    private fun IcsOccurrence.overlaps(rangeStartMillis: Long, rangeEndMillis: Long, zone: ZoneId): Boolean {
        if (!allDay) return startUtcMillis <= rangeEndMillis && endUtcMillis >= rangeStartMillis
        val firstDate = startUtcMillis.utcDate()
        val endExclusive = maxOf(endUtcMillis.utcDate(), firstDate.plusDays(1))
        val rangeFirst = Instant.ofEpochMilli(rangeStartMillis).atZone(zone).toLocalDate()
        val rangeLast = Instant.ofEpochMilli(rangeEndMillis).atZone(zone).toLocalDate()
        return !firstDate.isAfter(rangeLast) && endExclusive.isAfter(rangeFirst)
    }

    private fun VEvent.toOccurrence(instanceMillis: Long, zone: ZoneId): IcsOccurrence? {
        if (isCancelled()) return null
        val start = startTemporal() ?: return null
        val allDay = start is LocalDate
        val startMillis = start.toEpochMillis(zone)
        return IcsOccurrence(
            uid = uidValue(),
            title = summaryValue(),
            location = locationValue(),
            description = descriptionValue(),
            startUtcMillis = startMillis,
            endUtcMillis = endMillis(startMillis, allDay, zone),
            allDay = allDay,
            instanceMillis = instanceMillis,
            reminderMinutes = reminderMinutes(),
        )
    }

    private fun convertUntil(until: Temporal, target: TimeSpec, zone: ZoneId): Long = when {
        target.isDate && until !is LocalDate -> Instant.ofEpochMilli(until.toEpochMillis(zone)).atZone(zone).toLocalDate().utcMidnightMillis()
        !target.isDate && until is LocalDate -> until.atTime(23, 59, 59).atZone(zone).toInstant().toEpochMilli()
        else -> until.toEpochMillis(zone)
    }

    private fun repeatRuleText(repeat: RepeatRule, untilMillis: Long?, spec: TimeSpec): String? {
        if (repeat == RepeatRule.NONE) return null
        val parts = linkedMapOf("FREQ" to repeat.name)
        untilMillis?.let { parts["UNTIL"] = spec.formatUntil(it) }
        return joinRecurParts(parts)
    }

    private fun recurParts(value: String): LinkedHashMap<String, String> {
        val parts = LinkedHashMap<String, String>()
        value.split(';').filter { it.contains('=') }.forEach { part ->
            val (key, v) = part.split('=', limit = 2)
            parts[key.uppercase()] = v
        }
        return parts
    }

    private fun joinRecurParts(parts: Map<String, String>): String = parts.entries.joinToString(";") { "${it.key}=${it.value}" }

    private fun Frequency?.toRepeatRule(): RepeatRule = when (this) {
        Frequency.DAILY -> RepeatRule.DAILY
        Frequency.WEEKLY -> RepeatRule.WEEKLY
        Frequency.MONTHLY -> RepeatRule.MONTHLY
        Frequency.YEARLY -> RepeatRule.YEARLY
        else -> RepeatRule.NONE
    }

    private fun newVCalendar(): Calendar {
        val calendar = Calendar()
        calendar.add<Calendar>(ProdId("-//ble1st//Kalender//DE"))
        calendar.add<Calendar>(Version().apply { value = Version.VALUE_2_0 })
        calendar.add<Calendar>(CalScale(CalScale.VALUE_GREGORIAN))
        return calendar
    }

    // Nicht validierend: Server-Ressourcen verletzen RFC 5545 oft in Kleinigkeiten, die beim
    // Zurückschreiben nicht zum Abbruch einer Bearbeitung führen dürfen.
    private fun Calendar.toIcsText(): String {
        val writer = StringWriter()
        CalendarOutputter(false).output(this, writer)
        return writer.toString()
    }

    private fun Calendar.ensureVTimeZone(spec: TimeSpec) {
        if (spec !is TimeSpec.Zoned) return
        val present = getComponents<VTimeZone>(Component.VTIMEZONE).any { it.tzidValue() == spec.tzid }
        if (!present) IcsTimeZones.vTimeZone(spec.tzid)?.copy()?.let { add<Calendar>(it) }
    }

    private fun Calendar.removeComponentsIf(predicate: (CalendarComponent) -> Boolean) {
        setComponentList(ComponentList(componentList.all.filterNot(predicate)))
    }

    private fun events(calendar: Calendar): List<VEvent> = calendar.getComponents(Component.VEVENT)

    private fun masterEvent(calendar: Calendar): VEvent? = events(calendar).firstOrNull { it.recurrenceIdTemporal() == null }

    private fun overrides(calendar: Calendar): List<VEvent> = events(calendar).filter { it.recurrenceIdTemporal() != null }

    private fun isRecurring(calendar: Calendar, master: VEvent): Boolean =
        master.rrule() != null || master.getProperty<Property>(Property.RDATE).isPresent || overrides(calendar).isNotEmpty()

    private fun VEvent.applyText(draft: EventDraft) {
        replace<VEvent>(Summary(draft.title))
        if (draft.location.isNullOrBlank()) removeAll<VEvent>(Property.LOCATION) else replace<VEvent>(Location(draft.location))
        if (draft.description.isNullOrBlank()) removeAll<VEvent>(Property.DESCRIPTION) else replace<VEvent>(Description(draft.description))
    }

    private fun VEvent.applyTimes(spec: TimeSpec, startMillis: Long, endMillis: Long) {
        removeAll<VEvent>(Property.DTSTART, Property.DTEND, Property.DURATION)
        val safeEnd = if (spec.isDate) maxOf(endMillis, startMillis + DAY_MILLIS) else maxOf(endMillis, startMillis)
        add<VEvent>(DtStart<Temporal>(spec.params(), spec.formatMillis(startMillis)))
        add<VEvent>(DtEnd<Temporal>(spec.params(), spec.formatMillis(safeEnd)))
    }

    private fun VEvent.setReminder(minutes: Int?, title: String) {
        setComponentList(ComponentList(componentList.all.filterNot { it is VAlarm }))
        if (minutes == null) return
        val alarm = VAlarm(Duration.ofMinutes(-minutes.toLong()))
        alarm.replace<VAlarm>(Action("DISPLAY"))
        alarm.replace<VAlarm>(Description(title.ifBlank { "Erinnerung" }))
        add<VEvent>(alarm)
    }

    private fun VEvent.touch(bumpSequence: Boolean) {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        replace<VEvent>(DtStamp(now))
        if (bumpSequence) {
            val current = getProperty<Sequence>(Property.SEQUENCE).orElse(null)?.sequenceNo ?: 0
            replace<VEvent>(Sequence(current + 1))
            replace<VEvent>(LastModified(now))
        }
    }

    private fun VEvent.uidOrNull(): String? = getProperty<Uid>(Property.UID).orElse(null)?.value

    private fun VEvent.uidValue(): String = uidOrNull() ?: throw IllegalArgumentException("VEVENT ohne UID")

    private fun VEvent.summaryValue(): String = getProperty<Summary>(Property.SUMMARY).orElse(null)?.value ?: ""

    private fun VEvent.locationValue(): String? = getProperty<Location>(Property.LOCATION).orElse(null)?.value

    private fun VEvent.descriptionValue(): String? = getProperty<Description>(Property.DESCRIPTION).orElse(null)?.value

    private fun VEvent.startProperty(): DtStart<Temporal>? = getProperty<DtStart<Temporal>>(Property.DTSTART).orElse(null)

    private fun VEvent.startTemporal(): Temporal? = startProperty()?.date

    private fun VEvent.rrule(): RRule<Temporal>? = getProperty<RRule<Temporal>>(Property.RRULE).orElse(null)

    private fun VEvent.exDates(): List<ExDate<Temporal>> = getProperties(Property.EXDATE)

    private fun VEvent.recurrenceIdTemporal(): Temporal? = getProperty<RecurrenceId<Temporal>>(Property.RECURRENCE_ID).orElse(null)?.date

    private fun VEvent.isCancelled(): Boolean =
        getProperty<Status>(Property.STATUS).orElse(null)?.value.equals("CANCELLED", ignoreCase = true)

    /** Ende aus DTEND bzw. DURATION; fehlt beides, gilt RFC 5545: ganztägig ein Tag, sonst Dauer 0.
     * Ganztägige Enden gleich dem Beginn (ältere Einträge) zählen als ein Tag. */
    private fun VEvent.endMillis(startMillis: Long, allDay: Boolean, zone: ZoneId): Long {
        val end = runCatching { getEndDate<Temporal>(true).orElse(null)?.date }.getOrNull()?.toEpochMillis(zone)
        return if (allDay) maxOf(end ?: startMillis, startMillis + DAY_MILLIS) else maxOf(end ?: startMillis, startMillis)
    }

    /** Minuten vor Beginn aller relativen Erinnerungen; absolute und auf das Ende bezogene Alarme
     * werden nicht ausgewertet. */
    private fun VEvent.reminderMinutes(): List<Int> = alarms.mapNotNull { alarm ->
        val trigger = alarm.getProperty<Trigger>(Property.TRIGGER).orElse(null) ?: return@mapNotNull null
        if (trigger.isAbsolute) return@mapNotNull null
        if (trigger.getParameter<Related>(Parameter.RELATED).orElse(null)?.value.equals("END", ignoreCase = true)) return@mapNotNull null
        val minutesBefore = when (val amount = trigger.duration) {
            is Duration -> -amount.toMinutes()
            is java.time.Period -> -(amount.toTotalMonths() * 30L * 1440L + amount.days * 1440L)
            else -> return@mapNotNull null
        }
        minutesBefore.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }.distinct()

    private fun VTimeZone.tzidValue(): String? = getProperty<TzIdProperty>(Property.TZID).orElse(null)?.value
}
