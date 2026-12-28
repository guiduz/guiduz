package it.guiduz.seniorcare.core

import kotlinx.serialization.Serializable

/** Persona scelta dal familiare durante la configurazione. */
@Serializable
data class TrustedContact(
    val id: String,
    val name: String,
    val phone: String,
    /** Percorso di una copia della foto nella memoria privata dell'app, se presente. */
    val photoPath: String? = null,
    /** Riceve gli SMS di avviso e la sua chiamata suona sempre. */
    val isCaregiver: Boolean = false,
)

enum class UnknownCallerPolicy {
    /** Le chiamate da sconosciuti suonano normalmente. */
    ALLOW,

    /** Non suonano, ma restano visibili fra le chiamate perse. */
    SILENCE,

    /** Vengono rifiutate; restano comunque nel registro chiamate. */
    BLOCK,
}

@Serializable
data class AppSettings(
    val setupCompleted: Boolean = false,
    /** Nome dell'anziano, usato negli SMS ("La batteria di Rosa è quasi scarica"). */
    val ownerName: String = "",
    /** Il primo caregiver in ordine di lista è il contatto primario dell'SOS. */
    val contacts: List<TrustedContact> = emptyList(),
    val pinHash: String? = null,
    val pinSalt: String? = null,

    val batteryAlertEnabled: Boolean = true,
    val batteryLowPercent: Int = 15,
    val batteryCriticalPercent: Int = 10,

    val caregiverAlwaysRings: Boolean = true,
    val caregiverRingVolumePercent: Int = 100,
    val ringerReminderEnabled: Boolean = true,
    /** Riaccende da sola la suoneria se resta spenta oltre [ringerReminderMinutes]. */
    val ringerAutoRestore: Boolean = false,
    val ringerReminderMinutes: Int = 60,

    val connectivityReminderEnabled: Boolean = true,

    val unknownCallerPolicy: UnknownCallerPolicy = UnknownCallerPolicy.ALLOW,

    val inactivityCheckEnabled: Boolean = false,
    val inactivityHours: Int = 8,
    /** Fascia diurna [dayStartHour, dayEndHour) in cui gli avvisi non urgenti sono ammessi. */
    val dayStartHour: Int = 8,
    val dayEndHour: Int = 21,

    val smsAlertsEnabled: Boolean = true,
    val speakAlerts: Boolean = true,
) {
    val caregivers: List<TrustedContact> get() = contacts.filter { it.isCaregiver }
    /** Solo un familiare: chi non lo è non deve ricevere richieste di aiuto né la posizione. */
    val primaryContact: TrustedContact? get() = caregivers.firstOrNull()
}
