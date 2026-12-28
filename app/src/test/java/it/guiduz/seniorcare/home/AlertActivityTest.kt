package it.guiduz.seniorcare.home

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import it.guiduz.seniorcare.container
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.core.SosResult
import it.guiduz.seniorcare.guard.InactivityState
import it.guiduz.seniorcare.guard.RuntimeState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class AlertActivityTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = context.container
    private val runtime = container.guardian.runtime

    @Before fun pendingCheckIn() = runBlocking {
        battery(12)
        container.settings.update { AppSettings(setupCompleted = true, speakAlerts = false) }
        runtime.update { RuntimeState(inactivity = InactivityState(lastInteraction = 1, checkInAt = 2)) }
    }

    @After fun closeSos() = SosSession.shared.dismiss()

    @Suppress("DEPRECATION")
    private fun battery(percent: Int) = context.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, percent)
            .putExtra(BatteryManager.EXTRA_SCALE, 100).putExtra(BatteryManager.EXTRA_PLUGGED, 0),
    )

    private fun launch(kind: AlertKind, preview: Boolean = false, test: (ActivityScenario<AlertActivity>) -> Unit) =
        ActivityScenario.launch<AlertActivity>(AlertActivity.intent(context, kind, preview)).use(test)

    private fun ActivityScenario<AlertActivity>.deliver(kind: AlertKind) =
        // Robolectric non instrada startActivity verso un'istanza singleInstance già aperta.
        onActivity {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, AlertActivity.intent(it, kind))
        }

    private fun ActivityScenario<AlertActivity>.finishing(): Boolean {
        if (state == Lifecycle.State.DESTROYED) return true
        var result = false
        onActivity { result = it.isFinishing }
        return result
    }

    private fun eventually(what: String, condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.waitForIdle()
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("Mai avvenuto: $what")
    }

    private fun shows(text: String) = runCatching { rule.onNodeWithText(text).assertExists() }.isSuccess

    @Test fun `Indietro non risponde a Tutto bene, un altro avviso non lo cancella`() =
        launch(AlertKind.CHECK_IN) { scenario ->
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            assertTrue(shows("Tutto bene?"))
            scenario.deliver(AlertKind.BATTERY_LOW)
            assertTrue(shows("Tutto bene?"))

            rule.onNodeWithText("Sto bene").performClick()
            eventually("resta la batteria") { shows("Metti il telefono in carica") }
            eventually("risposta registrata") { runBlocking { runtime.current().inactivity.checkInAt == null } }
            assertFalse(scenario.finishing())
        }

    @Test fun `la notifica dello stesso avviso non lo mette due volte in coda`() =
        launch(AlertKind.BATTERY_LOW) { scenario ->
            scenario.deliver(AlertKind.BATTERY_LOW)
            rule.onNodeWithText("Ho capito").performClick()
            eventually("chiusura") { scenario.finishing() }
        }

    @Test fun `Tutto bene lasciato aperto sparisce se l'episodio e rientrato`() =
        launch(AlertKind.CHECK_IN) { scenario ->
            scenario.moveToState(Lifecycle.State.CREATED)
            runBlocking { runtime.update { RuntimeState() } }
            scenario.deliver(AlertKind.BATTERY_LOW)
            scenario.moveToState(Lifecycle.State.RESUMED)
            eventually("si vede la batteria") { shows("Metti il telefono in carica") }
        }

    @Test fun `batteria ricaricata mentre l'avviso era nascosto`() = launch(AlertKind.BATTERY_LOW) { scenario ->
        assertTrue(shows("Metti il telefono in carica"))
        scenario.moveToState(Lifecycle.State.CREATED)
        battery(80)
        scenario.moveToState(Lifecycle.State.RESUMED)
        eventually("chiusura") { scenario.finishing() }
    }

    @Test fun `ricreata durante l'SOS mostra ancora l'esito`() {
        val answer = CompletableDeferred<SosResult>()
        // Senza avvisi in coda, come dopo "Ho bisogno di aiuto".
        SosSession.shared.start(CoroutineScope(Dispatchers.Default)) { answer.await() }
        ActivityScenario.launch<AlertActivity>(Intent(context, AlertActivity::class.java)).use { scenario ->
            scenario.recreate()
            assertTrue(shows("Sto chiedendo aiuto"))
            answer.complete(SosResult.FAILED)
            eventually("esito") { shows("Non riesco a chiamare") }
            rule.onNodeWithText("Chiudi").performClick()
            eventually("chiusura") { scenario.finishing() }
        }
    }

    @Test fun `un esito SOS dimenticato non copre un nuovo Tutto bene`() {
        SosSession.shared.start(CoroutineScope(Dispatchers.Default)) { SosResult.FAILED }
        eventually("esito") { SosSession.shared.phase.value is SosPhase.Done }
        ShadowSystemClock.advanceBy(Duration.ofHours(8))
        launch(AlertKind.CHECK_IN) { assertTrue(shows("Tutto bene?")) }
    }

    @Test fun `la prova si riconosce, sopravvive alla rotazione e non fa nulla di vero`() {
        listOf("Sto bene", "Ho bisogno di aiuto").forEach { button ->
            launch(AlertKind.CHECK_IN, preview = true) { scenario ->
                scenario.recreate()
                assertTrue(shows("Prova"))
                rule.onNodeWithText(button).performClick()
                eventually("chiusura") { scenario.finishing() }
            }
        }
        Thread.sleep(200)
        assertEquals(SosPhase.Idle, SosSession.shared.phase.value)
        assertNotNull(runBlocking { runtime.current().inactivity.checkInAt })
    }

    @Test fun `la prova della batteria non si chiude da sola`() {
        battery(90)
        launch(AlertKind.BATTERY_LOW, preview = true) { scenario ->
            Thread.sleep(200)
            rule.waitForIdle()
            assertTrue(shows("Prova"))
            assertFalse(scenario.finishing())
        }
    }
}
