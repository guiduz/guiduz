package it.guiduz.seniorcare.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.AlertKind
import it.guiduz.seniorcare.ui.SeniorColors

class AlertText(val title: Int, val body: Int)

fun alertText(kind: AlertKind) = when (kind) {
    AlertKind.BATTERY_LOW -> AlertText(R.string.alert_battery_low_title, R.string.alert_battery_low_body)
    AlertKind.BATTERY_CRITICAL ->
        AlertText(R.string.alert_battery_critical_title, R.string.alert_battery_critical_body)
    AlertKind.RINGER_OFF -> AlertText(R.string.alert_ringer_title, R.string.alert_ringer_body)
    AlertKind.AIRPLANE_MODE -> AlertText(R.string.alert_airplane_title, R.string.alert_airplane_body)
    AlertKind.CHECK_IN -> AlertText(R.string.alert_check_in_title, R.string.alert_check_in_body)
}

/** [onMain] è il rimedio (o "Sto bene"), [onHelp] solo per CHECK_IN. */
@Composable
fun AlertScreen(
    kind: AlertKind,
    onMain: () -> Unit,
    onHelp: () -> Unit,
    onDismiss: () -> Unit,
    preview: Boolean = false,
) {
    val background = when (kind) {
        AlertKind.BATTERY_CRITICAL -> SeniorColors.Danger
        AlertKind.CHECK_IN -> SeniorColors.Paper
        else -> SeniorColors.Warning
    }
    val text = alertText(kind)
    PromptScreen(
        title = stringResource(text.title),
        body = stringResource(text.body),
        background = background,
        contentColor = if (kind == AlertKind.BATTERY_CRITICAL) Color.White else SeniorColors.Ink,
        figure = {
            if (preview) PreviewLabel()
            PromptIcon(alertIcon(kind))
        },
    ) {
        when (kind) {
            AlertKind.BATTERY_CRITICAL -> BigButton(
                stringResource(R.string.home_ok), Icons.Filled.Check, onMain,
                color = Color.White, contentColor = SeniorColors.Danger, minHeight = 112.dp,
            )
            AlertKind.BATTERY_LOW -> OnYellowButton(R.string.home_ok, Icons.Filled.Check, onMain)
            AlertKind.RINGER_OFF -> {
                OnYellowButton(R.string.home_notice_ringer_fix, Icons.Filled.NotificationsActive, onMain)
                NotNowButton(onDismiss)
            }
            AlertKind.AIRPLANE_MODE -> {
                OnYellowButton(R.string.home_notice_airplane_fix, Icons.Filled.AirplanemodeActive, onMain)
                NotNowButton(onDismiss)
            }
            AlertKind.CHECK_IN -> {
                BigButton(
                    stringResource(R.string.alert_check_in_ok), Icons.Filled.Check, onMain,
                    color = SeniorColors.Call, minHeight = 120.dp,
                )
                BigButton(
                    stringResource(R.string.alert_check_in_help), Icons.Filled.Sos, onHelp,
                    color = SeniorColors.Danger, minHeight = 120.dp,
                )
            }
        }
    }
}

@Composable
private fun PreviewLabel() = Surface(
    shape = RoundedCornerShape(12.dp), color = SeniorColors.Primary, contentColor = Color.White,
) {
    Text(
        stringResource(R.string.alert_preview),
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        style = MaterialTheme.typography.headlineMedium,
    )
}

@Composable
private fun OnYellowButton(text: Int, icon: ImageVector, onClick: () -> Unit) =
    BigButton(stringResource(text), icon, onClick, color = SeniorColors.Ink, minHeight = 112.dp)

@Composable
private fun NotNowButton(onClick: () -> Unit) = BigButton(
    stringResource(R.string.alert_not_now), Icons.Filled.Close, onClick,
    color = SeniorColors.Warning, contentColor = SeniorColors.Ink,
    border = BorderStroke(2.dp, SeniorColors.Ink), minHeight = 72.dp,
)

private fun alertIcon(kind: AlertKind) = when (kind) {
    AlertKind.BATTERY_LOW, AlertKind.BATTERY_CRITICAL -> Icons.Filled.BatteryAlert
    AlertKind.RINGER_OFF -> Icons.Filled.NotificationsOff
    AlertKind.AIRPLANE_MODE -> Icons.Filled.AirplanemodeActive
    AlertKind.CHECK_IN -> Icons.Filled.Favorite
}
