package it.guiduz.seniorcare.setup

import it.guiduz.seniorcare.core.TrustedContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactRulesTest {
    private val maria = TrustedContact("m", "Maria", "+39 333 1234567", isCaregiver = true)
    private val luca = TrustedContact("l", "Luca", "347 7654321")
    private val rita = TrustedContact("r", "Rita", "06 1234567")
    private val all = listOf(maria, luca, rita)
    private fun List<TrustedContact>.ids() = joinToString("") { it.id }

    @Test fun `numeri validi e non validi`() {
        listOf("333 1234567", "+39 06-1234567", "0041 79 123 45 67", "(02) 123456")
            .forEach { assertTrue(it, ContactRules.isValidPhone(it)) }
        listOf("", "112", "333", "33312abc67", "333+1234567", "+391234567890123456")
            .forEach { assertFalse(it, ContactRules.isValidPhone(it)) }
    }

    @Test fun `riconosce i fissi solo in Italia`() {
        assertTrue(ContactRules.looksLandline("06 1234567"))
        assertTrue(ContactRules.looksLandline("+39 011 1234567"))
        assertFalse(ContactRules.looksLandline("333 1234567"))
        assertFalse(ContactRules.looksLandline("+41 22 123 45 67"))
        assertFalse(ContactRules.looksLandline("06"))
    }

    @Test fun `trova un duplicato scritto in modo diverso`() {
        val draft = ContactDraft(name = "Mary", phone = "0039 3331234567")
        assertEquals(setOf(ContactError.PHONE_DUPLICATE), ContactRules.validate(draft, all))
    }

    @Test fun `modificare una persona non la fa risultare doppia`() {
        assertTrue(ContactRules.validate(maria.toDraft(), all).isEmpty())
    }

    @Test fun `segnala insieme nome e numero mancanti`() {
        val errors = ContactRules.validate(ContactDraft(name = "  "), all)
        assertEquals(setOf(ContactError.NAME_MISSING, ContactError.PHONE_INVALID), errors)
    }

    @Test fun `aggiunge in fondo, modifica sul posto, elimina`() {
        assertEquals("mlrn", all.upsert(TrustedContact("n", "Nino", "3")).ids())
        val renamed = all.upsert(luca.copy(name = "Luca B."))
        assertEquals("mlr", renamed.ids())
        assertEquals("Luca B.", renamed[1].name)
        assertEquals("mr", all.without("l").ids())
    }

    @Test fun `riconosce quando sparisce l'ultimo familiare`() {
        assertTrue(losesLastCaregiver(all, all.without("m")))
        assertTrue(losesLastCaregiver(all, all.upsert(maria.copy(isCaregiver = false))))
        assertFalse(losesLastCaregiver(all, all.without("l")))
        assertFalse(losesLastCaregiver(listOf(luca), emptyList()))
    }

    @Test fun `sposta di un posto e si ferma ai bordi`() {
        assertEquals("lmr", all.move("l", up = true).ids())
        assertEquals("mrl", all.move("l", up = false).ids())
        assertEquals("mlr", all.move("m", up = true).ids())
        assertEquals("mlr", all.move("r", up = false).ids())
        assertEquals("mlr", all.move("assente", up = false).ids())
    }
}
