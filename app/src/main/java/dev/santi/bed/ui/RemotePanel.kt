package dev.santi.bed.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bed.core.BedCommand
import bed.core.MassageStatus
import bed.core.PositionPercent
import bed.core.StatusDecoder
import dev.santi.bed.BedActions
import dev.santi.bed.R
import dev.santi.bed.UiState

private fun onOffState(on: Boolean?) = when (on) {
    true -> R.string.massage_state_on
    false -> R.string.massage_state_off
    null -> R.string.massage_state_unknown
}

/** Test tag of a command key, e.g. key_HEAD_UP. */
fun keyTag(cmd: BedCommand) = "key_${cmd.name}"

private data class HoldColumn(val caption: Int, val pose: BedPose, val up: BedCommand, val down: BedCommand, val upDesc: Int, val downDesc: Int)

private val HOLD_COLUMNS = listOf(
    HoldColumn(R.string.col_head, BedPose.HEAD, BedCommand.HEAD_UP, BedCommand.HEAD_DOWN, R.string.desc_head_up, R.string.desc_head_down),
    HoldColumn(R.string.col_tilt, BedPose.TILT, BedCommand.TILT_UP, BedCommand.TILT_DOWN, R.string.desc_tilt_up, R.string.desc_tilt_down),
    HoldColumn(R.string.col_foot, BedPose.FOOT, BedCommand.FOOT_UP, BedCommand.FOOT_DOWN, R.string.desc_foot_up, R.string.desc_foot_down),
    HoldColumn(R.string.col_both, BedPose.BOTH, BedCommand.BOTH_UP, BedCommand.BOTH_DOWN, R.string.desc_both_up, R.string.desc_both_down),
)

@Composable
private fun SectionTitle(res: Int) {
    Text(
        stringResource(res),
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * The remote's POSITIONS block: M and light; the hold grid (head, tilt, foot like the
 * remote, plus head+foot); ZG, FLAT, anti-snore; then the two app-only presets.
 * The hold grid takes the free height so the whole screen fits without scrolling.
 */
@Composable
fun ColumnScope.PositionsPanel(ui: UiState, enabled: Boolean, vm: BedActions) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(R.string.section_positions)
        Spacer(Modifier.weight(1f))
        // Percent of the measured range (spec 013 AC-52); the raw numbers stay in the log.
        val p = ui.positions
        val style = Modifier.padding(start = 12.dp)
        Text(p?.let { stringResource(R.string.pos_head, PositionPercent.head(it.head).value) } ?: stringResource(R.string.pos_head_unknown),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = style.testTag("pos_head"))
        Text(p?.let { stringResource(R.string.pos_foot, PositionPercent.foot(it.foot).value) } ?: stringResource(R.string.pos_foot_unknown),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = style.testTag("pos_foot"))
    }
    KeyRow {
        TapKey(enabled, { vm.press(BedCommand.MEMORY) }, Modifier.weight(1f).testTag(keyTag(BedCommand.MEMORY)), description = stringResource(R.string.desc_memory)) {
            KeyText(stringResource(R.string.key_memory), it, 17, bold = true)
        }
        TapKey(enabled, { vm.press(BedCommand.LIGHT) }, Modifier.weight(1f).testTag(keyTag(BedCommand.LIGHT)), description = stringResource(R.string.key_light)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlashlightIcon(it, size = 26.dp)
                KeyText(stringResource(R.string.key_light), it, 17, bold = true)
            }
        }
    }
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HOLD_COLUMNS.forEach { col -> HoldColumnKeys(col, ui, enabled, vm, Modifier.weight(1f).fillMaxHeight()) }
    }
    KeyRow {
        Preset(BedCommand.ZERO_G, enabled, vm, R.string.desc_zero_g) { KeyText(stringResource(R.string.key_zero_g), it, 15, bold = true) }
        Preset(BedCommand.FLAT, enabled, vm, R.string.desc_flat) { KeyText(stringResource(R.string.key_flat), it, 15, bold = true) }
        Preset(BedCommand.ANTI_SNORE, enabled, vm, R.string.desc_anti_snore) {
            KeyText(stringResource(R.string.key_anti_snore), it, 14, bold = true)
        }
    }
    KeyRow {
        // Same look as the row above (spec 014 AC-62): they were 40 dp, Medium, 14 sp and looked fainter.
        Preset(BedCommand.LOUNGE, enabled, vm, R.string.key_lounge) { KeyText(stringResource(R.string.key_lounge), it, 15, bold = true) }
        Preset(BedCommand.TV_PC, enabled, vm, R.string.key_tv) { KeyText(stringResource(R.string.key_tv), it, 15, bold = true) }
    }
}

@Composable
private fun HoldColumnKeys(col: HoldColumn, ui: UiState, enabled: Boolean, vm: BedActions, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(col.caption), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        listOf(Triple(col.up, true, col.upDesc), Triple(col.down, false, col.downDesc)).forEach { (cmd, up, desc) ->
            HoldKey(
                enabled = enabled,
                active = ui.active == cmd || cmd in ui.held,
                onPress = { vm.press(cmd) },
                onRelease = { vm.release(cmd) },
                onCancel = vm::stop,
                // Where the key is, so a second finger's DOWN can be told apart (motor key or not) before Compose.
                modifier = Modifier.fillMaxWidth().weight(1f).testTag(keyTag(cmd)).onGloballyPositioned {
                    val r = it.boundsInWindow()
                    vm.onMotorKeyBounds(cmd, r.left, r.top, r.right, r.bottom)
                },
                description = stringResource(desc),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BedIcon(col.pose, up, it, size = 36.dp)
                    KeyText(stringResource(if (up) R.string.key_up else R.string.key_down), it, 14)
                }
            }
        }
    }
}

@Composable
private fun RowScope.Preset(
    cmd: BedCommand,
    enabled: Boolean,
    vm: BedActions,
    desc: Int,
    content: @Composable (Color) -> Unit,
) {
    TapKey(
        enabled,
        { vm.press(cmd) },
        Modifier.weight(1f).height(52.dp).testTag(keyTag(cmd)),
        description = stringResource(desc),
        content = content,
    )
}

/**
 * The remote's MASSAGE block: timer lights, Cabeza / Temporizador / Pies, Encender/apagar and Modo.
 * Everything comes from [UiState.massage]: the bed's last report, or the instant prediction after a
 * key that the bed's next reply confirms. Massage keys act on touch down.
 */
@Composable
fun MassagePanel(ui: UiState, enabled: Boolean, vm: BedActions) {
    val status = ui.massage.status
    val on = status.on == true
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { SectionTitle(R.string.section_massage) }
            listOf(10 to R.string.led_10, 20 to R.string.led_20, 30 to R.string.led_30).forEach { (min, label) ->
                Led(stringResource(label), status.timerMin == min, Modifier.padding(start = 10.dp).testTag("led_$min"))
            }
        }
        KeyRow {
            LevelKey(R.string.massage_head, status.head, ui.massage.pending, "level_head", BedCommand.MASSAGE_HEAD_DOWN, BedCommand.MASSAGE_HEAD_UP,
                R.string.desc_massage_head_down, R.string.desc_massage_head_up, enabled, vm, Modifier.weight(1f))
            TimerKey(status, enabled, vm, Modifier.weight(1.15f))
            LevelKey(R.string.massage_foot, status.foot, ui.massage.pending, "level_foot", BedCommand.MASSAGE_FOOT_DOWN, BedCommand.MASSAGE_FOOT_UP,
                R.string.desc_massage_foot_down, R.string.desc_massage_foot_up, enabled, vm, Modifier.weight(1f))
        }
        KeyRow {
            TapKey(
                enabled, { vm.press(BedCommand.MASSAGE_TOGGLE) },
                Modifier.weight(1.4f).height(56.dp).testTag(keyTag(BedCommand.MASSAGE_TOGGLE)),
                lit = on,
                description = stringResource(R.string.desc_massage_toggle),
                state = stringResource(onOffState(status.on)),
                fireOnDown = true,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    KeyText(stringResource(R.string.massage_onoff), it, 14, bold = true)
                    KeyText(stringResource(onOffState(status.on)), it, 11)
                }
            }
            SplitKey(
                when {
                    ui.massage.pending == BedCommand.MASSAGE_MODE_NEXT || ui.massage.pending == BedCommand.MASSAGE_MODE_PREV ->
                        stringResource(R.string.massage_mode_pending)
                    status.mode != null -> stringResource(R.string.massage_mode_level, status.mode!!)
                    else -> stringResource(R.string.massage_mode)
                },
                "◀", "▶", enabled,
                onMinus = { vm.press(BedCommand.MASSAGE_MODE_PREV) }, onPlus = { vm.press(BedCommand.MASSAGE_MODE_NEXT) },
                minusTag = keyTag(BedCommand.MASSAGE_MODE_PREV), plusTag = keyTag(BedCommand.MASSAGE_MODE_NEXT),
                modifier = Modifier.weight(1.6f).height(56.dp),
                minusDescription = stringResource(R.string.desc_massage_mode_prev),
                plusDescription = stringResource(R.string.desc_massage_mode_next),
                labelTag = "level_mode", // "Modo N": the bed's range is unknown, so no maximum (spec 005)
                lit = on,
                fireOnDown = true,
            )
        }
        if (ui.massage.stale) {
            Text(
                stringResource(R.string.massage_no_reply),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("massage_source_note"),
            )
        }
    }
}

/** Cabeza / Pies: −/+ with the level the bed reports; lit while that part massages (level > 0). */
@Composable
private fun LevelKey(
    label: Int,
    level: Int?,
    pending: BedCommand?,
    tag: String,
    down: BedCommand,
    up: BedCommand,
    downDesc: Int,
    upDesc: Int,
    enabled: Boolean,
    vm: BedActions,
    modifier: Modifier,
) {
    SplitKey(
        stringResource(label), "−", "+", enabled,
        onMinus = { vm.press(down) }, onPlus = { vm.press(up) },
        minusTag = keyTag(down), plusTag = keyTag(up),
        modifier = modifier.height(56.dp),
        minusDescription = stringResource(downDesc),
        plusDescription = stringResource(upDesc),
        detail = if (pending == down || pending == up) {
            stringResource(R.string.massage_pending) // waiting for the bed: no guessed level (spec 006 B2)
        } else {
            level?.let { stringResource(R.string.massage_level, it) }
        },
        detailTag = tag,
        lit = (level ?: 0) > 0,
        fireOnDown = true,
    )
}

/**
 * Temporizador: shows the minutes left. The bed cycles 10 -> 20 -> 30 -> off, so at 30 the key says
 * the next tap turns massage off. While massage is off the bed ignores it (like the remote's TIMER), so the key
 * looks dimmed with a hint, but still sends its code (spec 014 AC-63, A-37).
 */
@Composable
private fun TimerKey(status: MassageStatus, enabled: Boolean, vm: BedActions, modifier: Modifier) {
    val left = status.remainingSec?.takeIf { status.on == true && it > 0 }
    val off = status.on == false
    val hint = stringResource(R.string.massage_timer_needs_on)
    TapKey(
        enabled, { vm.press(BedCommand.MASSAGE_TIMER) },
        modifier.height(56.dp).testTag(keyTag(BedCommand.MASSAGE_TIMER)),
        lit = left != null,
        description = stringResource(R.string.desc_massage_timer),
        state = if (off) hint else null,
        fireOnDown = true,
        dimmed = off,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            KeyText(stringResource(R.string.massage_timer), it, 12, bold = true)
            if (off) {
                Text(hint, color = it, fontSize = 11.sp, lineHeight = 12.sp, maxLines = 1, softWrap = false,
                    modifier = Modifier.testTag("massage_timer_hint"))
            }
            if (left != null) {
                // Tight line heights: the theme's 24 sp line height cut the third line at every font size (hub v0.1.59).
                Text(
                    stringResource(R.string.massage_left, StatusDecoder.minutesLeft(left)),
                    color = it, fontSize = 11.sp, lineHeight = 12.sp, maxLines = 1, softWrap = false,
                    modifier = Modifier.testTag("massage_timer_left"),
                )
                if (status.timerMin == 30) {
                    Text(stringResource(R.string.massage_timer_next_off), color = it, fontSize = 10.sp, lineHeight = 11.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
