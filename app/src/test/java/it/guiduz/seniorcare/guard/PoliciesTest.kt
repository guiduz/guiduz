package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.core.UnknownCallerPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

private val ROME = ZoneId.of("Europe/Rome")
private fun at(text: String) = LocalDateTime.parse(text).atZone(ROME).toInstant().toEpochMilli()

class DayWindowTest {
    private val day = DayWindow(8, 21, ROME)

    @Test fun `conta solo le ore diurne`() {
        assertEquals(2 * HOUR, day.dayMillisBetween(at("2026-03-10T20:00"), at("2026-03-11T09:00")))
        assertEquals(30 * MINUTE, day.dayMillisBetween(at("2026-03-10T10:15"), at("2026-03-10T10:45")))
    }

    @Test fun `il cambio dell'ora non sposta la fascia`() =
        assertEquals(HOUR, day.dayMillisBetween(at("2026-03-28T21:00"), at("2026-03-29T09:00")))

    @Test fun `prossimo inizio e confini`() {
        assertEquals(at("2026-03-11T08:00"), day.nextStart(at("2026-03-10T21:30")))
        assertTrue(at("2026-03-10T08:00") in day)
        assertFalse(at("2026-03-10T21:00") in day)
    }

    @Test fun `fascia oltre la mezzanotte`() {
        val late = DayWindow(10, 1, ROME)
        assertTrue(at("2026-03-10T00:30") in late)
        assertFalse(at("2026-03-10T05:00") in late)
    }
}

class BatteryPolicyTest {
    private val settings = AppSettings()
    private val t0 = 1_000 * HOUR
    private var state = BatteryState()

    private fun read(percent: Int, charging: Boolean = false, now: Long = t0, daytime: Boolean = true) =
        BatteryPolicy.evaluate(state, percent, charging, now, daytime, settings).also { state = it.state }

    @Test fun `avvisa una volta per soglia e manda un solo SMS`() {
        assertNull(read(16).show)
        assertEquals(AlertKind.BATTERY_LOW, read(15).show)
        assertNull(read(16).show)
        assertNull(read(14).show)
        read(10).let { assertEquals(AlertKind.BATTERY_CRITICAL, it.show); assertTrue(it.sendSms) }
        read(9).let { assertNull(it.show); assertFalse(it.sendSms) }
        assertNull(read(11).show)
        assertNull(read(10).show)
    }

    @Test fun `salto diretto sotto la soglia critica`() = read(5).let {
        assertEquals(AlertKind.BATTERY_CRITICAL, it.show)
        assertTrue(it.sendSms)
    }

    @Test fun `ripete ogni 30 minuti ma non di notte`() {
        read(15)
        assertNull(read(14, now = t0 + 29 * MINUTE).show)
        assertNull(read(14, now = t0 + 31 * MINUTE, daytime = false).show)
        assertEquals(AlertKind.BATTERY_LOW, read(14, now = t0 + 31 * MINUTE).show)
        assertNull(read(14, now = t0 + 32 * MINUTE).show)
    }

    @Test fun `in carica si azzera e poi riparte`() {
        read(9)
        assertTrue(read(9, charging = true).clear)
        assertFalse(read(9, charging = true).clear)
        read(50, charging = true)
        read(8).let { assertEquals(AlertKind.BATTERY_CRITICAL, it.show); assertTrue(it.sendSms) }
    }

    @Test fun `cavo difettoso non genera altri SMS`() {
        assertTrue(read(9).sendSms)
        repeat(3) { read(9, charging = true); assertFalse(read(9).sendSms) }
    }

    @Test fun `durante una telefonata manda SMS e rimanda lo schermo`() {
        val busy = BatteryPolicy.evaluate(state, 8, false, t0, true, settings, canShow = false)
        assertTrue(busy.sendSms)
        assertNull(busy.show)
        state = busy.state
        read(8).let { assertEquals(AlertKind.BATTERY_CRITICAL, it.show); assertFalse(it.sendSms) }
    }

    @Test fun `di notte solo l'avviso critico`() {
        assertNull(read(14, daytime = false).show)
        assertEquals(AlertKind.BATTERY_LOW, read(14).show)
        read(9, daytime = false).let { assertEquals(AlertKind.BATTERY_CRITICAL, it.show); assertTrue(it.sendSms) }
    }

    @Test fun `disattivato non fa nulla`() {
        val off = BatteryPolicy.evaluate(BatteryState(), 3, false, t0, true, AppSettings(batteryAlertEnabled = false))
        assertNull(off.show)
        assertFalse(off.sendSms)
    }
}

class InactivityPolicyTest {
    private val settings = AppSettings(inactivityCheckEnabled = true, inactivityHours = 8)
    private val day = DayWindow(settings, ROME)
    private fun eval(state: InactivityState, now: String, s: AppSettings = settings) =
        InactivityPolicy.evaluate(state, at(now), day, s)

    @Test fun `la notte non conta`() {
        val state = InactivityState(at("2026-03-10T20:00"))
        assertEquals(InactivityAction.NONE, eval(state, "2026-03-11T08:00").second)
        assertEquals(InactivityAction.NONE, eval(state, "2026-03-11T14:59").second)
        assertEquals(InactivityAction.SHOW_CHECK_IN, eval(state, "2026-03-11T15:00").second)
    }

    @Test fun `chiede tre volte, poi un solo SMS dopo 15 minuti`() {
        var state = InactivityState(at("2026-03-10T08:00"))
        fun step(now: String) = eval(state, now).also { state = it.first }.second
        assertEquals(InactivityAction.SHOW_CHECK_IN, step("2026-03-10T16:00"))
        assertEquals(InactivityAction.NONE, step("2026-03-10T16:04"))
        assertEquals(InactivityAction.SHOW_CHECK_IN, step("2026-03-10T16:05"))
        assertEquals(InactivityAction.SHOW_CHECK_IN, step("2026-03-10T16:10"))
        assertEquals(InactivityAction.NONE, step("2026-03-10T16:14"))
        assertEquals(InactivityAction.SEND_SMS, step("2026-03-10T16:15"))
        assertEquals(InactivityAction.NONE, step("2026-03-10T16:30"))
        assertEquals(InactivityAction.NONE, step("2026-03-11T16:30"))
    }

    @Test fun `la domanda di fine giornata ha seguito anche di notte`() {
        val state = InactivityState(at("2026-03-10T12:55"), checkInAt = at("2026-03-10T20:55"), lastAskedAt = at("2026-03-10T21:05"), timesAsked = 3)
        assertEquals(InactivityAction.SEND_SMS, eval(state, "2026-03-10T21:10").second)
    }

    @Test fun `prima attivazione, orologio indietro e funzione spenta`() {
        assertEquals(InactivityState(at("2026-03-10T12:00")) to InactivityAction.NONE, eval(InactivityState(), "2026-03-10T12:00"))
        assertEquals(at("2026-03-10T12:00"), eval(InactivityState(at("2026-05-01T12:00")), "2026-03-10T12:00").first.lastInteraction)
        val pending = InactivityState(at("2026-03-01T12:00"), checkInAt = at("2026-03-02T12:00"))
        assertEquals(InactivityState(pending.lastInteraction) to InactivityAction.NONE, eval(pending, "2026-03-10T12:00", AppSettings()))
    }

    @Test fun `alla ripartenza riparte da adesso solo se il servizio risulta mancato a lungo`() {
        val state = InactivityState(at("2026-03-10T08:00"))
        val now = at("2026-03-10T15:00")
        assertEquals(state, InactivityPolicy.resume(state, now - 20 * MINUTE, now, day))
        assertEquals(InactivityState(now), InactivityPolicy.resume(state, now - 3 * HOUR, now, day))
    }

    @Test fun `un riavvio non vale come risposta`() {
        val now = at("2026-03-10T18:00")
        val asked = InactivityState(at("2026-03-10T07:00"), checkInAt = now - 3 * HOUR, lastAskedAt = now - 3 * HOUR, timesAsked = 3)
        assertEquals(asked, InactivityPolicy.resume(asked, now - 5 * MINUTE, now, day))
        // Dopo un lungo spegnimento niente SMS a freddo: si richiede da capo.
        val resumed = InactivityPolicy.resume(asked, now - 3 * HOUR, now, day)
        val (state, action) = eval(resumed, "2026-03-10T18:00")
        assertEquals(InactivityAction.SHOW_CHECK_IN, action)
        assertEquals(1, state.timesAsked)
    }

    @Test fun `durante una telefonata la domanda aspetta senza consumarsi`() {
        val state = InactivityState(at("2026-03-10T08:00"))
        assertEquals(state to InactivityAction.NONE, InactivityPolicy.evaluate(state, at("2026-03-10T17:00"), day, settings, canShow = false))
    }
}

class RingerPolicyTest {
    private val t0 = 1_000 * HOUR
    private var state = RingerState()
    private fun step(minute: Int, audible: Boolean = false, daytime: Boolean = true, s: AppSettings = AppSettings()) =
        RingerPolicy.evaluate(state, audible, t0 + minute * MINUTE, daytime, s).also { state = it.first }.second

    @Test fun `ricorda dopo il tempo impostato e non piu spesso`() {
        assertEquals(RingerAction.NONE, step(0))
        assertEquals(RingerAction.NONE, step(59))
        assertEquals(RingerAction.REMIND, step(60))
        assertEquals(RingerAction.NONE, step(119))
        assertEquals(RingerAction.REMIND, step(120))
        assertEquals(RingerAction.CLEAR, step(121, audible = true))
        assertEquals(RingerAction.NONE, step(122, audible = true))
    }

    @Test fun `mai di notte`() {
        step(0)
        assertEquals(RingerAction.NONE, step(90, daytime = false))
        assertEquals(RingerAction.REMIND, step(91))
    }

    @Test fun `ripristino automatico anche senza promemoria`() {
        val s = AppSettings(ringerReminderEnabled = false, ringerAutoRestore = true)
        step(0, s = s)
        assertEquals(RingerAction.RESTORE, step(60, s = s))
    }
}

class AirplanePolicyTest {
    private var state = AirplaneState()
    private fun step(minute: Int, on: Boolean = true, daytime: Boolean = true) =
        AirplanePolicy.evaluate(state, on, minute * MINUTE, daytime, AppSettings()).also { state = it.first }.second

    @Test fun `una volta per episodio, dopo 5 minuti, di giorno`() {
        assertEquals(AirplaneAction.NONE, step(0))
        assertEquals(AirplaneAction.NONE, step(4))
        assertEquals(AirplaneAction.NONE, step(6, daytime = false))
        assertEquals(AirplaneAction.REMIND, step(7))
        assertEquals(AirplaneAction.NONE, step(60))
        assertEquals(AirplaneAction.CLEAR, step(61, on = false))
        assertEquals(AirplaneAction.NONE, step(62))
        assertEquals(AirplaneAction.REMIND, step(67))
    }
}

class CallPolicyTest {
    private val settings = AppSettings(
        setupCompleted = true,
        contacts = listOf(
            TrustedContact("1", "Maria", "+39 333 1234567", isCaregiver = true),
            TrustedContact("2", "Idraulico", "02 1234567"),
        ),
        unknownCallerPolicy = UnknownCallerPolicy.BLOCK,
    )
    private fun decide(number: String?, s: AppSettings = settings, paused: Boolean = false, book: Boolean = false) =
        CallPolicy.decide(number, s, paused) { book }

    @Test fun `familiari, contatti e rubrica passano sempre`() {
        assertEquals(CallDecision.RING_LOUD, decide("3331234567"))
        assertEquals(CallDecision.ALLOW, decide("3331234567", settings.copy(caregiverAlwaysRings = false)))
        assertEquals(CallDecision.ALLOW, decide("+39021234567"))
        assertEquals(CallDecision.ALLOW, decide("3490000000", book = true))
    }

    @Test fun `sconosciuti e anonimi secondo la scelta`() {
        listOf("3490000000", null, "").forEach {
            assertEquals(CallDecision.REJECT, decide(it))
            assertEquals(CallDecision.SILENCE, decide(it, settings.copy(unknownCallerPolicy = UnknownCallerPolicy.SILENCE)))
            assertEquals(CallDecision.ALLOW, decide(it, settings.copy(unknownCallerPolicy = UnknownCallerPolicy.ALLOW)))
            assertEquals(CallDecision.ALLOW, decide(it, paused = true))
        }
    }

    @Test fun `prima della configurazione non interviene`() =
        assertEquals(CallDecision.ALLOW, decide("3490000000", settings.copy(setupCompleted = false)))
}

class Gsm7Test {
    @Test fun `gli accenti italiani restano, gli altri si semplificano`() {
        assertEquals("àèéìòù É", toGsm7("àèéìòù É"))
        assertEquals("E' \"Zoe\" - ...", toGsm7("È “Zoë” – …"))
        assertEquals("Олена", toGsm7("Олена"))
    }
}

class SmsQueueTest {
    private fun sms(id: Long = 1, kind: SmsKind = SmsKind.BATTERY) = PendingSms(id, 1, kind, "Maria", "333", "x", createdAt = 0)
    private var queue = listOf(sms())

    private fun send(at: Long, parts: Int, networkBack: Boolean = false): List<PendingSms> {
        val claim = SmsQueue.claim(queue, at, networkBack)
        queue = claim.queue
        claim.due.forEach { queue = SmsQueue.started(queue, it.id, parts) }
        return claim.due
    }

    private fun outcome(attempt: Int, sent: Boolean, at: Long) =
        SmsQueue.outcome(queue, 1, attempt, sent, at).also { queue = it.first }.second

    @Test fun `due parti fallite valgono un solo nuovo tentativo`() {
        assertEquals(1, send(0, parts = 3).size)
        assertEquals(0, send(0, parts = 3).size)
        assertEquals(SmsQueue.Result.PENDING, outcome(1, false, 0))
        assertEquals(SmsQueue.Result.PENDING, outcome(1, true, 0))
        assertEquals(SmsQueue.Result.RETRY, outcome(1, false, 0))
        assertEquals(SmsQueue.Result.PENDING, outcome(1, false, 0))
        assertEquals(0, send(59_000, parts = 3).size)
        assertEquals(1, send(MINUTE, parts = 3).size)
        // Un esito in ritardo del primo tentativo non tocca il secondo.
        assertEquals(SmsQueue.Result.PENDING, outcome(1, false, MINUTE))
        repeat(2) { assertEquals(SmsQueue.Result.PENDING, outcome(2, true, MINUTE)) }
        assertEquals(SmsQueue.Result.SENT, outcome(2, true, MINUTE))
        assertTrue(queue.isEmpty())
    }

    @Test fun `riprova a 1, 5 e 15 minuti e scade`() {
        var now = 0L
        val waits = mutableListOf<Long>()
        while (true) {
            val attempt = send(now, parts = 1).single().attempt
            if (outcome(attempt, false, now) == SmsQueue.Result.FAILED) break
            waits += (queue.single().nextAt - now) / MINUTE
            now = queue.single().nextAt
        }
        assertEquals(listOf(1L, 5L, 15L, 15L, 15L), waits)
        assertTrue(queue.isEmpty())
    }

    @Test fun `spento a lungo, il vecchio SMS non parte`() {
        val claim = SmsQueue.claim(queue, 3 * HOUR, false)
        assertTrue(claim.due.isEmpty() && claim.queue.isEmpty())
        assertEquals(1, claim.expired.size)
    }

    @Test fun `il ritorno della rete anticipa solo chi aspetta`() {
        send(0, parts = 1)
        assertEquals(0, send(1_000, parts = 1, networkBack = true).size)
        outcome(1, false, 1_000)
        assertEquals(1, send(2_000, parts = 1, networkBack = true).size)
    }
}
