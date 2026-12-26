package com.muthukumar.augur.feature.home

import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.Atlas
import com.muthukumar.augur.core.context.Northstar
import com.muthukumar.augur.core.context.Seal
import com.muthukumar.augur.core.context.Todo
import com.muthukumar.augur.feature.search.Asked
import com.muthukumar.augur.feature.search.Find
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Search asks his own apps too. Each says what it has as soon as it can; Seal is locked and is only offered. */
@Singleton
class OneBox @Inject constructor(private val catalog: AppCatalog, private val northstar: Northstar, private val atlas: Atlas, private val clock: Clock, private val zone: ZoneId) {
    suspend fun wake() = coroutineScope { launch { northstar.wake() }; launch { atlas.wake() }; Unit }

    fun ask(query: String): Flow<List<Asked>> = channelFlow {
        val tasks = catalog.find(Northstar.PKG)?.let { Asked(it, null) }
        val library = catalog.find(Atlas.PKG)?.let { Asked(it, null) }
        val seal = catalog.find(Seal.PKG)?.let { Asked(it, null, locked = true, likely = Seal.likely(query)) }
        val all = MutableStateFlow(listOfNotNull(tasks, library, seal))
        /** One that can't answer (signed out, or too old) leaves: "nothing" would be a guess. */
        fun answered(pkg: String, finds: List<Find>?) = all.update { asked -> asked.mapNotNull { a -> if (a.app.pkg == pkg) finds?.let { a.copy(finds = it) } else a } }
        if (tasks != null) launch { answered(Northstar.PKG, northstar.find(query)?.map { Find(it.id, it.title, about(it)) }) }
        if (library != null) launch { answered(Atlas.PKG, atlas.find(query)?.map { Find((if (it.note) "note:" else "source:") + it.id, it.title, it.detail.ifEmpty { it.kind }) }) }
        all.transformWhile { emit(it); it.any { asked -> asked.finds == null && !asked.locked } }.collect { send(it) }
    }

    private fun about(task: Todo): String = listOfNotNull(task.day?.let(::day), task.place.ifEmpty { null }).joinToString(" · ").ifEmpty { "Task" }

    private fun day(d: LocalDate): String = when (ChronoUnit.DAYS.between(LocalDate.now(clock.withZone(zone)), d)) {
        0L -> "Today"
        1L -> "Tomorrow"
        -1L -> "Yesterday"
        else -> "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
    }
}
