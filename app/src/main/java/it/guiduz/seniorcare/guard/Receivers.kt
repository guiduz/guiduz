package it.guiduz.seniorcare.guard

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.container
import kotlinx.coroutines.withTimeoutOrNull

/** Il sistema concede circa 10 secondi a un receiver, poi lo considera bloccato. */
private const val RECEIVER_TIME = 9_000L

private fun BroadcastReceiver.runAsync(context: Context, block: suspend (AppContainer) -> Unit) {
    val pending: BroadcastReceiver.PendingResult? = goAsync()
    val container = context.container
    container.launchSafely {
        try {
            withTimeoutOrNull(RECEIVER_TIME) { block(container) }
        } finally {
            pending?.finish()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val booted = intent.action == Intent.ACTION_BOOT_COMPLETED
        if (!booted && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runAsync(context) {
            // Chi accende il telefono lo sta usando; e il tempo passato da spento non è inattività.
            if (booted) it.guardian.onInteraction()
            GuardianService.startIfReady(it)
            it.guardian.check()
        }
    }
}

/** Controllo periodico (l'unico che funziona mentre il telefono dorme) ed esito degli SMS. */
class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_SMS_OUTCOME) {
            val sent = resultCode == Activity.RESULT_OK
            val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
            runAsync(context) { it.guardian.sms.logOutcome(name, sent) }
        } else {
            runAsync(context) {
                GuardianService.startIfReady(it)
                it.guardian.check()
            }
        }
    }

    internal companion object {
        const val ACTION_SMS_OUTCOME = "it.guiduz.seniorcare.SMS_OUTCOME"
        const val EXTRA_NAME = "name"
    }
}
