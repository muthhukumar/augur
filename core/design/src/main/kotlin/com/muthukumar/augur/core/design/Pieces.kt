package com.muthukumar.augur.core.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tint.Text
import dev.tint.Tint

/** A small heading above a group of rows, with what it adds up to at the end of the line. */
@Composable
fun Label(text: String, modifier: Modifier = Modifier, detail: String? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, style = Tint.type.label, color = Tint.colors.ink2, modifier = Modifier.weight(1f).semantics { heading() })
        if (detail != null) Text(detail, style = Tint.type.label, color = Tint.colors.ink3)
    }
}

/** A plain card on a page. */
@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = Tint.spacing.cardPad, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(Tint.shapes.card).background(Tint.colors.surface).padding(padding), content = content)
