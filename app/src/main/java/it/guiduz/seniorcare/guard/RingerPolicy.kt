package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.AppSettings
import kotlinx.serialization.Serializable

@Serializable
internal data class RingerState(val silentSince: Long? = null, val lastReminderAt: Long = 0)

internal enum class RingerAction { NONE, REMIND, RESTORE, CLEAR }

internal object RingerPolicy {
    fun evaluate(
        state: RingerState, audible: Boolean, now: Long, daytime: Boolean, settings: AppSettings,
    ): Pair<RingerState, RingerAction> {
        if (audible) {
            val action = if (state.silentSince != null) RingerAction.CLEAR else RingerAction.NONE
            return state.copy(silentSince = null) to action
        }
        val since = minOf(state.silentSince ?: now, now)
        val wait = settings.ringerReminderMinutes * MINUTE
        val sinceLast = now - state.lastReminderAt
        val due = daytime && now - since >= wait && (sinceLast >= wait || sinceLast < 0)
        val action = when {
            due && settings.ringerAutoRestore -> RingerAction.RESTORE
            due && settings.ringerReminderEnabled -> RingerAction.REMIND
            else -> RingerAction.NONE
        }
        return RingerState(since, if (action == RingerAction.NONE) state.lastReminderAt else now) to action
    }
}

@Serializable
internal data class AirplaneState(val since: Long? = null, val alerted: Boolean = false)

internal enum class AirplaneAction { NONE, REMIND, CLEAR }

internal object AirplanePolicy {
    const val DELAY = 5 * MINUTE

    fun evaluate(
        state: AirplaneState, on: Boolean, now: Long, daytime: Boolean, settings: AppSettings,
    ): Pair<AirplaneState, AirplaneAction> {
        if (!on || !settings.connectivityReminderEnabled) {
            return AirplaneState() to if (state.alerted) AirplaneAction.CLEAR else AirplaneAction.NONE
        }
        val since = minOf(state.since ?: now, now)
        val due = daytime && !state.alerted && now - since >= DELAY
        return AirplaneState(since, state.alerted || due) to
            if (due) AirplaneAction.REMIND else AirplaneAction.NONE
    }
}
