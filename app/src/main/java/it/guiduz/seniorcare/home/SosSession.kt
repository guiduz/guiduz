package it.guiduz.seniorcare.home

import android.os.SystemClock
import it.guiduz.seniorcare.core.SosResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed interface SosPhase {
    data object Idle : SosPhase
    data object InProgress : SosPhase
    
    /** [at] distingue due SOS con lo stesso esito: il timer del primo non deve chiudere il secondo. */
    data class Done(val result: SosResult, val at: Long = 0) : SosPhase
}

/**
 * Un solo SOS alla volta. Vive fuori dalle Activity: una rotazione, o Home e avviso aperti
 * insieme, non devono interromperlo né farlo partire due volte.
 */
class SosSession(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val state = MutableStateFlow<SosPhase>(SosPhase.Idle)
    val phase: StateFlow<SosPhase> = state

    fun start(scope: CoroutineScope, trigger: suspend () -> SosResult) {
        val before = state.value
        if (before == SosPhase.InProgress || !state.compareAndSet(before, SosPhase.InProgress)) return
        scope.launch {
            // Se tarda troppo si offre il 112, senza però annullare gli SMS ancora in partenza.
            val call = scope.async { runCatching { trigger() }.getOrDefault(SosResult.FAILED) }
            val result = withTimeoutOrNull(TIMEOUT_MS) { call.await() } ?: SosResult.FAILED
            val done = SosPhase.Done(result, now())
            state.value = done
            delay(VISIBLE_MS)
            state.compareAndSet(done, SosPhase.Idle)
        }
    }

    fun dismiss() {
        val now = state.value
        if (now is SosPhase.Done) state.compareAndSet(now, SosPhase.Idle)
    }

    /** Il timer si ferma quando il telefono dorme: al risveglio l'esito può essere vecchio di ore. */
    fun dismissStale() {
        val done = state.value as? SosPhase.Done ?: return
        if (now() - done.at >= STALE_MS) state.compareAndSet(done, SosPhase.Idle)
    }

    companion object {
        val shared = SosSession()
        const val TIMEOUT_MS = 30_000L
        const val VISIBLE_MS = 180_000L
        const val STALE_MS = 60_000L
    }
}
