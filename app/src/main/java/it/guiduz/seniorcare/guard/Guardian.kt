package it.guiduz.seniorcare.guard

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventType
import it.guiduz.seniorcare.core.PhoneStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.ZoneId
import kotlin.math.abs

internal const val TAG = "SeniorCare"
private const val SERVICE_BLOCKED = "service"
private const val ALERTS_HIDDEN = "alerts"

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
    val runtime = RuntimeStore(container.store("runtime", RuntimeState.serializer(), RuntimeState()))
    val sms = SmsSender(container, runtime, now)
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

    private var busySince: Long? = null

    /** Confronta il telefono con le regole, avvisa se serve e fissa il prossimo controllo. */
    suspend fun check() = mutex.withLock {
        var next: Long? = now() + 15 * MINUTE
        try {
            val settings = container.settings.current()
            next = if (settings.setupCompleted) check(settings) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Controllo non riuscito", e)
        } finally {
            // Qualunque cosa accada, la catena dei controlli non si deve spezzare.
            if (next != null) context.scheduleAlarm(CheckReceiver.ACTION_CHECK, next)
            else context.cancelAlarm(CheckReceiver.ACTION_CHECK)
        }
    }

    /** Restituisce l'ora del prossimo controllo. */
    private suspend fun check(settings: AppSettings): Long {
        ringer.restoreLeftover()
        sms.flush()
        container.phoneMonitor.refresh()
        val status = container.phoneMonitor.status.value
        val time = now()
        val day = DayWindow(settings, ZoneId.systemDefault())
        val clockJumped = clockJumped(time)
        val canShow = !lineBusy(time)

        val outcome = runtime.decide { old ->
            // Mentre si aspetta la risposta a "Tutto bene?" nessun promemoria deve coprirla.
            val reminders = canShow && time in day && old.inactivity.checkInAt == null
            val battery = BatteryPolicy.evaluate(
                old.battery, status.batteryPercent, status.charging, time, time in day, settings, canShow,
            )
            val (ringerState, ringerAction) =
                if (old.ringToRestore != null) old.ringer to RingerAction.NONE
                else RingerPolicy.evaluate(old.ringer, status.ringerAudible, time, reminders, settings)
            val (airplaneState, airplaneAction) =
                AirplanePolicy.evaluate(old.airplane, status.airplaneMode, time, reminders, settings)
            // All'accensione questo controllo può precedere il servizio: vale la stessa cautela.
            val idle = if (observing) old.inactivity
            else InactivityPolicy.resume(old.inactivity, old.lastObservedAt, time, day)
            val (inactivityState, inactivityAction) = when {
                clockJumped -> InactivityPolicy.restart(idle, time) to InactivityAction.NONE
                observing || idle.checkInAt != null ->
                    InactivityPolicy.evaluate(idle, time, day, settings, canShow)
                else -> idle to InactivityAction.NONE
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

        // Dal meno al più urgente: resta davanti l'ultimo.
        applyRinger(outcome.ringer, settings)
        when (outcome.airplane) {
            AirplaneAction.REMIND -> show(AlertKind.AIRPLANE_MODE, EventType.CONNECTIVITY, R.string.log_airplane)
            AirplaneAction.CLEAR -> presenter.cancel(AlertKind.AIRPLANE_MODE)
            AirplaneAction.NONE -> Unit
        }
        applyBattery(outcome.battery, status.batteryPercent, settings)
        when (outcome.inactivity) {
            InactivityAction.SHOW_CHECK_IN ->
                if (!show(AlertKind.CHECK_IN, EventType.INACTIVITY, R.string.log_check_in)) {
                    // Nessuno ha visto la domanda: il silenzio non può valere come mancata risposta.
                    runtime.update { it.copy(inactivity = it.inactivity.unasked()) }
                }
            InactivityAction.SEND_SMS -> {
                val hours = (time - outcome.state.inactivity.lastInteraction) / HOUR
                sms.sendAlert(SmsKind.INACTIVITY, SmsTexts(context, settings).inactivity(hours))
            }
            InactivityAction.NONE -> Unit
        }
        return nextCheck(time, day, outcome.state, settings, status, busy = !canShow)
    }

    /**
     * Durante una telefonata un avviso coprirebbe i tasti per rispondere o riagganciare. Il tetto di
     * un'ora serve perché qualche app lascia l'audio in modalità "chiamata" anche dopo aver finito.
     */
    private fun lineBusy(time: Long): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        val busy = audio.mode != AudioManager.MODE_NORMAL || context.inPhoneCall()
        busySince = if (busy) busySince ?: time else null
        return busySince.let { it != null && time - it < HOUR }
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

    private suspend fun applyBattery(decision: BatteryDecision, percent: Int, settings: AppSettings) {
        // L'SMS prima di tutto: a questo punto il telefono può spegnersi in qualunque momento.
        if (decision.sendSms) sms.sendAlert(SmsKind.BATTERY, SmsTexts(context, settings).battery(percent))
        if (decision.clear) presenter.cancel(AlertKind.BATTERY_LOW, AlertKind.BATTERY_CRITICAL)
        decision.show?.let {
            if (it == AlertKind.BATTERY_CRITICAL) presenter.cancel(AlertKind.BATTERY_LOW)
            show(it, EventType.BATTERY, R.string.log_battery, percent)
        }
    }

    /** Il servizio ha appena iniziato a osservare il telefono. */
    suspend fun onServiceStarted() {
        clearProblem(SERVICE_BLOCKED)
        val settings = try {
            container.settings.current()
        } catch (e: IOException) {
            AppSettings()
        }
        val day = DayWindow(settings, ZoneId.systemDefault())
        val time = now()
        runtime.update {
            it.copy(
                inactivity = InactivityPolicy.resume(it.inactivity, it.lastObservedAt, time, day),
                lastObservedAt = time,
            )
        }
        observing = true
    }

    /** Senza servizio restano solo i controlli periodici: il familiare deve trovarlo scritto. */
    fun onServiceBlocked(cause: Exception) {
        Log.w(TAG, "Servizio non avviabile", cause)
        container.launchSafely { reportOnce(SERVICE_BLOCKED, R.string.log_service_blocked) }
    }

    private suspend fun reportOnce(problem: String, text: Int) {
        val isNew = runtime.decide { it.copy(reported = it.reported + problem) to (problem !in it.reported) }
        if (isNew) log(EventType.ERROR, text)
    }

    private suspend fun clearProblem(problem: String) = runtime.update { it.copy(reported = it.reported - problem) }

    suspend fun onUnlocked() {
        val secure = context.getSystemService(KeyguardManager::class.java).isKeyguardSecure
        val ringing = context.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_RINGTONE
        // Senza PIN basta che lo schermo si accenda, anche per un avviso o una chiamata, e sembra uno sblocco.
        if (secure || !presenter.justWokeScreen() && !ringing) onInteraction()
    }

    /** L'anziano ha usato il telefono. Vero se era in attesa di risposta a "Tutto bene?". */
    suspend fun onInteraction(): Boolean {
        val wasAsked = runtime.decide {
            it.copy(inactivity = InactivityState(now())) to (it.inactivity.checkInAt != null)
        }
        if (wasAsked) presenter.cancel(AlertKind.CHECK_IN)
        return wasAsked
    }

    private suspend fun show(kind: AlertKind, type: EventType, text: Int, vararg args: Any): Boolean {
        val shown = presenter.show(kind)
        if (shown) {
            clearProblem(ALERTS_HIDDEN)
            log(type, text, *args)
        } else {
            reportOnce(ALERTS_HIDDEN, R.string.log_alert_hidden)
        }
        return shown
    }

    suspend fun log(type: EventType, text: Int, vararg args: Any) =
        container.eventLog.add(type, context.getString(text, *args))

    /** L'orologio può partire sbagliato e correggersi con la rete: non sono ore di inattività. */
    private fun clockJumped(time: Long): Boolean {
        val offset = time - SystemClock.elapsedRealtime()
        return (abs(offset - clockOffset) > 10 * MINUTE).also { clockOffset = offset }
    }
}

internal fun nextCheck(
    now: Long, day: DayWindow, state: RuntimeState, settings: AppSettings, status: PhoneStatus, busy: Boolean,
): Long {
    val regular = when {
        now in day -> now + 15 * MINUTE
        // La batteria può scaricarsi del tutto prima del mattino.
        !status.charging && status.batteryPercent < 30 -> minOf(now + 45 * MINUTE, day.nextStart(now))
        else -> day.nextStart(now)
    }
    val answer = state.inactivity.takeIf { it.checkInAt != null && !it.smsSent }
        ?.let { it.lastAskedAt + InactivityPolicy.ASK_EVERY }
    val airplane = state.airplane.since
        ?.takeIf { now in day && !state.airplane.alerted && settings.connectivityReminderEnabled }
        ?.plus(AirplanePolicy.DELAY)
    val afterCall = if (busy) now + MINUTE else null
    return listOfNotNull(regular, answer, airplane, afterCall).min().coerceAtLeast(now + MINUTE)
}
