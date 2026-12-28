package it.guiduz.seniorcare.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import it.guiduz.seniorcare.ui.SeniorTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SosButtonTest {
    @get:Rule val rule = createComposeRule()
    private var held = 0
    private var asked = 0
    private val button get() = rule.onNodeWithContentDescription("SOS. Chiedi aiuto")

    @Before fun show() {
        rule.setContent {
            SeniorTheme {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    SosButton(onHeld = { held++ }, onAccessibleClick = { asked++ })
                }
            }
        }
        rule.mainClock.autoAdvance = false
    }

    private fun assertHint(text: String) {
        rule.mainClock.advanceTimeByFrame()
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text))
    }

    @Test fun `tre secondi fanno partire l'SOS una volta sola`() {
        button.performTouchInput { down(center) }
        assertHint("Continua a premere")
        rule.mainClock.advanceTimeBy(3_100)
        assertEquals(1, held)
        rule.mainClock.advanceTimeBy(5_000)
        button.performTouchInput { up() }
        assertEquals(1, held)
    }

    @Test fun `due secondi annullano e spiegano`() {
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(2_000)
        button.performTouchInput { up() }
        assertHint("Hai lasciato presto. Tieni premuto.")
        rule.mainClock.advanceTimeBy(3_000)
        assertEquals(0, held)
    }

    @Test fun `il tremore non annulla, nemmeno appena fuori dal tasto`() {
        button.performTouchInput { down(center) }
        repeat(14) { i ->
            rule.mainClock.advanceTimeBy(200)
            button.performTouchInput { moveBy(Offset(if (i % 2 == 0) 25f else -25f, 8f)) }
        }
        rule.mainClock.advanceTimeBy(400)
        assertEquals(1, held)
    }

    @Test fun `allontanare il dito annulla`() {
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1_000)
        button.performTouchInput { moveBy(Offset(0f, -300f)) }
        rule.mainClock.advanceTimeBy(3_000)
        assertEquals(0, held)
    }

    @Test fun `con TalkBack si chiede conferma`() {
        button.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, asked)
        assertEquals(0, held)
    }
}
