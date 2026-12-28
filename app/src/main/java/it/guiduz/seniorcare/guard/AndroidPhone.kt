package it.guiduz.seniorcare.guard

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventType
import it.guiduz.seniorcare.core.PhoneActions
import it.guiduz.seniorcare.core.PhoneMonitor
import it.guiduz.seniorcare.core.PhoneNumbers
import it.guiduz.seniorcare.core.PhoneStatus
import it.guiduz.seniorcare.core.SosResult
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.roundToInt

class AndroidPhoneMonitor(private val container: AppContainer) : PhoneMonitor {
    private val context = container.context
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    override val status = MutableStateFlow(read())

    override fun refresh() {
        status.value = read()
    }

    override fun restoreRinger(): Boolean {
        // Se è in corso la chiamata di un familiare, alla fine non va più rimesso il silenzioso.
        container.launchSafely { container.guardian.runtime.update { it.copy(ringToRestore = null) } }
        // Da Android 15 l'app può gestire solo una regola propria, non spegnere quella dell'utente.
        val hadDnd = Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM && notifications.dndActive()
        attempt { if (hadDnd) notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL) }
        attempt { audio.ringerMode = AudioManager.RINGER_MODE_NORMAL }
        val audible = ceil(audio.getStreamMaxVolume(AudioManager.STREAM_RING) * 0.7).toInt()
        attempt {
            if (audio.getStreamVolume(AudioManager.STREAM_RING) < audible) {
                audio.setStreamVolume(AudioManager.STREAM_RING, audible, 0)
            }
        }
        // Il sistema applica il filtro con un attimo di ritardo.
        var waits = 0
        while (hadDnd && notifications.dndActive() && waits++ < 5) SystemClock.sleep(40)
        refresh()
        return status.value.ringerAudible
    }

    private fun attempt(change: () -> Unit) {
        try {
            change()
        } catch (e: SecurityException) {
            Log.w(TAG, "Suoneria: manca l'accesso a Non disturbare", e)
        }
    }

    private fun read(): PhoneStatus {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val dnd = notifications.dndActive()
        return PhoneStatus(
            batteryPercent = if (level >= 0 && scale > 0) (level * 100f / scale).roundToInt() else 100,
            charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            ringerAudible = !dnd && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
                audio.getStreamVolume(AudioManager.STREAM_RING) > 0,
            doNotDisturb = dnd,
            airplaneMode = airplaneMode(context),
            online = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        )
    }
}

private fun airplaneMode(context: Context) =
    Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0

class AndroidPhoneActions(private val container: AppContainer) : PhoneActions {
    private val context = container.context
    private val guardian get() = container.guardian

    override suspend fun triggerSos(): SosResult {
        val settings = try {
            container.settings.current()
        } catch (e: IOException) { // memoria illeggibile: resta la strada senza contatti, cioè il 112
            AppSettings()
        }
        pauseBlocking()
        container.launchSafely { guardian.onInteraction() }
        val contact = settings.primaryContact
        if (contact == null) {
            val opened = dial(EMERGENCY)
            guardian.log(EventType.SOS, R.string.log_sos_no_contact)
            return if (opened) SosResult.DIALER_112 else SosResult.FAILED
        }

        // Gli SMS viaggiano per conto loro: né la chiamata né la posizione devono poterli fermare.
        GuardianService.beginLocating(context)
        container.launchSafely {
            val texts = SmsTexts(context, settings)
            guardian.sms.sendSos(settings.caregivers, texts.sos())
            try {
                val location = findLocation(context)
                if (location == null) guardian.log(EventType.SOS, R.string.log_sos_no_location)
                else guardian.sms.sendSos(
                    settings.caregivers,
                    texts.location(
                        location.latitude, location.longitude, location.accuracy.roundToInt(), location.ageMinutes,
                    ),
                )
            } finally {
                GuardianService.endLocating(context)
            }
        }
        if (airplaneMode(context)) {
            guardian.log(EventType.SOS, R.string.log_sos_airplane)
            return SosResult.FAILED
        }
        val result = when {
            placeCall(contact.phone, speaker = true) -> SosResult.CALLING
            dial(contact.phone) -> SosResult.DIALER_CONTACT
            else -> SosResult.FAILED
        }
        guardian.log(
            EventType.SOS,
            when (result) {
                SosResult.CALLING -> R.string.log_sos
                SosResult.DIALER_CONTACT -> R.string.log_sos_dialer
                else -> R.string.log_sos_call_failed
            },
            contact.name,
        )
        return result
    }

    override fun call(number: String, speaker: Boolean): Boolean {
        if (isEmergency(number)) pauseBlocking()
        return placeCall(number, speaker) || dial(number)
    }

    /** I soccorsi richiamano da numeri che il telefono non conosce. */
    private fun pauseBlocking() = container.launchSafely {
        guardian.runtime.update { it.copy(blockingPausedUntil = System.currentTimeMillis() + HOUR) }
    }

    /** Con due SIM e nessuna predefinita il sistema si fermerebbe a chiedere quale usare. */
    @SuppressLint("MissingPermission") // controllato con hasPermission
    private fun simToUse(telecom: TelecomManager): PhoneAccountHandle? {
        if (!context.hasPermission(Manifest.permission.READ_PHONE_STATE)) return null
        return runCatching {
            if (telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL) != null) null
            else telecom.callCapablePhoneAccounts.firstOrNull()
        }.getOrNull()
    }

    @SuppressLint("MissingPermission") // controllato con hasPermission
    private fun placeCall(number: String, speaker: Boolean): Boolean {
        if (isEmergency(number) || !context.hasPermission(Manifest.permission.CALL_PHONE)) return false
        return try {
            val telecom = context.getSystemService(TelecomManager::class.java)
            val extras = Bundle().apply {
                putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, speaker)
                simToUse(telecom)?.let { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
            }
            telecom.placeCall(telUri(number), extras)
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Chiamata diretta non riuscita", e)
            false
        }
    }

    override suspend fun confirmWellbeing() {
        if (guardian.onInteraction()) guardian.log(EventType.INACTIVITY, R.string.log_wellbeing)
    }

    private fun dial(number: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_DIAL, telUri(number)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "Tastierino non disponibile", e)
        false
    }

    private fun telUri(number: String) = Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null)

    private fun isEmergency(number: String) = PhoneNumbers.normalize(number) in ITALIAN_EMERGENCY ||
        runCatching { context.getSystemService(TelephonyManager::class.java).isEmergencyNumber(number) }
            .getOrDefault(false)

    private companion object {
        const val EMERGENCY = "112"
        val ITALIAN_EMERGENCY = setOf("112", "113", "114", "115", "117", "118", "1530")
    }
}
