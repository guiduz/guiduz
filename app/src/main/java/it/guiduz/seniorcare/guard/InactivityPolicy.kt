package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.AppSettings
import kotlinx.serialization.Serializable

/** Nota: collegare o staccare il caricabatterie non è un'interazione, il telefono resta "fermo". */
@Serializable
internal data class InactivityState(
    val lastInteraction: Long = 0,
    /** Prima domanda "Tutto bene?" dell'episodio in corso. */
    val checkInAt: Long? = null,
    val lastAskedAt: Long = 0,
    val timesAsked: Int = 0,
    val smsSent: Boolean = false,
) {
    /** Dopo una domanda che nessuno ha potuto vedere, o lasciata a metà da un lungo spegnimento. */
    fun unasked() = InactivityState(lastInteraction)
}

internal enum class InactivityAction { NONE, SHOW_CHECK_IN, SEND_SMS }

internal object InactivityPolicy {
    const val ASK_EVERY = 5 * MINUTE
    private const val MAX_ASKS = 3
    private const val MAX_UNOBSERVED = HOUR

    /** Chiede tre volte a distanza di 5 minuti e, senza risposta dopo altri 5, manda l'SMS. */
    fun evaluate(
        state: InactivityState, now: Long, day: DayWindow, settings: AppSettings, canShow: Boolean = true,
    ): Pair<InactivityState, InactivityAction> {
        if (state.lastInteraction == 0L || state.lastInteraction > now) {
            return InactivityState(now) to InactivityAction.NONE
        }
        if (!settings.inactivityCheckEnabled) return state.unasked() to InactivityAction.NONE
        val sinceAsked = now - state.lastAskedAt
        val due = when {
            state.smsSent -> false
            // Vale anche di notte: la domanda fatta alle 20:55 non resta senza seguito.
            state.checkInAt != null -> sinceAsked >= ASK_EVERY || sinceAsked < 0
            else -> now in day &&
                day.dayMillisBetween(state.lastInteraction, now) >= settings.inactivityHours * HOUR
        }
        if (due && state.timesAsked >= MAX_ASKS) return state.copy(smsSent = true) to InactivityAction.SEND_SMS
        if (!due || !canShow) return state to InactivityAction.NONE
        return state.copy(
            checkInAt = state.checkInAt ?: now, lastAskedAt = now, timesAsked = state.timesAsked + 1,
        ) to InactivityAction.SHOW_CHECK_IN
    }

    /**
     * Alla ripartenza del servizio. Se è stato fermo a lungo (telefono spento, app chiusa dal
     * sistema) gli sblocchi sono andati persi e il conto ricomincia. Ma riaccendere il telefono non
     * vuol dire "sto bene": una domanda rimasta senza risposta si ripete da capo.
     */
    fun resume(state: InactivityState, lastObservedAt: Long, now: Long, day: DayWindow) = when {
        day.dayMillisBetween(lastObservedAt, now) <= MAX_UNOBSERVED -> state
        else -> restart(state, now)
    }

    fun restart(state: InactivityState, now: Long) = when {
        state.smsSent && state.lastInteraction <= now -> state
        state.checkInAt != null && state.lastInteraction <= now -> state.unasked()
        else -> InactivityState(now)
    }
}
