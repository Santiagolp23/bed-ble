package dev.santi.bed.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The blue of the remote's backlight: lit keys and LEDs. */
val Glow = Color(0xFF5C7CFF)

/**
 * Press-and-hold key. onPress on finger down; onRelease on a normal lift; onCancel on anything
 * else (finger slid off, gesture stolen, key removed, coroutine cancelled) via `finally`, so a
 * motor can never be left without a STOP from the UI side.
 */
@Composable
fun HoldKey(
    enabled: Boolean,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    content: @Composable (Color) -> Unit,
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
    KeyBox(enabled, lit = pressed || active, modifier.then(gestures), description, content)
}

@Composable
fun HoldButton(
    text: String,
    enabled: Boolean,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) = HoldKey(enabled, active, onPress, onRelease, onCancel, modifier) { KeyText(text, it) }

/**
 * One tap = one command. Fires on lift (a normal click), so starting a drag on a preset
 * never sends it: presets travel all the way once started.
 */
@Composable
fun TapKey(
    enabled: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    lit: Boolean = false,
    description: String? = null,
    state: String? = null,
    fireOnDown: Boolean = false,
    dimmed: Boolean = false,
    content: @Composable (Color) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val clickPressed by source.collectIsPressedAsState()
    var downPressed by remember { mutableStateOf(false) }
    val pressed = clickPressed || downPressed
    val tap by rememberUpdatedState(onTap)
    val click = when {
        !enabled -> Modifier
        // Massage keys: act on touch down, lit at once (spec 004); nothing on this screen scrolls.
        fireOnDown -> Modifier
            .semantics { onClick { tap(); true } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    downPressed = true
                    tap()
                    try { waitForUpOrCancellation() } finally { downPressed = false }
                }
            }
        else -> Modifier.clickable(source, indication = null, enabled = true, role = Role.Button, onClick = onTap)
    }
    val stateful = if (state == null) Modifier else Modifier.semantics { stateDescription = state; selected = lit }
    KeyBox(enabled, lit = pressed || lit, modifier.then(stateful).then(click), description, content, dimmed)
}

@Composable
fun TapButton(text: String, enabled: Boolean, onTap: () -> Unit, modifier: Modifier = Modifier) =
    TapKey(enabled, onTap, modifier) { KeyText(text, it) }

/**
 * A key's label: always one line (spec 014 AC-64). If it does not fit at [size] (large phone font), it is drawn
 * smaller, in 0.5 sp steps down to [MIN_LABEL_SP], instead of wrapping ("Gravedad cero" took two lines at font 1.3,
 * hub 0.1.68). The size is picked here by measuring, not by Compose's autoSize: autoSize hides the size it drew at
 * from the semantics layout, so the cut / min-size checks (testkit) would measure the wrong text.
 */
@Composable
fun KeyText(text: String, color: Color, size: Int = 17, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Medium
    val base = LocalTextStyle.current.merge(fontWeight = weight, textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val maxW = constraints.maxWidth
        val fit = remember(text, size, base, maxW, measurer) {
            if (!constraints.hasBoundedWidth) return@remember size.toFloat()
            var s = size.toFloat()
            while (s > MIN_LABEL_SP &&
                measurer.measure(text, base.copy(fontSize = s.sp), maxLines = 1, softWrap = false).size.width > maxW
            ) s -= 0.5f
            s.coerceAtLeast(MIN_LABEL_SP.toFloat())
        }
        Text(
            text,
            color = color,
            fontSize = fit.sp,
            fontWeight = weight,
            textAlign = TextAlign.Center,
            lineHeight = (fit + 2).sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Smallest size a key label may shrink to (spec 014 A-38, [assumption] still readable on the A06). */
const val MIN_LABEL_SP = 10

/** A remote key: rounded, dims when disabled, glows when lit. Content gets its color. */
@Composable
private fun KeyBox(
    enabled: Boolean,
    lit: Boolean,
    modifier: Modifier,
    description: String?,
    content: @Composable (Color) -> Unit,
    dimmed: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .heightIn(min = 44.dp)
            // Before background(), so the whole key fades. Dimmed = looks disabled but still taps (spec 014 AC-63).
            .alpha(if (enabled && !dimmed) 1f else 0.35f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (lit) Glow else colors.surfaceVariant)
            .semantics {
                role = Role.Button
                if (description != null) contentDescription = description
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        content(if (lit) Color.White else colors.onSurfaceVariant)
    }
}

/**
 * The remote has one HEAD / FOOT / MODE key; the app has a code for each direction,
 * so the key is split: − on the left, + on the right, the name in the middle.
 */
@Composable
fun SplitKey(
    label: String,
    minus: String,
    plus: String,
    enabled: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusTag: String,
    plusTag: String,
    modifier: Modifier = Modifier,
    minusDescription: String? = null,
    plusDescription: String? = null,
    detail: String? = null,
    detailTag: String? = null,
    labelTag: String? = null,
    lit: Boolean = false,
    fireOnDown: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .heightIn(min = 44.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, colors.outline.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TapKey(enabled, onMinus, Modifier.weight(0.9f).fillMaxHeight().testTag(minusTag), description = minusDescription, fireOnDown = fireOnDown) {
            KeyText(minus, it, 22, bold = true)
        }
        Box(Modifier.width(2.dp))
        Column(Modifier.weight(1.6f), horizontalAlignment = Alignment.CenterHorizontally) {
            val tint = if (lit) Glow else colors.onSurface
            Text(
                label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                modifier = if (labelTag != null) Modifier.testTag(labelTag) else Modifier,
            )
            if (detail != null) {
                Text(
                    detail,
                    color = tint,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = (if (detailTag != null) Modifier.testTag(detailTag) else Modifier)
                        .semantics { selected = lit },
                )
            }
        }
        Box(Modifier.width(2.dp))
        TapKey(enabled, onPlus, Modifier.weight(0.9f).fillMaxHeight().testTag(plusTag), description = plusDescription, fireOnDown = fireOnDown) {
            KeyText(plus, it, 22, bold = true)
        }
    }
}

/** A timer LED like the remote's 10/20/30 MIN lights. */
@Composable
fun Led(label: String, lit: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) { selected = lit }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(width = 30.dp, height = 7.dp)
                .clip(CircleShape)
                .background(if (lit) Glow else MaterialTheme.colorScheme.surfaceVariant),
        )
        Text(label, fontSize = 11.sp, color = if (lit) Glow else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The big red STOP. Always enabled; fires on finger down. */
@Composable
fun StopButton(
    text: String,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    notice: String? = null,
    noticeTag: String = "parar_not_arrived",
) {
    val stop by rememberUpdatedState(onStop)
    Box(
        modifier
            .height(72.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFFC62828))
            .semantics {
                role = Role.Button
                if (description != null) contentDescription = description
                if (notice != null) {
                    stateDescription = notice
                    liveRegion = LiveRegionMode.Assertive // TalkBack reads it out at once
                }
            }
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); stop() } },
        contentAlignment = Alignment.Center,
    ) {
        if (notice == null) {
            Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        } else {
            StopNotice(text, notice, noticeTag)
        }
    }
}

/**
 * PARAR with a notice under it (spec 019 AC-92; spec 024 AC-129: "No se pudo parar", same place and look). Inside the key because there is no free room on the A06: anywhere else it
 * would move the keys under the fingers. Sizes in dp: at font 1.3 the two lines would not fit in the key.
 */
@Composable
private fun StopNotice(text: String, notice: String, tag: String) = with(LocalDensity.current) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = Color.White, fontSize = 26.dp.toSp(), lineHeight = 30.dp.toSp(), fontWeight = FontWeight.Bold)
        Text(
            notice,
            Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 2.dp).testTag(tag),
            color = Color(0xFFB71C1C), fontSize = 20.dp.toSp(), lineHeight = 24.dp.toSp(), fontWeight = FontWeight.Bold, maxLines = 1,
        )
    }
}

/** Equal-width row of keys with the standard gap. */
@Composable
fun KeyRow(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** Vertical gap between rows. */
@Composable
fun Gap(h: Int = 8) = Box(Modifier.height(h.dp))
