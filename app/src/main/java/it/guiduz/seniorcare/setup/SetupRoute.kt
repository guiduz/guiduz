package it.guiduz.seniorcare.setup

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.guard.GuardianService
import it.guiduz.seniorcare.home.AlertActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Salvataggi nello scope dell'app, così uscire subito dopo una modifica non la annulla.
 * Sul thread principale restano nell'ordine in cui sono stati chiesti.
 */
class SetupActions(private val container: AppContainer, private val onExit: () -> Unit) {
    fun update(transform: (AppSettings) -> AppSettings) {
        container.scope.launch(Dispatchers.Main.immediate) { container.settings.update(transform) }
    }

    fun updateContacts(transform: (List<TrustedContact>) -> List<TrustedContact>) {
        container.scope.launch(Dispatchers.Main.immediate) {
            container.settings.update { it.copy(contacts = transform(it.contacts)) }
            container.context.deleteOrphanPhotos(container.settings.current().contacts)
        }
    }

    fun activate() {
        container.scope.launch(Dispatchers.Main.immediate) {
            container.settings.update { it.copy(setupCompleted = true) }
            GuardianService.start(container.context)
            onExit()
        }
    }
}

@Composable
fun SetupRoute(settings: AppSettings, onExit: () -> Unit) {
    val container = LocalContext.current.container
    val exit by rememberUpdatedState(onExit)
    val actions = remember(container) { SetupActions(container) { exit() } }
    SetupTheme {
        if (settings.setupCompleted) LockedSettings(settings, actions) { exit() } else SetupWizard(settings, actions)
    }
}

private const val TRIP_LIMIT = 5 * 60_000L
private const val TRIP_START_LIMIT = 3_000L

@Composable
private fun LockedSettings(settings: AppSettings, actions: SetupActions, onExit: () -> Unit) {
    var unlocked by rememberSaveable { mutableStateOf(settings.pinHash == null) }
    // Fino a quando si può rientrare senza PIN da una schermata aperta dalle impostazioni stesse.
    var tripUntil by rememberSaveable { mutableLongStateOf(0L) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            val now = SystemClock.elapsedRealtime()
            // L'anziano che riapre l'app deve trovare la Home con l'SOS, non la richiesta del PIN.
            fun leave() {
                unlocked = false
                onExit()
            }
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val rotating = context.findActivity()?.isChangingConfigurations == true
                    if (!rotating && now > tripUntil) leave()
                }
                Lifecycle.Event.ON_START -> if (tripUntil in 1..<now) leave()
                Lifecycle.Event.ON_RESUME -> tripUntil = 0
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Se la schermata esterna non si è aperta siamo ancora in primo piano: il lasciapassare decade.
    LaunchedEffect(tripUntil) {
        if (tripUntil > 0) {
            delay(TRIP_START_LIMIT)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) tripUntil = 0
        }
    }

    val secret = settings.pinSecret
    if (!unlocked && secret != null) {
        BackHandler(onBack = onExit)
        PinGate(secret, onUnlock = { unlocked = true }, onBack = onExit)
    } else {
        CompositionLocalProvider(LocalBeforeLeaving provides { tripUntil = SystemClock.elapsedRealtime() + TRIP_LIMIT }) {
            SettingsRoute(settings, actions, onExit)
        }
    }
}

@Composable
private fun SettingsRoute(settings: AppSettings, actions: SetupActions, onExit: () -> Unit) {
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    val permissions = rememberPermissionController()
    val back = { section = null }
    BackHandler { if (section == null) onExit() else back() }

    val open = section
    if (open == null) {
        SettingsList(settings, permissions.states.missing().size, { section = it }, onExit)
        return
    }
    val title = stringResource(open.title)
    when (open) {
        SettingsSection.PEOPLE -> PeopleRoute(settings.contacts, actions::updateContacts) { list ->
            SetupPage(title, back) {
                var name by rememberSaveable { mutableStateOf(settings.ownerName) }
                OwnerNameField(name) { typed ->
                    name = typed
                    if (typed.isNotBlank()) actions.update { it.copy(ownerName = typed.trim()) }
                }
                list()
            }
        }
        SettingsSection.PIN -> PinSetupPage(
            title, null, R.string.setup_save, back,
            onSecret = { secret ->
                actions.update { it.withPin(secret) }
                back()
            },
        )
        else -> SetupPage(title, back) {
            when (open) {
                SettingsSection.BATTERY -> BatterySection(settings, actions::update)
                SettingsSection.RINGER -> RingerSection(settings, actions::update)
                SettingsSection.UNKNOWN -> UnknownSection(settings, actions::update)
                SettingsSection.INTERNET -> InternetSection(settings, actions::update)
                SettingsSection.INACTIVITY -> InactivitySection(settings, actions::update)
                SettingsSection.SMS -> SmsRoute(settings, actions::update)
                SettingsSection.VOICE -> VoiceSection(settings, actions::update)
                SettingsSection.DND -> DndSection(settings.caregivers)
                SettingsSection.PERMISSIONS -> PermissionSection(permissions)
                SettingsSection.DIARY -> DiaryRoute()
                SettingsSection.TRY -> TryRoute()
                SettingsSection.PEOPLE, SettingsSection.PIN -> Unit
            }
        }
    }
}

@Composable
private fun ColumnScope.DiaryRoute() {
    val container = LocalContext.current.container
    val events by remember { container.eventLog.events }.collectAsState(null)
    events?.let { DiarySection(it, System.currentTimeMillis(), ZoneId.systemDefault()) }
}

@Composable
private fun ColumnScope.TryRoute() {
    val context = LocalContext.current
    val beforeLeaving = LocalBeforeLeaving.current
    TrySection { kind ->
        beforeLeaving()
        context.openFirst(AlertActivity.intent(context, kind, preview = true))
    }
}
