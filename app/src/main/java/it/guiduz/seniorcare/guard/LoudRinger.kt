package it.guiduz.seniorcare.guard

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import it.guiduz.seniorcare.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Alza la suoneria per la chiamata di un familiare e la rimette com'era quando smette di squillare. */
internal class LoudRinger(
    private val container: AppContainer,
    private val runtime: RuntimeStore,
    private val callStates: Flow<Int> = callStates(container.context),
) {
    private val context = container.context
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val mutex = Mutex()
    private var watch: Job? = null

    /** Falso se la suoneria non si è potuta alzare. Al ritorno il volume è già impostato. */
    suspend fun ringLoud(volumePercent: Int): Boolean = mutex.withLock {
        // Una chiamata ravvicinata prende il posto della precedente, che non deve più ripristinare.
        watch?.cancelAndJoin()
        val hadDnd = dndActive()
        val raised = raise(volumePercent)
        // Se il processo viene congelato o ucciso durante lo squillo, il volume torna comunque com'era.
        scheduleRestore()
        watch = container.launchSafely {
            try {
                followRinging(volumePercent, hadDnd)
            } catch (e: RuntimeException) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Suono di riserva non riuscito", e)
            }
            mutex.withLock { restore() }
        }
        raised
    }

    /** Rimedia a un ripristino mancato perché il processo è morto durante lo squillo. */
    suspend fun restoreLeftover() = mutex.withLock { if (watch?.isActive != true && !context.inPhoneCall()) restore() }

    /** Alla sveglia di sicurezza. */
    suspend fun restoreOverdue() = mutex.withLock {
        if (context.inPhoneCall()) {
            scheduleRestore()
        } else {
            watch?.cancelAndJoin()
            restore()
        }
    }

    private fun scheduleRestore() =
        context.scheduleAlarm(CheckReceiver.ACTION_RESTORE_RINGER, System.currentTimeMillis() + MAX_RINGING)

    /** Vero se la chiamata in arrivo ha squillato e poi è stata accettata. */
    suspend fun awaitAnswer(): Boolean = try {
        awaitRinging() && awaitRingEnd() == TelephonyManager.CALL_STATE_OFFHOOK
    } catch (e: SecurityException) {
        false
    }

    private suspend fun raise(percent: Int): Boolean {
        val target = (audio.getStreamMaxVolume(RING) * percent / 100f).roundToInt().coerceAtLeast(1)
        val mode = audio.ringerMode
        if (mode == AudioManager.RINGER_MODE_NORMAL && audio.getStreamVolume(RING) >= target) return true
        // Uscire dal silenzioso spegne il Non disturbare, che da Android 15 non si può riaccendere.
        // Se le sveglie passano basta il suono di riserva; altrimenti la chiamata viene prima di tutto.
        val keepDnd = notifications.dndActive() && notifications.alarmsAllowed()
        if (keepDnd && mode != AudioManager.RINGER_MODE_NORMAL) return true

        val alreadyRaised = runtime.decide { state ->
            if (state.ringToRestore != null) state to true
            else state.copy(
                ringToRestore = SavedRinger(
                    mode, audio.getStreamVolume(RING), notifications.currentInterruptionFilter, target,
                ),
            ) to false
        }
        if (!keepDnd) attempt { audio.ringerMode = AudioManager.RINGER_MODE_NORMAL }
        // In silenzioso il sistema dichiara volume 0: quello vero riappare solo tornando a "normale".
        val hidden = audio.getStreamVolume(RING).takeIf { mode != AudioManager.RINGER_MODE_NORMAL && !alreadyRaised }
        attempt { if (audio.getStreamVolume(RING) < target) audio.setStreamVolume(RING, target, 0) }
        val applied = audio.getStreamVolume(RING)
        runtime.update { state ->
            state.copy(
                ringToRestore = state.ringToRestore?.let { it.copy(volume = hidden ?: it.volume, appliedVolume = applied) },
            )
        }
        return audio.ringerMode == AudioManager.RINGER_MODE_NORMAL && applied > 0
    }

    private suspend fun restore() {
        val saved = runtime.current().ringToRestore ?: return
        context.cancelAlarm(CheckReceiver.ACTION_RESTORE_RINGER)
        val untouched = audio.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            audio.getStreamVolume(RING) == saved.appliedVolume
        if (untouched) {
            // Uscire dal silenzioso può aver spento il Non disturbare. Da Android 15 l'app non può
            // rimetterlo: creerebbe una regola propria, che l'anziano non saprebbe togliere.
            attempt {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM && !dndActive() &&
                    saved.interruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
                ) notifications.setInterruptionFilter(saved.interruptionFilter)
            }
            attempt { audio.setStreamVolume(RING, saved.volume, 0) }
            // Per un'app chiedere "silenzioso" accende il Non disturbare: la vibrazione no.
            val mode = if (saved.mode == AudioManager.RINGER_MODE_SILENT && !dndActive()) {
                AudioManager.RINGER_MODE_VIBRATE
            } else {
                saved.mode
            }
            attempt { if (audio.ringerMode != mode) audio.ringerMode = mode }
        }
        saved.alarmVolume?.let { attempt { audio.setStreamVolume(ALARM, it, 0) } }
        runtime.update { it.copy(ringToRestore = null) }
    }

    private suspend fun followRinging(volumePercent: Int, hadDnd: Boolean) {
        try {
            // Con una telefonata già in corso c'è l'avviso di chiamata: suonare coprirebbe la voce.
            val inCall = callStates.first() == TelephonyManager.CALL_STATE_OFFHOOK || audioInCall()
            if (!awaitRinging()) return
            withTimeoutOrNull(MAX_RINGING) {
                if (!inCall && (hadDnd || dndActive())) {
                    // Il Non disturbare può lasciar passare i preferiti: si suona solo se il telefono tace.
                    delay(SYSTEM_RING_DELAY)
                    if (!systemIsRinging() && !audioInCall()) playUntilRingEnds(volumePercent)
                }
                awaitRingEnd()
            }
        } catch (e: SecurityException) {
            // Senza READ_PHONE_STATE la fine dello squillo non si vede: si ripristina a tempo.
            delay(BLIND_RESTORE)
        }
    }

    private suspend fun playUntilRingEnds(volumePercent: Int) {
        if (callStates.first() != TelephonyManager.CALL_STATE_RINGING) return
        val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val ringtone = RingtoneManager.getRingtone(context, uri) ?: return
        val target = (audio.getStreamMaxVolume(ALARM) * volumePercent / 100f).roundToInt()
        // Salvato prima di alzarlo: lo rimette a posto restore(), anche se il processo muore qui.
        runtime.update { state ->
            val saved = state.ringToRestore ?: SavedRinger(
                audio.ringerMode, audio.getStreamVolume(RING), notifications.currentInterruptionFilter,
                appliedVolume = audio.getStreamVolume(RING),
            )
            state.copy(ringToRestore = saved.copy(alarmVolume = saved.alarmVolume ?: audio.getStreamVolume(ALARM)))
        }
        try {
            attempt { if (audio.getStreamVolume(ALARM) < target) audio.setStreamVolume(ALARM, target, 0) }
            ringtone.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            ringtone.isLooping = true
            ringtone.play()
            withTimeoutOrNull(MAX_PLAY) { awaitRingEnd() }
        } finally {
            ringtone.stop()
        }
    }

    /** Il filtro chiamate interviene prima dello squillo: all'inizio lo stato è ancora quello vecchio. */
    private suspend fun awaitRinging() = withTimeoutOrNull(RING_START_TIMEOUT) {
        callStates.first { it == TelephonyManager.CALL_STATE_RINGING }
    } != null

    private suspend fun awaitRingEnd() = callStates.first { it != TelephonyManager.CALL_STATE_RINGING }

    private fun dndActive() = notifications.dndActive()

    private fun audioInCall() =
        audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION

    private fun systemIsRinging() = audio.activePlaybackConfigurations.any {
        it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
    }

    private fun attempt(change: () -> Unit) {
        try {
            change()
        } catch (e: SecurityException) {
            Log.w(TAG, "Suoneria: modifica non permessa", e)
        }
    }

    private companion object {
        const val RING = AudioManager.STREAM_RING
        const val ALARM = AudioManager.STREAM_ALARM
        const val RING_START_TIMEOUT = 20_000L
        const val SYSTEM_RING_DELAY = 1_500L
        const val MAX_PLAY = 60_000L
        const val MAX_RINGING = 2 * MINUTE
        const val BLIND_RESTORE = 60_000L
    }
}

internal fun NotificationManager.dndActive() =
    currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL

/** Vero se col Non disturbare acceso si sentono comunque le sveglie. */
private fun NotificationManager.alarmsAllowed() = when (currentInterruptionFilter) {
    NotificationManager.INTERRUPTION_FILTER_ALARMS -> true
    NotificationManager.INTERRUPTION_FILTER_PRIORITY -> isNotificationPolicyAccessGranted &&
        (notificationPolicy?.priorityCategories ?: 0) and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0
    else -> false
}

/** Una telefonata che squilla o è in corso (non le videochiamate delle altre app). */
@SuppressLint("MissingPermission") // controllato con hasPermission
internal fun Context.inPhoneCall(): Boolean {
    if (hasPermission(Manifest.permission.READ_PHONE_STATE)) {
        runCatching { return getSystemService(TelecomManager::class.java).isInCall }
    }
    val mode = getSystemService(AudioManager::class.java).mode
    return mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL
}

/** Stati della linea; il primo valore è quello corrente. Da Android 12 serve READ_PHONE_STATE. */
private fun callStates(context: Context): Flow<Int> = callbackFlow {
    val telephony = context.getSystemService(TelephonyManager::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (!context.hasPermission(Manifest.permission.READ_PHONE_STATE)) throw SecurityException("READ_PHONE_STATE")
        val callback = CallStateCallback { trySend(it) }
        telephony.registerTelephonyCallback(context.mainExecutor, callback)
        awaitClose { telephony.unregisterTelephonyCallback(callback) }
    } else {
        @Suppress("DEPRECATION")
        val listener = object : PhoneStateListener(context.mainExecutor) {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) { trySend(state) }
        }
        @Suppress("DEPRECATION")
        telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
        @Suppress("DEPRECATION")
        awaitClose { telephony.listen(listener, PhoneStateListener.LISTEN_NONE) }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private class CallStateCallback(private val onState: (Int) -> Unit) :
    TelephonyCallback(), TelephonyCallback.CallStateListener {
    override fun onCallStateChanged(state: Int) = onState(state)
}
