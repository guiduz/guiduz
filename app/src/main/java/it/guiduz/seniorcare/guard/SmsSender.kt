package it.guiduz.seniorcare.guard

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.EventType
import it.guiduz.seniorcare.core.TrustedContact
import java.time.Instant
import java.time.ZoneId

/** Invia ai soli familiari e riprova finché la rete non accetta il messaggio (vedi [SmsQueue]). */
internal class SmsSender(
    private val container: AppContainer,
    private val runtime: RuntimeStore,
    private val now: () -> Long,
) {
    private val context = container.context

    /** Avvisi automatici. Il tetto giornaliero vale solo per la batteria, l'unico che può ripetersi molto. */
    suspend fun sendAlert(kind: SmsKind, text: String) {
        val settings = container.settings.current()
        if (!settings.smsAlertsEnabled || settings.caregivers.isEmpty()) return
        if (kind == SmsKind.BATTERY) {
            val state = runtime.current()
            if (state.smsDay == today() && state.smsCount >= MAX_BATTERY_PER_DAY) {
                container.eventLog.add(EventType.SMS, context.getString(R.string.log_sms_limit))
                return
            }
        }
        send(kind, settings.caregivers, text)
    }

    /** Nessuna impostazione può fermare l'SOS. */
    suspend fun sendSos(caregivers: List<TrustedContact>, text: String) = send(SmsKind.SOS, caregivers, text)

    /** Falso se manca il permesso. */
    suspend fun sendTest(caregivers: List<TrustedContact>, text: String) = send(SmsKind.TEST, caregivers, toGsm7(text))

    private suspend fun send(kind: SmsKind, recipients: List<TrustedContact>, text: String): Boolean {
        if (!context.hasPermission(Manifest.permission.SEND_SMS)) {
            container.eventLog.add(EventType.ERROR, context.getString(R.string.log_sms_no_permission))
            return false
        }
        runtime.update { state ->
            val first = state.nextSmsId
            state.copy(
                smsQueue = state.smsQueue + recipients.mapIndexed { i, to ->
                    PendingSms(first + i, first, kind, to.name, to.phone, text, createdAt = now())
                },
                nextSmsId = first + recipients.size,
            )
        }
        flush()
        return true
    }

    /** Invia ciò che è in scadenza e fissa la sveglia per il resto. */
    suspend fun flush(networkBack: Boolean = false) {
        if (runtime.current().smsQueue.isEmpty()) return
        val claim = runtime.decide {
            val claim = SmsQueue.claim(it.smsQueue, now(), networkBack)
            it.copy(smsQueue = claim.queue) to claim
        }
        claim.due.forEach { transmit(it) }
        claim.expired.forEach { log(it, EventType.ERROR, R.string.log_sms_failed) }
        scheduleRetry()
    }

    private suspend fun transmit(sms: PendingSms) {
        try {
            val manager = smsManager()
            val parts = manager.divideMessage(sms.text)
            runtime.update { it.copy(smsQueue = SmsQueue.started(it.smsQueue, sms.id, parts.size)) }
            val outcomes = parts.indices.map { part ->
                PendingIntent.getBroadcast(
                    context, 0, CheckReceiver.smsOutcome(context, sms.id, sms.attempt, part),
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            manager.sendMultipartTextMessage(sms.phone, null, parts, ArrayList(outcomes), null)
        } catch (e: RuntimeException) { // numero non valido, SIM assente, permesso revocato
            Log.w(TAG, "SMS non inviato", e)
            runtime.update { it.copy(smsQueue = SmsQueue.started(it.smsQueue, sms.id, 1)) }
            settle(sms.id, sms.attempt, sent = false)
        }
    }

    suspend fun onOutcome(id: Long, attempt: Int, sent: Boolean) {
        settle(id, attempt, sent)
        scheduleRetry()
    }

    private suspend fun settle(id: Long, attempt: Int, sent: Boolean) {
        val (sms, result) = runtime.decide { state ->
            val sms = state.smsQueue.firstOrNull { it.id == id }
            val (queue, result) = SmsQueue.outcome(state.smsQueue, id, attempt, sent, now())
            val counts = result == SmsQueue.Result.SENT && sms?.kind == SmsKind.BATTERY && sms.batch != state.lastCountedBatch
            val updated = if (!counts) state else state.copy(
                smsDay = today(),
                smsCount = if (state.smsDay == today()) state.smsCount + 1 else 1,
                lastCountedBatch = sms!!.batch,
            )
            updated.copy(smsQueue = queue) to (sms to result)
        }
        if (sms == null) return
        when (result) {
            SmsQueue.Result.SENT -> log(sms, EventType.SMS, R.string.log_sms_sent)
            SmsQueue.Result.FAILED -> log(sms, EventType.ERROR, R.string.log_sms_failed)
            SmsQueue.Result.RETRY -> if (attempt == 1) log(sms, EventType.ERROR, R.string.log_sms_retry)
            SmsQueue.Result.PENDING -> Unit
        }
    }

    private suspend fun scheduleRetry() {
        val next = runtime.current().smsQueue.minOfOrNull { it.nextAt } ?: return
        context.scheduleAlarm(CheckReceiver.ACTION_SMS_RETRY, next.coerceAtLeast(now() + 5_000))
    }

    private suspend fun log(sms: PendingSms, type: EventType, text: Int) =
        container.eventLog.add(type, context.getString(text, sms.name))

    private fun today() = Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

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

    private companion object { const val MAX_BATTERY_PER_DAY = 6 }
}
