package it.guiduz.seniorcare.setup

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.ui.SeniorColors

/** Il familiare legge più testo dell'anziano: caratteri un po' più piccoli e superfici neutre. */
@Composable
fun SetupTheme(content: @Composable () -> Unit) {
    val soft = Color(0xFFE4ECEF)
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            surfaceContainerHigh = SeniorColors.Card,
            surfaceContainerHighest = soft,
            surfaceVariant = soft,
            secondaryContainer = soft,
            onSecondaryContainer = SeniorColors.Primary,
            outline = Color(0xFF62717C),
            outlineVariant = Color(0xFFD5DBDD),
        ),
        typography = MaterialTheme.typography.copy(
            headlineMedium = TextStyle(fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold),
            headlineSmall = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
            titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 25.sp),
            bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
            bodySmall = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
            labelLarge = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        ),
    ) {
        // Senza una Surface attorno, il testo sarebbe nero pieno.
        CompositionLocalProvider(LocalContentColor provides SeniorColors.Ink, content = content)
    }
}

/** Pagina con titolo fisso, contenuto scorrevole e azioni sempre visibili in basso. */
@Composable
fun SetupPage(
    title: String,
    onBack: (() -> Unit)?,
    progress: Pair<Int, Int>? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxSize().background(SeniorColors.Paper).windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.first.toFloat() / progress.second },
                modifier = Modifier.fillMaxWidth(),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        Row(Modifier.wide().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onBack, Modifier.size(52.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.setup_back))
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                if (progress != null) {
                    Text(
                        stringResource(R.string.setup_step, progress.first, progress.second),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            }
        }
        Column(
            Modifier.weight(1f).wide().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
        if (actions != null) {
            HorizontalDivider()
            Column(
                Modifier.wide().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
    }
}

private fun Modifier.wide() = widthIn(max = 640.dp).fillMaxWidth()

@Composable
fun Body(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = color)

@Composable
fun SubTitle(@StringRes text: Int) =
    Text(
        stringResource(text),
        Modifier.padding(top = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )

@Composable
fun PrimaryButton(@StringRes text: Int, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled, shape = RoundedCornerShape(12.dp)) {
        Text(stringResource(text), textAlign = TextAlign.Center)
    }

@Composable
fun SecondaryButton(@StringRes text: Int, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(
        onClick,
        Modifier.fillMaxWidth().heightIn(min = 52.dp),
        enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = SeniorColors.Primary),
        border = BorderStroke(1.dp, if (enabled) SeniorColors.Primary else MaterialTheme.colorScheme.outlineVariant),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(stringResource(text), textAlign = TextAlign.Center)
    }

@Composable
fun PaperCard(content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = SeniorColors.Card),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

enum class Tone(val background: Color, val accent: Color, val icon: ImageVector) {
    INFO(Color(0xFFE6EFF3), SeniorColors.Primary, Icons.Filled.Info),
    GOOD(Color(0xFFE5F1E7), SeniorColors.Call, Icons.Filled.CheckCircle),
    WARNING(Color(0xFFFFF1CC), Color(0xFF7A4B00), Icons.Filled.Warning),
}

@Composable
fun Notice(text: String, tone: Tone = Tone.INFO, extra: (@Composable ColumnScope.() -> Unit)? = null) = Card(
    Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = tone.background, contentColor = SeniorColors.Ink),
) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusLine(text, tone)
        extra?.invoke(this)
    }
}

@Composable
fun StatusLine(text: String, tone: Tone) = Row {
    Icon(tone.icon, null, Modifier.padding(top = 1.dp).size(22.dp), tint = tone.accent)
    Spacer(Modifier.width(10.dp))
    Body(text)
}

@Composable
fun SwitchRow(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (description != null) Body(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked, onCheckedChange = null)
}

@Composable
fun ChoiceRow(title: String, description: String, selected: Boolean, onSelect: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect),
) {
    RadioButton(selected, onClick = null, Modifier.padding(top = 2.dp, end = 12.dp))
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Body(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun StepperRow(title: String, value: String, onStep: (up: Boolean) -> Unit) = Column {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton({ onStep(false) }, Modifier.size(52.dp)) {
            Icon(Icons.Filled.Remove, stringResource(R.string.setup_decrease, title))
        }
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        FilledTonalIconButton({ onStep(true) }, Modifier.size(52.dp)) {
            Icon(Icons.Filled.Add, stringResource(R.string.setup_increase, title))
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    @StringRes confirm: Int,
    @StringRes dismiss: Int = R.string.setup_cancel,
    dangerous: Boolean = false,
    onDismiss: () -> Unit,
    onDecline: () -> Unit = {},
    onConfirm: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
    text = { Column(Modifier.verticalScroll(rememberScrollState())) { Body(text) } },
    confirmButton = {
        TextButton({ onDismiss(); onConfirm() }) {
            Text(stringResource(confirm), color = if (dangerous) SeniorColors.Danger else SeniorColors.Primary)
        }
    },
    dismissButton = { TextButton({ onDismiss(); onDecline() }) { Text(stringResource(dismiss)) } },
)
