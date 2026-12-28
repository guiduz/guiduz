package it.guiduz.seniorcare.home

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val MAX_MS = 15_000L
private const val REPEATS = 3

private val AlarmAudio = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ALARM)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()

/**
 * Campanello, vibrazione e, se [speech] non è nullo, la frase letta lentamente. Si ripete poche
 * volte e finisce da solo; annullando la coroutine tutto tace e si rilascia.
 */
suspend fun playAlert(context: Context, speech: String?) {
    val audio = context.getSystemService(AudioManager::class.java)
    val vibrator = context.getSystemService(Vibrator::class.java)
    val chime = runCatching(::chimeTrack).getOrNull()
    val speaker = speech?.let { Speaker(context.applicationContext) }
    try {
        withTimeoutOrNull(MAX_MS) {
            repeat(REPEATS) {
                // Durante una telefonata il campanello coprirebbe la voce di chi parla.
                if (audio.mode != AudioManager.MODE_NORMAL) return@withTimeoutOrNull
                // Un guasto audio non deve togliere l'avviso scritto.
                runCatching { chime?.run { stop(); reloadStaticData(); play() } }
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 200, 300), -1))
                delay(1_200)
                if (speech != null) speaker?.say(speech)
                delay(1_500)
            }
        }
    } finally {
        chime?.release()
        speaker?.release()
        vibrator?.cancel()
    }
}

/** Voce di sistema; se manca l'italiano o il motore, [say] ritorna senza dire nulla. */
private class Speaker(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val engine = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
    private var prepared: Boolean? = null

    suspend fun say(text: String) {
        val usable = prepared ?: prepare().also { prepared = it }
        if (!usable) return
        val finished = CompletableDeferred<Unit>()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) { finished.complete(Unit) }
            @Deprecated("Astratto nella classe base")
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(id: String?) { finished.complete(Unit) }
        })
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "alert") == TextToSpeech.SUCCESS) {
            finished.await()
        }
    }

    private suspend fun prepare(): Boolean {
        if (withTimeoutOrNull(3_000) { ready.await() } != true) return false
        if (engine.setLanguage(Locale.ITALY) < TextToSpeech.LANG_AVAILABLE) return false
        engine.setAudioAttributes(AlarmAudio)
        engine.setSpeechRate(0.8f)
        return true
    }

    fun release() { runCatching { engine.stop(); engine.shutdown() } }
}

/** Due note medie (da anziani si perdono prima gli acuti), sintetizzate: nessun file, sempre uguali. */
private fun chimeTrack(): AudioTrack {
    val rate = 22_050
    val noteLength = rate * 45 / 100
    val samples = ShortArray(noteLength * 2) { i ->
        val frequency = if (i < noteLength) 660.0 else 880.0
        val t = (i % noteLength) / rate.toDouble()
        val attack = (t / 0.01).coerceAtMost(1.0)
        (sin(2 * PI * frequency * t) * attack * exp(-5 * t) * Short.MAX_VALUE * 0.9).toInt().toShort()
    }
    return AudioTrack.Builder()
        .setAudioAttributes(AlarmAudio)
        .setAudioFormat(
            AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
        )
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(samples.size * 2)
        .build()
        .also { it.write(samples, 0, samples.size) }
}
