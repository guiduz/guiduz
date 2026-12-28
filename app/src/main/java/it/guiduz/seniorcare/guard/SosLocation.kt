package it.guiduz.seniorcare.guard

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

internal val Location.ageMinutes: Long
    get() = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 60_000_000_000

/** La migliore posizione ottenibile in 20 secondi, altrimenti l'ultima nota delle ultime due ore. */
@SuppressLint("MissingPermission") // controllato nella prima riga
internal suspend fun findLocation(context: Context): Location? {
    if (!context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = manager.getProviders(true)
    val results = Channel<Location?>(Channel.UNLIMITED)
    val cancel = CancellationSignal()
    var best: Location? = null
    try {
        val requested = providers.count { provider ->
            // Con la sola posizione approssimativa il GPS rifiuta la richiesta.
            runCatching {
                LocationManagerCompat.getCurrentLocation(manager, provider, cancel, context.mainExecutor) {
                    results.trySend(it)
                }
            }.isSuccess
        }
        withTimeoutOrNull(TIMEOUT) {
            repeat(requested) {
                val found = results.receive() ?: return@repeat
                if (best.let { b -> b == null || found.accuracy < b.accuracy }) best = found
                if (found.accuracy <= GOOD_ENOUGH_METERS) return@withTimeoutOrNull
            }
        }
    } finally {
        cancel.cancel()
    }
    return best ?: providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .minByOrNull { it.ageMinutes }?.takeIf { it.ageMinutes <= 120 }
}

private const val TIMEOUT = 20_000L
private const val GOOD_ENOUGH_METERS = 50f
