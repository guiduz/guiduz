package it.guiduz.seniorcare.guard

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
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
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runAsync(context) {
            GuardianService.startIfReady(it)
            it.guardian.check()
        }
    }
}

/** Tutte le sveglie dell'app (le uniche che funzionano mentre il telefono dorme) e gli esiti degli SMS. */
class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sent = resultCode == Activity.RESULT_OK
        runAsync(context) {
            when (intent.action) {
                ACTION_SMS_OUTCOME -> it.guardian.sms.onOutcome(
                    intent.getLongExtra(EXTRA_ID, 0), intent.getIntExtra(EXTRA_ATTEMPT, 0), sent,
                )
                ACTION_SMS_RETRY -> it.guardian.sms.flush()
                ACTION_RESTORE_RINGER -> it.guardian.ringer.restoreOverdue()
                else -> {
                    GuardianService.startIfReady(it)
                    it.guardian.check()
                }
            }
        }
    }

    internal companion object {
        const val ACTION_CHECK = "it.guiduz.seniorcare.CHECK"
        const val ACTION_SMS_OUTCOME = "it.guiduz.seniorcare.SMS_OUTCOME"
        const val ACTION_SMS_RETRY = "it.guiduz.seniorcare.SMS_RETRY"
        const val ACTION_RESTORE_RINGER = "it.guiduz.seniorcare.RESTORE_RINGER"
        private const val EXTRA_ID = "id"
        private const val EXTRA_ATTEMPT = "attempt"

        fun smsOutcome(context: Context, id: Long, attempt: Int, part: Int): Intent =
            Intent(context, CheckReceiver::class.java)
                .setAction(ACTION_SMS_OUTCOME)
                // Gli extra non distinguono due PendingIntent, l'indirizzo sì.
                .setData("seniorcare:sms/$id/$attempt/$part".toUri())
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_ATTEMPT, attempt)
    }
}

/** Sostituisce la sveglia precedente con la stessa [action]. */
internal fun Context.scheduleAlarm(action: String, at: Long) = getSystemService(AlarmManager::class.java)
    .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(action))

internal fun Context.cancelAlarm(action: String) =
    getSystemService(AlarmManager::class.java).cancel(alarmIntent(action))

private fun Context.alarmIntent(action: String) = PendingIntent.getBroadcast(
    this, 0, Intent(this, CheckReceiver::class.java).setAction(action),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)
