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
        assertEquals(BatteryState.OK, at(16))
        assertEquals(BatteryState.LOW, at(15))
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

    @Test fun `tutto bene resta davanti agli altri avvisi`() {
        val queue = AlertQueue.add(listOf(AlertKind.CHECK_IN), AlertKind.BATTERY_LOW)
        assertEquals(listOf(AlertKind.CHECK_IN, AlertKind.BATTERY_LOW), queue)
        assertEquals(
            listOf(AlertKind.CHECK_IN, AlertKind.BATTERY_CRITICAL),
            AlertQueue.add(queue, AlertKind.BATTERY_CRITICAL),
        )
        assertEquals(listOf(AlertKind.CHECK_IN), AlertQueue.unresolved(queue, PhoneStatus(charging = true)))
    }

    @Test fun `un secondo SOS non parte mentre il primo e in corso`() = runTest {
        val session = SosSession()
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
        val stuck = SosSession()
        stuck.start(backgroundScope) { awaitCancellation() }
        advanceTimeBy(SosSession.TIMEOUT_MS + 1)
        assertEquals(SosPhase.Done(SosResult.FAILED), stuck.phase.value)

        val broken = SosSession()
        broken.start(this) { throw SecurityException() }
        advanceUntilIdle()
        assertEquals(SosPhase.Done(SosResult.FAILED), broken.phase.value)
    }
}
