package it.guiduz.seniorcare.core

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

enum class EventType { BATTERY, RINGER, CALL, SOS, INACTIVITY, CONNECTIVITY, SMS, ERROR }

@Serializable
data class LoggedEvent(val at: Long, val type: EventType, val text: String)

@Serializable
data class EventHistory(val events: List<LoggedEvent> = emptyList())

/** Diario locale di ciò che l'app ha fatto, consultabile dal familiare nelle impostazioni. */
class EventLog(private val store: JsonStore<EventHistory>, private val now: () -> Long) {
    /** Dal più recente al più vecchio. */
    val events: Flow<List<LoggedEvent>> = store.flow.map { it.events }

    /** Non lancia mai: con la memoria piena si perde la riga del diario, non l'avviso o la chiamata. */
    suspend fun add(type: EventType, text: String) {
        try {
            store.update { EventHistory((listOf(LoggedEvent(now(), type, text)) + it.events).take(MAX_EVENTS)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SeniorCare", "Diario non salvato", e)
        }
    }

    private companion object { const val MAX_EVENTS = 100 }
}
