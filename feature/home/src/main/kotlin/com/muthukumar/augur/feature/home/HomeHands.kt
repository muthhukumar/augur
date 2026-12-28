package com.muthukumar.augur.feature.home

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Ascend
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.context.Northstar
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.Seal
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.Todo
import com.muthukumar.augur.core.context.Waiter
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.TileSource
import com.muthukumar.augur.core.design.AugurHaptics
import com.muthukumar.augur.feature.search.Find
import com.muthukumar.augur.feature.search.SearchHost
import kotlinx.coroutines.launch

/** What every touch on home leads to. Work runs in the view model's scope: it can outlive the menu it started in. */
internal class HomeHands(
    private val vm: HomeViewModel,
    private val actions: HomeActions,
    private val launch: LaunchOptions,
    private val haptics: AugurHaptics,
    private val drag: DockDrag,
    private val onMoving: (Boolean) -> Unit,
) : HomeTouch, NowTouch, HoldTouch, PeopleTouch, CallTouch, WidgetTouch {

    /** You feel it when it didn't work; the now line says why. */
    fun attempt(work: suspend () -> Boolean) { vm.viewModelScope.launch { if (!work()) haptics.reject() } }

    override suspend fun icon(app: AppEntry, px: Int): Bitmap? = vm.icon(app, px)
    override suspend fun sign(app: AppEntry, px: Int): Bitmap? = vm.sign(app, px)
    override suspend fun icon(shortcut: ShortcutEntry, px: Int): Bitmap? = vm.icon(shortcut, px)

    // ---- home's parts

    override fun open(entry: RowEntry, at: Rect?) = attempt { vm.open(entry, launch.rect(at), launch.bundle(at)) }
    override fun open(app: AppEntry, slot: Int, at: Rect?) = attempt { vm.open(app, LaunchSource.DOCK, slot, launch.rect(at), launch.bundle(at)) }
    override fun use(tile: Tile, at: Rect?) = use(tile, TileSource.STRIP, at)
    override fun hold(held: Held) = vm.hold(held)
    override fun chooseDockApp(slot: Int) = vm.show(Cover.DockApp(slot))
    override fun search() = vm.show(Cover.Search)

    fun use(tile: Tile, source: TileSource, at: Rect?) {
        vm.viewModelScope.launch { if (vm.use(tile, source, at, actions::start)) haptics.confirm() else haptics.reject() }
    }

    override fun carry(carried: Carried, x: Float, y: Float) {
        if (drag.item == null) { vm.hold(null); drag.start(carried, Offset(x, y)) } else drag.move(Offset(x, y))
    }

    override fun letGo(land: Boolean) {
        if (!land) return drag.cancel()
        val (carried, slot) = drag.drop() ?: return
        if (slot == null) return
        haptics.confirm()
        vm.land(carried, slot)
    }

    // ---- who is waiting

    override suspend fun face(w: Waiter, px: Int): Bitmap? = vm.face(w, px)
    override fun open(w: Waiter) = attempt { vm.open(w.note) }

    // ---- the people he calls

    override suspend fun photo(f: Friend, px: Int): Bitmap? = vm.photo(f, px)
    override fun call(f: Friend) {
        haptics.confirm()
        if (actions.start(vm.callIntent(f))) vm.widgets.onLaunch() else { haptics.reject(); vm.say("No app on this phone can call") }
    }
    fun write(f: Friend) {
        if (!actions.start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", f.numbers.first(), null)))) { haptics.reject(); vm.say("No app on this phone sends messages") }
    }

    val peopleToChoose = object : PeopleToChoose {
        override val chosen = vm.chosenCallers
        override val contactsAllowed = vm.contactsAllowed
        override val callsAllowed = vm.callsAllowed
        override fun allowPeople() = actions.askForPeople()
        override suspend fun often() = vm.calls.often()
        override suspend fun everyone() = vm.calls.everyone()
        override suspend fun times() = vm.calls.times()
        override suspend fun photo(f: Friend, px: Int) = vm.photo(f, px)
        override fun choose(key: String) { haptics.tick(); vm.chooseCaller(key) }
        override fun drop(key: String) { haptics.tick(); vm.dropCaller(key) }
    }

    /** Into one of his own apps, to the thing itself. */
    private fun go(intent: Intent) { if (actions.start(intent)) vm.widgets.onLaunch() else { haptics.reject(); vm.say("That app isn’t on this phone anymore") } }

    // ---- what is going on now

    override fun open(now: Now) = when (now) {
        is Now.Said -> vm.dismiss(now)
        is Now.Needs -> actions.fix(now.missing)
        is Now.Over -> openAscend(null)
        is Now.Arriving -> Unit
        is Now.Ongoing -> open(now.note)
        is Now.Playing -> attempt { vm.openPlayer(now.music.pkg) }
        is Now.Listen -> attempt { vm.openPlayer(now.app.pkg) }
        is Now.New -> attempt { vm.open(now.app, LaunchSource.ONGOING) }
        is Now.Before -> attempt { vm.open(now.back.app, LaunchSource.ONGOING) }
        is Now.Habit -> attempt { now.scan?.let { vm.open(it, LaunchSource.ONGOING) } ?: vm.open(now.app, LaunchSource.ONGOING) }
        is Now.Do -> go(vm.northstar.intent(now.task.id))
        is Now.Read -> go(vm.atlas.intent(now.reading.id, note = false))
        is Now.Word -> now.app?.let { app -> attempt { vm.open(app, LaunchSource.ONGOING) } } ?: Unit
        is Now.Play -> go(vm.own.play(now.game))
        is Now.Fresh -> { vm.dismiss(now); now.app?.let { app -> attempt { vm.open(app, LaunchSource.ONGOING) } } ?: Unit }
        is Now.Close -> close(CloseTap.BEGIN)
        is Now.Choose, is Now.Quiet -> Unit
        is Now.Night -> use(Tile.ALARM, null)
        is Now.Battery -> attempt { actions.start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
        is Now.Gap -> actions.open(Door.LOG)
        is Now.NamePlace -> actions.open(Door.PLACES)
        Now.Settling -> actions.open(Door.LEARNED)
    }

    override fun answer(word: Now.Word, knew: Boolean) { haptics.confirm(); attempt { vm.own.answer(word.word, knew) } }

    /** Where the number in the water comes from, and why it is what it is. */
    fun openAscend(at: Rect?) = attempt { vm.apps.value.firstOrNull { it.pkg == Ascend.PKG }?.let { vm.open(it, LaunchSource.ONGOING, null, launch.rect(at), launch.bundle(at)) } == true }

    // ---- his day

    override fun finish(task: Now.Do) { haptics.confirm(); attempt { vm.day.finish(task.task) } }
    override fun undo(task: Now.Do) { haptics.tick(); attempt { vm.day.undo(task.task, task.mark) } }
    override fun back(task: Now.Do, at: BackWhen) { haptics.confirm(); attempt { vm.day.back(task.task, at) } }
    override suspend fun choose(task: Todo): Boolean {
        haptics.confirm()
        return vm.choose(task).also { if (!it) { haptics.reject(); vm.say("Northstar didn’t save it") } }
    }

    override fun close(tap: CloseTap) {
        haptics.tick()
        when (tap) {
            CloseTap.BEGIN -> vm.day.close()
            CloseTap.MOVE_AGAIN -> vm.day.move()
            CloseTap.LEAVE_TASKS -> vm.day.leaveTasks()
            CloseTap.SET_ALARM -> vm.day.setAlarm(actions::start)
            CloseTap.NO_ALARM -> vm.day.noAlarm()
            CloseTap.ALLOW -> actions.start(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            CloseTap.STAY_LOUD -> vm.day.stayLoud()
        }
    }

    override fun wake() { haptics.confirm(); vm.viewModelScope.launch { vm.day.wake() } }
    override fun loud(): List<Friend> = vm.callers.value.map { it.friend }
    override fun hushed(): List<AppEntry> = vm.row.value?.slots.orEmpty().mapNotNull { it?.app }.distinctBy { it.pkg }

    override fun dismiss(now: Now) = vm.dismiss(now)
    override fun name(place: Now.NamePlace, name: String) { haptics.confirm(); vm.name(place, name) }

    override fun play(now: Now) {
        haptics.tick()
        when (now) {
            is Now.Playing -> attempt { vm.playPause(now.music) }
            is Now.Listen -> if (!now.asked) attempt { vm.play(now.app.pkg) }
            else -> Unit
        }
    }

    override fun skip(ahead: Boolean) { haptics.tick(); vm.skip(ahead) }
    override fun seek(ms: Long) { haptics.tick(); vm.seekTo(ms) }

    // ---- a held app

    override suspend fun facts(app: AppEntry, entry: RowEntry?): AppFacts = vm.facts(app, entry)
    override fun open(note: Note) { vm.homePressed(); attempt { vm.open(note) } }
    override fun open(action: ShortcutEntry) { vm.homePressed(); attempt { vm.open(action, LaunchSource.PEEK) } }
    override fun limit(app: AppEntry, most: Int?) = vm.limit(app, most)
    override fun notNow(entry: RowEntry) { haptics.confirm(); vm.notNow(entry) }
    override fun neverHere(entry: RowEntry) { haptics.confirm(); vm.neverHere(entry) }
    /** From search too: it closes, so you see the app arrive. */
    override fun pin(app: AppEntry) { haptics.confirm(); vm.show(Cover.None); vm.keepInDock(app) }
    override fun unpin(app: AppEntry) { haptics.confirm(); vm.takeOutOfDock(app) }
    override fun info(app: AppEntry) = vm.openInfo(app)

    /** Android asks before it removes anything. */
    override fun uninstall(app: AppEntry) {
        vm.hold(null)
        val asked = actions.start(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)).putExtra(Intent.EXTRA_USER, app.user))
        if (!asked) { haptics.reject(); vm.say("Android couldn't open the uninstaller") }
    }

    override fun change(zone: HomeZone) = vm.hold(Held.Part(zone, vm.held.value?.at))

    // ---- widgets

    override fun hold(group: WidgetGroup, w: HomeWidget, at: Rect?) = vm.hold(Held.Widget(group.key, w.id, at))
    override fun moving(on: Boolean) { if (on) vm.hold(null); onMoving(on) }

    // ---- search

    val search = object : SearchHost {
        override val apps = vm.apps
        override val tileStates = vm.tileStates
        override val waiting = vm.waiting
        override val contactsAllowed = vm.contactsAllowed

        override fun likelihood(key: String) = vm.likelihood(key)
        override suspend fun shortcuts() = vm.shortcuts()
        override suspend fun lastOpened() = vm.lastOpened()
        override suspend fun people() = vm.recentPeople()
        override suspend fun contacts() = vm.contacts()
        override fun askForContacts() = actions.askForContacts()
        override suspend fun wake() = vm.wakeApps()
        override fun ask(query: String) = vm.ask(query)
        override fun open(app: AppEntry, find: Find) { start(if (app.pkg == Northstar.PKG) vm.northstar.intent(find.id) else vm.atlas.intent(find.id.substringAfter(':'), note = find.id.startsWith("note:"))) }
        override fun lookIn(app: AppEntry, query: String) { start(Seal.intent(query)) }
        override suspend fun icon(app: AppEntry, px: Int) = vm.icon(app, px)
        override suspend fun icon(shortcut: ShortcutEntry, px: Int) = vm.icon(shortcut, px)
        override suspend fun photo(contact: Contact) = vm.photo(contact)

        override fun open(app: AppEntry, source: LaunchSource, bounds: Rect?) = attempt {
            vm.open(app, source, null, launch.rect(bounds), launch.bundle(bounds)).also { close() }
        }

        override fun open(shortcut: ShortcutEntry, bounds: Rect?) = attempt {
            vm.open(shortcut, LaunchSource.SEARCH, null, launch.rect(bounds), launch.bundle(bounds)).also { close() }
        }

        override fun use(tile: Tile) { close(); this@HomeHands.use(tile, TileSource.SEARCH, null) }

        override fun start(intent: Intent): Boolean = actions.start(intent).also { if (it) { vm.widgets.onLaunch(); close() } else haptics.reject() }

        override fun hold(app: AppEntry, bounds: Rect?) { haptics.longPress(); vm.hold(Held.App(app, bounds)) }
        override fun close() = vm.homePressed()
    }
}
