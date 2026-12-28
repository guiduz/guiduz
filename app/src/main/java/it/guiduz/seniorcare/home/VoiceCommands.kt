package it.guiduz.seniorcare.home

import it.guiduz.seniorcare.core.TrustedContact
import java.text.Normalizer

sealed interface VoiceCommand {
    data class Call(val contact: TrustedContact) : VoiceCommand
    data class ChooseContact(val contacts: List<TrustedContact>) : VoiceCommand

    /** [on] nullo se la persona ha detto solo "torcia": si inverte lo stato attuale. */
    data class Torch(val on: Boolean? = null) : VoiceCommand
    data object Photos : VoiceCommand
    data object Camera : VoiceCommand
    data object WhatsApp : VoiceCommand
    data object Help : VoiceCommand
}

/** Riconosce poche parole intere: meglio chiedere di ripetere che indovinare. */
object VoiceCommands {
    private val CALL = setOf("chiama", "chiamami", "chiamare", "chiamo", "telefona", "telefonare", "telefono")
    private val HELP = setOf("aiuto", "aiutami", "aiutatemi", "soccorso", "sos", "emergenza", "112", "118")
    private val TORCH = setOf("torcia", "luce", "pila")
    private val WHATSAPP = setOf("whatsapp", "whats", "messaggio", "messaggi")
    private val CAMERA = setOf("fotocamera", "scatta", "fotografa", "fotografare", "fotografica")
    private val PHOTOS = setOf("foto", "fotografie", "fotografia")
    private val TAKE = setOf("fai", "fare", "faccio")
    private val PARTICLES = setOf("di", "de", "del", "della", "il", "la", "lo", "e", "a", "al", "da", "mio", "mia")

    /** [candidates] in ordine di probabilità; vince il primo comprensibile. Null se nessuno lo è. */
    fun parse(candidates: List<String>, contacts: List<TrustedContact>): VoiceCommand? =
        candidates.firstNotNullOfOrNull { parseOne(words(it), contacts) }

    private fun parseOne(said: List<String>, contacts: List<TrustedContact>): VoiceCommand? {
        fun has(set: Set<String>) = said.any { it in set }

        val contact = matchContact(said, contacts)
        // Un contatto può chiamarsi "Luce": vale il nome se detto da solo o dopo "chiama".
        val nameOnly = contacts.any { words(it.name) == said }
        return when {
            contact != null && (nameOnly || has(CALL)) -> contact
            has(HELP) -> VoiceCommand.Help
            has(TORCH) -> VoiceCommand.Torch(
                when {
                    said.any { it == "spegni" || it == "spegnere" } -> false
                    said.any { it == "accendi" || it == "accendere" } -> true
                    else -> null
                },
            )
            has(WHATSAPP) -> VoiceCommand.WhatsApp
            has(CAMERA) || (has(PHOTOS) && has(TAKE)) -> VoiceCommand.Camera
            has(PHOTOS) -> VoiceCommand.Photos
            else -> contact
        }
    }

    private fun matchContact(said: List<String>, contacts: List<TrustedContact>): VoiceCommand? {
        val spoken = said.toSet() - PARTICLES
        val scored = contacts.map { it to (words(it.name).toSet() - PARTICLES) }
            .map { (contact, name) -> Match(contact, name.count { it in spoken }, name.size) }
            .filter { it.hits > 0 }
        val best = scored.filter { it.hits == scored.maxOf(Match::hits) }
        // "Maria" indica la Maria senza cognome, anche se esiste "Maria Rossi".
        val chosen = best.filter { it.hits == it.size }.ifEmpty { best }.map(Match::contact)
        return when (chosen.size) {
            0 -> null
            1 -> VoiceCommand.Call(chosen.single())
            else -> VoiceCommand.ChooseContact(chosen)
        }
    }

    private class Match(val contact: TrustedContact, val hits: Int, val size: Int)

    private fun words(text: String): List<String> =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
}
