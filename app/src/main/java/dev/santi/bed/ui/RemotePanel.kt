package dev.santi.bed.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bed.core.BedCommand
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
    SectionTitle(R.string.section_positions)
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
        Preset(BedCommand.LOUNGE, enabled, vm, R.string.key_lounge, small = true) { KeyText(stringResource(R.string.key_lounge), it, 14) }
        Preset(BedCommand.TV_PC, enabled, vm, R.string.key_tv, small = true) { KeyText(stringResource(R.string.key_tv), it, 14) }
    }
}

@Composable
private fun HoldColumnKeys(col: HoldColumn, ui: UiState, enabled: Boolean, vm: BedActions, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(col.caption), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        listOf(Triple(col.up, true, col.upDesc), Triple(col.down, false, col.downDesc)).forEach { (cmd, up, desc) ->
            HoldKey(
                enabled = enabled,
                active = ui.active == cmd,
                onPress = { vm.press(cmd) },
                onRelease = { vm.release(cmd) },
                onCancel = vm::stop,
                modifier = Modifier.fillMaxWidth().weight(1f).testTag(keyTag(cmd)),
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
    small: Boolean = false,
    content: @Composable (Color) -> Unit,
) {
    val h = if (small) 40.dp else 52.dp
    TapKey(
        enabled,
        { vm.press(cmd) },
        Modifier.weight(1f).height(h).testTag(keyTag(cmd)),
        description = stringResource(desc),
        content = content,
    )
}

/**
 * The remote's MASSAGE block: timer LEDs, HEAD / TIMER / FOOT, ON/OFF and MODE.
 * LEDs and the ON/OFF glow come from [UiState.massage]; when that is only the app's own record
 * (the bed's replies aren't decoded yet), a note says so.
 */
@Composable
fun MassagePanel(ui: UiState, enabled: Boolean, vm: BedActions) {
    val status = ui.massage.status
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { SectionTitle(R.string.section_massage) }
            listOf(10 to R.string.led_10, 20 to R.string.led_20, 30 to R.string.led_30).forEach { (min, label) ->
                Led(stringResource(label), status.timerMin == min, Modifier.padding(start = 10.dp).testTag("led_$min"))
            }
        }
        KeyRow {
            SplitKey(
                stringResource(R.string.massage_head), "−", "+", enabled,
                onMinus = { vm.press(BedCommand.MASSAGE_HEAD_DOWN) }, onPlus = { vm.press(BedCommand.MASSAGE_HEAD_UP) },
                minusTag = keyTag(BedCommand.MASSAGE_HEAD_DOWN), plusTag = keyTag(BedCommand.MASSAGE_HEAD_UP),
                modifier = Modifier.weight(1f).height(52.dp),
                minusDescription = stringResource(R.string.desc_massage_head_down),
                plusDescription = stringResource(R.string.desc_massage_head_up),
            )
            TapKey(enabled, { vm.press(BedCommand.MASSAGE_TIMER) }, Modifier.weight(1.15f).height(52.dp).testTag(keyTag(BedCommand.MASSAGE_TIMER)), description = stringResource(R.string.desc_massage_timer)) {
                KeyText(stringResource(R.string.massage_timer), it, 12, bold = true)
            }
            SplitKey(
                stringResource(R.string.massage_foot), "−", "+", enabled,
                onMinus = { vm.press(BedCommand.MASSAGE_FOOT_DOWN) }, onPlus = { vm.press(BedCommand.MASSAGE_FOOT_UP) },
                minusTag = keyTag(BedCommand.MASSAGE_FOOT_DOWN), plusTag = keyTag(BedCommand.MASSAGE_FOOT_UP),
                modifier = Modifier.weight(1f).height(52.dp),
                minusDescription = stringResource(R.string.desc_massage_foot_down),
                plusDescription = stringResource(R.string.desc_massage_foot_up),
            )
        }
        KeyRow {
            TapKey(
                enabled, { vm.press(BedCommand.MASSAGE_TOGGLE) },
                Modifier.weight(1.4f).height(52.dp).testTag(keyTag(BedCommand.MASSAGE_TOGGLE)),
                lit = status.on == true,
                description = stringResource(R.string.desc_massage_toggle),
                state = stringResource(onOffState(status.on)),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    KeyText(stringResource(R.string.massage_onoff), it, 14, bold = true)
                    KeyText(stringResource(onOffState(status.on)), it, 11)
                }
            }
            SplitKey(
                stringResource(R.string.massage_mode), "◀", "▶", enabled,
                onMinus = { vm.press(BedCommand.MASSAGE_MODE_PREV) }, onPlus = { vm.press(BedCommand.MASSAGE_MODE_NEXT) },
                minusTag = keyTag(BedCommand.MASSAGE_MODE_PREV), plusTag = keyTag(BedCommand.MASSAGE_MODE_NEXT),
                modifier = Modifier.weight(1.6f).height(52.dp),
                minusDescription = stringResource(R.string.desc_massage_mode_prev),
                plusDescription = stringResource(R.string.desc_massage_mode_next),
            )
        }
        Text(
            stringResource(if (ui.massage.fromBed) R.string.massage_source_bed else R.string.massage_source_app),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("massage_source_note"),
        )
    }
}
