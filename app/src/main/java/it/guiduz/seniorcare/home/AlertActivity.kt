package it.guiduz.seniorcare.home

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.SosResult
import it.guiduz.seniorcare.ui.SeniorTheme
import kotlinx.coroutines.launch

/** Avviso a schermo intero, anche sopra il blocco schermo (vedi manifest). */
class AlertActivity : ComponentActivity() {
    private var queue by mutableStateOf(emptyList<AlertKind>())

    /** Cambia a ogni avviso da far suonare; zero significa silenzio. */
    private var soundRequest by mutableIntStateOf(0)
    private var soundCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = savedInstanceState?.getStringArrayList(STATE_QUEUE)
        if (saved == null) enqueue(intent) else queue = saved.map(AlertKind::valueOf)
        if (queue.isEmpty()) { finish(); return }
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
        container.phoneMonitor.refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_QUEUE, ArrayList(queue.map { it.name }))
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        soundRequest = 0
    }

    private fun enqueue(intent: Intent) {
        val kind = AlertKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: return
        queue = AlertQueue.add(queue, kind)
        requestSound()
    }

    private fun requestSound() { soundRequest = ++soundCount }

    private fun close(kind: AlertKind) {
        queue = queue - kind
        if (queue.isEmpty()) soundRequest = 0 else requestSound()
    }

    @Composable
    private fun Content() {
        val monitor = container.phoneMonitor
        val status by monitor.status.collectAsStateWithLifecycle()
        val sos by SosSession.shared.phase.collectAsStateWithLifecycle()
        val settings by container.settings.flow.collectAsStateWithLifecycle(null as AppSettings?)
        val kind = queue.firstOrNull()

        LaunchedEffect(status) { queue = AlertQueue.unresolved(queue, status) }
        LaunchedEffect(kind, sos) {
            // Il valore diretto: quello osservato arriva un attimo dopo che l'SOS è partito.
            if (kind == null && SosSession.shared.phase.value == SosPhase.Idle) finish()
            // Il tastierino non si vede sopra il blocco schermo.
            val result = (sos as? SosPhase.Done)?.result
            if (result == SosResult.DIALER_112 || result == SosResult.DIALER_CONTACT) unlock()
        }
        LaunchedEffect(kind, soundRequest, settings == null, sos == SosPhase.Idle) {
            val current = settings
            if (kind != null && soundRequest != 0 && current != null && sos == SosPhase.Idle) {
                playAlert(this@AlertActivity, if (current.speakAlerts) spokenText(kind) else null)
            }
        }

        val onRed = sos != SosPhase.Idle || kind == AlertKind.BATTERY_CRITICAL
        LaunchedEffect(onRed) {
            val bars = if (onRed) SystemBarStyle.dark(Color.TRANSPARENT)
            else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            enableEdgeToEdge(bars, bars)
        }

        if (sos != SosPhase.Idle) {
            ActiveSosScreen(sos, settings?.primaryContact?.name)
        } else if (kind != null) {
            // "Tutto bene?" vuole una risposta: Indietro non vale né come sì né come no.
            BackHandler { if (kind != AlertKind.CHECK_IN) close(kind) }
            AlertScreen(
                kind,
                onMain = { onMain(kind) },
                onHelp = { startSos(this); close(kind) },
                onDismiss = { close(kind) },
            )
        }
    }

    private fun onMain(kind: AlertKind) {
        soundRequest = 0
        when (kind) {
            AlertKind.BATTERY_LOW, AlertKind.BATTERY_CRITICAL -> close(kind)
            AlertKind.CHECK_IN -> {
                container.scope.launch { container.phoneActions.confirmWellbeing() }
                close(kind)
            }
            AlertKind.RINGER_OFF -> {
                if (container.phoneMonitor.restoreRinger()) {
                    close(kind)
                } else {
                    unlock()
                    Intents.openSound(this, container.phoneMonitor.status.value.doNotDisturb)
                }
            }
            // Resta aperto: si chiude quando la modalità aereo si spegne davvero.
            AlertKind.AIRPLANE_MODE -> { unlock(); Intents.openAirplaneMode(this) }
        }
    }

    private fun spokenText(kind: AlertKind): String {
        val text = alertText(kind)
        // Il punto dà alla voce la pausa fra le due frasi.
        return "${getString(text.title)}. ${getString(text.body)}".replace("?.", "?")
    }

    private fun unlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) keyguard.requestDismissKeyguard(this, null)
    }

    companion object {
        private const val EXTRA_KIND = "kind"
        private const val STATE_QUEUE = "queue"

        fun intent(context: Context, kind: AlertKind): Intent =
            Intent(context, AlertActivity::class.java)
                .putExtra(EXTRA_KIND, kind.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
