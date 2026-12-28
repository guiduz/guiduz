package it.guiduz.seniorcare.setup

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventType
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

/** Restituisce la stringa di esito. L'arrivo può confermarlo solo chi riceve, quindi il testo non lo promette. */
@SuppressLint("MissingPermission") // Controllato qui sotto; Lint non segue l'uscita anticipata.
private suspend fun Context.sendTestSms(settings: AppSettings): Int = withContext(Dispatchers.IO) {
    if (ContextCompat.checkSelfPermission(this@sendTestSms, Manifest.permission.SEND_SMS)
        != PackageManager.PERMISSION_GRANTED
    ) return@withContext R.string.setup_sms_test_denied
    val sent = settings.caregivers.map { contact ->
        runCatching {
            @Suppress("DEPRECATION")
            val manager = if (Build.VERSION.SDK_INT >= 31) getSystemService(SmsManager::class.java)
            else SmsManager.getDefault()
            val parts = manager.divideMessage(getString(R.string.setup_sms_test_body, settings.ownerName))
            manager.sendMultipartTextMessage(contact.phone, null, parts, null, null)
        }.isSuccess
    }
    val ok = sent.all { it }
    container.eventLog.add(
        if (ok) EventType.SMS else EventType.ERROR,
        getString(if (ok) R.string.setup_sms_test_logged else R.string.setup_sms_test_failed),
    )
    if (ok) R.string.setup_sms_test_sent else R.string.setup_sms_test_failed
}
