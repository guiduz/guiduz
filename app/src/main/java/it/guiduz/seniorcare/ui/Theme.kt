package it.guiduz.seniorcare.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colori con significato fisso: ogni coppia sfondo/bianco supera il contrasto 4.5:1. */
object SeniorColors {
    val Primary = Color(0xFF0B4F6C)
    val Call = Color(0xFF1B6B2F)
    val Danger = Color(0xFFB3141B)
    /** Avvisi: va usato con testo [Ink], non bianco. */
    val Warning = Color(0xFFFFC94A)
    val Ink = Color(0xFF14212B)
    val Paper = Color(0xFFFBF8F2)
    val Card = Color(0xFFFFFFFF)
}

private val Scheme = lightColorScheme(
    primary = SeniorColors.Primary,
    onPrimary = Color.White,
    error = SeniorColors.Danger,
    onError = Color.White,
    background = SeniorColors.Paper,
    onBackground = SeniorColors.Ink,
    surface = SeniorColors.Card,
    onSurface = SeniorColors.Ink,
    onSurfaceVariant = Color(0xFF3D4B56),
)

private val Type = Typography(
    displayLarge = TextStyle(fontSize = 72.sp, lineHeight = 76.sp, fontWeight = FontWeight.Bold),
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp),
    bodyMedium = TextStyle(fontSize = 18.sp, lineHeight = 25.sp),
    labelLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
)

/** Solo tema chiaro: l'aspetto non deve cambiare da un giorno all'altro. */
@Composable
fun SeniorTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
