package com.muthukumar.augur.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint

/** Where you type. The keyboard comes with it, and leaves as soon as search closes ([open]), not when its page is gone. */
@Composable
internal fun SearchField(state: TextFieldState, open: Boolean, onGo: () -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tint.colors
    val focus = remember { FocusRequester() }
    val focuses = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(open) {
        if (open) focus.requestFocus()
        else { keyboard?.hide(); focuses.clearFocus() }
    }
    Row(
        modifier.padding(horizontal = Tint.spacing.page, vertical = 8.dp).fillMaxWidth().heightIn(min = 54.dp)
            .clip(Tint.shapes.field).background(c.elevated).border(1.dp, c.line, Tint.shapes.field)
            .padding(start = 18.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Search, tint = c.ink2, size = 20.dp)
        Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty()) Text("Search or do", color = c.ink3, maxLines = 1)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = Tint.type.body.copy(color = c.ink),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                onKeyboardAction = { onGo() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search or do" },
            )
        }
        if (state.text.isNotEmpty()) IconButton(Icons.Close, "Clear", onClear)
    }
}
