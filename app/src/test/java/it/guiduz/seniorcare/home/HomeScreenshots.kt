package it.guiduz.seniorcare.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.captureRoboImage
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.SosResult
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.ui.SeniorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Immagini da guardare a occhio: `./gradlew :app:recordRoborazziDebug --tests '*Screenshots'`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "it-w412dp-h915dp-xhdpi")
class HomeScreenshots {
    @get:Rule val rule = createComposeRule()

    private val maria = TrustedContact("1", "Maria", "3331234567", isCaregiver = true)
    private val contacts = listOf(
        maria,
        TrustedContact("2", "Giovanni Esposito", "3331234568"),
        TrustedContact("3", "Massimiliano", "3331234569"),
    )
    private val state = HomeUiState(
        clock = ClockText("18:45", null, "mercoledì 23 settembre"),
        contacts = contacts,
        torchOn = false,
        whatsAppInstalled = true,
        voiceAvailable = true,
    )

    private fun capture(name: String, content: @Composable () -> Unit) {
        rule.setContent { SeniorTheme(content) }
        save(name)
    }

    private fun save(name: String) = rule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    private fun home(name: String, state: HomeUiState = this.state) =
        capture(name) { HomeScreen(state, HomeCallbacks()) }

    @Test fun home() = home("home")
    @Test fun homeNotice() =
        home("home_avviso", state.copy(notice = HomeNotice.DO_NOT_DISTURB, battery = BatteryState.LOW))
    @Test fun homeEmpty() = home(
        "home_vuota",
        state.copy(
            contacts = emptyList(), clock = ClockText("6:45", "PM", "sabato 1 agosto"),
            battery = BatteryState.CHARGING, torchOn = true, voiceAvailable = false,
        ),
    )

    @Test @Config(qualifiers = SMALL) fun homeSmall() = home("home_piccola")
    @Test @Config(qualifiers = SMALL) fun homeSmall13() {
        RuntimeEnvironment.setFontScale(1.3f)
        home("home_piccola_1.3", state.copy(notice = HomeNotice.RINGER, battery = BatteryState.CRITICAL))
    }
    @Test @Config(qualifiers = SMALL) fun homeSmall20() {
        RuntimeEnvironment.setFontScale(2f)
        home("home_piccola_2.0", state.copy(notice = HomeNotice.RINGER))
    }
    @Test @Config(qualifiers = "it-w360dp-h1900dp-xhdpi") fun homeLong20() {
        RuntimeEnvironment.setFontScale(2f)
        home("home_intera_2.0")
    }
    @Test @Config(qualifiers = "it-w360dp-h1300dp-xhdpi") fun homeLong13() {
        RuntimeEnvironment.setFontScale(1.3f)
        home("home_intera_1.3")
    }
    @Test @Config(qualifiers = LAND) fun homeLandscape() =
        home("home_orizzontale", state.copy(notice = HomeNotice.OFFLINE))

    @Test fun confirmCall() = capture("conferma_chiamata") { ConfirmCallScreen(contacts[1], {}, {}) }
    @Test @Config(qualifiers = SMALL) fun confirmCallSmall20() {
        RuntimeEnvironment.setFontScale(2f)
        capture("conferma_chiamata_2.0") { ConfirmCallScreen(contacts[1], {}, {}) }
    }
    @Test @Config(qualifiers = LAND) fun confirmCallLandscape() =
        capture("conferma_chiamata_orizzontale") { ConfirmCallScreen(maria, {}, {}) }
    @Test fun chooseContact() = capture("scelta_contatto") { ChooseContactScreen(contacts, {}, {}) }
    @Test @Config(qualifiers = SMALL) fun voiceUnknown() = capture("voce_non_capito") {
        MessageScreen("Non ho capito", "Prova a dire «Maria», «torcia», «foto» o «aiuto».") {}
    }

    @Test fun sosHolding() {
        rule.setContent { SeniorTheme { HomeScreen(state, HomeCallbacks()) } }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("SOS. Chiedi aiuto").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1_800)
        save("sos_pressione")
    }

    private fun sos(name: String, phase: SosPhase) =
        capture(name) { SosScreen(phase, "Maria", {}, {}, {}) }

    @Test fun sosProgress() = sos("sos_in_corso", SosPhase.InProgress)
    @Test fun sosCalling() = sos("sos_chiamata", SosPhase.Done(SosResult.CALLING))
    @Test @Config(qualifiers = SMALL) fun sosDialer() = sos("sos_112", SosPhase.Done(SosResult.DIALER_112))
    @Test @Config(qualifiers = SMALL) fun sosFailed() = sos("sos_fallito", SosPhase.Done(SosResult.FAILED))
    @Test fun sosConfirm() = capture("sos_conferma") { ConfirmSosScreen("Maria", {}, {}) }

    private fun alert(kind: AlertKind, suffix: String = "") =
        capture("avviso_${kind.name.lowercase()}$suffix") { AlertScreen(kind, {}, {}, {}) }

    @Test fun alertBatteryLow() = alert(AlertKind.BATTERY_LOW)
    @Test fun alertBatteryCritical() = alert(AlertKind.BATTERY_CRITICAL)
    @Test fun alertRinger() = alert(AlertKind.RINGER_OFF)
    @Test fun alertAirplane() = alert(AlertKind.AIRPLANE_MODE)
    @Test fun alertCheckIn() = alert(AlertKind.CHECK_IN)
    @Test @Config(qualifiers = SMALL) fun alertCheckInSmall20() {
        RuntimeEnvironment.setFontScale(2f)
        alert(AlertKind.CHECK_IN, "_2.0")
    }
    @Test @Config(qualifiers = SMALL) fun alertRingerSmall20() {
        RuntimeEnvironment.setFontScale(2f)
        alert(AlertKind.RINGER_OFF, "_2.0")
    }
    @Test @Config(qualifiers = LAND) fun alertCheckInLandscape() = alert(AlertKind.CHECK_IN, "_orizzontale")

    @Test @Config(qualifiers = SMALL) fun alertPreview() = capture("avviso_prova") {
        AlertScreen(AlertKind.CHECK_IN, {}, {}, {}, preview = true)
    }
    @Test @Config(qualifiers = SMALL) fun sosCallingSmall() = sos("sos_chiamata_piccola", SosPhase.Done(SosResult.CALLING))

    private companion object {
        const val SMALL = "it-w360dp-h640dp-xhdpi"
        const val LAND = "it-w740dp-h360dp-land-xhdpi"
    }
}
