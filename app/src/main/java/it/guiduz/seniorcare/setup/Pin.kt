package it.guiduz.seniorcare.setup

import it.guiduz.seniorcare.core.AppSettings
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class PinSecret(val hash: String, val salt: String)

/** Calcolo volutamente lento: va chiamato fuori dal thread principale. */
object PinHasher {
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16

    fun isValid(pin: String) = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun create(pin: String, random: SecureRandom = SecureRandom()): PinSecret {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        return PinSecret(encode(derive(pin, salt)), encode(salt))
    }

    fun verify(pin: String, secret: PinSecret): Boolean = runCatching {
        val decoder = Base64.getDecoder()
        MessageDigest.isEqual(derive(pin, decoder.decode(secret.salt)), decoder.decode(secret.hash))
    }.getOrDefault(false)

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 6
}

val AppSettings.pinSecret: PinSecret?
    get() = pinHash?.let { PinSecret(it, pinSalt.orEmpty()) }

fun AppSettings.withPin(secret: PinSecret) = copy(pinHash = secret.hash, pinSalt = secret.salt)

/** Errori consecutivi sul PIN. È salvata su disco, così riavviare l'app non azzera l'attesa. */
@Serializable
data class PinAttempts(val failures: Int = 0, val lockedUntil: Long = 0) {
    fun remainingMillis(now: Long): Long =
        (lockedUntil - now).coerceIn(0, waitFor(failures))

    /** Se l'orologio è tornato indietro, l'attesa riparte da [now] invece di durare fino alla vecchia data. */
    fun rebased(now: Long): PinAttempts {
        val wait = waitFor(failures)
        return if (lockedUntil - now > wait) copy(lockedUntil = now + wait) else this
    }

    fun afterFailure(now: Long): PinAttempts {
        val count = failures + 1
        return PinAttempts(count, waitFor(count).let { if (it == 0L) 0 else now + it })
    }

    private fun waitFor(count: Int): Long =
        if (count < FREE_ATTEMPTS) 0
        else (FIRST_WAIT shl (count - FREE_ATTEMPTS).coerceAtMost(10)).coerceAtMost(MAX_WAIT)

    companion object {
        const val FREE_ATTEMPTS = 5
        const val FIRST_WAIT = 30_000L
        const val MAX_WAIT = 3_600_000L
    }
}
