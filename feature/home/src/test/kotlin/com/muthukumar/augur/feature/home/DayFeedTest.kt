package com.muthukumar.augur.feature.home

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.service.notification.Condition
import androidx.core.os.bundleOf
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.Atlas
import com.muthukumar.augur.core.context.ModelStore
import com.muthukumar.augur.core.context.NightMode
import com.muthukumar.augur.core.context.Northstar
import com.muthukumar.augur.core.context.Predictor
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.AugurSettingsSerializer
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.settings.Later
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** His day on home, asked through the real door from a stand-in Northstar. Nobody's nights are known: bed at 23, up at 7. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DayFeedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 21)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private val clock = object : Clock() {
        var now = 0L
        override fun instant(): Instant = Instant.ofEpochMilli(now)
        override fun getZone(): ZoneId = this@DayFeedTest.zone
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val now = MutableStateFlow(0L)
    private val visits = MutableStateFlow(0L)
    private val place = MutableStateFlow<Long?>(null)
    private lateinit var db: AugurDatabase
    private lateinit var settings: SettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File
    private lateinit var night: NightMode
    private lateinit var feed: DayFeed
    private lateinit var things: StateFlow<Day>
    private lateinit var northstar: FakeNorthstar

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AugurDatabase::class.java).build()
        dir = kotlin.io.path.createTempDirectory("augur-day").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        settings = DataStoreFactory.create(AugurSettingsSerializer, scope = scope) { File(dir, "settings.pb") }
        northstar = Robolectric.buildContentProvider(FakeNorthstar::class.java).create("com.muthukumar.northstar.augur").get()
        ShadowContentResolver.registerProviderInternal("com.muthukumar.northstar.augur", northstar)
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationPolicyAccessGranted(true)
        night = NightMode(context, settings, clock, zone)
        feed = DayFeed(
            Northstar(context), Atlas(context), night, Predictor(db, settings, ModelStore(db), clock, zone), AppCatalog(context, { db.logDao() }, clock, scope),
            db.placeDao(), settings, clock, zone, scope,
        ).apply { pace = 0f }
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
        dir.deleteRecursively()
    }

    private fun start(t: Long) {
        clock.now = t
        now.value = t
        visits.value = t
        things = feed.things(now, visits, place).stateIn(scope, SharingStarted.Eagerly, Day())
    }

    private fun comeHome(t: Long) {
        clock.now = t
        feed.onShown()
        now.value = t
        visits.value = t
    }

    private fun alarm(t: Long) = context.getSystemService(AlarmManager::class.java)
        .setAlarmClock(AlarmManager.AlarmClockInfo(t, null), PendingIntent.getBroadcast(context, 1, Intent("wake"), PendingIntent.FLAG_IMMUTABLE))

    private fun <T : Any> see(what: (Day) -> T?): T = runBlocking { withTimeout(10_000) { what(things.first { what(it) != null })!! } }
    private fun close(what: (Now.Close) -> Boolean) = see { d -> d.first.filterIsInstance<Now.Close>().firstOrNull(what) }
    private fun tasks(what: (List<Now.Do>) -> Boolean) = see { d -> d.then.filterIsInstance<Now.Do>().takeIf(what) }

    @Test fun `closing the day moves what is left, looks at the alarm and goes quiet until it`() {
        northstar.put("a", "Buy a charger", day).put("b", "Call the bank", day.minusDays(1))
        northstar.done = 3
        val wake = at(day.plusDays(1), 6, 45)
        start(at(day, 23, 10))
        alarm(wake)
        assertEquals(3 to 2, close { it.left == 2 }.let { it.done to it.left })

        feed.close()
        val end = close { it.closing?.scene == Scene.GOOD_NIGHT }.closing!!
        assertEquals(listOf(true, "06:45", true), listOf(end.moved, end.alarm, end.quiet))
        assertEquals(setOf(day.plusDays(1)), northstar.tasks.map { it.day }.toSet())
        assertEquals(wake, runBlocking { night.until.first() })

        // Home says so until the alarm, and nothing asks to close it again.
        comeHome(at(day, 23, 40))
        assertEquals("06:45", see { d -> d.first.filterIsInstance<Now.Quiet>().firstOrNull() }.until)
        comeHome(wake + 60_000)
        see { d -> d.takeIf { it.first.none { n -> n is Now.Quiet } } }
        runBlocking { withTimeout(10_000) { night.until.first { it == null } } }
        assertEquals(day.toEpochDay(), runBlocking { settings.data.first().dayClosed })
    }

    @Test fun `after midnight, what is left goes to the day that has begun, and its own tasks stay`() {
        val tomorrow = day.plusDays(1)
        northstar.put("late", "Buy a charger", day).put("new", "Send the invoice", tomorrow)
        start(at(tomorrow, 0, 40))
        alarm(at(tomorrow, 6, 45))
        close { it.left == 1 }
        feed.close()
        close { it.closing?.scene == Scene.GOOD_NIGHT }
        assertEquals(listOf("late"), northstar.moved)
        assertEquals(tomorrow, northstar.tasks.first { it.id == "late" }.day)
    }

    @Test fun `without an alarm it stops and asks`() {
        start(at(day, 23, 10))
        close { true }
        feed.close()
        val asks = close { it.closing?.scene == Scene.NO_ALARM }.closing!!
        assertEquals("07:00", asks.offer)
        assertNull(runBlocking { night.until.first() })

        // The clock app doesn't do it.
        feed.setAlarm { false }
        assertTrue(close { it.closing?.alarmFailed == true }.closing!!.scene == Scene.NO_ALARM)

        feed.setAlarm { alarm(at(day.plusDays(1), 7)); true }
        assertEquals("07:00", close { it.closing?.scene == Scene.GOOD_NIGHT }.closing!!.alarm)
    }

    @Test fun `when Northstar can't save, nothing goes quiet before he has answered`() {
        northstar.put("a", "Buy a charger", day)
        northstar.broken = true
        start(at(day, 23, 10))
        alarm(at(day.plusDays(1), 6, 45))
        close { it.left == 1 }
        feed.close()
        close { it.closing?.scene == Scene.NOT_MOVED }
        assertNull(runBlocking { night.until.first() })

        feed.leaveTasks()
        assertEquals(false, close { it.closing?.scene == Scene.GOOD_NIGHT }.closing!!.moved)
    }

    @Test fun `a finished task says so until he comes home again`() {
        northstar.put("a", "Buy a charger", day).put("b", "Call the bank", day).put("c", "Third", day)
        start(at(day, 14))
        val first = tasks { it.map { t -> t.task.id } == listOf("a", "b") }.first()
        assertTrue(runBlocking { feed.finish(first.task) })
        assertEquals(Mark.Done("14:00"), tasks { it.first().mark is Mark.Done }.first().mark)
        comeHome(at(day, 14, 20))
        tasks { it.map { t -> t.task.id } == listOf("b", "c") }
    }

    @Test fun `a task he wants back in an hour is away for an hour`() {
        northstar.put("a", "Buy a charger", day)
        start(at(day, 14))
        val task = tasks { it.isNotEmpty() }.first()
        assertEquals(listOf("In an hour", "This evening", "Tomorrow"), task.backs.map { it.label })
        assertTrue(runBlocking { feed.back(task.task, task.backs.first()) })
        assertEquals(Mark.Back("in an hour"), tasks { it.firstOrNull()?.mark is Mark.Back }.first().mark)
        comeHome(at(day, 14, 30))
        tasks { it.isEmpty() }
        comeHome(at(day, 15, 1))
        tasks { it.size == 1 && it.first().mark == null }
    }

    @Test fun `after work it comes back when he has left the office`() = runBlocking {
        val office = db.placeDao().insertPlace(Place(name = "Office", bssids = emptyList(), centroidLat = 13.0, centroidLng = 80.2, radiusM = 80f, visitCount = 20))
        northstar.put("a", "Buy a charger", day)
        place.value = office
        start(at(day, 14))
        val task = tasks { it.firstOrNull()?.backs?.any { b -> b.label == "After work" } == true }.first()
        feed.back(task.task, task.backs.first { it.label == "After work" })
        comeHome(at(day, 16))
        tasks { it.isEmpty() }
        place.value = null
        tasks { it.size == 1 }
        Unit
    }

    @Test fun `until it is known where he is, nothing comes back from a place`() = runBlocking {
        northstar.put("a", "Buy a charger", day)
        settings.updateData { it.toBuilder().putLater("a", Later.newBuilder().setPlaceId(7).setLeaving(true).build()).build() }
        val somewhere = MutableSharedFlow<Long?>()
        clock.now = at(day, 14)
        now.value = clock.now
        visits.value = clock.now
        things = feed.things(now, visits, somewhere).stateIn(scope, SharingStarted.Eagerly, Day())
        delay(700)
        tasks { it.isEmpty() }
        assertTrue(settings.data.first().containsLater("a"))
        somewhere.emit(null)
        tasks { it.size == 1 }
        Unit
    }

    @Test fun `the night follows a changed alarm, and ends when he turns it off`() {
        val wake = at(day.plusDays(1), 6, 45)
        start(at(day, 23, 10))
        alarm(wake)
        close { true }
        feed.close()
        close { it.closing?.scene == Scene.GOOD_NIGHT }
        alarm(at(day.plusDays(1), 5, 30))
        comeHome(at(day, 23, 30))
        assertEquals("05:30", see { d -> d.first.filterIsInstance<Now.Quiet>().firstOrNull { it.until != "06:45" } }.until)

        val rules = context.getSystemService(NotificationManager::class.java)
        val rule = runBlocking { settings.data.first().nightRule }
        rules.setAutomaticZenRuleState(rule, Condition(Uri.parse("condition://com.muthukumar.augur/night"), "Off", Condition.STATE_FALSE))
        comeHome(at(day, 23, 40))
        see { d -> d.takeIf { it.first.none { n -> n is Now.Quiet } } }
    }

    @Test fun `in the morning he chooses one, and it leads all day`() {
        northstar.put("a", "Buy a charger", day).put("b", "Call the bank", day)
        start(at(day, 7, 20))
        val choice = see { d -> d.first.filterIsInstance<Now.Choose>().firstOrNull() }
        assertEquals(listOf("a", "b"), choice.tasks.map { it.id })
        assertTrue(runBlocking { feed.choose(choice.tasks[1]) })
        assertEquals("b", tasks { it.firstOrNull()?.star == true }.first().task.id)
        assertTrue(things.value.first.isEmpty())
    }

    @Test fun `a Northstar that isn't there says nothing`() {
        northstar.ready = false
        start(at(day, 14))
        runBlocking { delay(600) }
        assertTrue(things.value.first.isEmpty() && things.value.then.isEmpty())
    }
}

/** Keeps its tasks like Northstar does, and answers as its door. */
class FakeNorthstar : ContentProvider() {
    class Task(val id: String, val title: String, @Volatile var day: LocalDate, @Volatile var open: Boolean = true)

    val tasks = mutableListOf<Task>()
    val moved = mutableListOf<String>()
    @Volatile var done = 0
    @Volatile var star: String? = null
    @Volatile var broken = false
    @Volatile var ready = true

    fun put(id: String, title: String, day: LocalDate) = apply { tasks += Task(id, title, day) }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        fun ok(yes: Boolean) = bundleOf("ready" to true, "ok" to yes)
        return when {
            !ready -> bundleOf("ready" to false)
            method == "today" -> bundleOf(
                "ready" to true, "done" to done, "star" to star, "eveningFrom" to 18 * 60,
                "tasks" to ArrayList(tasks.filter { it.open }.map { bundleOf("id" to it.id, "title" to it.title, "day" to it.day.toEpochDay(), "minute" to -1, "evening" to false, "place" to "") }),
            )
            broken -> ok(false)
            method == "finish" -> { tasks.first { it.id == arg }.open = false; ok(true) }
            method == "star" -> { star = arg; ok(true) }
            method == "move" -> { extras!!.getStringArray("ids")!!.forEach { id -> moved += id; tasks.first { it.id == id }.day = LocalDate.ofEpochDay(extras.getLong("day")) }; ok(true) }
            else -> ok(false)
        }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
