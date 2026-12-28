package it.guiduz.seniorcare.setup

import android.Manifest
import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.ui.SeniorTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xhdpi")
@OptIn(ExperimentalRoborazziApi::class)
class SetupFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val maria = TrustedContact("m", "Maria", "333 1234567", isCaregiver = true)
    private var exits = 0
    private var home by mutableStateOf(false)
    private val restoration by lazy { StateRestorationTester(rule) }

    private fun text(@StringRes id: Int, vararg args: Any) = app.getString(id, *args)
    private fun stored() = runBlocking { app.container.settings.current() }
    private fun attempts() = runBlocking { app.container.store("pin_attempts", PinAttempts.serializer(), PinAttempts()).current() }

    /** Il DataStore è unico per processo e sopravvive fra un test e l'altro. */
    @Before fun clean() = runBlocking {
        app.container.settings.update { AppSettings() }
        app.container.store("pin_attempts", PinAttempts.serializer(), PinAttempts()).update { PinAttempts() }
    }

    private fun show(initial: AppSettings = AppSettings()) {
        runBlocking { app.container.settings.update { initial } }
        restoration.setContent {
            SeniorTheme {
                val settings by app.container.settings.flow.collectAsState(null)
                settings?.let { if (home) Text("HOME") else SetupRoute(it) { exits++; home = true } }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitFor(@StringRes id: Int, vararg args: Any) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(text(id, *args))).fetchSemanticsNodes().isNotEmpty() }

    /** Oltre ad attendere fa girare il looper, da cui passano i salvataggi. */
    private fun eventually(condition: () -> Boolean) = rule.waitUntil(10_000) {
        rule.waitForIdle()
        condition()
    }

    private fun tap(@StringRes id: Int, scroll: Boolean = false) {
        waitFor(id)
        rule.onAllNodes(hasText(text(id))).onFirst().apply { if (scroll) performScrollTo() }.performClick()
    }

    private fun type(@StringRes label: Int, value: String) =
        rule.onNode(hasText(text(label)) and hasSetTextAction()).performScrollTo().performTextInput(value)

    private fun enterPin(pin: String) {
        type(R.string.setup_pin_label, pin)
        tap(R.string.setup_pin_enter)
    }

    @Test fun `configurazione completa dal benvenuto all'attivazione`() {
        show()
        rule.onNode(hasText(text(R.string.setup_next))).assertIsNotEnabled()
        type(R.string.setup_owner_name, "Rosa ")
        tap(R.string.setup_welcome_consent, scroll = true)
        tap(R.string.setup_next)

        waitFor(R.string.setup_people_none)
        rule.onNode(hasText(text(R.string.setup_next))).assertIsNotEnabled()
        tap(R.string.setup_people_add, scroll = true)
        tap(R.string.setup_save)
        waitFor(R.string.setup_people_name_missing)
        type(R.string.setup_people_name, "Maria")
        type(R.string.setup_people_phone, "333 1234567")
        // Quanto digitato deve resistere alla rotazione.
        restoration.emulateSavedInstanceStateRestore()
        tap(R.string.setup_save)
        waitFor(R.string.setup_people_sos)
        tap(R.string.setup_next)

        waitFor(R.string.setup_perm_intro)
        tap(R.string.setup_next)
        waitFor(R.string.setup_perm_skip_title)
        captureScreenRoboImage("build/outputs/roborazzi/setup_dialogo_autorizzazioni.png")
        tap(R.string.setup_perm_skip)
        waitFor(R.string.setup_dnd_intro)
        tap(R.string.setup_next)

        type(R.string.setup_pin_new, "4821")
        type(R.string.setup_pin_repeat, "4822")
        tap(R.string.setup_next)
        waitFor(R.string.setup_pin_different)
        rule.onNode(hasText(text(R.string.setup_pin_repeat)) and hasSetTextAction()).performTextReplacement("4821")
        tap(R.string.setup_next)

        waitFor(R.string.setup_summary_pin)
        waitFor(R.string.setup_summary_sos, "Maria")
        assertFalse(stored().setupCompleted)
        tap(R.string.setup_activate)
        eventually { exits == 1 }

        val saved = stored()
        assertTrue(saved.setupCompleted)
        assertEquals("Rosa", saved.ownerName)
        assertEquals(listOf("Maria"), saved.caregivers.map { it.name })
        assertTrue(PinHasher.verify("4821", saved.pinSecret!!))
    }

    private fun configured() =
        AppSettings(setupCompleted = true, ownerName = "Rosa", contacts = listOf(maria)).withPin(PinHasher.create("4821"))

    @Test fun `le impostazioni si aprono col PIN e si salvano subito`() {
        show(configured())
        enterPin("4821")
        tap(R.string.setup_battery_title)
        waitFor(R.string.setup_battery_low)
        val more = hasContentDescription(text(R.string.setup_increase, text(R.string.setup_battery_critical)))
        rule.onNode(more).performScrollTo().performClick()
        eventually { stored().batteryCriticalPercent == 15 }
        assertEquals(20, stored().batteryLowPercent)
        rule.onNode(hasContentDescription(text(R.string.setup_back))).performClick()
        waitFor(R.string.setup_people_title)
    }

    @Test fun `andare in background riporta alla Home`() {
        show(configured())
        enterPin("4821")
        waitFor(R.string.setup_battery_title)
        leaveAndReturn()
        assertHome()
    }

    @Test fun `andare in background dalla richiesta del PIN riporta alla Home`() {
        show(configured())
        waitFor(R.string.setup_pin_ask)
        leaveAndReturn()
        assertHome()
    }

    @Test fun `dalla richiesta del PIN si torna indietro col tasto grande`() {
        show(configured())
        tap(R.string.setup_perm_return)
        assertHome()
    }

    @Test fun `la prima configurazione resta dov'e' andando in background`() {
        show()
        leaveAndReturn()
        waitFor(R.string.setup_welcome_title)
        assertEquals(0, exits)
    }

    @Test fun `il lasciapassare decade se la schermata esterna non si apre`() {
        shadowOf(app).checkActivities(true)
        show(configured())
        enterPin("4821")
        tap(R.string.setup_dnd_title, scroll = true)
        tap(R.string.setup_dnd_open, scroll = true)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(3_500)
        rule.waitForIdle()
        leaveAndReturn()
        assertHome()
    }

    @Test fun `togliere l'ultimo familiare chiede conferma`() {
        show(configured())
        enterPin("4821")
        tap(R.string.setup_people_title)
        tap(R.string.setup_edit, scroll = true)
        tap(R.string.setup_people_caregiver, scroll = true)
        tap(R.string.setup_save)
        waitFor(R.string.setup_people_last_text)
        captureScreenRoboImage("build/outputs/roborazzi/setup_dialogo_ultimo_familiare.png")
        assertEquals(1, stored().caregivers.size)
        tap(R.string.setup_people_last_confirm)
        eventually { stored().caregivers.isEmpty() }
        assertEquals(1, stored().contacts.size)
    }

    @Test fun `la rubrica spiega il permesso e si apre anche senza`() {
        show(configured())
        enterPin("4821")
        tap(R.string.setup_people_title)
        tap(R.string.setup_people_pick, scroll = true)
        waitFor(R.string.setup_people_ask_text)
        captureScreenRoboImage("build/outputs/roborazzi/setup_dialogo_contatti.png")
        tap(R.string.setup_people_ask_decline)
        rule.waitForIdle()
        assertEquals(Intent.ACTION_PICK, shadowOf(app).nextStartedActivity.action)
    }

    private fun leaveAndReturn() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun assertHome() {
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("HOME")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, exits)
    }

    @Test fun `tornare da una schermata aperta dalle impostazioni non richiede il PIN`() {
        show(configured())
        enterPin("4821")
        tap(R.string.setup_dnd_title, scroll = true)
        tap(R.string.setup_dnd_open, scroll = true)
        assertNotNull(shadowOf(app).nextStartedActivity)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor(R.string.setup_dnd_open)
        // Il permesso di rientro vale una volta sola.
        leaveAndReturn()
        assertHome()
    }

    @Test fun `al quinto errore si aspetta, e l'attesa resta su disco`() {
        show(configured())
        repeat(5) { round ->
            enterPin("000$round")
            eventually { attempts().failures == round + 1 }
        }
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText("Troppi errori", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(attempts().remainingMillis(System.currentTimeMillis()) > 20_000)
        rule.onNode(hasText(text(R.string.setup_pin_enter))).assertIsNotEnabled()
        waitFor(R.string.setup_pin_ask)
    }

    @Test fun `eliminare chiede conferma`() {
        show(configured())
        enterPin("4821")
        tap(R.string.setup_people_title)
        tap(R.string.setup_delete, scroll = true)
        waitFor(R.string.setup_people_delete_title, "Maria")
        assertEquals(1, stored().contacts.size)
        rule.onAllNodes(hasText(text(R.string.setup_delete))).onLast().performClick()
        eventually { stored().contacts.isEmpty() }
    }

    @Test fun `una autorizzazione concessa risulta concessa`() {
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)
        assertTrue(app.isGranted(PermissionItem.SMS))
        assertFalse(app.isGranted(PermissionItem.CONTACTS))
        assertTrue(app.settingsIntents(PermissionItem.OVERLAY).isNotEmpty())
    }
}
