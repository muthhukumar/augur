package com.muthukumar.augur.core.context

import android.Manifest
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.engine.Call
import com.muthukumar.augur.engine.Calling
import com.muthukumar.augur.engine.TalkTime
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Someone he chose to have on home. [key] is their lookup key in the address book. */
data class Friend(val key: String, val name: String, val numbers: List<String>, val photo: Uri?)

/** [friend] on home: whether you two usually talk about now, and their call nobody answered. */
data class ToCall(val friend: Friend, val due: Boolean, val missedTs: Long?)

/**
 * Chosen people to call from home, ranked by habit from the live call log.
 * Call history is read only in memory and never stored, logged or hashed into the database.
 */
@Singleton
class Calls @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** Whether reading the call log is granted. */
    fun allowed(): Boolean = context.granted(Manifest.permission.READ_CALL_LOG)

    private fun contactsAllowed(): Boolean = context.granted(Manifest.permission.READ_CONTACTS)

    /** Chosen lookup keys, in the order he chose them. */
    val chosen: Flow<List<String>> = settings.data.map { it.callersList }.distinctUntilChanged()

    /** The chosen ones, best first, live. Re-reads the call log only when it changes, never on ticks. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun people(now: Flow<Long>): Flow<List<ToCall>> {
        val friends = combine(chosen, now.map { contactsAllowed() }.distinctUntilChanged()) { keys, ok ->
            keys to ok
        }.distinctUntilChanged().map { (keys, ok) ->
            if (!ok || keys.isEmpty()) emptyList() else withContext(Dispatchers.IO) { resolveChosen(keys) }
        }
        val calls = now.map { allowed() }.distinctUntilChanged().flatMapLatest { ok ->
            if (!ok) flowOf(emptyList()) else callLog()
        }
        return combine(friends, calls, now) { list, raw, t ->
            if (list.isEmpty()) emptyList()
            else if (raw.isEmpty()) list.map { ToCall(it, due = false, missedTs = null) }
            else rankFriends(list, raw, t, zone)
        }
    }

    /** Address book people with a phone number, A-Z. */
    suspend fun everyone(): List<Friend> = withContext(Dispatchers.IO) {
        readFriends().sortedWith(compareBy<Friend, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.key })
    }

    private class Read(val ts: Long, val friends: List<Friend>, val calls: List<RawCall>)

    @Volatile private var read: Read? = null

    /** The up to 8 he talks to most (last 56 days), to offer first when choosing. */
    suspend fun often(): List<Friend> = withContext(Dispatchers.IO) {
        val snap = readAll() ?: return@withContext emptyList()
        if (snap.friends.isEmpty()) return@withContext emptyList()
        oftenFriends(snap.friends, snap.calls, clock.millis())
    }

    /** When he usually talks to each person in the address book who has a habit, by [Friend.key]. */
    suspend fun times(): Map<String, TalkTime> = withContext(Dispatchers.IO) {
        val snap = readAll() ?: return@withContext emptyMap()
        if (snap.friends.isEmpty() || snap.calls.isEmpty()) return@withContext emptyMap()
        Calling.times(matchCalls(snap.calls, snap.friends), clock.millis(), zone)
    }

    private fun readAll(): Read? {
        if (!contactsAllowed() || !allowed()) return null
        val now = clock.millis()
        read?.takeIf { now - it.ts < KEEP_MS }?.let { return it }
        val friends = readFriends()
        val calls = if (friends.isEmpty()) emptyList() else readCallLog()
        return Read(now, friends, calls).also { read = it }
    }

    /** Adds [key] to the chosen list; no-op when already chosen. */
    suspend fun choose(key: String) {
        settings.updateData { s ->
            if (key in s.callersList) s else s.toBuilder().addCallers(key).build()
        }
    }

    /** Removes [key] from the chosen list. */
    suspend fun drop(key: String) {
        settings.updateData { s ->
            if (key !in s.callersList) s
            else s.toBuilder().clearCallers().addAllCallers(s.callersList.filter { it != key }).build()
        }
    }

    /** Their picture from the address book, [px] square. */
    suspend fun photo(f: Friend, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        val uri = f.photo ?: return@withContext null
        runCatching {
            context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)?.let { bmp ->
                Bitmap.createScaledBitmap(bmp, px, px, true)
            }
        }.getOrNull()
    }

    /** Intent to place a call when CALL_PHONE is granted, else open the dialler. */
    fun intent(f: Friend): Intent {
        val action = if (context.granted(Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val number = f.numbers.firstOrNull().orEmpty()
        return Intent(action, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun callLog(): Flow<List<RawCall>> = callLogChanges()
        .conflate()
        .map { withContext(Dispatchers.IO) { readCallLog() } }

    private fun callLogChanges(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        val registered = runCatching {
            context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
        }.isSuccess
        trySend(Unit)
        awaitClose {
            if (registered) context.contentResolver.unregisterContentObserver(observer)
        }
    }

    private fun readCallLog(): List<RawCall> {
        if (!allowed()) return emptyList()
        Simulator.calls(context).ifEmpty { null }?.let { return it }
        val since = clock.millis() - LOG_SPAN_MS
        val columns = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE)
        val selection = "${CallLog.Calls.DATE} >= ?"
        val args = arrayOf(since.toString())
        val out = ArrayList<RawCall>()
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                columns,
                selection,
                args,
                "${CallLog.Calls.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val number = c.getString(0) ?: continue
                    val ts = c.getLong(1)
                    val type = c.getInt(2)
                    if (type in KEPT_TYPES) out += RawCall(number, ts, type)
                }
            }
        }
        return out
    }

    private fun resolveChosen(keys: List<String>): List<Friend> {
        val byKey = readFriends().associateBy { it.key }
        val out = ArrayList<Friend>(keys.size)
        for (key in keys.distinct()) {
            val direct = byKey[key]
            if (direct != null) {
                out += direct
                continue
            }
            val merged = resolveLookupKey(key) ?: continue
            byKey[merged]?.let { out += it.copy(key = key) }
        }
        return out
    }

    private fun resolveLookupKey(lookupKey: String): String? {
        val lookupUri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, Uri.encode(lookupKey))
        val contactUri = runCatching { ContactsContract.Contacts.lookupContact(context.contentResolver, lookupUri) }.getOrNull()
            ?: return null
        return runCatching {
            context.contentResolver.query(contactUri, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun readFriends(): List<Friend> {
        if (!contactsAllowed()) return emptyList()
        Simulator.friends(context).ifEmpty { null }?.let { return it }
        val columns = arrayOf(
            Phone.LOOKUP_KEY,
            Phone.DISPLAY_NAME_PRIMARY,
            Phone.NUMBER,
            Phone.PHOTO_URI,
            Phone.IS_SUPER_PRIMARY,
            Phone.IS_PRIMARY,
        )
        val rows = ArrayList<PhoneRow>()
        runCatching {
            context.contentResolver.query(
                Phone.CONTENT_URI,
                columns,
                null,
                null,
                "${Phone.IS_SUPER_PRIMARY} DESC, ${Phone.IS_PRIMARY} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val key = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val number = c.getString(2) ?: continue
                    rows += PhoneRow(
                        key = key,
                        name = name,
                        number = number,
                        photo = c.getString(3),
                        superPrimary = c.getInt(4) != 0,
                        primary = c.getInt(5) != 0,
                    )
                }
            }
        }
        return friendsOf(rows)
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val LOG_SPAN_MS = 57L * DAY_MS
        const val KEEP_MS = 60 * 1000L
        val KEPT_TYPES = intArrayOf(
            CallLog.Calls.INCOMING_TYPE,
            CallLog.Calls.OUTGOING_TYPE,
            CallLog.Calls.MISSED_TYPE,
            CallLog.Calls.REJECTED_TYPE,
        )
    }
}

private const val TAIL_DIGITS = 9
private const val OFTEN_SPAN_MS = 56L * 24 * 60 * 60 * 1000
private const val OFTEN_LIMIT = 8

/** One raw row from CallLog.Calls, kept only in memory while ranking. */
internal data class RawCall(val number: String, val ts: Long, val type: Int)

/** One raw phone row from ContactsContract.CommonDataKinds.Phone. */
internal data class PhoneRow(
    val key: String,
    val name: String,
    val number: String,
    val photo: String?,
    val superPrimary: Boolean,
    val primary: Boolean,
)

/** Last 9 digits of [number], or all digits when shorter; empty when it has no digits. */
internal fun phoneTail(number: String): String {
    val digits = buildString(number.length) {
        for (ch in number) if (ch in '0'..'9') append(ch)
    }
    return if (digits.length > TAIL_DIGITS) digits.substring(digits.length - TAIL_DIGITS) else digits
}

/** Groups raw phone rows by lookup key, keeping the main number (super-primary, then primary) first. */
internal fun friendsOf(rows: List<PhoneRow>): List<Friend> {
    val sorted = rows.sortedWith(
        compareByDescending<PhoneRow> { it.superPrimary }.thenByDescending { it.primary },
    )
    class Acc(val name: String, var photo: Uri?, val numbers: ArrayList<String>, val tails: HashSet<String>)
    val byKey = LinkedHashMap<String, Acc>()
    for (row in sorted) {
        val number = row.number.trim()
        if (number.isEmpty()) continue
        val acc = byKey.getOrPut(row.key) { Acc(row.name, row.photo?.let(Uri::parse), ArrayList(), HashSet()) }
        if (acc.photo == null && row.photo != null) acc.photo = Uri.parse(row.photo)
        val tail = phoneTail(number)
        if (tail.isEmpty() || acc.tails.add(tail)) acc.numbers += number
    }
    return byKey.map { (key, acc) -> Friend(key, acc.name, acc.numbers, acc.photo) }
}

/** Turns [raw] call-log rows into engine [Call]s matched against [people] by phone number tail. */
internal fun matchCalls(raw: List<RawCall>, people: List<Friend>): List<Call> {
    val byTail = HashMap<String, String>()
    for (person in people) {
        for (number in person.numbers) {
            val tail = phoneTail(number)
            if (tail.isNotEmpty()) byTail.putIfAbsent(tail, person.key)
        }
    }
    if (byTail.isEmpty()) return emptyList()
    val out = ArrayList<Call>()
    for (row in raw) {
        val tail = phoneTail(row.number)
        if (tail.isEmpty()) continue
        val who = byTail[tail] ?: continue
        val call = when (row.type) {
            CallLog.Calls.INCOMING_TYPE -> Call(who, row.ts, out = false, missed = false)
            CallLog.Calls.OUTGOING_TYPE -> Call(who, row.ts, out = true, missed = false)
            // One he turned down waits for him just like one he missed.
            CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> Call(who, row.ts, out = false, missed = true)
            else -> continue
        }
        out += call
    }
    return out
}

/** Ranks [friends] against [raw] call-log rows at [now]. */
internal fun rankFriends(friends: List<Friend>, raw: List<RawCall>, now: Long, zone: ZoneId): List<ToCall> {
    val byKey = friends.associateBy { it.key }
    val calls = matchCalls(raw, friends)
    return Calling.rank(calls, friends.map { it.key }, now, zone).mapNotNull { standing ->
        byKey[standing.who]?.let { ToCall(it, standing.due, standing.missedTs) }
    }
}

/** Up to [limit] people from [friends] with the most calls in the last 56 days ending at [now]. */
internal fun oftenFriends(friends: List<Friend>, raw: List<RawCall>, now: Long, limit: Int = OFTEN_LIMIT): List<Friend> {
    val byKey = friends.associateBy { it.key }
    val since = now - OFTEN_SPAN_MS
    val counts = HashMap<String, Int>()
    for (call in matchCalls(raw, friends)) {
        if (call.ts in since..now) counts.merge(call.who, 1, Int::plus)
    }
    return counts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { byKey[it.key]?.name.orEmpty().lowercase() })
        .take(limit)
        .mapNotNull { byKey[it.key] }
}
