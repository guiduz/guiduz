package it.guiduz.seniorcare.home

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import it.guiduz.seniorcare.core.AlertKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlertActivityTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `Indietro non risponde a Tutto bene, un altro avviso non lo cancella`() {
        ActivityScenario.launch<AlertActivity>(AlertActivity.intent(context, AlertKind.CHECK_IN)).use { scenario ->
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithText("Tutto bene?").assertExists()
            scenario.onActivity { it.startActivity(AlertActivity.intent(it, AlertKind.BATTERY_LOW)) }
            rule.onNodeWithText("Tutto bene?").assertExists()
            scenario.onActivity { assertFalse(it.isFinishing) }

            rule.onNodeWithText("Sto bene").performClick()
            rule.waitForIdle()
            scenario.onActivity { assertTrue(it.isFinishing) }
        }
    }
}
