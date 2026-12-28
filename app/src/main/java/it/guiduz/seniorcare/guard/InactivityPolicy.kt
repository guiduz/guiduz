package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.AppSettings
import kotlinx.serialization.Serializable

/** Nota: collegare o staccare il caricabatterie non è un'interazione, il telefono resta "fermo". */
@Serializable
internal data class InactivityState(
    val lastInteraction: Long = 0,
    val checkInAt: Long? = null,
    val smsSent: Boolean = false,
)

internal enum class InactivityAction { NONE, SHOW_CHECK_IN, SEND_SMS }

internal object InactivityPolicy {
    const val ANSWER_TIME = 15 * MINUTE
    private const val MAX_UNOBSERVED = HOUR

    fun evaluate(
        state: InactivityState, now: Long, day: DayWindow, settings: AppSettings,
    ): Pair<InactivityState, InactivityAction> {
        if (state.lastInteraction == 0L || state.lastInteraction > now) {
            return InactivityState(now) to InactivityAction.NONE
        }
        if (!settings.inactivityCheckEnabled) {
            return InactivityState(state.lastInteraction) to InactivityAction.NONE
        }
        return when {
            state.smsSent -> state to InactivityAction.NONE
            // Vale anche di notte: la domanda fatta alle 20:55 non resta senza seguito.
            state.checkInAt != null ->
                if (now - state.checkInAt >= ANSWER_TIME) state.copy(smsSent = true) to InactivityAction.SEND_SMS
                else state to InactivityAction.NONE
            now in day && day.dayMillisBetween(state.lastInteraction, now) >= settings.inactivityHours * HOUR ->
                state.copy(checkInAt = now) to InactivityAction.SHOW_CHECK_IN
            else -> state to InactivityAction.NONE
        }
    }

    /**
     * Alla ripartenza del servizio: se è stato fermo a lungo (telefono spento, app aggiornata o
     * chiusa dal sistema) gli sblocchi sono andati persi, quindi il conto ricomincia da adesso.
     */
    fun resume(state: InactivityState, lastObservedAt: Long, now: Long, day: DayWindow) =
        if (day.dayMillisBetween(lastObservedAt, now) > MAX_UNOBSERVED) InactivityState(now) else state
}
