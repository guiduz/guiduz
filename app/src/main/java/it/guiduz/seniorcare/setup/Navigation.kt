package it.guiduz.seniorcare.setup

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.staticCompositionLocalOf
import it.guiduz.seniorcare.R

/**
 * Da chiamare prima di aprire una schermata fuori dall'app: così, tornando, le impostazioni
 * non chiedono di nuovo il PIN e quanto digitato non si perde.
 */
val LocalBeforeLeaving = staticCompositionLocalOf<() -> Unit> { {} }

/** Apre la prima schermata disponibile: i nomi cambiano tra produttori e versioni di Android. */
fun Context.openFirst(vararg intents: Intent): Boolean {
    val opened = intents.any { tryOpen { startActivity(it) } }
    if (!opened) Toast.makeText(this, R.string.setup_cannot_open, Toast.LENGTH_LONG).show()
    return opened
}

fun tryOpen(open: () -> Unit): Boolean = try {
    open()
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

fun Context.appDetailsIntent() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri())
fun Context.packageUri(): Uri = Uri.fromParts("package", packageName, null)

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
