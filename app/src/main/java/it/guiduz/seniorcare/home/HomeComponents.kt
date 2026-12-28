package it.guiduz.seniorcare.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.ui.SeniorColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Limita l'ingrandimento dei caratteri dove il testo è già enorme o la zona è fissa: oltre,
 * le parole si spezzano e resta meno spazio per il contenuto.
 */
@Composable
fun CappedFontScale(max: Float = 1.3f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(max)),
        content = content,
    )
}

/** Superficie toccabile dell'anziano: vibra sempre, mai più bassa di 72dp. */
@Composable
fun TouchSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = SeniorColors.Card,
    contentColor: Color = SeniorColors.Ink,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick() },
        modifier = modifier.heightIn(min = 72.dp),
        shape = RoundedCornerShape(20.dp),
        color = color,
        contentColor = contentColor,
        border = border,
        content = content,
    )
}

@Composable
fun BigButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = SeniorColors.Primary,
    contentColor: Color = Color.White,
    border: BorderStroke? = null,
    minHeight: Dp = 88.dp,
) = TouchSurface(onClick, modifier.fillMaxWidth(), color, contentColor, border) {
    Row(
        Modifier.heightIn(min = minHeight).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.headlineMedium)
    }
}

val TileBorder = BorderStroke(2.dp, SeniorColors.Primary)

/** Riquadro con figura e parola: affiancate se [wide], altrimenti una sopra l'altra. */
@Composable
fun Tile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    wide: Boolean,
    color: Color = SeniorColors.Card,
    figure: @Composable () -> Unit,
) = TouchSurface(onClick, modifier, color, border = TileBorder) {
    // Una parola sola non va mai spezzata: si rimpicciolisce.
    val lines = if (' ' in label.trim()) 2 else 1
    if (wide) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            figure()
            FittedText(label, lines, TextAlign.Start, Modifier.weight(1f))
        }
    } else {
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            figure()
            FittedText(label, lines, TextAlign.Center, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FittedText(text: String, lines: Int, align: TextAlign, modifier: Modifier) =
    FitText(text, MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp, textAlign = align), lines, modifier)

@Composable
fun FitText(
    text: String,
    style: TextStyle,
    maxLines: Int,
    modifier: Modifier = Modifier,
) = BasicText(
    text = text,
    modifier = modifier,
    style = style.copy(color = LocalContentColor.current, lineHeight = 1.15.em),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(
        minFontSize = 18.sp, maxFontSize = style.fontSize, stepSize = 1.sp,
    ),
)

/** Righe di riquadri della stessa altezza; l'ultimo, se dispari, occupa tutta la riga. */
@Composable
fun <T> TileGrid(items: List<T>, columns: Int, tile: @Composable (T, Modifier, Boolean) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(columns).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight(), row.size == 1) }
            }
        }
    }

/** Foto del contatto o iniziali giganti. Decorativo: il nome è sempre scritto accanto. */
@Composable
fun ContactFigure(contact: TrustedContact, size: Dp) {
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val photo by produceState<ImageBitmap?>(null, contact.photoPath, pixels) {
        value = contact.photoPath?.let { withContext(Dispatchers.IO) { loadPhoto(it, pixels) } }
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(16.dp)).background(SeniorColors.Primary)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val image = photo
        if (image != null) {
            Image(image, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            // Dimensione legata al riquadro, non alle preferenze di testo.
            val letters = with(LocalDensity.current) { (size * 0.46f).toSp() }
            Text(
                initials(contact.name),
                color = Color.White,
                style = MaterialTheme.typography.displayLarge.copy(fontSize = letters, lineHeight = letters),
                maxLines = 1,
            )
        }
    }
}

private fun loadPhoto(path: String, target: Int): ImageBitmap? = runCatching {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, options)
    val smallest = minOf(options.outWidth, options.outHeight)
    options.inSampleSize = (smallest / target.coerceAtLeast(1)).coerceAtLeast(1)
    options.inJustDecodeBounds = false
    BitmapFactory.decodeFile(path, options)?.asImageBitmap()
}.getOrNull()

/**
 * Una sola cosa per schermata: figura, frase, pulsanti fissi in basso (a destra in orizzontale).
 * Sostituisce la Home invece di coprirla, così TalkBack non legge ciò che sta sotto.
 */
@Composable
fun PromptScreen(
    title: String,
    body: String?,
    background: Color = SeniorColors.Paper,
    contentColor: Color = SeniorColors.Ink,
    figure: (@Composable () -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
    buttons: @Composable ColumnScope.() -> Unit,
) = Surface(Modifier.fillMaxSize(), color = background, contentColor = contentColor) {
    CappedFontScale {
        BoxWithConstraints(Modifier.safeDrawingPadding().padding(20.dp)) {
            val message = @Composable { modifier: Modifier ->
                Box(modifier, contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        figure?.invoke()
                        Text(
                            title,
                            Modifier.semantics { heading(); liveRegion = LiveRegionMode.Assertive },
                            style = MaterialTheme.typography.displayLarge
                                .copy(fontSize = 42.sp, lineHeight = 48.sp, lineBreak = LineBreak.Heading),
                            textAlign = TextAlign.Center,
                        )
                        body?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.titleLarge
                                    .copy(fontSize = 26.sp, lineHeight = 34.sp, lineBreak = LineBreak.Heading),
                                textAlign = TextAlign.Center,
                            )
                        }
                        extra?.invoke()
                    }
                }
            }
            if (isShortLandscape(maxWidth, maxHeight)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    message(Modifier.weight(1.2f).fillMaxHeight())
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        content = buttons,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    message(Modifier.weight(1f).fillMaxWidth())
                    buttons()
                }
            }
        }
    }
}

fun isShortLandscape(width: Dp, height: Dp) = width > height && height < 520.dp

val OnRedBorder = BorderStroke(2.dp, Color.White)

@Composable
fun SecondaryButton(text: String, icon: ImageVector, onClick: () -> Unit, minHeight: Dp = 88.dp) = BigButton(
    text, icon, onClick,
    color = SeniorColors.Card, contentColor = SeniorColors.Ink,
    border = BorderStroke(2.dp, SeniorColors.Ink), minHeight = minHeight,
)
