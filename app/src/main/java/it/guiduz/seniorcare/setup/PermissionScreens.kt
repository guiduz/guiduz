package it.guiduz.seniorcare.setup

import android.app.role.RoleManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.guiduz.seniorcare.R

class PermissionController(val states: List<PermissionState>, val request: (PermissionItem) -> Unit)

/** Cambia ogni volta che la schermata torna in primo piano: è il momento di rileggere lo stato di sistema. */
@Composable
fun rememberResumeCount(): Int {
    var count by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        count++
        onPauseOrDispose {}
    }
    return count
}

@Composable
fun rememberPermissionController(): PermissionController {
    val context = LocalContext.current
    val beforeLeaving = LocalBeforeLeaving.current
    val resumes = rememberResumeCount()
    var answers by remember { mutableIntStateOf(0) }
    var attempted by rememberSaveable { mutableStateOf(listOf<String>()) }
    var blocked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var rationaleBefore by rememberSaveable { mutableStateOf(false) }
    var askedAt by rememberSaveable { mutableLongStateOf(0L) }

    fun canExplain(item: PermissionItem) = context.findActivity()?.let { activity ->
        item.runtime.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
    } ?: false

    fun onAnswer() {
        answers++
        val item = PermissionItem.entries.find { it.name == asking } ?: return
        val elapsed = SystemClock.elapsedRealtime() - askedAt
        if (!context.isGranted(item) && isPermanentlyDenied(rationaleBefore, canExplain(item), elapsed)) {
            blocked = blocked + item.name
        }
        asking = null
    }

    val runtimeRequest = rememberLauncherForActivityResult(RequestMultiplePermissions()) { onAnswer() }
    val roleRequest = rememberLauncherForActivityResult(StartActivityForResult()) { onAnswer() }

    fun request(item: PermissionItem) {
        attempted = attempted + item.name
        asking = item.name
        rationaleBefore = canExplain(item)
        askedAt = SystemClock.elapsedRealtime()
        beforeLeaving()
        val asked = when {
            item.name in blocked -> false
            item.runtime.isNotEmpty() -> tryOpen { runtimeRequest.launch(item.runtime.toTypedArray()) }
            item == PermissionItem.CALL_SCREENING -> tryOpen {
                val roles = context.getSystemService(RoleManager::class.java)
                roleRequest.launch(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
            }
            else -> false
        }
        if (!asked) context.openFirst(*context.settingsIntents(item))
    }

    val states = remember(resumes, answers, attempted, blocked) {
        context.applicablePermissions().map {
            PermissionState(it, context.isGranted(it), it.name in blocked, it.name in attempted)
        }
    }
    return PermissionController(states, ::request)
}

@Composable
fun ColumnScope.PermissionCards(
    states: List<PermissionState>,
    restrictedHelp: Boolean,
    manufacturer: String,
    onRequest: (PermissionItem) -> Unit,
    onOpenAppDetails: () -> Unit,
) {
    val (required, advised) = states.partition { it.item.required }
    SubTitle(R.string.setup_perm_required)
    // L'aiuto sta sotto la scheda appena tentata: in cima alla pagina non si vedrebbe.
    val failed = states.firstOrNull { restrictedHelp && it.item.restrictable && it.attempted && !it.granted }
    required.forEach { state ->
        PermissionCard(state, onRequest)
        if (state == failed) {
            Notice(stringResource(R.string.setup_restricted), Tone.WARNING) {
                SecondaryButton(R.string.setup_open_app_details, onClick = onOpenAppDetails)
            }
        }
    }
    if (advised.isNotEmpty()) SubTitle(R.string.setup_perm_advised)
    advised.forEach { PermissionCard(it, onRequest) }
    vendorAdvice(manufacturer)?.let {
        Notice(stringResource(it)) {
            SecondaryButton(R.string.setup_open_app_details, onClick = onOpenAppDetails)
        }
    }
}

/** Versione collegata al telefono delle schede, usata sia nel percorso guidato sia nelle impostazioni. */
@Composable
fun ColumnScope.PermissionSection(controller: PermissionController) {
    val context = LocalContext.current
    val beforeLeaving = LocalBeforeLeaving.current
    val fromStore = remember { context.installedFromStore() }
    PermissionCards(
        states = controller.states,
        restrictedHelp = controller.states.needRestrictedHelp(Build.VERSION.SDK_INT, fromStore),
        manufacturer = Build.MANUFACTURER,
        onRequest = controller.request,
        onOpenAppDetails = {
            beforeLeaving()
            context.openFirst(context.appDetailsIntent())
        },
    )
}

@Composable
private fun PermissionCard(state: PermissionState, onRequest: (PermissionItem) -> Unit) = PaperCard {
    Text(stringResource(state.item.title), style = MaterialTheme.typography.titleMedium)
    Body(stringResource(state.item.why))
    if (state.granted) {
        StatusLine(stringResource(R.string.setup_perm_granted), Tone.GOOD)
        return@PaperCard
    }
    StatusLine(stringResource(state.item.without), Tone.WARNING)
    if (state.blocked) Body(stringResource(R.string.setup_perm_blocked))
    val action = when {
        state.blocked -> R.string.setup_open_settings
        state.item.runtime.isNotEmpty() || state.item == PermissionItem.CALL_SCREENING -> R.string.setup_perm_allow
        else -> R.string.setup_open_settings
    }
    SecondaryButton(action) { onRequest(state.item) }
}
