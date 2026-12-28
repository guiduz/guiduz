package it.guiduz.seniorcare.guard

import kotlinx.serialization.Serializable

/** Oltre [lifetime] l'avviso non sarebbe più vero, o farebbe più danno che bene. */
internal enum class SmsKind(val lifetime: Long) {
    BATTERY(HOUR), INACTIVITY(HOUR), SOS(2 * HOUR), TEST(2 * MINUTE)
}

/** Un SMS per un destinatario, in coda finché la rete non conferma l'invio. */
@Serializable
internal data class PendingSms(
    val id: Long,
    /** Comune agli SMS dello stesso avviso verso destinatari diversi. */
    val batch: Long,
    val kind: SmsKind,
    val name: String,
    val phone: String,
    val text: String,
    val createdAt: Long,
    /** Prossimo tentativo; durante l'invio, momento in cui si smette di aspettare l'esito. */
    val nextAt: Long = createdAt,
    val attempt: Int = 0,
    val sending: Boolean = false,
    val partsLeft: Int = 0,
    val partFailed: Boolean = false,
) {
    val expiresAt get() = createdAt + kind.lifetime
}

internal object SmsQueue {
    private const val OUTCOME_TIMEOUT = 10 * MINUTE

    class Claim(val queue: List<PendingSms>, val due: List<PendingSms>, val expired: List<PendingSms>)

    /** Prenota gli SMS da inviare adesso. [networkBack] anticipa quelli in attesa di riprovare. */
    fun claim(queue: List<PendingSms>, now: Long, networkBack: Boolean): Claim {
        val (ready, waiting) = queue.partition {
            now >= it.nextAt || now < it.createdAt || (networkBack && !it.sending)
        }
        val (expired, valid) = ready.partition { now >= it.expiresAt }
        val due = valid.map {
            it.copy(attempt = it.attempt + 1, sending = true, partsLeft = 0, partFailed = false, nextAt = now + OUTCOME_TIMEOUT)
        }
        return Claim(waiting + due, due, expired)
    }

    fun started(queue: List<PendingSms>, id: Long, parts: Int) =
        queue.map { if (it.id == id) it.copy(partsLeft = parts) else it }

    enum class Result { PENDING, SENT, RETRY, FAILED }

    /**
     * Esito di una parte. Si decide solo quando sono arrivati tutti: due parti fallite dello
     * stesso SMS valgono un solo nuovo tentativo, non due copie.
     */
    fun outcome(queue: List<PendingSms>, id: Long, attempt: Int, sent: Boolean, now: Long): Pair<List<PendingSms>, Result> {
        val sms = queue.firstOrNull { it.id == id && it.attempt == attempt && it.sending && it.partsLeft > 0 }
            ?: return queue to Result.PENDING
        val updated = sms.copy(partsLeft = sms.partsLeft - 1, partFailed = sms.partFailed || !sent)
        fun replace(with: PendingSms) = queue.map { if (it.id == id) with else it }
        val retryAt = now + when (attempt) { 1 -> 1; 2 -> 5; else -> 15 } * MINUTE
        return when {
            updated.partsLeft > 0 -> replace(updated) to Result.PENDING
            !updated.partFailed -> queue - sms to Result.SENT
            retryAt >= sms.expiresAt -> queue - sms to Result.FAILED
            else -> replace(updated.copy(sending = false, nextAt = retryAt)) to Result.RETRY
        }
    }
}
