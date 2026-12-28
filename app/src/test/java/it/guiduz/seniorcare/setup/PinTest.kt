package it.guiduz.seniorcare.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinTest {
    @Test fun `accetta solo da quattro a sei cifre`() {
        listOf("1234", "00000", "123456").forEach { assertTrue(it, PinHasher.isValid(it)) }
        listOf("", "123", "1234567", "12a4", "١٢٣٤").forEach { assertFalse(it, PinHasher.isValid(it)) }
    }

    @Test fun `riconosce solo il PIN giusto`() {
        val secret = PinHasher.create("4821")
        assertTrue(PinHasher.verify("4821", secret))
        assertFalse(PinHasher.verify("4822", secret))
        assertFalse(PinHasher.verify("", secret))
    }

    @Test fun `lo stesso PIN produce hash diversi`() {
        val a = PinHasher.create("4821")
        val b = PinHasher.create("4821")
        assertNotEquals(a.salt, b.salt)
        assertNotEquals(a.hash, b.hash)
    }

    @Test fun `un segreto rovinato non apre e non va in errore`() {
        assertFalse(PinHasher.verify("4821", PinSecret("???", "")))
    }

    @Test fun `quattro errori non bloccano, dal quinto l'attesa raddoppia fino a un'ora`() {
        var attempts = PinAttempts()
        repeat(4) { attempts = attempts.afterFailure(NOW) }
        assertEquals(0, attempts.remainingMillis(NOW))
        val waits = List(9) {
            attempts = attempts.afterFailure(NOW)
            attempts.remainingMillis(NOW) / 1000
        }
        assertEquals(listOf<Long>(30, 60, 120, 240, 480, 960, 1920, 3600, 3600), waits)
    }

    @Test fun `l'attesa finisce, ma l'errore seguente blocca di nuovo`() {
        val blocked = PinAttempts(failures = 4).afterFailure(NOW)
        assertEquals(0, blocked.remainingMillis(NOW + 30_000))
        assertEquals(60_000, blocked.afterFailure(NOW + 30_000).remainingMillis(NOW + 30_000))
    }

    @Test fun `portare indietro l'orologio non allunga l'attesa`() {
        val blocked = PinAttempts(failures = 4).afterFailure(NOW)
        val back = NOW - 86_400_000
        val rebased = blocked.rebased(back)
        assertEquals(listOf<Long>(30_000, 20_000, 0, 0), listOf(0, 10_000, 30_000, 60_000).map { rebased.remainingMillis(back + it) })
        // Senza salti dell'orologio, né durante l'attesa né dopo, non si riscrive nulla.
        listOf(0, 10_000, 30_000, 86_400_000).forEach { assertEquals(blocked, blocked.rebased(NOW + it)) }
        assertEquals(PinAttempts(3), PinAttempts(3).rebased(back))
    }

    private companion object { const val NOW = 1_800_000_000_000L }
}
