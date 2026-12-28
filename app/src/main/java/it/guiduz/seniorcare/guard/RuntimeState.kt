package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.JsonStore
import kotlinx.serialization.Serializable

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
    val smsDay: Long = 0,
    val smsCount: Int = 0,
)

@Serializable
internal data class SavedRinger(
    val mode: Int,
    val volume: Int,
    val interruptionFilter: Int,
    /** Volume impostato dall'app: se nel frattempo è cambiato, l'ha cambiato qualcun altro. */
    val appliedVolume: Int,
)

/** Decide e salva in un'unica transazione, così due broadcast paralleli non producono due avvisi. */
internal suspend fun <T, R> JsonStore<T>.decide(block: (T) -> Pair<T, R>): R {
    var result: Result<R>? = null
    update { old -> block(old).let { (new, value) -> result = Result.success(value); new } }
    return result!!.getOrThrow()
}
