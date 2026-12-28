package it.guiduz.seniorcare.guard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

internal const val TAG = "SeniorCare"

internal fun Context.hasPermission(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

/** Un errore in un lavoro di sottofondo non deve chiudere l'app: è lei a dover vegliare. */
internal fun AppContainer.launchSafely(block: suspend CoroutineScope.() -> Unit) = scope.launch {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Operazione non riuscita", e)
    }
}

/** Mette insieme stato del telefono, regole e avvisi. Una sola istanza per processo. */
internal class Guardian(
    private val container: AppContainer,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val context = container.context
    val runtime = container.store("runtime", RuntimeState.serializer(), RuntimeState())
    val sms = SmsSender(container, runtime)
    val ringer = LoudRinger(container, runtime)
    private val presenter = AlertPresenter(context)
    private val mutex = Mutex()

    /** Vero mentre il servizio riceve gli sblocchi: senza, l'assenza di sblocchi non prova nulla. */
    @Volatile var observing = false

    private var clockOffset = now() - SystemClock.elapsedRealtime()

    private class Outcome(
        val battery: BatteryDecision,
        val ringer: RingerAction,
        val airplane: AirplaneAction,
        val inactivity: InactivityAction,
        val state: RuntimeState,
    )

    /** Confronta il telefono con le regole, avvisa se serve e fissa il prossimo controllo. */
    suspend fun check() = mutex.withLock {
        val settings = container.settings.current()
        if (!settings.setupCompleted) return@withLock cancelAlarm()
        ringer.restoreLeftover()
        container.phoneMonitor.refresh()
        val status = container.phoneMonitor.status.value
        val time = now()
        val day = DayWindow(settings, ZoneId.systemDefault())
        val clockJumped = clockJumped(time)

        val outcome = runtime.decide { old ->
            // Mentre si aspetta la risposta a "Tutto bene?" nessun promemoria deve coprirla.
            val reminders = time in day && old.inactivity.checkInAt == null
            val battery = BatteryPolicy.evaluate(
                old.battery, status.batteryPercent, status.charging, time, time in day, settings,
            )
            val (ringerState, ringerAction) =
                if (old.ringToRestore != null) old.ringer to RingerAction.NONE
                else RingerPolicy.evaluate(old.ringer, status.ringerAudible, time, reminders, settings)
            val (airplaneState, airplaneAction) =
                AirplanePolicy.evaluate(old.airplane, status.airplaneMode, time, reminders, settings)
            val (inactivityState, inactivityAction) = when {
                clockJumped -> InactivityState(time) to InactivityAction.NONE
                observing || old.inactivity.checkInAt != null ->
                    InactivityPolicy.evaluate(old.inactivity, time, day, settings)
                else -> old.inactivity to InactivityAction.NONE
            }
            val new = old.copy(
                battery = battery.state,
                ringer = ringerState,
                airplane = airplaneState,
                inactivity = inactivityState,
                lastObservedAt = if (observing) time else old.lastObservedAt,
            )
            new to Outcome(battery, ringerAction, airplaneAction, inactivityAction, new)
        }
        scheduleNext(time, day, outcome.state, settings)

        // Dal meno al più urgente: resta davanti l'ultimo.
        applyRinger(outcome.ringer, settings)
        when (outcome.airplane) {
            AirplaneAction.REMIND -> show(AlertKind.AIRPLANE_MODE, EventType.CONNECTIVITY, R.string.log_airplane)
            AirplaneAction.CLEAR -> presenter.cancel(AlertKind.AIRPLANE_MODE)
            AirplaneAction.NONE -> Unit
        }
        applyBattery(outcome.battery, status.batteryPercent, settings, time)
        when (outcome.inactivity) {
            InactivityAction.SHOW_CHECK_IN -> show(AlertKind.CHECK_IN, EventType.INACTIVITY, R.string.log_check_in)
            InactivityAction.SEND_SMS -> {
                val hours = (time - outcome.state.inactivity.lastInteraction) / HOUR
                sms.sendAlert(today(time), SmsTexts(context, settings).inactivity(hours))
            }
            InactivityAction.NONE -> Unit
        }
    }

    private suspend fun applyRinger(action: RingerAction, settings: AppSettings) {
        when (action) {
            RingerAction.RESTORE ->
                if (container.phoneMonitor.restoreRinger()) {
                    presenter.cancel(AlertKind.RINGER_OFF)
                    log(EventType.RINGER, R.string.log_ringer_restored)
                } else if (settings.ringerReminderEnabled) {
                    show(AlertKind.RINGER_OFF, EventType.RINGER, R.string.log_ringer_reminder)
                }
            RingerAction.REMIND -> show(AlertKind.RINGER_OFF, EventType.RINGER, R.string.log_ringer_reminder)
            RingerAction.CLEAR -> presenter.cancel(AlertKind.RINGER_OFF)
            RingerAction.NONE -> Unit
        }
    }

    private suspend fun applyBattery(decision: BatteryDecision, percent: Int, settings: AppSettings, time: Long) {
        // L'SMS prima di tutto: a questo punto il telefono può spegnersi in qualunque momento.
        if (decision.sendSms) sms.sendAlert(today(time), SmsTexts(context, settings).battery(percent))
        if (decision.clear) presenter.cancel(AlertKind.BATTERY_LOW, AlertKind.BATTERY_CRITICAL)
        decision.show?.let {
            if (it == AlertKind.BATTERY_CRITICAL) presenter.cancel(AlertKind.BATTERY_LOW)
            show(it, EventType.BATTERY, R.string.log_battery, percent)
        }
    }

    /** Il servizio ha appena iniziato a osservare il telefono. */
    suspend fun onServiceStarted() {
        val day = DayWindow(container.settings.current(), ZoneId.systemDefault())
        val time = now()
        runtime.update {
            it.copy(
                inactivity = InactivityPolicy.resume(it.inactivity, it.lastObservedAt, time, day),
                lastObservedAt = time,
            )
        }
        observing = true
    }

    suspend fun onUnlocked() {
        if (!presenter.justWokeScreen()) onInteraction()
    }

    /** L'anziano ha usato il telefono. Vero se era in attesa di risposta a "Tutto bene?". */
    suspend fun onInteraction(): Boolean {
        val wasAsked = runtime.decide {
            it.copy(inactivity = InactivityState(now())) to (it.inactivity.checkInAt != null)
        }
        if (wasAsked) presenter.cancel(AlertKind.CHECK_IN)
        return wasAsked
    }

    private suspend fun show(kind: AlertKind, type: EventType, text: Int, vararg args: Any) {
        if (presenter.show(kind)) log(type, text, *args) else log(EventType.ERROR, R.string.log_alert_hidden)
    }

    suspend fun log(type: EventType, text: Int, vararg args: Any) =
        container.eventLog.add(type, context.getString(text, *args))

    /** L'orologio può partire sbagliato e correggersi con la rete: non sono ore di inattività. */
    private fun clockJumped(time: Long): Boolean {
        val offset = time - SystemClock.elapsedRealtime()
        return (abs(offset - clockOffset) > 10 * MINUTE).also { clockOffset = offset }
    }

    private fun today(time: Long) =
        Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    private fun scheduleNext(time: Long, day: DayWindow, state: RuntimeState, settings: AppSettings) {
        val at = nextCheck(time, day, state, settings)
        // Un timer nel processo si ferma quando il telefono dorme.
        context.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, checkIntent())
    }

    fun cancelAlarm() = context.getSystemService(AlarmManager::class.java).cancel(checkIntent())

    private fun checkIntent() = PendingIntent.getBroadcast(
        context, 0, Intent(context, CheckReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

internal fun nextCheck(now: Long, day: DayWindow, state: RuntimeState, settings: AppSettings): Long {
    val regular = if (now in day) now + 15 * MINUTE else day.nextStart(now)
    val answer = state.inactivity.checkInAt?.takeIf { !state.inactivity.smsSent }
        ?.plus(InactivityPolicy.ANSWER_TIME)
    val airplane = state.airplane.since
        ?.takeIf { now in day && !state.airplane.alerted && settings.connectivityReminderEnabled }
        ?.plus(AirplanePolicy.DELAY)
    return listOfNotNull(regular, answer, airplane).min().coerceAtLeast(now + MINUTE)
}
