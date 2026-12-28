package it.guiduz.seniorcare.home

import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.PhoneStatus
import it.guiduz.seniorcare.core.SosResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class HomeModelTest {
    private val settings = AppSettings()

    @Test fun `batteria a parole secondo le soglie`() {
        fun at(percent: Int, charging: Boolean = false) =
            batteryState(PhoneStatus(batteryPercent = percent, charging = charging), settings)
        assertEquals(BatteryState.OK, at(26))
        assertEquals(BatteryState.LOW, at(25))
        assertEquals(BatteryState.LOW, at(11))
        assertEquals(BatteryState.CRITICAL, at(10))
        assertEquals(BatteryState.CHARGING, at(5, charging = true))
    }

    @Test fun `un avviso alla volta per priorita`() {
        val bad = PhoneStatus(airplaneMode = true, ringerAudible = false, doNotDisturb = true, online = false)
        assertEquals(HomeNotice.AIRPLANE, homeNotice(bad, settings))
        assertEquals(HomeNotice.DO_NOT_DISTURB, homeNotice(bad.copy(airplaneMode = false), settings))
        assertEquals(HomeNotice.RINGER, homeNotice(PhoneStatus(ringerAudible = false, online = false), settings))
        assertEquals(HomeNotice.OFFLINE, homeNotice(PhoneStatus(online = false), settings))
        assertNull(homeNotice(PhoneStatus(), settings))
        assertNull(homeNotice(PhoneStatus(online = false), settings.copy(connectivityReminderEnabled = false)))
    }

    @Test fun `orologio e data in italiano`() {
        val now = ZonedDateTime.of(2026, 10, 5, 15, 7, 0, 0, ZoneId.of("Europe/Rome"))
        assertEquals(ClockText("15:07", null, "lunedì 5 ottobre"), clockText(now, true))
        assertEquals(ClockText("3:07", "PM", "lunedì 5 ottobre"), clockText(now, false))
    }

    @Test fun `iniziali`() {
        assertEquals("MR", initials(" maria  rossi bianchi"))
        assertEquals("È", initials("èlia"))
        assertEquals("", initials(" "))
    }

    private fun real(vararg kinds: AlertKind) = kinds.map { QueuedAlert(it) }

    @Test fun `tutto bene resta davanti agli altri avvisi, senza doppioni`() {
        val queue = AlertQueue.add(real(AlertKind.CHECK_IN), QueuedAlert(AlertKind.BATTERY_LOW))
        assertEquals(real(AlertKind.CHECK_IN, AlertKind.BATTERY_LOW), queue)
        assertEquals(queue, AlertQueue.add(queue, QueuedAlert(AlertKind.BATTERY_LOW)))
        assertEquals(
            real(AlertKind.CHECK_IN, AlertKind.BATTERY_CRITICAL),
            AlertQueue.add(queue, QueuedAlert(AlertKind.BATTERY_CRITICAL)),
        )
    }

    @Test fun `batteria risolta in carica o sopra la soglia, la prova mai da sola`() {
        val queue = real(AlertKind.CHECK_IN, AlertKind.BATTERY_CRITICAL)
        fun left(percent: Int, charging: Boolean = false) =
            AlertQueue.unresolved(queue, PhoneStatus(percent, charging), settings)
        assertEquals(queue, left(9))
        assertEquals(real(AlertKind.CHECK_IN), left(9, charging = true))
        assertEquals(real(AlertKind.CHECK_IN), left(16))

        val previews = AlertKind.entries.map { QueuedAlert(it, preview = true) }
        assertEquals(previews, AlertQueue.unresolved(previews, PhoneStatus(charging = true), settings))
    }

    @Test fun `la prova va davanti, un avviso vero la interrompe`() {
        val preview = QueuedAlert(AlertKind.RINGER_OFF, preview = true)
        val queue = AlertQueue.add(real(AlertKind.BATTERY_LOW), preview)
        assertEquals(listOf(preview) + real(AlertKind.BATTERY_LOW), queue)
        assertEquals(real(AlertKind.CHECK_IN, AlertKind.BATTERY_LOW), AlertQueue.add(queue, QueuedAlert(AlertKind.CHECK_IN)))
    }

    @Test fun `ogni esito SOS scade, ma il timer del primo non chiude il secondo`() = runTest {
        SosResult.entries.forEach { result ->
            val session = SosSession { testScheduler.currentTime }
            session.start(this) { result }
            advanceTimeBy(SosSession.VISIBLE_MS - 10)
            assertNotEquals(SosPhase.Idle, session.phase.value)
            session.start(this) { result }
            advanceTimeBy(1_000)
            assertNotEquals(SosPhase.Idle, session.phase.value)
            advanceUntilIdle()
            assertEquals(SosPhase.Idle, session.phase.value)
        }
    }

    @Test fun `esito SOS rimasto aperto mentre il telefono dormiva`() = runTest {
        var clock = 0L
        val session = SosSession { clock }
        session.start(backgroundScope) { SosResult.FAILED }
        runCurrent()
        session.dismissStale()
        assertEquals(SosPhase.Done(SosResult.FAILED, 0), session.phase.value)
        clock = SosSession.STALE_MS
        session.dismissStale()
        assertEquals(SosPhase.Idle, session.phase.value)
    }

    @Test fun `un secondo SOS non parte mentre il primo e in corso`() = runTest {
        val session = SosSession { 0 }
        val answer = CompletableDeferred<SosResult>()
        var starts = 0
        repeat(2) { session.start(this) { starts++; answer.await() } }
        runCurrent()
        assertEquals(1, starts)
        answer.complete(SosResult.CALLING)
        runCurrent()
        assertEquals(SosPhase.Done(SosResult.CALLING), session.phase.value)
        advanceUntilIdle()
        assertEquals(SosPhase.Idle, session.phase.value)
    }

    @Test fun `SOS che si blocca o fallisce offre il 112`() = runTest {
        val stuck = SosSession { 0 }
        stuck.start(backgroundScope) { awaitCancellation() }
        advanceTimeBy(SosSession.TIMEOUT_MS + 1)
        assertEquals(SosPhase.Done(SosResult.FAILED), stuck.phase.value)

        val broken = SosSession { 0 }
        broken.start(this) { throw SecurityException() }
        runCurrent()
        assertEquals(SosPhase.Done(SosResult.FAILED), broken.phase.value)
    }
}
