package it.guiduz.seniorcare.home

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.SosResult
import it.guiduz.seniorcare.ui.SeniorTheme
import kotlinx.coroutines.launch

/** Avviso a schermo intero, anche sopra il blocco schermo (vedi manifest). */
class AlertActivity : ComponentActivity() {
    private var queue by mutableStateOf(emptyList<QueuedAlert>())

    /** Cambia a ogni avviso da far suonare; zero significa silenzio. */
    private var soundRequest by mutableIntStateOf(0)
    private var soundCount = 0
    private var soundAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = savedInstanceState?.getStringArrayList(STATE_QUEUE)
        if (saved == null) enqueue(intent) else queue = saved.map(::decode)
        // Coda vuota ma SOS in corso: è partito da "Tutto bene?" e il suo esito va mostrato.
        if (queue.isEmpty() && SosSession.shared.phase.value == SosPhase.Idle) { finish(); return }
        container.phoneMonitor.refresh()
        setContent { SeniorTheme { Content() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        enqueue(intent)
    }

    override fun onResume() {
        super.onResume()
        SosSession.shared.dismissStale()
        container.phoneMonitor.refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_QUEUE, ArrayList(queue.map(::encode)))
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        soundRequest = 0
    }

    private fun enqueue(intent: Intent) {
        val kind = AlertKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: return
        val alert = QueuedAlert(kind, intent.getBooleanExtra(EXTRA_PREVIEW, false))
        // Un esito SOS dimenticato aperto coprirebbe l'avviso e lo terrebbe muto.
        SosSession.shared.dismissStale()
        // Activity e notifica portano lo stesso avviso: il secondo arrivo non fa ripartire il suono.
        val repeated = alert in queue && SystemClock.elapsedRealtime() - soundAt < SAME_ALERT_MS
        queue = AlertQueue.add(queue, alert)
        if (!repeated) requestSound()
    }

    private fun requestSound() {
        soundRequest = ++soundCount
        soundAt = SystemClock.elapsedRealtime()
    }

    private fun close(alert: QueuedAlert) {
        queue = queue - alert
        if (queue.isEmpty()) soundRequest = 0 else requestSound()
    }

    @Composable
    private fun Content() {
        val monitor = container.phoneMonitor
        val status by monitor.status.collectAsStateWithLifecycle()
        val sos by SosSession.shared.phase.collectAsStateWithLifecycle()
        val settings by container.settings.flow.collectAsStateWithLifecycle(null as AppSettings?)
        val alert = queue.firstOrNull()

        LaunchedEffect(status, settings, queue) {
            settings?.let { queue = AlertQueue.unresolved(queue, status, it) }
        }
        LaunchedEffect(Unit) {
            // Solo al ritorno in vista: sparire mentre l'anziano sta per rispondere lo confonderebbe.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (container.guardian.runtime.current().inactivity.checkInAt == null) {
                    queue = queue - QueuedAlert(AlertKind.CHECK_IN)
                }
            }
        }
        LaunchedEffect(alert, sos) {
            // Il valore diretto: quello osservato arriva un attimo dopo che l'SOS è partito.
            if (alert == null && SosSession.shared.phase.value == SosPhase.Idle) finish()
            // Il tastierino non si vede sopra il blocco schermo.
            val result = (sos as? SosPhase.Done)?.result
            if (result == SosResult.DIALER_112 || result == SosResult.DIALER_CONTACT) unlock()
        }
        LaunchedEffect(alert, soundRequest, settings == null, sos == SosPhase.Idle) {
            val current = settings
            if (alert != null && soundRequest != 0 && current != null && sos == SosPhase.Idle) {
                playAlert(this@AlertActivity, if (current.speakAlerts) spokenText(alert) else null)
            }
        }

        val onRed = sos != SosPhase.Idle || alert?.kind == AlertKind.BATTERY_CRITICAL
        LaunchedEffect(onRed) {
            val bars = if (onRed) SystemBarStyle.dark(Color.TRANSPARENT)
            else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            enableEdgeToEdge(bars, bars)
        }

        if (sos != SosPhase.Idle) {
            ActiveSosScreen(sos, settings?.primaryContact?.name)
        } else if (alert != null) {
            // "Tutto bene?" vuole una risposta: Indietro non vale né come sì né come no.
            BackHandler { if (alert.preview || alert.kind != AlertKind.CHECK_IN) close(alert) }
            AlertScreen(
                alert.kind,
                preview = alert.preview,
                onMain = { if (alert.preview) close(alert) else onMain(alert) },
                onHelp = {
                    if (!alert.preview) startSos(this)
                    close(alert)
                },
                onDismiss = { close(alert) },
            )
        }
    }

    private fun onMain(alert: QueuedAlert) {
        soundRequest = 0
        when (alert.kind) {
            AlertKind.BATTERY_LOW, AlertKind.BATTERY_CRITICAL -> close(alert)
            AlertKind.CHECK_IN -> {
                container.scope.launch { container.phoneActions.confirmWellbeing() }
                close(alert)
            }
            AlertKind.RINGER_OFF -> {
                if (container.phoneMonitor.restoreRinger()) {
                    close(alert)
                } else {
                    unlock()
                    Intents.openSound(this, container.phoneMonitor.status.value.doNotDisturb)
                }
            }
            // Resta aperto: si chiude quando la modalità aereo si spegne davvero.
            AlertKind.AIRPLANE_MODE -> { unlock(); Intents.openAirplaneMode(this) }
        }
    }

    private fun spokenText(alert: QueuedAlert): String {
        val text = alertText(alert.kind)
        val intro = if (alert.preview) "${getString(R.string.alert_preview)}. " else ""
        // Il punto dà alla voce la pausa fra le due frasi.
        return intro + "${getString(text.title)}. ${getString(text.body)}".replace("?.", "?")
    }

    private fun unlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) keyguard.requestDismissKeyguard(this, null)
    }

    companion object {
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_PREVIEW = "preview"
        private const val STATE_QUEUE = "queue"
        private const val PREVIEW_MARK = "?"
        private const val SAME_ALERT_MS = 20_000L

        private fun encode(alert: QueuedAlert) = alert.kind.name + if (alert.preview) PREVIEW_MARK else ""

        private fun decode(text: String) =
            QueuedAlert(AlertKind.valueOf(text.removeSuffix(PREVIEW_MARK)), text.endsWith(PREVIEW_MARK))

        /** Con [preview] l'avviso si vede e si sente, ma i pulsanti lo chiudono soltanto. */
        fun intent(context: Context, kind: AlertKind, preview: Boolean = false): Intent =
            Intent(context, AlertActivity::class.java)
                .putExtra(EXTRA_KIND, kind.name)
                .putExtra(EXTRA_PREVIEW, preview)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
