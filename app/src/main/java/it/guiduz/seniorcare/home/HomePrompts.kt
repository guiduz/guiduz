package it.guiduz.seniorcare.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.SosResult
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.ui.SeniorColors

/** Schermate che prendono il posto della Home finché l'anziano non risponde. */
sealed interface HomePrompt {
    data class ConfirmCall(val contact: TrustedContact) : HomePrompt
    data class ChooseContact(val contacts: List<TrustedContact>) : HomePrompt
    data object ConfirmSos : HomePrompt
    data class Message(val title: String, val body: String) : HomePrompt
}

@Composable
fun PromptIcon(icon: ImageVector) = Icon(icon, contentDescription = null, Modifier.size(96.dp))

@Composable
fun ConfirmCallScreen(contact: TrustedContact, onCall: () -> Unit, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    PromptScreen(
        title = stringResource(R.string.home_call_title, contact.name),
        body = null,
        figure = { ContactFigure(contact, 168.dp) },
    ) {
        BigButton(
            stringResource(R.string.home_call_yes), Icons.Filled.Call, onCall,
            color = SeniorColors.Call, minHeight = 112.dp,
        )
        SecondaryButton(stringResource(R.string.home_no), Icons.Filled.Close, onCancel, minHeight = 112.dp)
    }
}

@Composable
fun ChooseContactScreen(
    contacts: List<TrustedContact>,
    onChoose: (TrustedContact) -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    PromptScreen(
        title = stringResource(R.string.home_choose_title),
        body = null,
        extra = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                contacts.forEach { ContactTile(it, Modifier.fillMaxWidth(), wide = true) { onChoose(it) } }
            }
        },
    ) {
        SecondaryButton(stringResource(R.string.home_back), Icons.AutoMirrored.Filled.ArrowBack, onCancel)
    }
}

@Composable
fun MessageScreen(title: String, body: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    PromptScreen(title, body) {
        BigButton(stringResource(R.string.home_ok), Icons.Filled.Check, onClose)
    }
}

@Composable
fun ConfirmSosScreen(contactName: String?, onConfirm: () -> Unit, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    PromptScreen(
        title = stringResource(R.string.home_sos_confirm_title),
        body = contactName?.let { stringResource(R.string.home_sos_confirm_body, it) }
            ?: stringResource(R.string.home_sos_confirm_body_112),
        figure = { PromptIcon(Icons.Filled.Sos) },
    ) {
        BigButton(
            stringResource(R.string.home_sos_confirm_yes), Icons.Filled.Sos, onConfirm,
            color = SeniorColors.Danger, minHeight = 112.dp,
        )
        SecondaryButton(stringResource(R.string.home_no), Icons.Filled.Close, onCancel, minHeight = 112.dp)
    }
}

/** Esito dell'SOS, condiviso fra Home e avviso "Tutto bene?". Non mostra nulla se è fermo. */
@Composable
fun SosScreen(
    phase: SosPhase,
    contactName: String?,
    onRetry: () -> Unit,
    onOpen112: () -> Unit,
    onClose: () -> Unit,
) {
    if (phase == SosPhase.Idle) return
    // Durante l'avvio Indietro non fa nulla: non c'è niente da annullare.
    BackHandler { if (phase is SosPhase.Done) onClose() }
    val open112 = @Composable { primary: Boolean ->
        BigButton(
            stringResource(R.string.home_sos_open_112), Icons.Filled.Call, onOpen112,
            color = if (primary) Color.White else SeniorColors.Danger,
            contentColor = if (primary) SeniorColors.Danger else Color.White,
            border = if (primary) null else OnRedBorder,
        )
    }
    val close = @Composable {
        BigButton(
            stringResource(R.string.home_close), Icons.Filled.Close, onClose,
            color = SeniorColors.Danger, border = OnRedBorder,
        )
    }
    val result = (phase as? SosPhase.Done)?.result
    PromptScreen(
        title = when (result) {
            null -> stringResource(R.string.home_sos_progress)
            SosResult.CALLING -> contactName?.let { stringResource(R.string.home_sos_calling, it) }
                ?: stringResource(R.string.home_sos_calling_nobody)
            SosResult.DIALER_CONTACT -> stringResource(R.string.home_sos_dialer_contact, contactName.orEmpty())
            SosResult.DIALER_112 -> stringResource(R.string.home_sos_dialer)
            SosResult.FAILED -> stringResource(R.string.home_sos_failed)
        },
        body = stringResource(
            when (result) {
                null -> R.string.home_sos_progress_body
                SosResult.CALLING -> R.string.home_sos_calling_body
                SosResult.DIALER_CONTACT -> R.string.home_sos_dialer_contact_body
                SosResult.DIALER_112 -> R.string.home_sos_dialer_body
                SosResult.FAILED -> R.string.home_sos_failed_body
            },
        ),
        background = SeniorColors.Danger,
        contentColor = Color.White,
        figure = { PromptIcon(if (result == null) Icons.Filled.Sos else Icons.Filled.Call) },
    ) {
        when (result) {
            null -> Unit
            SosResult.DIALER_112 -> { open112(true); close() }
            // Anche CALLING: il sistema accetta la chiamata ma non garantisce che parta.
            SosResult.CALLING, SosResult.DIALER_CONTACT, SosResult.FAILED -> {
                BigButton(
                    stringResource(R.string.home_sos_retry), Icons.Filled.Refresh, onRetry,
                    color = Color.White, contentColor = SeniorColors.Danger,
                )
                open112(false)
                close()
            }
        }
    }
}
