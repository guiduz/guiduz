package it.guiduz.seniorcare.core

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

    suspend fun add(type: EventType, text: String) = store.update {
        EventHistory((listOf(LoggedEvent(now(), type, text)) + it.events).take(MAX_EVENTS))
    }

    private companion object { const val MAX_EVENTS = 100 }
}
