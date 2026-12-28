package it.guiduz.seniorcare.setup

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.TrustedContact
import it.guiduz.seniorcare.ui.SeniorColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID

private val DraftSaver = Saver<ContactDraft?, String>(
    save = { draft -> draft?.let { Json.encodeToString(ContactDraft.serializer(), it) } },
    restore = { Json.decodeFromString(ContactDraft.serializer(), it) },
)

private enum class PhotoProblem { UNREADABLE, NO_PICKER }

/** Elenco e scheda di modifica. [frame] è la pagina attorno all'elenco: passo guidato o impostazioni. */
@Composable
fun PeopleRoute(
    contacts: List<TrustedContact>,
    onChange: ((List<TrustedContact>) -> List<TrustedContact>) -> Unit,
    frame: @Composable (list: @Composable ColumnScope.() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val beforeLeaving = LocalBeforeLeaving.current
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var pickFailed by rememberSaveable { mutableStateOf(false) }
    var askedContacts by rememberSaveable { mutableStateOf(false) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    var photoProblem by rememberSaveable { mutableStateOf<PhotoProblem?>(null) }
    var confirmingSave by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val firstIsCaregiver = contacts.none { it.isCaregiver }

    val pickPhone = rememberLauncherForActivityResult(PickPhone()) { uri ->
        if (uri != null) scope.launch {
            val picked = context.readPickedPhone(uri)
            pickFailed = picked == null
            if (picked != null) {
                draft = picked.draft.copy(isCaregiver = firstIsCaregiver)
                photoProblem = PhotoProblem.UNREADABLE.takeIf { picked.photoFailed }
            }
        }
    }
    fun openContacts() {
        beforeLeaving()
        pickFailed = !tryOpen { pickPhone.launch(Unit) }
    }
    // Concesso o no, si prosegue: senza permesso manca solo la foto. La risposta arriva prima di
    // onResume, che annulla il lasciapassare del PIN: la rubrica va aperta subito dopo.
    val askContacts = rememberLauncherForActivityResult(RequestPermission()) {
        askedContacts = true
        scope.launch { lifecycle.withResumed { openContacts() } }
    }
    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val path = context.savePhoto(uri)
            photoProblem = PhotoProblem.UNREADABLE.takeIf { path == null }
            if (path != null) draft = draft?.copy(photoPath = path)
        }
    }

    val current = draft
    if (current != null) {
        val close = {
            draft = null
            photoProblem = null
        }
        val contact = current.toContact(current.id ?: remember { UUID.randomUUID().toString() })
        val save = {
            onChange { it.upsert(contact) }
            close()
        }
        BackHandler(onBack = close)
        ContactEditor(
            draft = current,
            errors = ContactRules.validate(current, contacts),
            photoProblem = when (photoProblem) {
                PhotoProblem.UNREADABLE -> stringResource(R.string.setup_people_photo_unreadable)
                PhotoProblem.NO_PICKER -> stringResource(R.string.setup_people_photo_no_picker)
                null -> null
            },
            onChange = { draft = it },
            onPickPhoto = {
                beforeLeaving()
                val opened = tryOpen { pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                photoProblem = PhotoProblem.NO_PICKER.takeIf { !opened }
            },
            onSave = {
                if (losesLastCaregiver(contacts, contacts.upsert(contact))) confirmingSave = true else save()
            },
            onCancel = close,
        )
        if (confirmingSave) {
            ConfirmDialog(
                title = stringResource(R.string.setup_people_last_title),
                text = stringResource(R.string.setup_people_last_text),
                confirm = R.string.setup_people_last_confirm,
                dangerous = true,
                onDismiss = { confirmingSave = false },
                onConfirm = save,
            )
        }
    } else {
        frame {
            if (pickFailed) Notice(stringResource(R.string.setup_people_pick_failed), Tone.WARNING)
            PeopleList(
                contacts = contacts,
                onPick = {
                    if (askedContacts || context.isGranted(PermissionItem.CONTACTS)) openContacts() else explaining = true
                },
                onAdd = { draft = ContactDraft(isCaregiver = firstIsCaregiver) },
                onEdit = { draft = it.toDraft() },
                onMove = { id, up -> onChange { it.move(id, up) } },
                onDelete = { deleting = it.id },
            )
        }
    }

    if (explaining) {
        ConfirmDialog(
            title = stringResource(R.string.setup_people_ask_title),
            text = stringResource(R.string.setup_people_ask_text),
            confirm = R.string.setup_people_ask_confirm,
            dismiss = R.string.setup_people_ask_decline,
            onDismiss = { explaining = false },
            onDecline = ::openContacts,
            onConfirm = { if (!tryOpen { askContacts.launch(Manifest.permission.READ_CONTACTS) }) openContacts() },
        )
    }

    contacts.find { it.id == deleting }?.let { contact ->
        ConfirmDialog(
            title = stringResource(R.string.setup_people_delete_title, contact.name),
            text = listOfNotNull(
                stringResource(R.string.setup_people_last_text)
                    .takeIf { losesLastCaregiver(contacts, contacts.without(contact.id)) },
                stringResource(R.string.setup_people_delete_text),
            ).joinToString("\n\n"),
            confirm = R.string.setup_delete,
            dangerous = true,
            onDismiss = { deleting = null },
            onConfirm = { onChange { it.without(contact.id) } },
        )
    }
}

@Composable
fun ColumnScope.PeopleList(
    contacts: List<TrustedContact>,
    onPick: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (TrustedContact) -> Unit,
    onMove: (String, Boolean) -> Unit,
    onDelete: (TrustedContact) -> Unit,
) {
    Body(stringResource(R.string.setup_people_intro))
    val sosId = contacts.firstOrNull { it.isCaregiver }?.id
    if (sosId == null) Notice(stringResource(R.string.setup_people_none), Tone.WARNING)
    contacts.forEachIndexed { index, contact ->
        PersonCard(
            contact = contact,
            calledBySos = contact.id == sosId,
            canGoUp = index > 0,
            canGoDown = index < contacts.lastIndex,
            onEdit = { onEdit(contact) },
            onMove = { onMove(contact.id, it) },
            onDelete = { onDelete(contact) },
        )
    }
    SecondaryButton(R.string.setup_people_pick, Icons.Filled.Contacts, onClick = onPick)
    SecondaryButton(R.string.setup_people_add, Icons.Filled.Edit, onClick = onAdd)
}

@Composable
private fun PersonCard(
    contact: TrustedContact,
    calledBySos: Boolean,
    canGoUp: Boolean,
    canGoDown: Boolean,
    onEdit: () -> Unit,
    onMove: (up: Boolean) -> Unit,
    onDelete: () -> Unit,
) = PaperCard {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Portrait(contact.name, contact.photoPath, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(contact.name, style = MaterialTheme.typography.titleMedium)
            Body(contact.phone)
            if (contact.isCaregiver) {
                Body(stringResource(R.string.setup_people_caregiver), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (calledBySos) {
                Text(
                    stringResource(R.string.setup_people_sos),
                    style = MaterialTheme.typography.labelLarge,
                    color = SeniorColors.Danger,
                )
            }
        }
    }
    if (contact.isCaregiver && ContactRules.looksLandline(contact.phone)) {
        StatusLine(stringResource(R.string.setup_people_landline), Tone.WARNING)
    }
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
        IconButton({ onMove(true) }, Modifier.size(48.dp), enabled = canGoUp) {
            Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.setup_people_up, contact.name))
        }
        IconButton({ onMove(false) }, Modifier.size(48.dp), enabled = canGoDown) {
            Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.setup_people_down, contact.name))
        }
        TextButton(onEdit) { Text(stringResource(R.string.setup_edit)) }
        TextButton(onDelete) { Text(stringResource(R.string.setup_delete), color = SeniorColors.Danger) }
    }
}

@Composable
fun ContactEditor(
    draft: ContactDraft,
    errors: Set<ContactError>,
    onChange: (ContactDraft) -> Unit,
    onPickPhoto: () -> Unit,
    photoProblem: String? = null,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    var showErrors by rememberSaveable { mutableStateOf(false) }
    val visible = if (showErrors) errors else emptySet()
    SetupPage(
        title = stringResource(if (draft.id == null) R.string.setup_people_new else R.string.setup_people_edit),
        onBack = onCancel,
        actions = { PrimaryButton(R.string.setup_save) { if (errors.isEmpty()) onSave() else showErrors = true } },
    ) {
        OutlinedTextField(
            draft.name,
            { onChange(draft.copy(name = it.take(40))) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.setup_people_name)) },
            isError = ContactError.NAME_MISSING in visible,
            supportingText = if (ContactError.NAME_MISSING in visible) {
                { Body(stringResource(R.string.setup_people_name_missing)) }
            } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        val phoneError = when {
            ContactError.PHONE_INVALID in visible -> R.string.setup_people_phone_invalid
            ContactError.PHONE_DUPLICATE in visible -> R.string.setup_people_phone_duplicate
            else -> null
        }
        OutlinedTextField(
            draft.phone,
            { onChange(draft.copy(phone = it.take(24))) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.setup_people_phone)) },
            isError = phoneError != null,
            supportingText = phoneError?.let { { Body(stringResource(it)) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        )
        if (draft.isCaregiver && ContactRules.looksLandline(draft.phone)) {
            Notice(stringResource(R.string.setup_people_landline), Tone.WARNING)
        }
        PaperCard {
            SwitchRow(
                stringResource(R.string.setup_people_caregiver),
                stringResource(R.string.setup_people_caregiver_text),
                draft.isCaregiver,
            ) { onChange(draft.copy(isCaregiver = it)) }
        }
        PaperCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Portrait(draft.name, draft.photoPath, 72.dp)
                Body(stringResource(R.string.setup_people_photo_text), Modifier.weight(1f))
            }
            SecondaryButton(R.string.setup_people_photo_pick, Icons.Filled.Photo, onClick = onPickPhoto)
            if (photoProblem != null) StatusLine(photoProblem, Tone.WARNING)
            if (draft.photoPath != null) {
                TextButton({ onChange(draft.copy(photoPath = null)) }) {
                    Text(stringResource(R.string.setup_people_photo_remove))
                }
            }
        }
    }
}

@Composable
private fun Portrait(name: String, path: String?, size: Dp) {
    val photo by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { path?.let(BitmapFactory::decodeFile)?.asImageBitmap() }
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        photo?.let { Image(it, null, Modifier.size(size), contentScale = ContentScale.Crop) }
            ?: Text(
                name.trim().take(1).uppercase(),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
    }
}
