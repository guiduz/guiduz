package it.guiduz.seniorcare.home

import it.guiduz.seniorcare.core.TrustedContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandsTest {
    private fun contact(name: String) = TrustedContact(name, name, "333")
    private val maria = contact("Maria")
    private val nicolo = contact("Nicolò")
    private val lucaRossi = contact("Luca Rossi")
    private val lucaBianchi = contact("Luca Bianchi")
    private val contacts = listOf(maria, nicolo, lucaRossi, lucaBianchi)

    private fun parse(vararg said: String, among: List<TrustedContact> = contacts) =
        VoiceCommands.parse(said.toList(), among)

    @Test fun `nome da solo, con chiama, maiuscole e accenti`() {
        assertEquals(VoiceCommand.Call(maria), parse("Maria"))
        assertEquals(VoiceCommand.Call(maria), parse("chiama MARIA per favore"))
        assertEquals(VoiceCommand.Call(nicolo), parse("nicolo"))
        assertEquals(VoiceCommand.Call(nicolo), parse("chiama Nicolò"))
    }

    @Test fun `solo parole intere`() {
        assertNull(parse("marianna"))
        assertNull(parse("fotosintesi"))
        assertNull(parse(""))
        assertNull(VoiceCommands.parse(emptyList(), contacts))
    }

    @Test fun `ambiguita fra contatti`() {
        assertEquals(VoiceCommand.ChooseContact(listOf(lucaRossi, lucaBianchi)), parse("chiama Luca"))
        assertEquals(VoiceCommand.Call(lucaBianchi), parse("chiama Luca Bianchi"))
        assertEquals(VoiceCommand.Call(maria), parse("Maria", among = listOf(contact("Maria Rossi"), maria)))
    }

    @Test fun `le particelle non bastano a riconoscere un nome`() {
        assertNull(parse("di la", among = listOf(contact("Anna De La Cruz"))))
    }

    @Test fun `comandi`() {
        assertEquals(VoiceCommand.Torch(), parse("torcia"))
        assertEquals(VoiceCommand.Torch(true), parse("accendi la luce"))
        assertEquals(VoiceCommand.Torch(false), parse("spegni la torcia"))
        assertEquals(VoiceCommand.Photos, parse("fammi vedere le foto"))
        assertEquals(VoiceCommand.Camera, parse("fotocamera"))
        assertEquals(VoiceCommand.Camera, parse("fai una foto"))
        assertEquals(VoiceCommand.WhatsApp, parse("WhatsApp"))
        assertEquals(VoiceCommand.WhatsApp, parse("whats app"))
        assertEquals(VoiceCommand.WhatsApp, parse("messaggi"))
    }

    @Test fun `aiuto e soccorso`() {
        listOf("aiuto", "Aiuto!", "soccorso", "chiama aiuto", "chiama il 112")
            .forEach { assertEquals(it, VoiceCommand.Help, parse(it)) }
    }

    @Test fun `foto di Maria apre le foto, chiama Luce chiama Luce`() {
        assertEquals(VoiceCommand.Photos, parse("foto di Maria"))
        val luce = contact("Luce Verdi")
        assertEquals(VoiceCommand.Torch(), parse("luce", among = listOf(luce)))
        assertEquals(VoiceCommand.Call(luce), parse("chiama luce", among = listOf(luce)))
    }

    @Test fun `vince il primo candidato comprensibile`() {
        assertEquals(VoiceCommand.Call(maria), parse("mah ria", "Maria", "torcia"))
    }
}
