package it.guiduz.seniorcare.setup

import it.guiduz.seniorcare.core.PhoneNumbers
import it.guiduz.seniorcare.core.TrustedContact
import kotlinx.serialization.Serializable

/** Persona in corso di modifica: [id] è nullo finché non viene salvata. */
@Serializable
data class ContactDraft(
    val id: String? = null,
    val name: String = "",
    val phone: String = "",
    val photoPath: String? = null,
    val isCaregiver: Boolean = false,
) {
    fun toContact(id: String) = TrustedContact(id, name.trim(), phone.trim(), photoPath, isCaregiver)
}

fun TrustedContact.toDraft() = ContactDraft(id, name, phone, photoPath, isCaregiver)

enum class ContactError { NAME_MISSING, PHONE_INVALID, PHONE_DUPLICATE }

object ContactRules {
    private const val ALLOWED = "0123456789 +-()./\u00a0"

    /** I numeri brevi (112, 4xxxx) sono esclusi: non ricevono SMS e non sono persone. */
    fun isValidPhone(raw: String): Boolean {
        val phone = raw.trim()
        val normalized = PhoneNumbers.normalize(phone)
        return phone.all { it in ALLOWED } && phone.lastIndexOf('+') <= 0 &&
            normalized.startsWith("+") && normalized.length - 1 in 8..15
    }

    /** Solo per l'Italia, dove i cellulari iniziano per 3: altrove non si può dire. */
    fun looksLandline(raw: String): Boolean {
        val number = PhoneNumbers.normalize(raw)
        return isValidPhone(raw) && number.startsWith("+39") && number[3] != '3'
    }

    fun validate(draft: ContactDraft, others: List<TrustedContact>): Set<ContactError> = buildSet {
        if (draft.name.isBlank()) add(ContactError.NAME_MISSING)
        if (!isValidPhone(draft.phone)) {
            add(ContactError.PHONE_INVALID)
        } else if (others.any { it.id != draft.id && PhoneNumbers.same(it.phone, draft.phone) }) {
            add(ContactError.PHONE_DUPLICATE)
        }
    }
}

fun List<TrustedContact>.upsert(contact: TrustedContact): List<TrustedContact> =
    if (any { it.id == contact.id }) map { if (it.id == contact.id) contact else it } else this + contact

fun List<TrustedContact>.without(id: String): List<TrustedContact> = filterNot { it.id == id }

/** Vero se la modifica toglie l'ultimo familiare: niente più SMS, e l'SOS prepara solo il 112. */
fun losesLastCaregiver(before: List<TrustedContact>, after: List<TrustedContact>) =
    before.any { it.isCaregiver } && after.none { it.isCaregiver }

/** Sposta di un posto; ai bordi la lista resta com'è. */
fun List<TrustedContact>.move(id: String, up: Boolean): List<TrustedContact> {
    val from = indexOfFirst { it.id == id }
    val to = if (up) from - 1 else from + 1
    if (from < 0 || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
