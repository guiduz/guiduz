package it.guiduz.seniorcare.setup

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.github.takahirom.roborazzi.captureRoboImage
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.EventType
import it.guiduz.seniorcare.core.LoggedEvent
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.core.UnknownCallerPolicy
import it.guiduz.seniorcare.ui.SeniorTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/** Ogni pagina a 360x640; con `alta = true` anche in versione lunga, per vedere tutto lo scorrimento. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SetupScreenshotTest {
    private val settings = AppSettings(
        setupCompleted = true,
        ownerName = "Rosa",
        contacts = listOf(
            TrustedContact("m", "Maria Bianchi", "+39 333 1234567", isCaregiver = true),
            TrustedContact("l", "Luca", "06 1234567", isCaregiver = true),
            TrustedContact("r", "Dottoressa Rita Ferrari", "347 7654321"),
        ),
        pinHash = "x",
        inactivityCheckEnabled = true,
        ringerAutoRestore = true,
        unknownCallerPolicy = UnknownCallerPolicy.SILENCE,
    )
    private val permissions = PermissionItem.entries.map {
        PermissionState(
            it,
            granted = it == PermissionItem.NOTIFICATIONS || it == PermissionItem.PHONE,
            blocked = it == PermissionItem.CONTACTS,
            attempted = it == PermissionItem.SMS,
        )
    }

    private fun shot(name: String, tall: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        val heights = if (tall) listOf(640, 1900) else listOf(640)
        heights.forEach { height ->
            RuntimeEnvironment.setQualifiers("w360dp-h${height}dp-xhdpi")
            RuntimeEnvironment.setFontScale(fontScale)
            val suffix = if (height == 640) "" else "_lunga"
            captureRoboImage("build/outputs/roborazzi/setup_$name$suffix.png") {
                SeniorTheme { SetupTheme(content) }
            }
        }
    }

    private fun section(name: String, title: Int, tall: Boolean = false, content: @Composable ColumnScope.() -> Unit) =
        shot(name, tall) { SetupPage(stringResource(title), {}, content = content) }

    @Composable private fun Welcome(name: String, agreed: Boolean) = WelcomePage(name, agreed, {}, {}, {})

    @Composable private fun People(contacts: List<TrustedContact>) = SetupPage(
        stringResource(R.string.setup_people_title), {}, 2 to 6,
        actions = { PrimaryButton(R.string.setup_next, contacts.isNotEmpty()) {} },
    ) { PeopleList(contacts, {}, {}, {}, { _, _ -> }, {}) }

    @Composable private fun Permissions() = SetupPage(
        stringResource(R.string.setup_perm_title), {}, 3 to 6, actions = { PrimaryButton(R.string.setup_next) {} },
    ) {
        Body(stringResource(R.string.setup_perm_intro))
        PermissionCards(permissions, true, "Xiaomi", {}, {})
    }

    @Test fun percorso() {
        shot("1_benvenuto", tall = true) { Welcome("Rosa", true) }
        shot("1_benvenuto_testo_grande", tall = true, fontScale = 1.3f) { Welcome("", false) }
        shot("2_persone_vuoto") { People(emptyList()) }
        shot("2_persone", tall = true) { People(settings.contacts) }
        shot("2_persone_testo_grande", tall = true, fontScale = 1.3f) { People(settings.contacts) }
        shot("2_modifica", tall = true) {
            ContactEditor(
                ContactDraft("l", "Luca", "06 1234567", isCaregiver = true), emptySet(), {}, {},
                stringResource(R.string.setup_people_photo_unreadable), {}, {},
            )
        }
        shot("3_autorizzazioni") { Permissions() }
        RuntimeEnvironment.setQualifiers("w360dp-h3000dp-xhdpi")
        captureRoboImage("build/outputs/roborazzi/setup_3_autorizzazioni_lunga.png") {
            SeniorTheme { SetupTheme { Permissions() } }
        }
        shot("4_non_disturbare", tall = true) {
            SetupPage(
                stringResource(R.string.setup_dnd_title), {}, 4 to 6,
                actions = { PrimaryButton(R.string.setup_next) {} },
            ) {
                DndContent(
                    listOf("Maria" to FavouriteState.YES, "Luca" to FavouriteState.NOT_IN_CONTACTS),
                    DndPolicy(calls = false, alarms = true), {}, {},
                )
            }
        }
        shot("5_pin") {
            PinSetupPage(stringResource(R.string.setup_pin_title), 5 to 6, R.string.setup_next, {}, {})
        }
        shot("6_riepilogo", tall = true) { SummaryPage(settings, permissions, null, {}, {}) }
    }

    @Test fun impostazioni() {
        shot("pin_richiesto") { PinEntryPage(0, wrong = false, busy = false, {}, {}) }
        shot("pin_attesa") { PinEntryPage(92_000, wrong = true, busy = false, {}, {}) }
        shot("elenco", tall = true) { SettingsList(settings, 3, {}, {}) }
        shot("elenco_testo_grande", fontScale = 1.3f) { SettingsList(settings, 3, {}, {}) }
        section("batteria", R.string.setup_battery_title) { BatterySection(settings) {} }
        section("suoneria", R.string.setup_ringer_title, tall = true) { RingerSection(settings) {} }
        section("sconosciuti", R.string.setup_unknown_title, tall = true) { UnknownSection(settings) {} }
        section("internet", R.string.setup_internet_title) { InternetSection(settings) {} }
        section("inattivita", R.string.setup_inactivity_title, tall = true) { InactivitySection(settings) {} }
        section("sms", R.string.setup_sms_title, tall = true) { SmsSection(settings, {}, null) {} }
        val smsOff = settings.copy(smsAlertsEnabled = false)
        section("batteria_sms_spenti", R.string.setup_battery_title) { BatterySection(smsOff) {} }
        section("inattivita_sms_spenti", R.string.setup_inactivity_title) { InactivitySection(smsOff) {} }
        shot("elenco_sms_spenti") { SettingsList(smsOff, 3, {}, {}) }
        section("voce", R.string.setup_voice_title) { VoiceSection(settings) {} }
        section("prova", R.string.setup_try_title) { TrySection {} }
        section("diario", R.string.setup_diary_title) {
            DiarySection(
                listOf(
                    LoggedEvent(NOW - 600_000, EventType.BATTERY, "Batteria al 14%: avviso mostrato"),
                    LoggedEvent(NOW - 90_000_000, EventType.CALL, "Chiamata di Maria: suoneria alzata"),
                    LoggedEvent(NOW - 400_000_000, EventType.ERROR, "SMS a Luca non riuscito"),
                ),
                NOW, ZoneId.of("Europe/Rome"),
            )
        }
    }

    private companion object { const val NOW = 1_800_000_000_000L }
}
