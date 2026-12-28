package it.guiduz.seniorcare.guard

import android.util.Log
import it.guiduz.seniorcare.core.JsonStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.IOException

/** Memoria del servizio: deve sopravvivere alla morte del processo per non ripetere o perdere avvisi. */
@Serializable
internal data class RuntimeState(
    val battery: BatteryState = BatteryState(),
    val ringer: RingerState = RingerState(),
    val airplane: AirplaneState = AirplaneState(),
    val inactivity: InactivityState = InactivityState(),
    /** Ultimo controllo con il servizio attivo, cioè in grado di vedere gli sblocchi del telefono. */
    val lastObservedAt: Long = 0,
    val blockingPausedUntil: Long = 0,
    /** Presente solo mentre la suoneria è alzata per la chiamata di un familiare. */
    val ringToRestore: SavedRinger? = null,
    val smsQueue: List<PendingSms> = emptyList(),
    val nextSmsId: Long = 1,
    /** SMS batteria partiti nel giorno [smsDay]; [lastCountedBatch] evita di contarne uno per destinatario. */
    val smsDay: Long = 0,
    val smsCount: Int = 0,
    val lastCountedBatch: Long = 0,
    /** Problemi già scritti nel diario e non ancora risolti. */
    val reported: Set<String> = emptySet(),
)

@Serializable
internal data class SavedRinger(
    val mode: Int,
    val volume: Int,
    val interruptionFilter: Int,
    /** Volume impostato dall'app: se nel frattempo è cambiato, l'ha cambiato qualcun altro. */
    val appliedVolume: Int,
    /** Volume della sveglia, se è servito il suono di riserva. */
    val alarmVolume: Int? = null,
)

/** Con la memoria del telefono piena lo stato resta nel processo: gli avvisi continuano comunque. */
internal class RuntimeStore(private val store: JsonStore<RuntimeState>) {
    private val mutex = Mutex()
    private var unsaved: RuntimeState? = null

    suspend fun current(): RuntimeState = decide { it to it }

    suspend fun update(transform: (RuntimeState) -> RuntimeState) = decide { transform(it) to Unit }

    /** Decide e salva in un'unica transazione, così due broadcast paralleli non producono due avvisi. */
    suspend fun <R> decide(block: (RuntimeState) -> Pair<RuntimeState, R>): R = mutex.withLock {
        var decided: Pair<RuntimeState, R>? = null
        try {
            store.update { saved -> block(unsaved ?: saved).also { decided = it }.first }
            unsaved = null
        } catch (e: IOException) {
            Log.e(TAG, "Stato non salvato", e)
            val result = decided ?: block(unsaved ?: RuntimeState()).also { decided = it }
            unsaved = result.first
        }
        decided!!.second
    }
}
