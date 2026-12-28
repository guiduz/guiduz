package it.guiduz.seniorcare.guard

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.MainActivity
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** Resta in vita per vedere batteria, suoneria e sblocchi. Le decisioni sono in [Guardian]. */
class GuardianService : Service() {
    /** Molti eventi ravvicinati (per esempio il volume che scorre) valgono un solo controllo. */
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private var work: Job? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                // Prima lo sblocco, poi il controllo: altrimenti chiederebbe "Tutto bene?" a chi sta usando il telefono.
                container.launchSafely { container.guardian.onUnlocked(); changes.send(Unit) }
            } else {
                changes.trySend(Unit)
            }
            // La linea torna dopo qualche secondo.
            if (intent.action == Intent.ACTION_AIRPLANE_MODE_CHANGED && !intent.getBooleanExtra("state", false)) {
                container.launchSafely { delay(20_000); container.guardian.sms.flush(networkBack = true) }
            }
        }
    }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            container.launchSafely { container.guardian.sms.flush(networkBack = true) }
        }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
        override fun onLost(network: Network) = refresh()
        private fun refresh() = container.phoneMonitor.refresh()
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        goForeground(withLocation = false)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)

        val container = container
        work = container.launchSafely {
            container.guardian.onServiceStarted()
            coroutineScope {
                launch {
                    container.settings.flow
                        .catch { Log.e(TAG, "Impostazioni non leggibili", it) }
                        .collect { if (it.setupCompleted) changes.send(Unit) else stopSelf() }
                }
                for (change in changes) container.guardian.check()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground(withLocation = intent?.action == ACTION_LOCATE)
        changes.trySend(Unit)
        return START_STICKY
    }

    override fun onDestroy() {
        work?.cancel()
        container.guardian.observing = false
        unregisterReceiver(receiver)
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        super.onDestroy()
    }

    private fun goForeground(withLocation: Boolean) {
        val plain = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        try {
            try {
                val type = if (withLocation) plain or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else plain
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
            } catch (e: SecurityException) { // posizione non utilizzabile in questo momento
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), plain)
            }
        } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException
            container.guardian.onServiceBlocked(e)
            stopSelf()
        }
    }

    private fun notification() = NotificationCompat.Builder(this, CHANNEL)
        .also {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.guard_channel_service), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) },
            )
        }
        .setSmallIcon(R.drawable.ic_stat_heart)
        .setContentTitle(getString(R.string.guard_service_title))
        .setContentText(getString(R.string.guard_service_text))
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
        .setOngoing(true)
        .setSilent(true)
        .build()

    companion object {
        private const val CHANNEL = "guardian"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_LOCATE = "it.guiduz.seniorcare.LOCATE"

        /** Avvia il servizio se la configurazione è completa. Chiamabile più volte. */
        fun start(context: Context) {
            val container = context.container
            container.launchSafely { startIfReady(container) }
        }

        internal suspend fun startIfReady(container: AppContainer) {
            if (!container.guardian.observing && container.settings.current().setupCompleted) startForeground(container.context, null)
        }

        /**
         * Quando la chiamata SOS copre l'app, Android smette di darle la posizione, a meno che non
         * abbia un servizio di tipo "location" avviato mentre era ancora visibile.
         */
        internal fun beginLocating(context: Context) {
            if (context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) startForeground(context, ACTION_LOCATE)
        }

        internal fun endLocating(context: Context) {
            // Il servizio è già in primo piano: basta un avvio semplice per lasciare il tipo "location".
            runCatching { context.startService(Intent(context, GuardianService::class.java)) }
        }

        private fun startForeground(context: Context, action: String?) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, GuardianService::class.java).setAction(action))
            } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException
                context.container.guardian.onServiceBlocked(e)
            }
        }
    }
}
