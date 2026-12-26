package com.muthukumar.augur.core.context

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Someone in the address book search can call or write to. */
data class Contact(val id: Long, val name: String, val number: String, val photo: Uri?)

/** The address book, read when search opens and only with permission. Nothing of it is stored. */
@Singleton
class ContactBook @Inject constructor(@ApplicationContext private val context: Context, private val clock: Clock) {
    private var read: Pair<Long, List<Contact>>? = null

    fun allowed(): Boolean = context.granted(Manifest.permission.READ_CONTACTS)

    /** Everyone with a phone number, one row per person: their main number, else the first. */
    suspend fun all(): List<Contact> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        read?.takeIf { clock.millis() - it.first < KEEP_MS }?.let { return@withContext it.second }
        val columns = arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.PHOTO_THUMBNAIL_URI)
        val people = LinkedHashMap<Long, Contact>()
        context.contentResolver.query(Phone.CONTENT_URI, columns, null, null, "${Phone.IS_SUPER_PRIMARY} DESC, ${Phone.IS_PRIMARY} DESC")?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: continue
                val number = c.getString(2) ?: continue
                people.getOrPut(id) { Contact(id, name, number, c.getString(3)?.let(Uri::parse)) }
            }
        }
        people.values.toList().also { read = clock.millis() to it }
    }

    suspend fun photo(c: Contact): Bitmap? = withContext(Dispatchers.IO) {
        c.photo?.let { uri -> runCatching { context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream) }.getOrNull() }
    }

    private companion object { const val KEEP_MS = 5 * 60 * 1000L }
}
