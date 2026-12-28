package it.guiduz.seniorcare.setup

import android.content.Context
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ColumnScope.SmsRoute(settings: AppSettings, update: Update) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by rememberSaveable { mutableStateOf(false) }
    var result by rememberSaveable { mutableStateOf<Int?>(null) }
    SmsSection(settings, update, result?.let { stringResource(it) }) { asking = true }
    if (asking) {
        ConfirmDialog(
            title = stringResource(R.string.setup_sms_test_title),
            text = stringResource(
                R.string.setup_sms_test_confirm,
                settings.caregivers.joinToString { it.name },
                stringResource(R.string.setup_sms_test_body, settings.ownerName),
            ),
            confirm = R.string.setup_send,
            onDismiss = { asking = false },
            onConfirm = { scope.launch { result = context.sendTestSms(settings) } },
        )
    }
}

/** Stesso percorso degli avvisi veri. L'arrivo può confermarlo solo chi riceve; l'esito dell'invio va nel diario. */
private suspend fun Context.sendTestSms(settings: AppSettings): Int = withContext(Dispatchers.IO) {
    val text = getString(R.string.setup_sms_test_body, settings.ownerName)
    if (container.guardian.sms.sendTest(settings.caregivers, text)) R.string.setup_sms_test_sent
    else R.string.setup_sms_test_denied
}
