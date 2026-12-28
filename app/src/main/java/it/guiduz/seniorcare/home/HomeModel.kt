package it.guiduz.seniorcare.home

import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.PhoneStatus
import it.guiduz.seniorcare.core.TrustedContact
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class BatteryState { OK, LOW, CRITICAL, CHARGING }

fun batteryState(status: PhoneStatus, settings: AppSettings) = when {
    status.charging -> BatteryState.CHARGING
    status.batteryPercent <= settings.batteryCriticalPercent -> BatteryState.CRITICAL
    status.batteryPercent <= settings.batteryLowPercent -> BatteryState.LOW
    else -> BatteryState.OK
}

enum class HomeNotice { AIRPLANE, RINGER, DO_NOT_DISTURB, OFFLINE }

/** Un solo avviso alla volta: prima ciò che impedisce di telefonare, poi di sentire, poi internet. */
fun homeNotice(status: PhoneStatus, settings: AppSettings): HomeNotice? = when {
    status.airplaneMode && settings.connectivityReminderEnabled -> HomeNotice.AIRPLANE
    !status.ringerAudible && settings.ringerReminderEnabled ->
        if (status.doNotDisturb) HomeNotice.DO_NOT_DISTURB else HomeNotice.RINGER
    !status.online && settings.connectivityReminderEnabled -> HomeNotice.OFFLINE
    else -> null
}

data class ClockText(val time: String, val amPm: String?, val date: String)

fun clockText(now: ZonedDateTime, is24Hour: Boolean): ClockText {
    fun format(pattern: String) = now.format(DateTimeFormatter.ofPattern(pattern, Locale.ITALIAN))
    return ClockText(
        time = format(if (is24Hour) "HH:mm" else "h:mm"),
        amPm = if (is24Hour) null else if (now.hour < 12) "AM" else "PM",
        date = format("EEEE d MMMM"),
    )
}

fun initials(name: String): String = name.trim().split(Regex("\\s+"))
    .filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }

data class HomeUiState(
    val clock: ClockText,
    val battery: BatteryState = BatteryState.OK,
    val notice: HomeNotice? = null,
    val contacts: List<TrustedContact> = emptyList(),
    /** Null se il telefono non ha il flash. */
    val torchOn: Boolean? = null,
    val whatsAppInstalled: Boolean = false,
    val voiceAvailable: Boolean = false,
)

/** Avvisi in attesa: uno nuovo non deve cancellare un "Tutto bene?" ancora senza risposta. */
object AlertQueue {
    private val priority = listOf(
        AlertKind.CHECK_IN, AlertKind.BATTERY_CRITICAL, AlertKind.AIRPLANE_MODE,
        AlertKind.RINGER_OFF, AlertKind.BATTERY_LOW,
    )

    fun add(queue: List<AlertKind>, kind: AlertKind): List<AlertKind> {
        val all = (queue + kind).distinct().sortedBy(priority::indexOf)
        return if (AlertKind.BATTERY_CRITICAL in all) all - AlertKind.BATTERY_LOW else all
    }

    fun unresolved(queue: List<AlertKind>, status: PhoneStatus) = queue.filterNot {
        when (it) {
            AlertKind.BATTERY_LOW, AlertKind.BATTERY_CRITICAL -> status.charging
            AlertKind.RINGER_OFF -> status.ringerAudible
            AlertKind.AIRPLANE_MODE -> !status.airplaneMode
            AlertKind.CHECK_IN -> false
        }
    }
}
