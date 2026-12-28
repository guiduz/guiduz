package it.guiduz.seniorcare.setup

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventType
import it.guiduz.seniorcare.core.LoggedEvent
import it.guiduz.seniorcare.core.UnknownCallerPolicy
import it.guiduz.seniorcare.guard.SmsTexts
import java.time.ZoneId

typealias Update = ((AppSettings) -> AppSettings) -> Unit

enum class SettingsSection(@StringRes val title: Int, val icon: ImageVector) {
    PEOPLE(R.string.setup_people_title, Icons.Filled.People),
    BATTERY(R.string.setup_battery_title, Icons.Filled.BatteryAlert),
    RINGER(R.string.setup_ringer_title, Icons.Filled.NotificationsActive),
    UNKNOWN(R.string.setup_unknown_title, Icons.Filled.Block),
    INTERNET(R.string.setup_internet_title, Icons.Filled.Wifi),
    INACTIVITY(R.string.setup_inactivity_title, Icons.Filled.Schedule),
    SMS(R.string.setup_sms_title, Icons.Filled.Sms),
    VOICE(R.string.setup_voice_title, Icons.Filled.RecordVoiceOver),
    DND(R.string.setup_dnd_title, Icons.Filled.DoNotDisturbOn),
    PERMISSIONS(R.string.setup_perm_title, Icons.Filled.Security),
    TRY(R.string.setup_try_title, Icons.Filled.PlayCircle),
    DIARY(R.string.setup_diary_title, Icons.AutoMirrored.Filled.List),
    PIN(R.string.setup_pin_change, Icons.Filled.Key),
}

@Composable
fun SettingsList(settings: AppSettings, missingPermissions: Int, onOpen: (SettingsSection) -> Unit, onBack: () -> Unit) =
    SetupPage(stringResource(R.string.setup_settings_title), onBack) {
        if (settings.caregivers.isEmpty()) Notice(stringResource(R.string.setup_people_none), Tone.WARNING)
        PaperCard {
            SettingsSection.entries.forEachIndexed { index, section ->
                if (index > 0) HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(section) }.heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(section.icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(stringResource(section.title), style = MaterialTheme.typography.titleMedium)
                        summary(section, settings, missingPermissions)?.let {
                            Body(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }
        }
    }

@Composable
private fun summary(section: SettingsSection, settings: AppSettings, missing: Int): String? = when (section) {
    SettingsSection.PEOPLE -> settings.contacts.joinToString { it.name }.ifEmpty { null }
    SettingsSection.BATTERY ->
        if (settings.batteryAlertEnabled) {
            if (settings.smsAlertsEnabled) {
                stringResource(R.string.setup_battery_summary, settings.batteryLowPercent, settings.batteryCriticalPercent)
            } else stringResource(R.string.setup_battery_summary_no_sms, settings.batteryLowPercent)
        } else stringResource(R.string.setup_off)
    SettingsSection.RINGER -> onOff(settings.caregiverAlwaysRings, R.string.setup_ringer_summary)
    SettingsSection.UNKNOWN -> stringResource(settings.unknownCallerPolicy.label)
    SettingsSection.INTERNET -> onOff(settings.connectivityReminderEnabled)
    SettingsSection.INACTIVITY ->
        when {
            !settings.inactivityCheckEnabled -> stringResource(R.string.setup_off)
            settings.smsAlertsEnabled -> hours(settings.inactivityHours)
            else -> stringResource(R.string.setup_inactivity_summary_no_sms, hours(settings.inactivityHours))
        }
    SettingsSection.SMS -> onOff(settings.smsAlertsEnabled)
    SettingsSection.VOICE -> onOff(settings.speakAlerts)
    SettingsSection.PERMISSIONS ->
        if (missing == 0) stringResource(R.string.setup_perm_all)
        else pluralStringResource(R.plurals.setup_perm_missing, missing, missing)
    SettingsSection.DND, SettingsSection.TRY, SettingsSection.DIARY, SettingsSection.PIN -> null
}

@Composable
private fun onOff(on: Boolean, @StringRes label: Int = R.string.setup_on) =
    stringResource(if (on) label else R.string.setup_off)

@Composable
private fun hours(count: Int) = pluralStringResource(R.plurals.setup_hours, count, count)

private fun hour(value: Int) = "%02d:00".format(value)

private val UnknownCallerPolicy.label
    @StringRes get() = when (this) {
        UnknownCallerPolicy.ALLOW -> R.string.setup_unknown_allow
        UnknownCallerPolicy.SILENCE -> R.string.setup_unknown_silence
        UnknownCallerPolicy.BLOCK -> R.string.setup_unknown_block
    }

@Composable
private fun SmsOffNotice(settings: AppSettings) {
    if (!settings.smsAlertsEnabled) Notice(stringResource(R.string.setup_sms_off), Tone.WARNING)
}

@Composable
fun ColumnScope.BatterySection(settings: AppSettings, update: Update) {
    if (settings.batteryAlertEnabled) SmsOffNotice(settings)
    PaperCard {
        SwitchRow(
            stringResource(R.string.setup_battery_enabled), stringResource(R.string.setup_battery_enabled_text),
            settings.batteryAlertEnabled,
        ) { on -> update { it.copy(batteryAlertEnabled = on) } }
    }
    if (settings.batteryAlertEnabled) {
        PaperCard {
            StepperRow(stringResource(R.string.setup_battery_low), "${settings.batteryLowPercent}%") { up ->
                update { it.stepBatteryLow(up) }
            }
            Body(stringResource(R.string.setup_battery_low_text))
            HorizontalDivider()
            StepperRow(stringResource(R.string.setup_battery_critical), "${settings.batteryCriticalPercent}%") { up ->
                update { it.stepBatteryCritical(up) }
            }
            Body(stringResource(R.string.setup_battery_critical_text))
        }
    }
}

@Composable
fun ColumnScope.RingerSection(settings: AppSettings, update: Update) {
    PaperCard {
        SwitchRow(
            stringResource(R.string.setup_ringer_always), stringResource(R.string.setup_ringer_always_text),
            settings.caregiverAlwaysRings,
        ) { on -> update { it.copy(caregiverAlwaysRings = on) } }
        if (settings.caregiverAlwaysRings) {
            StepperRow(stringResource(R.string.setup_ringer_volume), "${settings.caregiverRingVolumePercent}%") { up ->
                update { it.stepRingVolume(up) }
            }
        }
    }
    PaperCard {
        SwitchRow(
            stringResource(R.string.setup_ringer_reminder), stringResource(R.string.setup_ringer_reminder_text),
            settings.ringerReminderEnabled,
        ) { on -> update { it.copy(ringerReminderEnabled = on) } }
        HorizontalDivider()
        SwitchRow(
            stringResource(R.string.setup_ringer_restore), stringResource(R.string.setup_ringer_restore_text),
            settings.ringerAutoRestore,
        ) { on -> update { it.copy(ringerAutoRestore = on) } }
        if (settings.ringerAutoRestore || settings.ringerReminderEnabled) {
            StepperRow(
                stringResource(R.string.setup_ringer_minutes),
                stringResource(R.string.setup_minutes, settings.ringerReminderMinutes),
            ) { up -> update { it.stepRingerMinutes(up) } }
        }
    }
}

@Composable
fun ColumnScope.UnknownSection(settings: AppSettings, update: Update) {
    Body(stringResource(R.string.setup_unknown_intro))
    PaperCard {
        UnknownCallerPolicy.entries.forEachIndexed { index, policy ->
            if (index > 0) HorizontalDivider()
            val text = when (policy) {
                UnknownCallerPolicy.ALLOW -> R.string.setup_unknown_allow_text
                UnknownCallerPolicy.SILENCE -> R.string.setup_unknown_silence_text
                UnknownCallerPolicy.BLOCK -> R.string.setup_unknown_block_text
            }
            ChoiceRow(stringResource(policy.label), stringResource(text), settings.unknownCallerPolicy == policy) {
                update { it.copy(unknownCallerPolicy = policy) }
            }
        }
    }
    if (settings.unknownCallerPolicy != UnknownCallerPolicy.ALLOW) {
        Notice(stringResource(R.string.setup_unknown_warning), Tone.WARNING)
    }
    Notice(stringResource(R.string.setup_unknown_sos))
}

@Composable
fun ColumnScope.InternetSection(settings: AppSettings, update: Update) = PaperCard {
    SwitchRow(
        stringResource(R.string.setup_internet_enabled), stringResource(R.string.setup_internet_text),
        settings.connectivityReminderEnabled,
    ) { on -> update { it.copy(connectivityReminderEnabled = on) } }
}

@Composable
fun ColumnScope.InactivitySection(settings: AppSettings, update: Update) {
    SmsOffNotice(settings)
    Body(stringResource(R.string.setup_inactivity_intro))
    Notice(stringResource(R.string.setup_inactivity_honest), Tone.WARNING)
    PaperCard {
        SwitchRow(
            stringResource(R.string.setup_inactivity_enabled), stringResource(R.string.setup_inactivity_consent),
            settings.inactivityCheckEnabled,
        ) { on -> update { it.copy(inactivityCheckEnabled = on) } }
        if (settings.inactivityCheckEnabled) {
            HorizontalDivider()
            StepperRow(stringResource(R.string.setup_inactivity_hours), hours(settings.inactivityHours)) { up ->
                update { it.stepInactivityHours(up) }
            }
        }
    }
    // La fascia vale anche per i promemoria, quindi resta modificabile a controllo spento.
    PaperCard {
        SubTitle(R.string.setup_day_title)
        Body(stringResource(R.string.setup_day_text))
        StepperRow(stringResource(R.string.setup_day_start), hour(settings.dayStartHour)) { later ->
            update { it.stepDayStart(later) }
        }
        StepperRow(stringResource(R.string.setup_day_end), hour(settings.dayEndHour)) { later ->
            update { it.stepDayEnd(later) }
        }
    }
}

@Composable
fun ColumnScope.SmsSection(settings: AppSettings, update: Update, testResult: String?, onTest: () -> Unit) {
    PaperCard {
        SwitchRow(
            stringResource(R.string.setup_sms_enabled), stringResource(R.string.setup_sms_cost),
            settings.smsAlertsEnabled,
        ) { on -> update { it.copy(smsAlertsEnabled = on) } }
    }
    PaperCard {
        SubTitle(R.string.setup_sms_examples)
        val texts = SmsTexts(LocalContext.current, settings)
        Body(texts.battery(settings.batteryCriticalPercent))
        HorizontalDivider()
        Body(texts.sos())
        HorizontalDivider()
        Body(texts.inactivity(settings.inactivityHours.toLong()))
    }
    SecondaryButton(
        R.string.setup_sms_test, Icons.Filled.Sms,
        enabled = settings.smsAlertsEnabled && settings.caregivers.isNotEmpty(), onClick = onTest,
    )
    if (testResult != null) Notice(testResult)
}

@Composable
fun ColumnScope.VoiceSection(settings: AppSettings, update: Update) = PaperCard {
    SwitchRow(
        stringResource(R.string.setup_voice_enabled), stringResource(R.string.setup_voice_text), settings.speakAlerts,
    ) { on -> update { it.copy(speakAlerts = on) } }
}

@Composable
fun ColumnScope.DiarySection(events: List<LoggedEvent>, now: Long, zone: ZoneId) {
    Body(stringResource(R.string.setup_diary_intro))
    if (events.isEmpty()) Notice(stringResource(R.string.setup_diary_empty))
    val today = stringResource(R.string.setup_today)
    val yesterday = stringResource(R.string.setup_yesterday)
    events.forEach { event ->
        PaperCard {
            Text(stringResource(event.type.label), style = MaterialTheme.typography.titleMedium)
            Body(event.text)
            Body(
                formatEventTime(event.at, now, zone, today, yesterday).replaceFirstChar(Char::uppercase),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val EventType.label
    @StringRes get() = when (this) {
        EventType.BATTERY -> R.string.setup_battery_title
        EventType.RINGER -> R.string.setup_ringer_title
        EventType.CALL -> R.string.setup_event_call
        EventType.SOS -> R.string.setup_event_sos
        EventType.INACTIVITY -> R.string.setup_inactivity_title
        EventType.CONNECTIVITY -> R.string.setup_internet_title
        EventType.SMS -> R.string.setup_sms_title
        EventType.ERROR -> R.string.setup_event_error
    }

@Composable
fun ColumnScope.TrySection(onTry: (AlertKind) -> Unit) {
    Body(stringResource(R.string.setup_try_text))
    AlertKind.entries.forEach { kind ->
        val label = when (kind) {
            AlertKind.BATTERY_LOW -> R.string.setup_try_battery_low
            AlertKind.BATTERY_CRITICAL -> R.string.setup_try_battery_critical
            AlertKind.RINGER_OFF -> R.string.setup_try_ringer
            AlertKind.AIRPLANE_MODE -> R.string.setup_try_airplane
            AlertKind.CHECK_IN -> R.string.setup_try_check_in
        }
        SecondaryButton(label) { onTry(kind) }
    }
}
