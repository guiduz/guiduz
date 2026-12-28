package it.guiduz.seniorcare

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventHistory
import it.guiduz.seniorcare.core.EventLog
import it.guiduz.seniorcare.core.JsonStore
import it.guiduz.seniorcare.core.PhoneActions
import it.guiduz.seniorcare.core.PhoneMonitor
import it.guiduz.seniorcare.core.SettingsRepository
import it.guiduz.seniorcare.guard.AndroidPhoneActions
import it.guiduz.seniorcare.guard.AndroidPhoneMonitor
import it.guiduz.seniorcare.guard.Guardian
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

private val Context.dataStore by preferencesDataStore("seniorcare")

/** Dipendenze condivise, create una volta per processo. */
class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings: SettingsRepository =
        JsonStore(context.dataStore, "settings", AppSettings.serializer(), AppSettings())
    val eventLog = EventLog(
        JsonStore(context.dataStore, "events", EventHistory.serializer(), EventHistory()),
        System::currentTimeMillis,
    )
    val phoneMonitor: PhoneMonitor by lazy { AndroidPhoneMonitor(this) }
    val phoneActions: PhoneActions by lazy { AndroidPhoneActions(this) }
    internal val guardian by lazy { Guardian(this) }

    /** DataStore ammette una sola istanza per file: gli altri store passano da qui. */
    fun <T> store(name: String, serializer: kotlinx.serialization.KSerializer<T>, default: T) =
        JsonStore(context.dataStore, name, serializer, default)
}

class SeniorCareApp : Application() {
    val container by lazy { AppContainer(this) }
}

val Context.container: AppContainer get() = (applicationContext as SeniorCareApp).container
