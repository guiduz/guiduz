package it.guiduz.seniorcare.guard

import android.content.Context
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AppSettings
import java.text.Normalizer
import java.util.Locale

/** Testi degli SMS ai familiari. */
internal class SmsTexts(private val context: Context, settings: AppSettings) {
    private val sender = settings.ownerName.trim().let {
        if (it.isEmpty()) context.getString(R.string.app_name) else context.getString(R.string.sms_sender, it)
    }

    fun battery(percent: Int) = text(R.string.sms_battery, sender, percent)
    fun inactivity(hours: Long) = text(R.string.sms_inactivity, sender, hours)
    fun sos() = text(R.string.sms_sos, sender)

    fun location(latitude: Double, longitude: Double, accuracyMeters: Int, ageMinutes: Long): String {
        val link = String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", latitude, longitude)
        return if (ageMinutes < 2) text(R.string.sms_location, sender, accuracyMeters, link)
        else text(R.string.sms_location_old, sender, ageMinutes, link)
    }

    private fun text(id: Int, vararg args: Any) = toGsm7(context.getString(id, *args))
}

private const val GSM7 =
    "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡" +
        "ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà^{}\\[~]|€"
private val REPLACEMENTS = mapOf('È' to "E'", '’' to "'", '‘' to "'", '“' to "\"", '”' to "\"", '–' to "-", '—' to "-", '…' to "...")

/**
 * Un solo carattere fuori dall'alfabeto GSM dimezza la capienza di tutto l'SMS: si sostituisce con
 * l'equivalente semplice. Gli alfabeti non latini restano intatti, meglio due SMS che un nome illeggibile.
 */
internal fun toGsm7(text: String): String = buildString {
    Normalizer.normalize(text, Normalizer.Form.NFC).forEach { c ->
        val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).take(1)
        append(if (c in GSM7) c else REPLACEMENTS[c] ?: if (base in GSM7) base else c)
    }
}
