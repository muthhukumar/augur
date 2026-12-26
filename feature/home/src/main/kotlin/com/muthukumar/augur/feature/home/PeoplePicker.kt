package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.engine.TalkTime
import dev.tint.Button
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.ListRow
import dev.tint.SectionLabel
import dev.tint.SelectCheck
import dev.tint.SkeletonLine
import dev.tint.StackColumn
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable
import kotlinx.coroutines.flow.StateFlow
import java.time.format.TextStyle
import java.util.Locale

/** What the page of people needs, and what it does. */
internal interface PeopleToChoose {
    /** Lookup keys of the ones he chose, in his order. */
    val chosen: StateFlow<List<String>>
    /** Whether Augur may read contacts, and the call log. */
    val contactsAllowed: StateFlow<Boolean>
    val callsAllowed: StateFlow<Boolean>
    fun allowPeople()
    suspend fun often(): List<Friend>
    suspend fun everyone(): List<Friend>
    suspend fun times(): Map<String, TalkTime>
    suspend fun photo(f: Friend, px: Int): Bitmap?
    fun choose(key: String)
    fun drop(key: String)
}

private val PICK_FACE = 44.dp
private const val QUIET_ROWS = 5

/**
 * He chooses the people home calls; under each, when they usually talk. The order stays as it is while the page is open.
 */
@Composable
internal fun PeoplePicker(visible: Boolean, people: PeopleToChoose, onClose: () -> Unit) {
    BackHandler(visible, onClose)
    AnimatedVisibility(
        visible,
        enter = slideInVertically(Tint.motion.page()) { it },
        exit = slideOutVertically(Tint.motion.page()) { it },
    ) {
        // FullScreenSheet's content scrolls itself and cannot hold a lazy list, so the same sheet shell wraps a LazyColumn.
        PeopleSheet(people, onClose)
    }
}

@Composable
private fun PeopleSheet(people: PeopleToChoose, onClose: () -> Unit) {
    val c = Tint.colors
    val chosen by people.chosen.collectAsStateWithLifecycle()
    val contactsAllowed by people.contactsAllowed.collectAsStateWithLifecycle()
    val callsAllowed by people.callsAllowed.collectAsStateWithLifecycle()
    val filter = rememberTextFieldState()
    val picked = remember(chosen) { chosen.toSet() }
    val everyone by produceState<List<Friend>?>(null, people, contactsAllowed) {
        value = if (contactsAllowed) people.everyone() else emptyList()
    }
    val often by produceState<List<Friend>?>(null, people, contactsAllowed, callsAllowed) {
        value = if (contactsAllowed) people.often() else emptyList()
    }
    val times by produceState<Map<String, TalkTime>?>(null, people, contactsAllowed, callsAllowed) {
        value = if (contactsAllowed) people.times() else emptyMap()
    }
    val most = remember(often) { often.orEmpty() }
    val rest = remember(most, everyone) {
        val inMost = most.mapTo(HashSet()) { it.key }
        everyone.orEmpty().filter { it.key !in inMost }
    }
    val all = remember(most, rest) { most + rest }
    val matches = rememberMatches(all, filter) { it.name }
    val loading = contactsAllowed && (everyone == null || often == null || times == null)
    val finding = filter.text.isNotBlank()
    fun toggle(key: String) { if (key in people.chosen.value) people.drop(key) else people.choose(key) }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.sheet)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .windowInsetsPadding(WindowInsets.statusBars)
            .imePadding(),
    ) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Close, "Close", onClose)
            Text("People you call", style = Tint.type.barTitle, modifier = Modifier.weight(1f).padding(start = 4.dp), maxLines = 1)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 16.dp, end = 16.dp, top = 4.dp)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Text("You choose who. Augur learns when.", style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
            if (!contactsAllowed) {
                NeedContacts(people::allowPeople)
            } else {
                Filter("Find someone", filter)
                if (!callsAllowed) AllowCallsRow(people::allowPeople)
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 30.dp)) {
                    when {
                        loading -> {
                            item(key = "quiet:label") { SectionLabel("Everyone") }
                            item(key = "quiet:rows") { StackColumn(QUIET_ROWS) { QuietRow() } }
                        }
                        finding -> {
                            if (matches.isEmpty()) item(key = "none") { NoMatch("Nobody is called \u201c${filter.text}\u201d") }
                            else itemsIndexed(matches, key = { _, f -> "found:${f.key}" }) { i, f ->
                                PersonRow(
                                    f, f.key in picked, times?.get(f.key), people,
                                    first = i == 0, last = i == matches.lastIndex,
                                ) { toggle(f.key) }
                            }
                        }
                        else -> {
                            if (most.isNotEmpty()) {
                                item(key = "label:most") { SectionLabel("You talk to them most") }
                                itemsIndexed(most, key = { _, f -> "most:${f.key}" }) { i, f ->
                                    PersonRow(
                                        f, f.key in picked, times?.get(f.key), people,
                                        first = i == 0, last = i == most.lastIndex,
                                    ) { toggle(f.key) }
                                }
                            }
                            if (rest.isNotEmpty()) {
                                item(key = "label:rest") { SectionLabel("Everyone") }
                                itemsIndexed(rest, key = { _, f -> "rest:${f.key}" }) { i, f ->
                                    PersonRow(
                                        f, f.key in picked, times?.get(f.key), people,
                                        first = i == 0, last = i == rest.lastIndex,
                                    ) { toggle(f.key) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NeedContacts(onAllow: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            "Augur needs your contacts to show people here. They stay on this phone.",
            style = Tint.type.body, color = Tint.colors.ink2, modifier = Modifier.padding(start = 4.dp),
        )
        Button("Allow", onAllow, Modifier.padding(start = 4.dp, top = 16.dp))
    }
}

@Composable
private fun AllowCallsRow(onAllow: () -> Unit) =
    StackColumn(1, Modifier.padding(bottom = 8.dp)) { ListRow("Allow calls, so Augur learns when you talk", onClick = onAllow) }

@Composable
private fun PersonRow(
    f: Friend,
    chosen: Boolean,
    time: TalkTime?,
    people: PeopleToChoose,
    first: Boolean,
    last: Boolean,
    onToggle: () -> Unit,
) {
    val shape = stackShape(first, last)
    Box(
        Modifier
            .padding(top = if (first) 0.dp else 3.dp)
            .fillMaxWidth()
            .testTag("person:${f.key}")
            .semantics(mergeDescendants = true) {
                role = Role.Checkbox
                toggleableState = ToggleableState(chosen)
            }
            .pressable(scale = .98f, role = null, onClick = onToggle)
            .clip(shape)
            .background(Tint.colors.surface)
            .padding(horizontal = 16.dp),
    ) {
        ListRow(
            title = f.name,
            subtitle = timeLine(time),
            leading = { Face(f.name, PICK_FACE, f.key) { people.photo(f, it) } },
            trailing = { SelectCheck(chosen) },
        )
    }
}

@Composable
private fun QuietRow() {
    val c = Tint.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Tint.spacing.row).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(PICK_FACE).clip(CircleShape).background(c.surface2))
        SkeletonLine(Modifier.weight(1f), width = .55f, height = 12.dp)
        SelectCheck(false)
    }
}

@Composable
private fun stackShape(first: Boolean, last: Boolean): Shape {
    val outer = (Tint.shapes.cardRadius - 4.dp).coerceAtLeast(10.dp)
    val inner = 7.dp
    return RoundedCornerShape(
        topStart = if (first) outer else inner, topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner, bottomEnd = if (last) outer else inner,
    )
}

/** The usual time as words, or null when there isn't one yet. */
private fun timeLine(time: TalkTime?): String? {
    if (time == null) return null
    val clock = String.format(Locale.US, "%02d:%02d", (time.minute / 60) % 24, time.minute % 60)
    val day = time.weekday ?: return "Most days, about $clock"
    return "${day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}s, about $clock"
}
