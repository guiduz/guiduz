package it.guiduz.seniorcare.setup

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AppSettings

enum class WizardStep(@StringRes val title: Int) {
    WELCOME(R.string.setup_welcome_title),
    PEOPLE(R.string.setup_people_title),
    PERMISSIONS(R.string.setup_perm_title),
    DND(R.string.setup_dnd_title),
    PIN(R.string.setup_pin_title),
    SUMMARY(R.string.setup_summary_title);

    val progress get() = ordinal + 1 to entries.size
}

@Composable
fun SetupWizard(settings: AppSettings, actions: SetupActions) {
    var step by rememberSaveable { mutableStateOf(WizardStep.WELCOME) }
    var agreed by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(settings.ownerName) }
    val next = { step = WizardStep.entries[(step.ordinal + 1).coerceAtMost(WizardStep.entries.lastIndex)] }
    val back = { step = WizardStep.entries[(step.ordinal - 1).coerceAtLeast(0)] }
    BackHandler(enabled = step != WizardStep.WELCOME, onBack = back)

    // Con la chiave ogni passo riparte dall'inizio della pagina.
    key(step) {
        when (step) {
            WizardStep.WELCOME -> WelcomePage(name, agreed, { name = it }, { agreed = it }) {
                actions.update { it.copy(ownerName = name.trim()) }
                next()
            }
            WizardStep.PEOPLE -> PeopleRoute(settings.contacts, actions::updateContacts) { list ->
                SetupPage(
                    stringResource(step.title), back, step.progress,
                    actions = { PrimaryButton(R.string.setup_next, settings.caregivers.isNotEmpty(), next) },
                    content = list,
                )
            }
            WizardStep.PERMISSIONS -> PermissionsPage(back, next)
            WizardStep.DND -> SetupPage(
                stringResource(step.title), back, step.progress,
                actions = { PrimaryButton(R.string.setup_next, onClick = next) },
            ) { DndSection(settings.caregivers) }
            WizardStep.PIN -> PinSetupPage(
                stringResource(step.title), step.progress, R.string.setup_next, back,
                onSecret = { secret ->
                    actions.update { it.withPin(secret) }
                    next()
                },
                onKeep = next.takeIf { settings.pinHash != null },
            )
            WizardStep.SUMMARY -> SummaryRoute(settings, back, actions::activate)
        }
    }
}

@Composable
fun WelcomePage(
    name: String,
    agreed: Boolean,
    onName: (String) -> Unit,
    onAgreed: (Boolean) -> Unit,
    onNext: () -> Unit,
) = SetupPage(
    stringResource(WizardStep.WELCOME.title), null, WizardStep.WELCOME.progress,
    actions = {
        val ready = name.isNotBlank() && agreed
        if (!ready) Body(stringResource(R.string.setup_welcome_missing))
        PrimaryButton(R.string.setup_next, ready, onNext)
    },
) {
    Body(stringResource(R.string.setup_welcome_what))
    Notice(stringResource(R.string.setup_welcome_not), Tone.WARNING)
    OwnerNameField(name, onName)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(agreed, role = Role.Checkbox, onValueChange = onAgreed),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(agreed, onCheckedChange = null, Modifier.padding(end = 14.dp))
        Body(stringResource(R.string.setup_welcome_consent))
    }
}

@Composable
fun OwnerNameField(name: String, onName: (String) -> Unit) = OutlinedTextField(
    name,
    { onName(it.take(30)) },
    Modifier.fillMaxWidth(),
    label = { Text(stringResource(R.string.setup_owner_name)) },
    supportingText = { Body(stringResource(R.string.setup_owner_name_hint)) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
)

@Composable
private fun PermissionsPage(onBack: () -> Unit, onNext: () -> Unit) {
    val controller = rememberPermissionController()
    val missing = controller.states.missing().filter { it.item.required }
    var warning by rememberSaveable { mutableStateOf(false) }
    SetupPage(
        stringResource(WizardStep.PERMISSIONS.title), onBack, WizardStep.PERMISSIONS.progress,
        actions = { PrimaryButton(R.string.setup_next) { if (missing.isEmpty()) onNext() else warning = true } },
    ) {
        Body(stringResource(R.string.setup_perm_intro))
        PermissionSection(controller)
    }
    if (warning) {
        // Alcuni telefoni rendono impossibile un'autorizzazione: bloccare qui lascerebbe l'app inutilizzabile.
        ConfirmDialog(
            title = stringResource(R.string.setup_perm_skip_title),
            text = missing.map { stringResource(it.item.without) }.joinToString("\n\n"),
            confirm = R.string.setup_perm_skip,
            dismiss = R.string.setup_perm_return,
            onDismiss = { warning = false },
            onConfirm = onNext,
        )
    }
}

@Composable
private fun SummaryRoute(settings: AppSettings, onBack: () -> Unit, onActivate: () -> Unit) {
    val context = LocalContext.current
    SummaryPage(settings, rememberPermissionController().states, context.readDndPolicy(), onBack, onActivate)
}

@Composable
fun SummaryPage(
    settings: AppSettings,
    permissions: List<PermissionState>,
    dnd: DndPolicy?,
    onBack: () -> Unit,
    onActivate: () -> Unit,
) = SetupPage(
    stringResource(WizardStep.SUMMARY.title), onBack, WizardStep.SUMMARY.progress,
    actions = { PrimaryButton(R.string.setup_activate, onClick = onActivate) },
) {
    val missing = permissions.missing()
    val names = settings.caregivers.joinToString { it.name }
    PaperCard {
        SubTitle(R.string.setup_summary_ready)
        if (settings.caregivers.isNotEmpty()) {
            StatusLine(stringResource(R.string.setup_summary_people, names), Tone.GOOD)
            StatusLine(stringResource(R.string.setup_summary_sos, settings.caregivers.first().name), Tone.GOOD)
        }
        if (settings.pinHash != null) StatusLine(stringResource(R.string.setup_summary_pin), Tone.GOOD)
        permissions.filter { it.granted }.forEach { StatusLine(stringResource(it.item.title), Tone.GOOD) }
        if (dnd?.calls == true) StatusLine(stringResource(R.string.setup_dnd_calls_yes), Tone.GOOD)
    }
    if (missing.isNotEmpty() || dnd?.calls != true) {
        PaperCard {
            SubTitle(R.string.setup_summary_missing)
            missing.forEach { StatusLine(stringResource(it.item.without), Tone.WARNING) }
            if (dnd?.calls != true) {
                StatusLine(
                    stringResource(if (dnd == null) R.string.setup_dnd_unknown else R.string.setup_dnd_calls_no),
                    Tone.WARNING,
                )
            }
            Body(stringResource(R.string.setup_summary_later))
        }
    }
}
