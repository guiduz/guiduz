package it.guiduz.seniorcare.core

import kotlinx.coroutines.flow.StateFlow

data class PhoneStatus(
    val batteryPercent: Int = 100,
    val charging: Boolean = false,
    /** Falso se silenzioso, vibrazione, volume suoneria a zero o Non disturbare attivo. */
    val ringerAudible: Boolean = true,
    val doNotDisturb: Boolean = false,
    val airplaneMode: Boolean = false,
    val online: Boolean = true,
)

/** Stato del telefono osservato in tempo reale. Implementato in `guard`. */
interface PhoneMonitor {
    val status: StateFlow<PhoneStatus>

    /** Rilegge volume, Non disturbare e connettività (per esempio al ritorno in primo piano). */
    fun refresh()

    /** Riaccende la suoneria a un volume ben udibile. Falso se il sistema non lo permette. */
    fun restoreRinger(): Boolean
}

enum class SosResult {
    CALLING,

    /** Senza il permesso di chiamare: aperto il tastierino col numero del familiare. */
    DIALER_CONTACT,

    /** Nessun familiare configurato: aperto il tastierino con 112, da confermare col tasto verde. */
    DIALER_112,
    FAILED,
}

/** Azioni verso l'esterno. Implementate in `guard`. */
interface PhoneActions {
    /** Chiama in vivavoce il contatto primario e avvisa via SMS i familiari con la posizione. */
    suspend fun triggerSos(): SosResult

    /**
     * Avvia una chiamata; senza CALL_PHONE apre il tastierino già compilato. Falso se impossibile.
     * Per il 112 apre sempre il tastierino e sospende il blocco sconosciuti, così i soccorsi possono richiamare.
     */
    fun call(number: String, speaker: Boolean = false): Boolean

    /** L'anziano ha risposto "Sto bene" al controllo di inattività: annulla l'SMS ai familiari. */
    suspend fun confirmWellbeing()
}

/** Avvisi mostrati a tutto schermo all'anziano. */
enum class AlertKind { BATTERY_LOW, BATTERY_CRITICAL, RINGER_OFF, AIRPLANE_MODE, CHECK_IN }
