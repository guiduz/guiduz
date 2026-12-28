package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import kotlinx.serialization.Serializable

@Serializable
internal data class BatteryState(
    val alerted: AlertKind? = null,
    val lastAlertAt: Long = 0,
    val smsSent: Boolean = false,
)

internal data class BatteryDecision(
    val state: BatteryState,
    val show: AlertKind? = null,
    val sendSms: Boolean = false,
    val clear: Boolean = false,
)

internal object BatteryPolicy {
    private const val HYSTERESIS = 3
    private const val REPEAT_EVERY = 30 * MINUTE

    fun evaluate(
        state: BatteryState, percent: Int, charging: Boolean, now: Long, daytime: Boolean, settings: AppSettings,
        canShow: Boolean = true,
    ): BatteryDecision {
        val critical = percent <= settings.batteryCriticalPercent
        val low = critical || percent <= settings.batteryLowPercent
        // Un cavo che fa contatto a tratti non deve generare un SMS a ogni distacco:
        // l'SMS si riarma solo quando la batteria è davvero risalita.
        val smsSent = state.smsSent && percent <= settings.batteryCriticalPercent + HYSTERESIS

        val recovered = percent > settings.batteryLowPercent + HYSTERESIS
        if (!settings.batteryAlertEnabled || charging || recovered) {
            return BatteryDecision(BatteryState(smsSent = smsSent), clear = state.alerted != null)
        }

        val level = when {
            critical -> AlertKind.BATTERY_CRITICAL
            // Di notte non si sveglia nessuno per un avviso che può aspettare il mattino.
            low && daytime -> AlertKind.BATTERY_LOW
            else -> null
        }
        val worse = level != null && level != state.alerted && state.alerted != AlertKind.BATTERY_CRITICAL
        val sinceLast = now - state.lastAlertAt
        val repeat = low && daytime && (sinceLast >= REPEAT_EVERY || sinceLast < 0)
        val show = if (!canShow) null else if (worse) level else if (repeat) state.alerted else null
        return BatteryDecision(
            state = BatteryState(
                alerted = show ?: state.alerted,
                lastAlertAt = if (show != null) now else state.lastAlertAt,
                smsSent = smsSent || critical,
            ),
            show = show,
            sendSms = critical && !smsSent,
        )
    }
}
