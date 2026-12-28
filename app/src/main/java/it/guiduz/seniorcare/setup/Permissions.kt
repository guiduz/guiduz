package it.guiduz.seniorcare.setup

import android.Manifest.permission
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import it.guiduz.seniorcare.R

enum class PermissionItem(
    @StringRes val title: Int,
    @StringRes val why: Int,
    @StringRes val without: Int,
    val required: Boolean,
    val runtime: List<String> = emptyList(),
    /** Android 13+ può rifiutarle alle app installate fuori dal Play Store. */
    val restrictable: Boolean = false,
) {
    NOTIFICATIONS(
        R.string.setup_perm_notifications, R.string.setup_perm_notifications_why, R.string.setup_perm_notifications_without,
        required = true, runtime = listOf("android.permission.POST_NOTIFICATIONS"),
    ),
    CONTACTS(
        R.string.setup_perm_contacts, R.string.setup_perm_contacts_why, R.string.setup_perm_contacts_without,
        required = true, runtime = listOf(permission.READ_CONTACTS),
    ),
    PHONE(
        R.string.setup_perm_phone, R.string.setup_perm_phone_why, R.string.setup_perm_phone_without,
        required = true, runtime = listOf(permission.CALL_PHONE, permission.READ_PHONE_STATE),
    ),
    SMS(
        R.string.setup_perm_sms, R.string.setup_perm_sms_why, R.string.setup_perm_sms_without,
        required = true, runtime = listOf(permission.SEND_SMS), restrictable = true,
    ),
    CALL_SCREENING(
        R.string.setup_perm_screening, R.string.setup_perm_screening_why, R.string.setup_perm_screening_without,
        required = true,
    ),
    OVERLAY(
        R.string.setup_perm_overlay, R.string.setup_perm_overlay_why, R.string.setup_perm_overlay_without,
        required = true, restrictable = true,
    ),
    FULL_SCREEN(
        R.string.setup_perm_fullscreen, R.string.setup_perm_fullscreen_why, R.string.setup_perm_fullscreen_without,
        required = false,
    ),
    DND_ACCESS(
        R.string.setup_perm_dnd, R.string.setup_perm_dnd_why, R.string.setup_perm_dnd_without,
        required = true,
    ),
    BATTERY(
        R.string.setup_perm_battery, R.string.setup_perm_battery_why, R.string.setup_perm_battery_without,
        required = false,
    ),
    LOCATION(
        R.string.setup_perm_location, R.string.setup_perm_location_why, R.string.setup_perm_location_without,
        required = false, runtime = listOf(permission.ACCESS_COARSE_LOCATION, permission.ACCESS_FINE_LOCATION),
    ),
}

data class PermissionState(
    val item: PermissionItem,
    val granted: Boolean,
    /** Android non mostrerà più la richiesta: resta solo la pagina dell'app. */
    val blocked: Boolean = false,
    val attempted: Boolean = false,
)

fun List<PermissionState>.missing() = filterNot { it.granted }

/** Vero se un tentativo fallito può dipendere dalle "impostazioni con limitazioni". */
fun List<PermissionState>.needRestrictedHelp(sdk: Int, fromStore: Boolean) =
    sdk >= 33 && !fromStore && any { it.item.restrictable && it.attempted && !it.granted }

/**
 * Android non dice se la richiesta è bloccata per sempre. Senza spiegazione possibile né prima né dopo
 * può anche essere solo la prima finestra chiusa: in quel caso però è rimasta aperta per un po'.
 */
fun isPermanentlyDenied(rationaleBefore: Boolean, rationaleAfter: Boolean, elapsedMillis: Long) =
    !rationaleAfter && (rationaleBefore || elapsedMillis < 400)

fun Context.applicablePermissions(): List<PermissionItem> = PermissionItem.entries.filter {
    when (it) {
        PermissionItem.NOTIFICATIONS -> Build.VERSION.SDK_INT >= 33
        PermissionItem.CALL_SCREENING -> roles()?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true
        // Serve solo come riserva: con la sovrapposizione l'avviso si apre comunque.
        PermissionItem.FULL_SCREEN -> Build.VERSION.SDK_INT >= 34 && !Settings.canDrawOverlays(this)
        else -> true
    }
}

fun Context.isGranted(item: PermissionItem): Boolean = when (item) {
    PermissionItem.CALL_SCREENING -> roles()?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
    PermissionItem.OVERLAY -> Settings.canDrawOverlays(this)
    PermissionItem.FULL_SCREEN -> Build.VERSION.SDK_INT < 34 || notifications().canUseFullScreenIntent()
    PermissionItem.DND_ACCESS -> notifications().isNotificationPolicyAccessGranted
    PermissionItem.BATTERY -> getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    // La posizione approssimativa è già utile in un SOS.
    PermissionItem.LOCATION -> holds(permission.ACCESS_COARSE_LOCATION)
    else -> item.runtime.all(::holds)
}

/** Schermate da provare in ordine per le autorizzazioni che non passano da una finestra di richiesta. */
@SuppressLint("BatteryLife", "InlinedApi") // App di assistenza distribuita fuori dal Play Store.
fun Context.settingsIntents(item: PermissionItem): Array<Intent> = when (item) {
    PermissionItem.CALL_SCREENING -> arrayOf(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    PermissionItem.OVERLAY -> arrayOf(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri()),
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
    )
    PermissionItem.FULL_SCREEN -> arrayOf(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri()))
    PermissionItem.DND_ACCESS -> arrayOf(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    PermissionItem.BATTERY -> arrayOf(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri()),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
    )
    else -> emptyArray()
} + appDetailsIntent()

fun Context.installedFromStore(): Boolean = runCatching {
    @Suppress("DEPRECATION")
    val installer = if (Build.VERSION.SDK_INT >= 30) {
        packageManager.getInstallSourceInfo(packageName).installingPackageName
    } else {
        packageManager.getInstallerPackageName(packageName)
    }
    installer == "com.android.vending"
}.getOrDefault(false)

/** Istruzioni per i produttori che chiudono le app in background; nullo per gli altri. */
@StringRes
fun vendorAdvice(manufacturer: String): Int? = when (manufacturer.lowercase()) {
    "xiaomi", "redmi", "poco" -> R.string.setup_vendor_xiaomi
    "huawei", "honor" -> R.string.setup_vendor_huawei
    "oppo", "realme", "oneplus", "vivo" -> R.string.setup_vendor_oppo
    "samsung" -> R.string.setup_vendor_samsung
    else -> null
}

private fun Context.roles() = getSystemService(RoleManager::class.java)
fun Context.notifications(): NotificationManager = getSystemService(NotificationManager::class.java)
private fun Context.holds(name: String) =
    ContextCompat.checkSelfPermission(this, name) == PackageManager.PERMISSION_GRANTED
