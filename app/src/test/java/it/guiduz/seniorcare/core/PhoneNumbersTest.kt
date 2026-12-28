package it.guiduz.seniorcare.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumbersTest {
    @Test fun `formati diversi dello stesso numero coincidono`() {
        listOf("+39 333 1234567", "0039333-1234567", "333 123 4567", "tel:+393331234567").forEach {
            assertTrue(it, PhoneNumbers.same(it, "3331234567"))
        }
    }

    @Test fun `numero mobile che inizia per 39 non perde cifre`() {
        assertEquals("+393931234567", PhoneNumbers.normalize("393 1234567"))
    }

    @Test fun `numeri diversi, vuoti o anonimi non coincidono`() {
        assertFalse(PhoneNumbers.same("3331234567", "3331234568"))
        assertFalse(PhoneNumbers.same("+443331234567", "3331234567"))
        assertFalse(PhoneNumbers.same("", ""))
    }

    @Test fun `i numeri brevi restano invariati`() = assertEquals("112", PhoneNumbers.normalize("112"))
}
