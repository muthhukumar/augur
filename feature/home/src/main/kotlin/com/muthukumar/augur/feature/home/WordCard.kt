package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Vocab
import com.muthukumar.augur.core.design.Ground
import dev.tint.Text
import dev.tint.Tint

/** What the word means, once he wants to see it. */
@Composable
internal fun Meaning(shown: Boolean, word: Vocab, ground: Ground) = AnimatedVisibility(
    shown, enter = fadeIn(Tint.motion.page()) + expandVertically(Tint.motion.page()), exit = fadeOut(Tint.motion.page()) + shrinkVertically(Tint.motion.page()),
) {
    Column(Modifier.padding(top = 8.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(word.meaning, style = Tint.type.row, color = ground.ink, maxLines = 4)
        if (word.example.isNotEmpty()) Text("“${word.example}”", style = Tint.type.caption, color = ground.ink2, maxLines = 3)
    }
}

/** First he thinks, then he looks, then he says whether he knew it. */
@Composable
internal fun RowScope.WordActions(now: Now.Word, ground: Ground, touch: NowTouch, shown: Boolean, onShow: () -> Unit) {
    when (now.told) {
        null, Told.FAILED -> if (!shown && now.told == null) Go("Show", ground) { onShow() } else {
            Go("Again", ground, quiet = true) { touch.answer(now, knew = false) }
            Go("Knew it", ground) { touch.answer(now, knew = true) }
        }
        Told.SAVING, Told.KNEW, Told.AGAIN -> Unit
    }
}
