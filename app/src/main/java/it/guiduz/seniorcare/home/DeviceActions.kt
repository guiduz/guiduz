package it.guiduz.seniorcare.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleStartEffect
import it.guiduz.seniorcare.R
import java.time.ZonedDateTime

/** Apre il primo intent che il telefono sa gestire. Falso se nessuno. */
fun Context.openFirst(vararg intents: Intent?): Boolean = intents.filterNotNull().any {
    // Oltre ad ActivityNotFoundException, alcuni produttori proteggono le proprie schermate.
    runCatching { startActivity(it) }.isSuccess
}

object Intents {
    private val whatsApp = listOf("com.whatsapp", "com.whatsapp.w4b")

    fun whatsApp(context: Context): Intent? =
        whatsApp.firstNotNullOfOrNull(context.packageManager::getLaunchIntentForPackage)

    fun openCamera(context: Context) =
        context.openFirst(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))

    fun openPhotos(context: Context) = context.openFirst(
        context.packageManager.getLaunchIntentForPackage("com.google.android.apps.photos"),
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*"),
    )

    fun openDialer112(context: Context) =
        context.openFirst(Intent(Intent.ACTION_DIAL, "tel:112".toUri()))

    fun openAirplaneMode(context: Context) = context.openFirst(
        Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS),
    )

    fun openInternet(context: Context) = context.openFirst(
        Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY), Intent(Settings.ACTION_WIRELESS_SETTINGS),
    )

    fun openSound(context: Context, doNotDisturb: Boolean) = context.openFirst(
        // Azione non esposta nell'SDK ma presente da Android 6; le altre sono la riserva.
        if (doNotDisturb) Intent("android.settings.ZEN_MODE_SETTINGS") else null,
        if (doNotDisturb) Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS) else null,
        if (doNotDisturb) null else Intent(Settings.Panel.ACTION_VOLUME),
        Intent(Settings.ACTION_SOUND_SETTINGS),
    )

    fun speech(context: Context): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        .putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.home_voice_prompt))
}

/** Ora corrente, aggiornata allo scoccare del minuto e ai cambi di ora, fuso o formato. */
@Composable
fun rememberClock(): State<ClockText> {
    val context = LocalContext.current
    fun read() = clockText(ZonedDateTime.now(), DateFormat.is24HourFormat(context))
    val clock = remember { mutableStateOf(read()) }
    LifecycleStartEffect(context) {
        clock.value = read()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { clock.value = read() }
        }
        val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    return clock
}

/** Torcia con lo stato vero: può accenderla o spegnerla anche il sistema o un'altra app. */
class Torch(context: Context) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val cameraId: String? = runCatching {
        manager.cameraIdList.firstOrNull {
            val info = manager.getCameraCharacteristics(it)
            info[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true &&
                info[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    /** Null se manca il flash. */
    var on by mutableStateOf(if (cameraId == null) null else false)
        private set

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id == cameraId) on = enabled
        }
        override fun onTorchModeUnavailable(id: String) {
            if (id == cameraId) on = false
        }
    }

    fun set(enabled: Boolean): Boolean =
        runCatching { manager.setTorchMode(cameraId!!, enabled) }.isSuccess

    fun observe() {
        if (cameraId != null) manager.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun stopObserving() {
        if (cameraId != null) manager.unregisterTorchCallback(callback)
    }
}

@Composable
fun rememberTorch(): Torch {
    val context = LocalContext.current
    val torch = remember { Torch(context.applicationContext) }
    DisposableEffect(torch) {
        torch.observe()
        onDispose { torch.stopObserving() }
    }
    return torch
}
