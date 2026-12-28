package it.guiduz.seniorcare.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.SosResult

/** Collega la Home al telefono: qui stanno gli effetti, la grafica sta in [HomeScreen]. */
@Composable
fun HomeRoute(settings: AppSettings, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val status by container.phoneMonitor.status.collectAsStateWithLifecycle()
    val sos by SosSession.shared.phase.collectAsStateWithLifecycle()
    val clock by rememberClock()
    val torch = rememberTorch()
    var prompt by remember { mutableStateOf<HomePrompt?>(null) }
    var whatsAppInstalled by remember { mutableStateOf(false) }
    var voiceAvailable by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        // Si torna qui anche dai pannelli di sistema e dopo aver installato o tolto app.
        container.phoneMonitor.refresh()
        SosSession.shared.dismissStale()
        whatsAppInstalled = Intents.whatsApp(context) != null
        voiceAvailable = Intents.speech(context).resolveActivity(context.packageManager) != null
        onPauseOrDispose {}
    }

    fun message(title: Int, body: Int = R.string.home_ask_family) {
        prompt = HomePrompt.Message(context.getString(title), context.getString(body))
    }

    fun setTorch(on: Boolean) = when {
        torch.on == null -> message(R.string.home_torch_missing)
        !torch.set(on) -> message(R.string.home_torch_failed, R.string.home_torch_failed_why)
        else -> Unit
    }

    fun openWhatsApp() {
        if (!context.openFirst(Intents.whatsApp(context))) message(R.string.home_whatsapp_missing)
    }
    fun openCamera() { if (!Intents.openCamera(context)) message(R.string.home_camera_missing) }
    fun openPhotos() { if (!Intents.openPhotos(context)) message(R.string.home_photos_missing) }

    fun onVoiceResult(candidates: List<String>) {
        when (val command = VoiceCommands.parse(candidates, settings.contacts)) {
            is VoiceCommand.Call -> prompt = HomePrompt.ConfirmCall(command.contact)
            is VoiceCommand.ChooseContact -> prompt = HomePrompt.ChooseContact(command.contacts)
            is VoiceCommand.Torch -> setTorch(command.on ?: (torch.on != true))
            VoiceCommand.Photos -> openPhotos()
            VoiceCommand.Camera -> openCamera()
            VoiceCommand.WhatsApp -> openWhatsApp()
            VoiceCommand.Help -> prompt = HomePrompt.ConfirmSos
            null -> prompt = HomePrompt.Message(
                context.getString(R.string.home_voice_unknown), voiceExamples(context, settings),
            )
        }
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            onVoiceResult(it.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty())
        }
    }

    val contactName = settings.primaryContact?.name
    if (sos != SosPhase.Idle) {
        ActiveSosScreen(sos, contactName)
        return
    }
    when (val current = prompt) {
        is HomePrompt.ConfirmCall -> ConfirmCallScreen(
            current.contact,
            onCall = {
                prompt = null
                if (!container.phoneActions.call(current.contact.phone)) {
                    prompt = HomePrompt.Message(
                        context.getString(R.string.home_call_failed, current.contact.name),
                        context.getString(R.string.home_call_failed_why),
                    )
                }
            },
            onCancel = { prompt = null },
        )
        is HomePrompt.ChooseContact -> ChooseContactScreen(
            current.contacts,
            onChoose = { prompt = HomePrompt.ConfirmCall(it) },
            onCancel = { prompt = null },
        )
        HomePrompt.ConfirmSos -> ConfirmSosScreen(
            contactName,
            onConfirm = { prompt = null; startSos(context) },
            onCancel = { prompt = null },
        )
        is HomePrompt.Message -> MessageScreen(current.title, current.body) { prompt = null }
        null -> HomeScreen(
            HomeUiState(
                clock = clock,
                battery = batteryState(status, settings),
                notice = homeNotice(status, settings),
                contacts = settings.contacts,
                torchOn = torch.on,
                whatsAppInstalled = whatsAppInstalled,
                voiceAvailable = voiceAvailable,
            ),
            HomeCallbacks(
                onContact = { prompt = HomePrompt.ConfirmCall(it) },
                onFixNotice = {
                    val opened = when (it) {
                        HomeNotice.AIRPLANE -> Intents.openAirplaneMode(context)
                        HomeNotice.OFFLINE -> Intents.openInternet(context)
                        HomeNotice.RINGER, HomeNotice.DO_NOT_DISTURB -> restoreRingerOrOpenSettings(context)
                    }
                    if (!opened) message(R.string.home_settings_missing)
                },
                onSos = { startSos(context) },
                onSosAccessible = { prompt = HomePrompt.ConfirmSos },
                onTorch = { setTorch(torch.on != true) },
                onWhatsApp = ::openWhatsApp,
                onCamera = ::openCamera,
                onPhotos = ::openPhotos,
                onVoice = {
                    runCatching { voice.launch(Intents.speech(context)) }
                        .onFailure { message(R.string.home_voice_failed) }
                },
                onFamily = onOpenSetup,
            ),
        )
    }
}

fun startSos(context: Context) {
    val container = context.container
    SosSession.shared.start(container.scope) { container.phoneActions.triggerSos() }
}

/** Vero se la chiamata SOS è ancora in piedi: ripeterla farebbe cadere o raddoppiare la prima. */
@SuppressLint("MissingPermission") // senza READ_PHONE_STATE resta il messaggio
private fun returnToOngoingCall(context: Context, phase: SosPhase): Boolean {
    if ((phase as? SosPhase.Done)?.result != SosResult.CALLING) return false
    // Fra la richiesta e il cambio di modalità audio passa qualche secondo.
    val justStarted = SystemClock.elapsedRealtime() - phase.at < CALL_SETUP_MS
    val busy = context.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL
    if (!justStarted && !busy) return false
    runCatching { context.getSystemService(TelecomManager::class.java).showInCallScreen(false) }
    Toast.makeText(context.applicationContext, R.string.home_sos_call_ongoing, Toast.LENGTH_LONG).show()
    return true
}

private const val CALL_SETUP_MS = 8_000L

/** Falso solo se non si apre nemmeno la schermata di sistema. */
fun restoreRingerOrOpenSettings(context: Context): Boolean {
    val monitor = context.container.phoneMonitor
    return monitor.restoreRinger() || Intents.openSound(context, monitor.status.value.doNotDisturb)
}

@Composable
fun ActiveSosScreen(phase: SosPhase, contactName: String?) {
    val context = LocalContext.current
    LaunchedEffect(phase) {
        // Il tastierino copre la nostra schermata: solo un Toast resta visibile sopra.
        val hint = when ((phase as? SosPhase.Done)?.result) {
            SosResult.DIALER_112 -> context.getString(R.string.home_sos_dialer)
            SosResult.DIALER_CONTACT -> context.getString(R.string.home_sos_dialer_contact, contactName.orEmpty())
            else -> return@LaunchedEffect
        }
        Toast.makeText(context.applicationContext, hint, Toast.LENGTH_LONG).show()
    }
    SosScreen(
        phase, contactName,
        onRetry = { if (!returnToOngoingCall(context, phase)) startSos(context) },
        onOpen112 = { Intents.openDialer112(context) },
        onClose = SosSession.shared::dismiss,
    )
}

private fun voiceExamples(context: Context, settings: AppSettings) =
    settings.contacts.firstOrNull()?.let { context.getString(R.string.home_voice_examples, it.name) }
        ?: context.getString(R.string.home_voice_examples_no_contacts)
