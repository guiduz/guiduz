package it.guiduz.seniorcare.home

import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.ui.SeniorColors
import kotlinx.coroutines.delay

const val SOS_HOLD_MS = 3_000L
private const val HINT_VISIBLE_MS = 6_000L
private val HoldFill = Color(0xFF74090E)

private enum class SosHint { IDLE, HOLDING, RELEASED }

/**
 * [onHeld] dopo tre secondi di pressione. [onAccessibleClick] per TalkBack e interruttori,
 * che non possono tenere premuto: chi lo riceve deve chiedere conferma.
 */
@Composable
fun SosButton(onHeld: () -> Unit, onAccessibleClick: () -> Unit, modifier: Modifier = Modifier) {
    val vibrator = LocalContext.current.getSystemService(Vibrator::class.java)
    var hint by remember { mutableStateOf(SosHint.IDLE) }
    var progress by remember { mutableFloatStateOf(0f) }
    val currentOnHeld by rememberUpdatedState(onHeld)

    LaunchedEffect(hint) {
        progress = 0f
        when (hint) {
            // I fotogrammi e non un'animazione: con le animazioni disattivate finirebbe subito.
            SosHint.HOLDING -> {
                val start = withFrameMillis { it }
                var second = 0
                while (progress < 1f) {
                    val elapsed = withFrameMillis { it } - start
                    progress = (elapsed / SOS_HOLD_MS.toFloat()).coerceAtMost(1f)
                    if (elapsed / 1000 > second) { second++; vibrator?.buzz(60) }
                }
            }
            SosHint.RELEASED -> { delay(HINT_VISIBLE_MS); hint = SosHint.IDLE }
            SosHint.IDLE -> Unit
        }
    }

    val text = stringResource(
        when (hint) {
            SosHint.IDLE -> R.string.home_sos_idle
            SosHint.HOLDING -> R.string.home_sos_holding
            SosHint.RELEASED -> R.string.home_sos_released
        },
    )
    val description = stringResource(R.string.home_sos_description)
    val action = stringResource(R.string.home_sos_action)
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(SeniorColors.Danger)
            .drawBehind { drawRect(HoldFill, Offset.Zero, Size(size.width * progress, size.height)) }
            .pointerInput(Unit) {
                detectSosHold(
                    onStart = { hint = SosHint.HOLDING; vibrator?.buzz(40) },
                    onEnd = { held ->
                        hint = if (held) SosHint.IDLE else SosHint.RELEASED
                        if (held) { vibrator?.buzz(400); currentOnHeld() }
                    },
                )
            }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = description
                stateDescription = text
                onClick(action) { onAccessibleClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        CappedFontScale {
            Column(
                Modifier.heightIn(min = 108.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.home_sos),
                    color = Color.White,
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp, lineHeight = 50.sp),
                )
                Text(
                    text,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(lineBreak = LineBreak.Heading),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Il dito può tremare e scivolare anche fuori dal tasto: conta solo che resti lì vicino. */
private suspend fun PointerInputScope.detectSosHold(onStart: () -> Unit, onEnd: (held: Boolean) -> Unit) {
    val margin = 64.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        onStart()
        val released = withTimeoutOrNull(SOS_HOLD_MS) {
            while (true) {
                val event = awaitPointerEvent()
                event.changes.forEach { it.consume() }
                val finger = event.changes.firstOrNull { it.id == down.id }
                if (finger == null || !finger.pressed || !finger.position.isNear(size, margin)) break
            }
        }
        onEnd(released == null)
    }
}

private fun Offset.isNear(area: IntSize, margin: Float) =
    x in -margin..area.width + margin && y in -margin..area.height + margin

private fun Vibrator.buzz(millis: Long) =
    vibrate(VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE))
