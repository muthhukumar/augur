package com.muthukumar.augur.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.tint.ListRow
import dev.tint.NoticeHost
import dev.tint.NoticeState
import dev.tint.Page
import dev.tint.PageStack
import dev.tint.SectionState
import dev.tint.StackHost
import dev.tint.Switch
import dev.tint.Tint
import dev.tint.morphOrigin
import java.io.File

enum class SettingsPage { Hub, Learned, Wallpaper, Places, Data, Permissions, Log }

/** How Settings sends you to home: home's activity, with [EXTRA_OPEN] saying what to open there. */
object SettingsLinks {
    const val EXTRA_OPEN = "augur.open"
    const val OPEN_WIDGET_PICKER = "widget_picker"
}

/** The first page's card that the page about what Augur learned grows out of. */
private const val LEARNED_CARD = "learned"
private fun PageStack<SettingsPage>.open(page: SettingsPage) = push(page, origin = LEARNED_CARD.takeIf { page == SettingsPage.Learned })

private val PagesSaver = listSaver<PageStack<SettingsPage>, String>(
    save = { stack -> stack.entries.map { it.route.name } },
    restore = { names -> PageStack(SettingsPage.valueOf(names.first())).apply { names.drop(1).forEach { open(SettingsPage.valueOf(it)) } } },
)

/** Settings, opened at [start]. Back from there calls [onClose]. */
@Composable
fun SettingsScreen(vm: SettingsViewModel, start: SettingsPage = SettingsPage.Hub, onClose: () -> Unit) {
    val context = LocalContext.current
    val pages = rememberSaveable(saver = PagesSaver) { PageStack(start) }
    val notices = remember { NoticeState() }
    val back = { if (pages.canPop) pages.pop() else onClose() }
    LifecycleResumeEffect(vm) { vm.refresh(); onPauseOrDispose {} }
    LaunchedEffect(vm) {
        vm.told.collect {
            when (it) {
                is Told.Note -> notices.show(it.title, it.detail, undo = it.undo)
                is Told.Share -> context.share(it.file)
            }
        }
    }
    BackHandler(enabled = !pages.canPop, onBack = onClose)
    Box(Modifier.fillMaxSize().background(Tint.colors.bg)) {
        StackHost(pages) { page ->
            when (page) {
                SettingsPage.Hub -> HubPage(vm, back, pages::open, Modifier.morphOrigin(pages.origins, LEARNED_CARD, Tint.shapes.cardRadius))
                SettingsPage.Learned -> LearnedPage(vm, back)
                SettingsPage.Wallpaper -> WallpaperPage(vm, back)
                SettingsPage.Places -> PlacesPage(vm, back)
                SettingsPage.Data -> DataPage(vm, back)
                SettingsPage.Permissions -> PermissionsPage(vm, back)
                SettingsPage.Log -> LogPage(vm, back, onPermissions = { pages.open(SettingsPage.Permissions) })
            }
        }
        NoticeHost(notices)
    }
}

/** A page of Settings: Tint's page, ending just above the navigation bar. */
@Composable
internal fun SettingsFrame(title: String, onBack: () -> Unit, sections: SectionState? = null, overlay: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) = Page(
    title, onBack = onBack, sections = sections, overlay = overlay, content = content,
    bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 28.dp,
)

@Composable
internal fun SwitchRow(title: String, subtitle: String, on: Boolean, onChange: (Boolean) -> Unit, divider: Boolean = true) =
    ListRow(title, subtitle = subtitle, subtitleLines = 6, divider = divider, trailing = { Switch(on, onChange, label = title) })

/** Opens one of Android's screens; false when this phone doesn't have it. */
internal fun Context.open(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

private fun Context.share(file: File) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/vnd.sqlite3")
        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(this, "$packageName.export", file))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, "Export what Augur knows"))
}
