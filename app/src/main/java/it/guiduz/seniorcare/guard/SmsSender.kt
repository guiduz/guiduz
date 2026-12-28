package it.guiduz.seniorcare.guard

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.EventType
import it.guiduz.seniorcare.core.JsonStore
import it.guiduz.seniorcare.core.TrustedContact
import java.util.concurrent.atomic.AtomicInteger

internal class SmsSender(private val container: AppContainer, private val runtime: JsonStore<RuntimeState>) {
    private val context = container.context
    private val requestCodes = AtomicInteger(System.currentTimeMillis().toInt())

    /** Avviso automatico ai familiari, soggetto alla scelta nelle impostazioni e al tetto giornaliero. */
    suspend fun sendAlert(today: Long, text: String) {
        val settings = container.settings.current()
        if (!settings.smsAlertsEnabled || settings.caregivers.isEmpty() || !canSend()) return
        val allowed = runtime.decide {
            val count = if (it.smsDay == today) it.smsCount else 0
            if (count < MAX_ALERTS_PER_DAY) it.copy(smsDay = today, smsCount = count + 1) to true else it to false
        }
        if (allowed) sendToAll(settings.caregivers, text)
        else container.eventLog.add(EventType.SMS, context.getString(R.string.log_sms_limit))
    }

    /** Per l'SOS: nessun limite e nessuna impostazione che possa fermarlo. */
    suspend fun sendSos(text: String) {
        if (!canSend()) return
        val settings = container.settings.current()
        sendToAll(settings.caregivers.ifEmpty { listOfNotNull(settings.primaryContact) }, text)
    }

    private suspend fun canSend(): Boolean {
        val granted = context.hasPermission(Manifest.permission.SEND_SMS)
        if (!granted) container.eventLog.add(EventType.ERROR, context.getString(R.string.log_sms_no_permission))
        return granted
    }

    private suspend fun sendToAll(recipients: List<TrustedContact>, text: String) = recipients.forEach { contact ->
        try {
            val sms = smsManager()
            val parts = sms.divideMessage(text)
            // Lo stesso esito per tutte le parti: ONE_SHOT lo fa registrare una volta sola.
            val outcome = PendingIntent.getBroadcast(
                context, requestCodes.incrementAndGet(),
                Intent(context, CheckReceiver::class.java)
                    .setAction(CheckReceiver.ACTION_SMS_OUTCOME)
                    .putExtra(CheckReceiver.EXTRA_NAME, contact.name),
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
            )
            sms.sendMultipartTextMessage(contact.phone, null, parts, ArrayList(parts.map { outcome }), null)
        } catch (e: RuntimeException) { // numero non valido, SIM assente, permesso revocato
            Log.w(TAG, "SMS non inviato", e)
            logOutcome(contact.name, sent = false)
        }
    }

    suspend fun logOutcome(name: String, sent: Boolean) = container.eventLog.add(
        if (sent) EventType.SMS else EventType.ERROR,
        context.getString(if (sent) R.string.log_sms_sent else R.string.log_sms_failed, name),
    )

    @SuppressLint("MissingPermission") // la lista delle SIM si legge solo con READ_PHONE_STATE concesso
    private fun smsManager(): SmsManager {
        var subscription = SubscriptionManager.getDefaultSmsSubscriptionId()
        // Con due SIM e "chiedi ogni volta" non c'è una SIM predefinita e l'invio fallirebbe.
        if (!SubscriptionManager.isValidSubscriptionId(subscription) &&
            context.hasPermission(Manifest.permission.READ_PHONE_STATE)
        ) {
            subscription = context.getSystemService(SubscriptionManager::class.java)
                ?.activeSubscriptionInfoList?.firstOrNull()?.subscriptionId ?: subscription
        }
        @Suppress("DEPRECATION") // le alternative esistono solo da Android 12
        return if (SubscriptionManager.isValidSubscriptionId(subscription)) {
            SmsManager.getSmsManagerForSubscriptionId(subscription)
        } else {
            SmsManager.getDefault()
        }
    }

    private companion object { const val MAX_ALERTS_PER_DAY = 6 }
}
