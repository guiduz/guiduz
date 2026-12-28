package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.UnknownCallerPolicy
import it.guiduz.seniorcare.core.findByNumber

internal enum class CallDecision { RING_LOUD, ALLOW, SILENCE, REJECT }

internal object CallPolicy {
    /** [number] è null per le chiamate anonime. */
    fun decide(
        number: String?, settings: AppSettings, blockingPaused: Boolean, inAddressBook: (String) -> Boolean,
    ): CallDecision {
        if (!settings.setupCompleted) return CallDecision.ALLOW
        val contact = number?.let(settings.contacts::findByNumber)
        return when {
            contact != null ->
                if (contact.isCaregiver && settings.caregiverAlwaysRings) CallDecision.RING_LOUD else CallDecision.ALLOW
            blockingPaused || settings.unknownCallerPolicy == UnknownCallerPolicy.ALLOW -> CallDecision.ALLOW
            number != null && inAddressBook(number) -> CallDecision.ALLOW
            settings.unknownCallerPolicy == UnknownCallerPolicy.SILENCE -> CallDecision.SILENCE
            else -> CallDecision.REJECT
        }
    }
}
