package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.AppSettings
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

internal const val MINUTE = 60_000L
internal const val HOUR = 60 * MINUTE

/** Fascia diurna [startHour, endHour) nell'ora locale; può scavalcare la mezzanotte. */
internal class DayWindow(private val startHour: Int, private val endHour: Int, private val zone: ZoneId) {
    constructor(settings: AppSettings, zone: ZoneId) : this(settings.dayStartHour, settings.dayEndHour, zone)

    operator fun contains(at: Long) = isDay(local(at))

    /** Millisecondi di giorno fra due istanti. Oltre una settimana il conto non serve più. */
    fun dayMillisBetween(from: Long, to: Long): Long {
        var total = 0L
        var at = from.coerceAtLeast(to - 7 * 24 * HOUR)
        while (at < to) {
            val local = local(at)
            val next = nextHour(local).coerceAtMost(to)
            if (isDay(local)) total += next - at
            at = next
        }
        return total
    }

    /** La prossima ora piena compresa nella fascia diurna. */
    fun nextStart(now: Long): Long {
        var at = nextHour(local(now))
        while (at !in this) at = nextHour(local(at))
        return at
    }

    private fun local(at: Long) = Instant.ofEpochMilli(at).atZone(zone)
    private fun nextHour(t: ZonedDateTime) = t.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
    private fun isDay(t: ZonedDateTime) =
        if (startHour < endHour) t.hour in startHour until endHour else t.hour >= startHour || t.hour < endHour
}
