package it.guiduz.seniorcare.core

/** Confronto di numeri scritti in modi diversi: "+39 333 1234567", "0039333…", "333-1234567". */
object PhoneNumbers {
    private const val DEFAULT_COUNTRY = "+39"

    fun normalize(raw: String): String {
        val trimmed = raw.trim().removePrefix("tel:")
        val digits = trimmed.filter { it in '0'..'9' }
        return when {
            digits.isEmpty() -> ""
            trimmed.startsWith("+") -> "+$digits"
            digits.startsWith("00") -> "+" + digits.drop(2)
            // Numeri brevi (112, 4xxxx) non hanno prefisso internazionale.
            digits.length <= 5 -> digits
            else -> DEFAULT_COUNTRY + digits
        }
    }

    fun same(a: String, b: String): Boolean {
        val na = normalize(a)
        return na.isNotEmpty() && na == normalize(b)
    }
}

fun List<TrustedContact>.findByNumber(number: String): TrustedContact? =
    firstOrNull { PhoneNumbers.same(it.phone, number) }
