package dev.santi.bed.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Press-and-hold button. onPress on finger down; onRelease on a normal lift; onCancel on anything
 * else (finger slid off, gesture stolen, button removed, coroutine cancelled) via `finally`, so a
 * motor can never be left without a STOP from the UI side.
 */
@Composable
fun HoldButton(
    text: String,
    enabled: Boolean,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val cancel by rememberUpdatedState(onCancel)
    val gestures = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown().consume()
            pressed = true
            press()
            var lifted = false
            try {
                val up = waitForUpOrCancellation()
                if (up != null) {
                    up.consume()
                    lifted = true
                }
            } finally {
                pressed = false
                if (lifted) release() else cancel()
            }
        }
    }
    Pad(text, enabled, highlight = pressed || active, modifier.then(gestures))
}

/**
 * One tap = one command. Fires on lift (a normal click), so starting a scroll on a preset
 * never sends it: presets travel all the way once started.
 */
@Composable
fun TapButton(text: String, enabled: Boolean, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val click = Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onTap)
    Pad(text, enabled, highlight = pressed, modifier.then(click))
}

@Composable
private fun Pad(text: String, enabled: Boolean, highlight: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .heightIn(min = 56.dp)
            .alpha(if (enabled) 1f else 0.35f) // before background(), so the whole button fades
            .clip(RoundedCornerShape(14.dp))
            .background(if (highlight) colors.primary else colors.surfaceVariant)
            .semantics { role = Role.Button }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (highlight) colors.onPrimary else colors.onSurfaceVariant,
            fontSize = 17.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** The big red STOP. Always enabled; fires on finger down. */
@Composable
fun StopButton(text: String, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val stop by rememberUpdatedState(onStop)
    Box(
        modifier
            .heightIn(min = 84.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFFC62828))
            .semantics { role = Role.Button }
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); stop() } },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    }
}
