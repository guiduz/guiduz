package it.guiduz.seniorcare.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.ui.SeniorColors

/** Ciò che l'anziano può fare dalla Home. */
data class HomeCallbacks(
    val onContact: (TrustedContact) -> Unit = {},
    val onFixNotice: (HomeNotice) -> Unit = {},
    val onSos: () -> Unit = {},
    /** SOS da TalkBack o interruttori: da confermare. */
    val onSosAccessible: () -> Unit = {},
    val onTorch: () -> Unit = {},
    val onWhatsApp: () -> Unit = {},
    val onCamera: () -> Unit = {},
    val onPhotos: () -> Unit = {},
    val onVoice: () -> Unit = {},
    val onFamily: () -> Unit = {},
)

/** Avviso in alto e SOS in basso non scorrono mai via; il resto scorre in mezzo. */
@Composable
fun HomeScreen(state: HomeUiState, callbacks: HomeCallbacks) =
    Surface(Modifier.fillMaxSize(), color = SeniorColors.Paper, contentColor = SeniorColors.Ink) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val largeText = LocalDensity.current.fontScale >= 1.6f
            // Sui telefoni bassi i contatti devono comparire senza scorrere.
            val short = maxHeight < 700.dp
            val gap = Arrangement.spacedBy(12.dp)
            val sos = @Composable { SosButton(callbacks.onSos, callbacks.onSosAccessible) }
            if (isShortLandscape(maxWidth, maxHeight)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(0.8f).fillMaxHeight(), gap) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Header(state, short) }
                        sos()
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), gap) {
                        state.notice?.let { NoticeBar(it, callbacks.onFixNotice) }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), gap) {
                            Content(state, callbacks, if (largeText) 1 else 2, short)
                        }
                    }
                }
            } else {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), gap) {
                    state.notice?.let { NoticeBar(it, callbacks.onFixNotice) }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), gap) {
                        Header(state, short)
                        val columns = if (largeText) 1 else (this@BoxWithConstraints.maxWidth / 200.dp).toInt()
                        Content(state, callbacks, columns.coerceIn(if (largeText) 1 else 2, 4), short)
                    }
                    sos()
                }
            }
        }
    }

@Composable
private fun Header(state: HomeUiState, short: Boolean) = Column(
    Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    CappedFontScale {
        val clock = buildAnnotatedString {
            append(state.clock.time)
            state.clock.amPm?.let { withStyle(SpanStyle(fontSize = 0.35.em)) { append(" $it") } }
        }
        val size = if (short) 64 else 84
        Text(
            clock,
            style = MaterialTheme.typography.displayLarge.copy(fontSize = size.sp, lineHeight = (size + 4).sp),
            maxLines = 1,
        )
        FitText(
            state.clock.date,
            MaterialTheme.typography.headlineMedium,
            maxLines = 1,
        )
    }
    BatteryBadge(state.battery)
}

@Composable
private fun BatteryBadge(battery: BatteryState) {
    val (text, icon) = when (battery) {
        BatteryState.OK -> R.string.home_battery_ok to Icons.Filled.BatteryFull
        BatteryState.LOW -> R.string.home_battery_low to Icons.Filled.Battery2Bar
        BatteryState.CRITICAL -> R.string.home_battery_critical to Icons.Filled.BatteryAlert
        BatteryState.CHARGING -> R.string.home_battery_charging to Icons.Filled.BatteryChargingFull
    }
    val (background, foreground) = when (battery) {
        BatteryState.OK, BatteryState.CHARGING -> Color.Transparent to SeniorColors.Call
        BatteryState.LOW -> SeniorColors.Warning to SeniorColors.Ink
        BatteryState.CRITICAL -> SeniorColors.Danger to Color.White
    }
    val label = stringResource(text)
    val description = stringResource(R.string.home_battery_description, label)
    Surface(
        Modifier.clearAndSetSemantics { contentDescription = description },
        shape = RoundedCornerShape(12.dp),
        color = background,
        contentColor = foreground,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, Modifier.size(32.dp))
            Text(label, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun NoticeBar(notice: HomeNotice, onFix: (HomeNotice) -> Unit) {
    val view = when (notice) {
        HomeNotice.AIRPLANE -> NoticeView(
            R.string.home_notice_airplane, R.string.home_notice_airplane_why, R.string.home_notice_airplane_fix,
            Icons.Filled.AirplanemodeActive, Icons.Filled.AirplanemodeActive,
        )
        HomeNotice.RINGER -> NoticeView(
            R.string.home_notice_ringer, R.string.home_notice_ringer_why, R.string.home_notice_ringer_fix,
            Icons.Filled.NotificationsOff, Icons.Filled.NotificationsActive,
        )
        HomeNotice.DO_NOT_DISTURB -> NoticeView(
            R.string.home_notice_ringer, R.string.home_notice_dnd_why, R.string.home_notice_ringer_fix,
            Icons.Filled.NotificationsOff, Icons.Filled.NotificationsActive,
        )
        HomeNotice.OFFLINE -> NoticeView(
            R.string.home_notice_offline, R.string.home_notice_offline_why, R.string.home_notice_offline_fix,
            Icons.Filled.WifiOff, Icons.Filled.Wifi,
        )
    }
    CappedFontScale {
        Surface(shape = RoundedCornerShape(20.dp), color = SeniorColors.Warning, contentColor = SeniorColors.Ink) {
            Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    Icon(view.icon, contentDescription = null, Modifier.size(40.dp))
                    Column {
                        Text(stringResource(view.title), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(view.why), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                TouchSurface(
                    onClick = { onFix(notice) },
                    Modifier.fillMaxWidth(),
                    SeniorColors.Ink,
                    Color.White,
                ) {
                    Row(
                        Modifier.heightIn(min = 72.dp).padding(horizontal = 12.dp),
                        Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        Alignment.CenterVertically,
                    ) {
                        Icon(view.fixIcon, contentDescription = null, Modifier.size(32.dp))
                        Text(stringResource(view.fix), style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
    }
}

private class NoticeView(
    val title: Int, val why: Int, val fix: Int, val icon: ImageVector, val fixIcon: ImageVector,
)

@Composable
private fun Content(state: HomeUiState, callbacks: HomeCallbacks, columns: Int, short: Boolean) {
    if (state.contacts.isEmpty()) {
        Text(
            stringResource(R.string.home_contacts_empty),
            Modifier.padding(vertical = 8.dp),
            style = MaterialTheme.typography.titleLarge,
        )
    } else {
        Text(
            stringResource(R.string.home_contacts_title),
            Modifier.padding(top = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        TileGrid(state.contacts, columns) { contact, modifier, wide ->
            ContactTile(contact, modifier, wide, if (short) 80.dp else 104.dp) { callbacks.onContact(contact) }
        }
    }

    if (state.voiceAvailable) VoiceButton(callbacks.onVoice)

    TileGrid(homeActions(state, callbacks), columns) { action, modifier, wide ->
        Tile(
            stringResource(action.label), action.onClick, modifier, wide,
            color = if (action.active) SeniorColors.Warning else SeniorColors.Card,
        ) {
            Icon(action.icon, contentDescription = null, Modifier.size(56.dp), tint = SeniorColors.Primary)
        }
    }

    TouchSurface(
        callbacks.onFamily,
        Modifier.fillMaxWidth(),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(Modifier.heightIn(min = 72.dp), Arrangement.Center, Alignment.CenterVertically) {
            CappedFontScale(1.5f) {
                Text(stringResource(R.string.home_family), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
fun ContactTile(
    contact: TrustedContact,
    modifier: Modifier,
    wide: Boolean,
    figureSize: Dp = 88.dp,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.home_contact_description, contact.name)
    Tile(contact.name, onClick, modifier.semantics { contentDescription = description }, wide) {
        ContactFigure(contact, figureSize.coerceAtMost(if (wide) 88.dp else 104.dp))
    }
}

@Composable
private fun VoiceButton(onClick: () -> Unit) =
    TouchSurface(onClick, Modifier.fillMaxWidth(), SeniorColors.Primary, Color.White) {
        Row(
            Modifier.heightIn(min = 96.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Mic, contentDescription = null, Modifier.size(56.dp))
            Column {
                Text(stringResource(R.string.home_voice), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.home_voice_hint), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }

private class HomeAction(
    val label: Int, val icon: ImageVector, val active: Boolean = false, val onClick: () -> Unit,
)

private fun homeActions(state: HomeUiState, callbacks: HomeCallbacks) = listOfNotNull(
    state.torchOn?.let { on ->
        HomeAction(
            if (on) R.string.home_torch_turn_off else R.string.home_torch_turn_on,
            if (on) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn,
            active = on,
            callbacks.onTorch,
        )
    },
    if (state.whatsAppInstalled) {
        HomeAction(R.string.home_whatsapp, Icons.AutoMirrored.Filled.Chat, onClick = callbacks.onWhatsApp)
    } else null,
    HomeAction(R.string.home_camera, Icons.Filled.PhotoCamera, onClick = callbacks.onCamera),
    HomeAction(R.string.home_photos, Icons.Filled.PhotoLibrary, onClick = callbacks.onPhotos),
)
