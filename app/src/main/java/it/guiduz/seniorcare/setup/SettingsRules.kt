package it.guiduz.seniorcare.setup

import it.guiduz.seniorcare.core.AppSettings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val BATTERY_STEP = 5

/** Le due soglie si spostano a vicenda, così la critica resta sempre sotto la bassa. */
fun AppSettings.stepBatteryLow(up: Boolean): AppSettings {
    val low = (batteryLowPercent + if (up) BATTERY_STEP else -BATTERY_STEP).coerceIn(10, 50)
    return copy(batteryLowPercent = low, batteryCriticalPercent = minOf(batteryCriticalPercent, low - BATTERY_STEP))
}

fun AppSettings.stepBatteryCritical(up: Boolean): AppSettings {
    val critical = (batteryCriticalPercent + if (up) BATTERY_STEP else -BATTERY_STEP).coerceIn(5, 45)
    return copy(batteryCriticalPercent = critical, batteryLowPercent = maxOf(batteryLowPercent, critical + BATTERY_STEP))
}

fun AppSettings.stepRingVolume(up: Boolean) =
    copy(caregiverRingVolumePercent = (caregiverRingVolumePercent + if (up) 10 else -10).coerceIn(50, 100))

fun AppSettings.stepRingerMinutes(up: Boolean) =
    copy(ringerReminderMinutes = (ringerReminderMinutes + if (up) 15 else -15).coerceIn(15, 240))

fun AppSettings.stepInactivityHours(up: Boolean) =
    copy(inactivityHours = (inactivityHours + if (up) 1 else -1).coerceIn(2, 12))

fun AppSettings.stepDayStart(later: Boolean) =
    copy(dayStartHour = (dayStartHour + if (later) 1 else -1).coerceIn(0, dayEndHour - 1))

fun AppSettings.stepDayEnd(later: Boolean) =
    copy(dayEndHour = (dayEndHour + if (later) 1 else -1).coerceIn(dayStartHour + 1, 24))

/** "Oggi, 14:32", "Ieri, 09:05", "lunedì 3 marzo, 18:20". */
fun formatEventTime(at: Long, now: Long, zone: ZoneId, today: String, yesterday: String): String {
    val moment = Instant.ofEpochMilli(at).atZone(zone)
    val days = ChronoUnit.DAYS.between(moment.toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
    val day = when (days) {
        0L -> today
        1L -> yesterday
        else -> moment.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN))
    }
    return day + ", " + moment.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN))
}
