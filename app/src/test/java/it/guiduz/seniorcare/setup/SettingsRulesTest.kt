package it.guiduz.seniorcare.setup

import it.guiduz.seniorcare.core.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

class SettingsRulesTest {
    @Test fun `qualunque sequenza di tocchi lascia valori coerenti`() {
        val steps = listOf<(AppSettings, Boolean) -> AppSettings>(
            AppSettings::stepBatteryLow, AppSettings::stepBatteryCritical, AppSettings::stepDayStart,
            AppSettings::stepDayEnd, AppSettings::stepInactivityHours, AppSettings::stepRingerMinutes,
            AppSettings::stepRingVolume,
        )
        val random = Random(7)
        var s = AppSettings()
        repeat(5_000) {
            s = steps.random(random)(s, random.nextBoolean())
            assertTrue("$s", s.batteryCriticalPercent in 5 until s.batteryLowPercent && s.batteryLowPercent <= 50)
            assertTrue("$s", s.dayStartHour in 0 until s.dayEndHour && s.dayEndHour <= 24)
            assertTrue("$s", s.inactivityHours in 2..12 && s.ringerReminderMinutes in 15..240)
            assertTrue("$s", s.caregiverRingVolumePercent in 50..100)
        }
    }

    @Test fun `abbassare la soglia bassa trascina la critica`() {
        val s = AppSettings(batteryLowPercent = 15, batteryCriticalPercent = 10).stepBatteryLow(up = false)
        assertEquals(10 to 5, s.batteryLowPercent to s.batteryCriticalPercent)
    }

    @Test fun `data del diario leggibile`() {
        val zone = ZoneId.of("Europe/Rome")
        fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val now = at("2026-03-05T00:30")
        fun format(text: String) = formatEventTime(at(text), now, zone, "oggi", "ieri")
        assertEquals("oggi, 00:10", format("2026-03-05T00:10"))
        assertEquals("ieri, 23:50", format("2026-03-04T23:50"))
        assertEquals("martedì 3 marzo, 09:05", format("2026-03-03T09:05"))
    }

    @Test fun `richiesta bloccata distinta dalla finestra chiusa`() {
        assertTrue(isPermanentlyDenied(rationaleBefore = true, rationaleAfter = false, elapsedMillis = 3000))
        assertTrue(isPermanentlyDenied(rationaleBefore = false, rationaleAfter = false, elapsedMillis = 80))
        assertFalse(isPermanentlyDenied(rationaleBefore = false, rationaleAfter = false, elapsedMillis = 3000))
        assertFalse(isPermanentlyDenied(rationaleBefore = false, rationaleAfter = true, elapsedMillis = 3000))
    }

    @Test fun `aiuto per le limitazioni solo dopo un tentativo fallito fuori dal Play Store`() {
        fun states(attempted: Boolean, granted: Boolean = false) =
            listOf(PermissionState(PermissionItem.SMS, granted, attempted = attempted))
        assertTrue(states(attempted = true).needRestrictedHelp(33, fromStore = false))
        assertFalse(states(attempted = false).needRestrictedHelp(33, fromStore = false))
        assertFalse(states(attempted = true, granted = true).needRestrictedHelp(33, fromStore = false))
        assertFalse(states(attempted = true).needRestrictedHelp(32, fromStore = false))
        assertFalse(states(attempted = true).needRestrictedHelp(35, fromStore = true))
    }

    @Test fun `consigli per produttore senza badare alle maiuscole`() {
        assertNotNull(vendorAdvice("Xiaomi"))
        assertNotNull(vendorAdvice("HUAWEI"))
        assertNull(vendorAdvice("Google"))
    }
}
