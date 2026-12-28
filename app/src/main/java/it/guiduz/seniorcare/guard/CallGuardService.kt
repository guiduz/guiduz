package it.guiduz.seniorcare.guard

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.PhoneAccount
import android.util.Log
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.EventType
import it.guiduz.seniorcare.core.findByNumber
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

class CallGuardService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return
        val container = container
        val number = details.handle?.takeIf { it.scheme == PhoneAccount.SCHEME_TEL }?.schemeSpecificPart
        // Il lavoro prosegue anche oltre il tempo massimo: così un'operazione lenta non ritarda la risposta.
        val work = container.scope.async { runCatching { screen(container, number) } }
        container.launchSafely {
            var decision = CallDecision.ALLOW
            try {
                val result = withTimeoutOrNull(MAX_WAIT) { work.await() }
                decision = result?.getOrNull() ?: CallDecision.ALLOW
            } finally {
                respondToCall(details, response(decision))
            }
            log(container, number, decision, failed = work.await().isFailure)
            if (decision != CallDecision.REJECT && container.guardian.ringer.awaitAnswer()) {
                container.guardian.onInteraction()
            }
        }
    }

    private suspend fun screen(container: AppContainer, number: String?): CallDecision {
        val settings = container.settings.current()
        val pausedUntil = container.guardian.runtime.current().blockingPausedUntil
        val decision = CallPolicy.decide(number, settings, System.currentTimeMillis() < pausedUntil) {
            inAddressBook(container.context, it)
        }
        if (decision == CallDecision.RING_LOUD) {
            val raised = container.guardian.ringer.ringLoud(settings.caregiverRingVolumePercent)
            if (!raised) Log.w(TAG, "Suoneria non alzata")
            container.launchSafely {
                val text = if (raised) R.string.log_call_loud else R.string.log_call_loud_failed
                val name = number?.let(settings.contacts::findByNumber)?.name.orEmpty()
                container.eventLog.add(
                    if (raised) EventType.CALL else EventType.ERROR, container.context.getString(text, name),
                )
            }
        }
        return decision
    }

    private suspend fun log(container: AppContainer, number: String?, decision: CallDecision, failed: Boolean) {
        val context = container.context
        val who = number?.ifBlank { null } ?: context.getString(R.string.log_call_anonymous)
        when {
            failed -> container.eventLog.add(EventType.ERROR, context.getString(R.string.log_call_error))
            decision == CallDecision.SILENCE ->
                container.eventLog.add(EventType.CALL, context.getString(R.string.log_call_silenced, who))
            decision == CallDecision.REJECT ->
                container.eventLog.add(EventType.CALL, context.getString(R.string.log_call_rejected, who))
        }
    }

    companion object {
        /** Il sistema aspetta 5 secondi, ma chi chiama sente già il telefono "muto". */
        private const val MAX_WAIT = 1_500L

        internal fun response(decision: CallDecision): CallResponse = CallResponse.Builder().apply {
            when (decision) {
                CallDecision.SILENCE -> setSilenceCall(true)
                // Resta nel registro e fra le notifiche: il familiare deve poter controllare.
                CallDecision.REJECT -> setDisallowCall(true).setRejectCall(true)
                CallDecision.ALLOW, CallDecision.RING_LOUD -> Unit
            }
        }.build()

        /** Senza READ_CONTACTS il sistema non fa passare da qui i numeri in rubrica. */
        private fun inAddressBook(context: Context, number: String): Boolean {
            if (number.isBlank() || !context.hasPermission(Manifest.permission.READ_CONTACTS)) return false
            val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            return context.contentResolver.query(uri, arrayOf(PhoneLookup.LOOKUP_KEY), null, null, null)
                ?.use { it.count > 0 } ?: false
        }
    }
}
