package it.guiduz.seniorcare.guard

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Looper
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import it.guiduz.seniorcare.SeniorCareApp
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventHistory
import it.guiduz.seniorcare.core.SosResult
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.core.UnknownCallerPolicy
import it.guiduz.seniorcare.home.AlertActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowCallScreeningService
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowSubscriptionManager
import org.robolectric.shadows.util.DataSource
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
abstract class GuardTest {
    protected val app: Application = RuntimeEnvironment.getApplication()
    internal val container = (app as SeniorCareApp).container
    protected val audio: AudioManager = app.getSystemService(AudioManager::class.java)
    protected val notifications: NotificationManager = app.getSystemService(NotificationManager::class.java)
    protected val maria = TrustedContact("1", "Maria", "+393331234567", isCaregiver = true)
    protected val paolo = TrustedContact("2", "Paolo", "+393337654321", isCaregiver = true)

    @Before fun reset() = runBlocking {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(1)
        container.settings.update { AppSettings(setupCompleted = true, ownerName = "Rosa", contacts = listOf(maria, paolo)) }
        container.guardian.runtime.update { RuntimeState() }
        container.store("events", EventHistory.serializer(), EventHistory()).update { EventHistory() }
    }

    protected fun eventually(what: String, condition: suspend () -> Boolean) {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (runBlocking { condition() }) return
            Thread.sleep(20)
        }
        throw AssertionError("Mai avvenuto: $what")
    }

    protected fun grant(vararg permissions: String) = shadowOf(app).grantPermissions(*permissions)

    protected fun battery(percent: Int, plugged: Int = 0) = app.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL, percent)
            .putExtra(BatteryManager.EXTRA_SCALE, 100)
            .putExtra(BatteryManager.EXTRA_PLUGGED, plugged),
    )

    @Suppress("DEPRECATION")
    protected val sms get() = shadowOf(SmsManager.getSmsManagerForSubscriptionId(1))
}

class LoudRingerTest : GuardTest() {
    private val line = MutableStateFlow(TelephonyManager.CALL_STATE_IDLE)
    private val ringer = LoudRinger(container, container.guardian.runtime, line)
    private val ring = AudioManager.STREAM_RING
    private val max = audio.getStreamMaxVolume(ring)

    private suspend fun saved() = container.guardian.runtime.current().ringToRestore

    @Test fun `alza prima dello squillo e ripristina alla fine`() = runBlocking {
        audio.setStreamVolume(ring, 2, 0)
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT

        assertTrue(ringer.ringLoud(100))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(max, audio.getStreamVolume(ring))

        // Lo stato iniziale IDLE non è la fine della chiamata.
        Thread.sleep(200)
        assertEquals(max, audio.getStreamVolume(ring))

        line.value = TelephonyManager.CALL_STATE_RINGING
        Thread.sleep(100)
        line.value = TelephonyManager.CALL_STATE_OFFHOOK
        eventually("ripristino") { saved() == null }
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(2, audio.getStreamVolume(ring))
    }

    @Test fun `due chiamate ravvicinate ripristinano il volume originale`() = runBlocking {
        audio.setStreamVolume(ring, 1, 0)
        ringer.ringLoud(100)
        line.value = TelephonyManager.CALL_STATE_RINGING
        ringer.ringLoud(100)
        assertEquals(1, saved()!!.volume)
        Thread.sleep(100)
        line.value = TelephonyManager.CALL_STATE_IDLE
        eventually("ripristino") { saved() == null }
        assertEquals(1, audio.getStreamVolume(ring))
    }

    @Test fun `non tocca il volume se qualcuno l'ha cambiato nel frattempo`() = runBlocking {
        audio.setStreamVolume(ring, 1, 0)
        ringer.ringLoud(100)
        line.value = TelephonyManager.CALL_STATE_RINGING
        Thread.sleep(100)
        audio.setStreamVolume(ring, 3, 0)
        line.value = TelephonyManager.CALL_STATE_IDLE
        eventually("ripristino") { saved() == null }
        assertEquals(3, audio.getStreamVolume(ring))
    }

    @Test fun `un volume rimasto alto dopo la morte del processo viene ripristinato`() = runBlocking {
        audio.setStreamVolume(ring, max, 0)
        container.guardian.runtime.update {
            it.copy(ringToRestore = SavedRinger(AudioManager.RINGER_MODE_NORMAL, 2, 1, max))
        }
        ringer.restoreLeftover()
        assertEquals(2, audio.getStreamVolume(ring))
        assertNull(saved())
    }

    @Test fun `con Non disturbare attivo suona sulla sveglia e smette alla risposta`() = runBlocking {
        val alarm = AudioManager.STREAM_ALARM
        val tone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(app, tone), ShadowMediaPlayer.MediaInfo())
        audio.setStreamVolume(alarm, 1, 0)
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        ringer.ringLoud(100)
        line.value = TelephonyManager.CALL_STATE_RINGING
        eventually("suono di riserva") { audio.getStreamVolume(alarm) == audio.getStreamMaxVolume(alarm) }
        line.value = TelephonyManager.CALL_STATE_OFFHOOK
        eventually("silenzio") { audio.getStreamVolume(alarm) == 1 && saved() == null }
    }

    @Test fun `con Non disturbare non suona due volte se il sistema squilla`() = runBlocking {
        val alarm = AudioManager.STREAM_ALARM
        audio.setStreamVolume(alarm, 1, 0)
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        val ringtone = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
        shadowOf(audio).setActivePlaybackConfigurationsFor(listOf(ringtone))
        ringer.ringLoud(100)
        line.value = TelephonyManager.CALL_STATE_RINGING
        Thread.sleep(2_000)
        assertEquals(1, audio.getStreamVolume(alarm))
    }
}

class SosTest : GuardTest() {
    @Test fun `gli SMS partono anche se la chiamata fallisce`() = runBlocking {
        grant(Manifest.permission.SEND_SMS)
        container.settings.update { it.copy(smsAlertsEnabled = false) }
        shadowOf(app).checkActivities(true) // nessun tastierino installato e nessun CALL_PHONE

        assertEquals(SosResult.FAILED, container.phoneActions.triggerSos())
        eventually("SMS a Paolo") { sms.lastSentMultipartTextMessageParams?.destinationAddress == paolo.phone }
        assertTrue(sms.lastSentMultipartTextMessageParams.parts.joinToString("").contains("Rosa: RICHIESTA DI AIUTO"))
        eventually("pausa del blocco") {
            container.guardian.runtime.current().blockingPausedUntil > System.currentTimeMillis() + 59 * MINUTE
        }
    }

    @Test fun `la chiamata parte in vivavoce anche senza permesso SMS`() = runBlocking {
        grant(Manifest.permission.CALL_PHONE)
        assertEquals(SosResult.CALLING, container.phoneActions.triggerSos())
        val call = shadowOf(app.getSystemService(TelecomManager::class.java)).allOutgoingCalls.single()
        assertEquals(Uri.fromParts("tel", maria.phone, null), call.address)
        assertTrue(call.extras.getBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE))
    }

    @Test fun `senza contatti apre il tastierino con 112`() = runBlocking {
        container.settings.update { it.copy(contacts = emptyList()) }
        assertEquals(SosResult.DIALER_112, container.phoneActions.triggerSos())
        shadowOf(app).nextStartedActivity.let {
            assertEquals(Intent.ACTION_DIAL, it.action)
            assertEquals("tel:112", it.dataString)
        }
    }

    @Test fun `il 112 non viene mai chiamato direttamente`() {
        grant(Manifest.permission.CALL_PHONE)
        assertTrue(container.phoneActions.call("112"))
        assertEquals(Intent.ACTION_DIAL, shadowOf(app).nextStartedActivity.action)
    }
}

class AlertPresenterTest : GuardTest() {
    private val presenter = AlertPresenter(app)

    @Test fun `con il permesso apre lo schermo intero`() {
        ShadowSettings.setCanDrawOverlays(true)
        assertTrue(presenter.show(AlertKind.BATTERY_LOW))
        assertEquals(AlertActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
        assertEquals(0, shadowOf(notifications).size())
    }

    @Test fun `senza permesso usa la notifica e poi la toglie`() {
        ShadowSettings.setCanDrawOverlays(false)
        presenter.show(AlertKind.BATTERY_LOW)
        assertNull(shadowOf(app).nextStartedActivity)
        val notification = shadowOf(notifications).allNotifications.single()
        assertNotNull(notification.contentIntent)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notifications.getNotificationChannel(notification.channelId).importance)
        presenter.cancel(AlertKind.BATTERY_LOW)
        assertEquals(0, shadowOf(notifications).size())
    }
}

class GuardianTest : GuardTest() {
    private suspend fun events() = container.store("events", EventHistory.serializer(), EventHistory()).current().events

    @Test fun `controlli in parallelo producono un solo avviso e un solo SMS`() = runBlocking {
        grant(Manifest.permission.SEND_SMS)
        battery(5)
        List(10) { async(Dispatchers.Default) { container.guardian.check() } }.awaitAll()
        assertEquals(1, events().count { it.text.contains("5%") })
        assertEquals(1, container.guardian.runtime.current().smsCount)
        assertTrue(sms.lastSentMultipartTextMessageParams.parts.joinToString("").contains("5%"))
        assertTrue(shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.isNotEmpty())
    }

    @Test fun `tetto giornaliero agli SMS automatici`() = runBlocking {
        grant(Manifest.permission.SEND_SMS)
        repeat(9) { container.guardian.sms.sendAlert(10, "prova") }
        assertEquals(6, container.guardian.runtime.current().smsCount)
        container.guardian.sms.sendAlert(11, "prova")
        assertEquals(1, container.guardian.runtime.current().smsCount)
    }

    @Test fun `la prima attivazione e una lunga assenza non fanno scattare il controllo`() = runBlocking {
        val old = System.currentTimeMillis() - 72 * HOUR
        container.guardian.runtime.update { it.copy(inactivity = InactivityState(old), lastObservedAt = old) }
        container.guardian.onServiceStarted()
        assertTrue(container.guardian.runtime.current().inactivity.lastInteraction > old)
        container.guardian.observing = false
    }

    @Test fun `la risposta chiude l'episodio`() = runBlocking {
        container.guardian.runtime.update { it.copy(inactivity = InactivityState(1, checkInAt = 2)) }
        container.phoneActions.confirmWellbeing()
        assertNull(container.guardian.runtime.current().inactivity.checkInAt)
        assertEquals(1, events().size)
    }

    @Test fun `il prossimo controllo segue scadenze e notte`() {
        val zone = java.time.ZoneId.of("UTC")
        val day = DayWindow(8, 21, zone)
        val noon = 12 * HOUR
        val s = AppSettings()
        assertEquals(noon + 15 * MINUTE, nextCheck(noon, day, RuntimeState(), s))
        assertEquals(noon + 5 * MINUTE, nextCheck(noon, day, RuntimeState(airplane = AirplaneState(noon)), s))
        assertEquals(32 * HOUR, nextCheck(22 * HOUR, day, RuntimeState(), s))
        val asked = RuntimeState(inactivity = InactivityState(1, checkInAt = 22 * HOUR))
        assertEquals(22 * HOUR + 15 * MINUTE, nextCheck(22 * HOUR, day, asked, s))
    }

    @Test fun `il servizio si ferma se la configurazione non risulta completa`() {
        runBlocking { container.settings.update { it.copy(setupCompleted = false) } }
        val service = Robolectric.buildService(GuardianService::class.java).create()
        assertNotNull(shadowOf(service.get()).lastForegroundNotification)
        eventually("arresto") { shadowOf(service.get()).isStoppedBySelf }
        service.destroy()
        assertFalse(container.guardian.observing)
    }

    @Test fun `lo sblocco conta come interazione`() {
        val service = Robolectric.buildService(GuardianService::class.java).create()
        eventually("osservazione") { container.guardian.observing }
        runBlocking { container.guardian.runtime.update { it.copy(inactivity = InactivityState(1, checkInAt = 2)) } }
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        eventually("episodio chiuso") { container.guardian.runtime.current().inactivity.checkInAt == null }
        service.destroy()
    }
}

class CallGuardServiceTest : GuardTest() {
    private fun screen(number: String?): CallScreeningService.CallResponse {
        val service = Robolectric.setupService(CallGuardService::class.java)
        val details = Shadow.newInstanceOf(Call.Details::class.java)
        ReflectionHelpers.setField(details, "mHandle", number?.let { Uri.fromParts("tel", it, null) })
        ReflectionHelpers.setField(details, "mCallDirection", Call.Details.DIRECTION_INCOMING)
        service.onScreenCall(details)
        val shadow = Shadow.extract<ShadowCallScreeningService>(service)
        eventually("risposta al sistema") { shadow.lastRespondToCallInput.isPresent }
        return shadow.lastRespondToCallInput.get().callResponse
    }

    @Test fun `alla risposta la suoneria del familiare risulta gia alzata`() {
        audio.setStreamVolume(AudioManager.STREAM_RING, 1, 0)
        assertFalse(screen("3331234567").disallowCall)
        assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_RING), audio.getStreamVolume(AudioManager.STREAM_RING))
    }

    @Test fun `anonimi rifiutati se richiesto, ma non dopo un SOS`() {
        runBlocking { container.settings.update { it.copy(unknownCallerPolicy = UnknownCallerPolicy.BLOCK) } }
        assertTrue(screen(null).rejectCall)
        runBlocking { container.guardian.runtime.update { it.copy(blockingPausedUntil = Long.MAX_VALUE) } }
        assertFalse(screen(null).rejectCall)
    }

    @Test fun `il rifiuto resta nel registro e nelle notifiche`() {
        val reject = CallGuardService.response(CallDecision.REJECT)
        assertTrue(reject.disallowCall && reject.rejectCall)
        assertFalse(reject.skipCallLog || reject.skipNotification)
        assertTrue(CallGuardService.response(CallDecision.SILENCE).silenceCall)
        assertFalse(CallGuardService.response(CallDecision.RING_LOUD).run { disallowCall || silenceCall })
    }
}
