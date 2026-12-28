package it.guiduz.seniorcare.guard

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.home.AlertActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Porta un avviso davanti all'anziano, a schermo intero quando il sistema lo permette. */
internal class AlertPresenter(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    @Volatile private var shownAt = Long.MIN_VALUE / 2

    /** L'avviso a schermo intero è davvero davanti: alcuni produttori scartano startActivity in silenzio. */
    @Volatile private var onScreen = false

    init {
        (context.applicationContext as Application).registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    if (activity is AlertActivity) onScreen = true
                }
                override fun onActivityPaused(activity: Activity) {
                    if (activity !is AlertActivity) return
                    onScreen = false
                    if (activity.isFinishing) cancel(*AlertKind.entries.toTypedArray())
                }
                override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    /** Senza blocco schermo, accendere lo schermo per un avviso produce un finto "sblocco". */
    fun justWokeScreen() = SystemClock.elapsedRealtime() - shownAt < 5_000

    /** Falso se l'avviso non si è visto in nessun modo. */
    suspend fun show(kind: AlertKind): Boolean {
        shownAt = SystemClock.elapsedRealtime()
        val intent = AlertActivity.intent(context, kind)
        val started = Settings.canDrawOverlays(context) && runCatching { context.startActivity(intent) }.isSuccess
        val visible = started && withTimeoutOrNull(1_500) { while (!onScreen) delay(50) } != null

        createChannel()
        val (title, text) = texts(kind)
        val open = PendingIntent.getActivity(
            context, kind.ordinal, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(Notification.DEFAULT_ALL)
            // Se lo schermo intero c'è già, suona lui: la notifica resta solo come promemoria.
            .setSilent(visible)
            .apply { if (!visible && canUseFullScreen()) setFullScreenIntent(open, true) }
            .build()
        notifications.notify(id(kind), notification)
        return visible || notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun cancel(vararg kinds: AlertKind) = kinds.forEach { notifications.cancel(id(it)) }

    private fun canUseFullScreen() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || notifications.canUseFullScreenIntent()

    private fun createChannel() = notifications.createNotificationChannel(
        NotificationChannel(
            CHANNEL, context.getString(R.string.guard_channel_alerts), NotificationManager.IMPORTANCE_HIGH,
        ).apply { enableVibration(true) },
    )

    private fun id(kind: AlertKind) = 100 + kind.ordinal

    private fun texts(kind: AlertKind) = when (kind) {
        AlertKind.BATTERY_LOW -> R.string.guard_alert_battery_low to R.string.guard_alert_battery_low_text
        AlertKind.BATTERY_CRITICAL -> R.string.guard_alert_battery_critical to R.string.guard_alert_battery_critical_text
        AlertKind.RINGER_OFF -> R.string.guard_alert_ringer_off to R.string.guard_alert_ringer_off_text
        AlertKind.AIRPLANE_MODE -> R.string.guard_alert_airplane to R.string.guard_alert_airplane_text
        AlertKind.CHECK_IN -> R.string.guard_alert_check_in to R.string.guard_alert_check_in_text
    }

    private companion object { const val CHANNEL = "alerts" }
}
