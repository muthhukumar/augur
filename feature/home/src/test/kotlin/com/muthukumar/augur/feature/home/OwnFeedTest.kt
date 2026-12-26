package com.muthukumar.augur.feature.home

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.Braine
import com.muthukumar.augur.core.context.Fluency
import com.muthukumar.augur.core.context.Parcel
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.AugurSettingsSerializer
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.PackageChange
import com.muthukumar.augur.core.data.PackageEvent
import com.muthukumar.augur.engine.UsualNight
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** What Fluency, Braine and Parcel add to home, asked through their real doors. He sleeps from 23 to 7. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class OwnFeedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 21)
    private fun at(h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private val clock = object : Clock() {
        var now = 0L
        override fun instant(): Instant = Instant.ofEpochMilli(now)
        override fun getZone(): ZoneId = this@OwnFeedTest.zone
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val now = MutableStateFlow(0L)
    private val visits = MutableStateFlow(0L)
    private lateinit var db: AugurDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File
    private lateinit var feed: OwnFeed
    private lateinit var things: StateFlow<Own>
    private lateinit var fluency: FakeDoor
    private lateinit var braine: FakeDoor
    private lateinit var parcel: FakeDoor

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AugurDatabase::class.java).build()
        dir = kotlin.io.path.createTempDirectory("augur-own").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val settings = DataStoreFactory.create(AugurSettingsSerializer, scope = scope) { File(dir, "settings.pb") }
        fun door(pkg: String) = Robolectric.buildContentProvider(FakeDoor::class.java).create("$pkg.augur").get().also { ShadowContentResolver.registerProviderInternal("$pkg.augur", it) }
        fluency = door(Fluency.PKG)
        braine = door(Braine.PKG)
        parcel = door(Parcel.PKG)
        feed = OwnFeed(context, Fluency(context), Braine(context), Parcel(context), AppCatalog(context, { db.logDao() }, clock, scope), db.logDao(), settings, clock, zone)
        fluency.answers["word"] = { bundleOf("ready" to true, "id" to "7", "word" to "ephemeral", "pos" to "adjective", "meaning" to "Lasting a short time", "example" to "", "said" to "", "today" to 0) }
        for (method in listOf("knew", "again")) fluency.answers[method] = { bundleOf("ready" to true, "ok" to true) }
        braine.answers["game"] = { bundleOf("ready" to true, "id" to "QUEENS", "title" to "Queens", "line" to "One queen in every row", "played" to false) }
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
        dir.deleteRecursively()
    }

    private fun start(t: Long) {
        go(t)
        things = feed.things(now, visits, flowOf(UsualNight(bed = 23 * 60, wake = 7 * 60))).stateIn(scope, SharingStarted.Eagerly, Own())
    }

    private fun go(t: Long) { clock.now = t; now.value = t; visits.value = t }
    private fun comeHome(t: Long) { feed.onShown(); go(t) }
    private fun <T : Any> see(what: (Own) -> T?): T = runBlocking { withTimeout(10_000) { what(things.first { what(it) != null })!! } }
    private fun word(what: (Now.Word) -> Boolean = { true }) = see { o -> o.then.filterIsInstance<Now.Word>().firstOrNull(what) }
    private fun nothing() { runBlocking { delay(500) }; see { o -> o.takeIf { it.then.isEmpty() && it.last.isEmpty() } } }

    @Test fun `a word in the morning says what he answered, and the next one waits`() {
        start(at(8, 20))
        val first = word()
        assertEquals("ephemeral" to null, first.word.word to first.told)
        assertTrue(runBlocking { feed.answer(first.word, knew = true) })
        assertEquals(listOf("word", "knew 7"), fluency.asked.distinct())
        assertEquals("it stays, and says so", "ephemeral", word { it.told == Told.KNEW }.word.word)

        fluency.answers["word"] = { bundleOf("ready" to true, "id" to "8", "word" to "reticent", "today" to 1) }
        comeHome(at(8, 40))
        nothing()
        comeHome(at(9, 30))
        assertEquals("reticent", word { it.told == null }.word.word)
        fluency.answers["word"] = { bundleOf("ready" to true, "id" to "9", "word" to "candid", "today" to 3) }
        comeHome(at(11))
        nothing()
    }

    @Test fun `an answer Fluency can't save can be given again`() {
        fluency.answers["again"] = { bundleOf("ready" to true, "ok" to false) }
        start(at(8, 20))
        assertFalse(runBlocking { feed.answer(word().word, knew = false) })
        word { it.told == Told.FAILED }
    }

    @Test fun `a game in the evening, until he has played one`() {
        start(at(15))
        nothing()
        assertTrue("and it isn't woken up for nothing", braine.asked.isEmpty() && fluency.asked.isEmpty() && parcel.asked.isEmpty())
        comeHome(at(18, 10))
        assertEquals("QUEENS", see { o -> o.then.filterIsInstance<Now.Play>().firstOrNull() }.game.id)
        braine.answers["game"] = { bundleOf("ready" to true, "id" to "FLOW", "title" to "Flow", "line" to "", "played" to true) }
        comeHome(at(18, 30))
        nothing()
        comeHome(at(22, 30))
        nothing()
    }

    @Test fun `an updated app says what is new, until he opened it or swiped it away`() = runBlocking {
        fun update(pkg: String, ts: Long) = bundleOf("pkg" to pkg, "label" to pkg, "version" to "2", "news" to "Faster", "at" to ts)
        parcel.answers["updates"] = { bundleOf("ready" to true, "items" to arrayListOf(update("a", at(14, 30)), update("b", at(14)), update("elsewhere", at(13)))) }
        db.logDao().insertPackageEvent(PackageEvent(0, at(14, 30), "a", PackageChange.UPDATED))
        db.logDao().insertPackageEvent(PackageEvent(0, at(14), "b", PackageChange.UPDATED))
        start(at(15))
        fun shown(pkg: String) = see { o -> o.last.filterIsInstance<Now.Fresh>().singleOrNull()?.takeIf { it.update.pkg == pkg } }
        val a = shown("a")
        feed.seen(a.update)
        shown("b")
        db.logDao().insertLaunch(Launch(ts = at(15, 5), pkg = "b", shortcutId = null, source = LaunchSource.DOCK, slot = null, screenOnId = 0, homeOriginated = true))
        nothing()
    }
}

/** An app of his that answers what it is told to. */
class FakeDoor : ContentProvider() {
    val answers = ConcurrentHashMap<String, () -> Bundle>()
    val asked = CopyOnWriteArrayList<String>()

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        asked += listOfNotNull(method, arg).joinToString(" ")
        return answers[method]?.invoke() ?: bundleOf("ready" to false)
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
