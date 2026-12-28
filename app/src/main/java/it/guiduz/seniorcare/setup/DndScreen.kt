package it.guiduz.seniorcare.setup

import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.provider.Settings
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import it.guiduz.seniorcare.R
import it.guiduz.seniorcare.core.TrustedContact

/** Cosa lascia passare il Non disturbare. Nullo quando l'app non ha il permesso di leggerlo. */
data class DndPolicy(val calls: Boolean, val alarms: Boolean)

fun Context.readDndPolicy(): DndPolicy? {
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.isNotificationPolicyAccessGranted) return null
    return runCatching {
        val allowed = manager.notificationPolicy.priorityCategories
        // Qualunque sia il gruppo ammesso (tutti, contatti, preferiti), i preferiti ne fanno parte.
        DndPolicy(allowed and Policy.PRIORITY_CATEGORY_CALLS != 0, allowed and Policy.PRIORITY_CATEGORY_ALARMS != 0)
    }.getOrNull()
}

@Composable
fun ColumnScope.DndSection(caregivers: List<TrustedContact>) {
    val context = LocalContext.current
    val beforeLeaving = LocalBeforeLeaving.current
    val resumes = rememberResumeCount()
    val policy = remember(resumes) { context.readDndPolicy() }
    val favourites by produceState(emptyMap<String, FavouriteState>(), resumes, caregivers) {
        value = caregivers.associate { it.id to context.favouriteState(it.phone) }
    }
    DndContent(
        caregivers = caregivers.map { it.name to (favourites[it.id] ?: FavouriteState.UNKNOWN) },
        policy = policy,
        onOpenContacts = {
            beforeLeaving()
            context.openFirst(
                Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS),
            )
        },
        onOpenDnd = {
            beforeLeaving()
            context.openFirst(
                Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS),
                Intent("android.settings.ZEN_MODE_SETTINGS"),
                Intent(Settings.ACTION_SOUND_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
        },
    )
}

@Composable
fun ColumnScope.DndContent(
    caregivers: List<Pair<String, FavouriteState>>,
    policy: DndPolicy?,
    onOpenContacts: () -> Unit,
    onOpenDnd: () -> Unit,
) {
    Body(stringResource(R.string.setup_dnd_intro))
    PaperCard {
        SubTitle(R.string.setup_dnd_step_favourites)
        Body(stringResource(R.string.setup_dnd_favourites_text))
        caregivers.forEach { (name, state) ->
            when (state) {
                FavouriteState.YES -> StatusLine(stringResource(R.string.setup_dnd_favourite_yes, name), Tone.GOOD)
                FavouriteState.NO -> StatusLine(stringResource(R.string.setup_dnd_favourite_no, name), Tone.WARNING)
                FavouriteState.NOT_IN_CONTACTS ->
                    StatusLine(stringResource(R.string.setup_dnd_favourite_absent, name), Tone.WARNING)
                FavouriteState.UNKNOWN -> StatusLine(stringResource(R.string.setup_dnd_favourite_unknown, name), Tone.INFO)
            }
        }
        SecondaryButton(R.string.setup_dnd_open_contacts, onClick = onOpenContacts)
    }
    PaperCard {
        SubTitle(R.string.setup_dnd_step_calls)
        Body(stringResource(R.string.setup_dnd_calls_text))
        if (policy == null) {
            StatusLine(stringResource(R.string.setup_dnd_unknown), Tone.INFO)
        } else {
            StatusLine(
                stringResource(if (policy.calls) R.string.setup_dnd_calls_yes else R.string.setup_dnd_calls_no),
                if (policy.calls) Tone.GOOD else Tone.WARNING,
            )
            StatusLine(
                stringResource(if (policy.alarms) R.string.setup_dnd_alarms_yes else R.string.setup_dnd_alarms_no),
                if (policy.alarms) Tone.GOOD else Tone.WARNING,
            )
        }
        SecondaryButton(R.string.setup_dnd_open, onClick = onOpenDnd)
    }
}
