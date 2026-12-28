package it.guiduz.seniorcare.setup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun PinField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    enabled: Boolean = true,
    @StringRes error: Int? = null,
) {
    var shown by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value,
        { typed -> onChange(typed.filter { it in '0'..'9' }.take(PinHasher.MAX_LENGTH)) },
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(label)) },
        isError = error != null,
        supportingText = error?.let { { Body(stringResource(it)) } },
        singleLine = true,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        trailingIcon = {
            IconButton({ shown = !shown }) {
                Icon(
                    if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    stringResource(if (shown) R.string.setup_pin_hide else R.string.setup_pin_show),
                )
            }
        },
    )
}

/** Scelta di un nuovo PIN. [onSecret] riceve l'hash già calcolato. */
@Composable
fun PinSetupPage(
    title: String,
    progress: Pair<Int, Int>?,
    @StringRes confirm: Int,
    onBack: () -> Unit,
    onSecret: (PinSecret) -> Unit,
    /** Se presente, un PIN c'è già e si può proseguire tenendolo. */
    onKeep: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var pin by rememberSaveable { mutableStateOf("") }
    var repeated by rememberSaveable { mutableStateOf("") }
    var checked by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val valid = PinHasher.isValid(pin)
    val keeping = onKeep != null && pin.isEmpty() && repeated.isEmpty()
    SetupPage(
        title,
        onBack,
        progress,
        actions = {
            PrimaryButton(confirm, enabled = !saving) {
                when {
                    keeping -> onKeep?.invoke()
                    valid && pin == repeated -> {
                        saving = true
                        scope.launch {
                            val secret = withContext(Dispatchers.Default) { PinHasher.create(pin) }
                            saving = false
                            onSecret(secret)
                        }
                    }
                    else -> checked = true
                }
            }
        },
    ) {
        Body(stringResource(R.string.setup_pin_intro))
        if (onKeep != null) Notice(stringResource(R.string.setup_pin_already), Tone.GOOD)
        PinField(
            pin, { pin = it; checked = false }, R.string.setup_pin_new,
            error = R.string.setup_pin_length.takeIf { checked && !valid },
        )
        PinField(
            repeated, { repeated = it; checked = false }, R.string.setup_pin_repeat,
            error = R.string.setup_pin_different.takeIf { checked && valid && pin != repeated },
        )
        Notice(stringResource(R.string.setup_pin_note), Tone.WARNING)
    }
}

@Composable
fun PinGate(secret: PinSecret, onUnlock: () -> Unit, onBack: () -> Unit) {
    val container = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val store = remember { container.store("pin_attempts", PinAttempts.serializer(), PinAttempts()) }
    val attempts by produceState<PinAttempts?>(null) { store.flow.collect { value = it } }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var checking by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }

    LaunchedEffect(attempts) {
        val current = attempts ?: return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            if (current.rebased(now) != current) store.update { it.rebased(now) }
            if (current.remainingMillis(now) == 0L) break
            delay(500)
        }
    }
    PinEntryPage(
        waitMillis = attempts?.remainingMillis(now) ?: 0,
        wrong = wrong,
        busy = checking || attempts == null,
        onBack = onBack,
        onSubmit = { pin ->
            checking = true
            scope.launch {
                val right = withContext(Dispatchers.Default) { PinHasher.verify(pin, secret) }
                store.update { if (right) PinAttempts() else it.afterFailure(System.currentTimeMillis()) }
                wrong = !right
                checking = false
                if (right) onUnlock()
            }
        },
    )
}

@Composable
fun PinEntryPage(waitMillis: Long, wrong: Boolean, busy: Boolean, onBack: () -> Unit, onSubmit: (String) -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    var forgotten by rememberSaveable { mutableStateOf(false) }
    val waiting = waitMillis > 0
    SetupPage(
        title = stringResource(R.string.setup_settings_title),
        onBack = onBack,
        actions = {
            PrimaryButton(R.string.setup_pin_enter, enabled = !busy && !waiting && PinHasher.isValid(pin)) {
                onSubmit(pin)
                pin = ""
            }
            SecondaryButton(R.string.setup_perm_return, Icons.AutoMirrored.Filled.ArrowBack, onClick = onBack)
        },
    ) {
        Body(stringResource(R.string.setup_pin_ask))
        PinField(
            pin, { pin = it }, R.string.setup_pin_label, enabled = !waiting,
            error = R.string.setup_pin_wrong.takeIf { wrong && !waiting && pin.isEmpty() },
        )
        if (waiting) {
            val seconds = (waitMillis + 999) / 1000
            Notice(stringResource(R.string.setup_pin_wait, "%d:%02d".format(seconds / 60, seconds % 60)), Tone.WARNING)
        }
        TextButton({ forgotten = !forgotten }) { Text(stringResource(R.string.setup_pin_forgotten)) }
        if (forgotten) Notice(stringResource(R.string.setup_pin_forgotten_text))
    }
}
