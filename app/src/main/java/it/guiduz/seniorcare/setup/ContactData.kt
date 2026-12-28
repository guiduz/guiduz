package it.guiduz.seniorcare.setup

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import it.guiduz.seniorcare.core.PhoneNumbers
import it.guiduz.seniorcare.core.TrustedContact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Sceglie un numero, non una persona: a differenza del contratto PickContact di AndroidX,
 * il sistema concede l'accesso al numero scelto anche senza READ_CONTACTS.
 */
class PickPhone : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit) = Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent?.data.takeIf { resultCode == Activity.RESULT_OK }
}

class PickedPhone(val draft: ContactDraft, val photoFailed: Boolean)

/** Legge la voce scelta; nullo se la rubrica non risponde. */
suspend fun Context.readPickedPhone(uri: Uri): PickedPhone? = withContext(Dispatchers.IO) {
    runCatching {
        val columns = arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.PHOTO_URI)
        contentResolver.query(uri, columns, null, null, null)?.use { row ->
            if (!row.moveToFirst()) return@use null
            val source = row.getString(2)
            val photo = source?.let { savePhoto(it.toUri()) }
            PickedPhone(
                ContactDraft(name = row.getString(0).orEmpty(), phone = row.getString(1).orEmpty(), photoPath = photo),
                photoFailed = source != null && photo == null,
            )
        }
    }.getOrNull()
}

private const val PHOTO_SIZE = 512
private val Context.photoDir get() = File(filesDir, "photos")

/** Copia ridotta nella memoria privata. Nullo se la foto non è leggibile (o senza permesso contatti). */
suspend fun Context.savePhoto(uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        // ImageDecoder raddrizza da sé la foto secondo i dati EXIF.
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = PHOTO_SIZE.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1) {
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }
        val file = File(photoDir.apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        file.absolutePath
    }.getOrNull()
}

suspend fun Context.deleteOrphanPhotos(contacts: List<TrustedContact>) = withContext(Dispatchers.IO) {
    val used = contacts.mapNotNull { it.photoPath }.toSet()
    photoDir.listFiles()?.filter { it.absolutePath !in used }?.forEach { it.delete() }
}

enum class FavouriteState { YES, NO, NOT_IN_CONTACTS, UNKNOWN }

/** Dice se il numero è tra i preferiti della rubrica: da questo dipende il Non disturbare. */
suspend fun Context.favouriteState(phone: String): FavouriteState = withContext(Dispatchers.IO) {
    if (ContextCompat.checkSelfPermission(this@favouriteState, Manifest.permission.READ_CONTACTS)
        != PackageManager.PERMISSION_GRANTED
    ) return@withContext FavouriteState.UNKNOWN
    runCatching {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(PhoneNumbers.normalize(phone)))
        contentResolver.query(uri, arrayOf(PhoneLookup.STARRED), null, null, null)?.use { rows ->
            var state = FavouriteState.NOT_IN_CONTACTS
            while (rows.moveToNext()) state = if (rows.getInt(0) == 1) return@use FavouriteState.YES else FavouriteState.NO
            state
        }
    }.getOrNull() ?: FavouriteState.UNKNOWN
}
