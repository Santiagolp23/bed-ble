package dev.santi.bed.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bed.core.BedCommand
import dev.santi.bed.BedActions
import dev.santi.bed.BedViewModel
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState

/** Dark theme on purpose: it's used in a bedroom, often at night. */
@Composable
fun BedTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(), content = content)
}

@Composable
fun BedScreen(vm: BedViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    BedScreen(ui, vm)
}

/** Stateless screen: tests render it with a fixed [UiState] and fake [BedActions]. */
@Composable
fun BedScreen(ui: UiState, vm: BedActions) {
    // Surface sets the content color (onBackground) for every Text below; a bare background()
    // leaves Text black on the dark theme (bug seen in the first screenshots).
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Content(ui, vm) }
}

@Composable
private fun Content(ui: UiState, vm: BedActions) {
    val connected = ui.link == LinkState.CONNECTED
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        StatusChip(ui.link, onChangeBed = vm::changeBed)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LinkHelp(ui, vm)
            ui.message?.let { Notice(stringResource(it), onDismiss = vm::dismissMessage) }
            MoveSection(ui, connected, vm)
            PresetSection(connected, vm)
            MassageSection(connected, vm)
            Spacer(Modifier.size(8.dp))
        }
        StopButton(stringResource(R.string.btn_stop), onStop = vm::stop, Modifier.fillMaxWidth().padding(12.dp))
    }
}

@Composable
private fun StatusChip(link: LinkState, onChangeBed: () -> Unit) {
    val (label, color) = when (link) {
        LinkState.CONNECTED -> R.string.status_connected to Color(0xFF43A047)
        LinkState.CONNECTING -> R.string.status_connecting to Color(0xFFFFB300)
        LinkState.SEARCHING -> R.string.status_searching to Color(0xFFFFB300)
        LinkState.CHOOSING -> R.string.status_choose to Color(0xFFFFB300)
        LinkState.BLUETOOTH_OFF -> R.string.status_bt_off to Color(0xFFE53935)
        LinkState.NEEDS_PERMISSION -> R.string.status_no_permission to Color(0xFFE53935)
        LinkState.NOT_FOUND -> R.string.status_not_found to Color(0xFFE53935)
        LinkState.REFUSED -> R.string.status_refused to Color(0xFFE53935)
        LinkState.PAUSED -> R.string.status_paused to Color.Gray
    }
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(12.dp).clip(CircleShape).background(color))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(label), fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.weight(1f))
        if (link != LinkState.CHOOSING && link != LinkState.NEEDS_PERMISSION) {
            TextButton(onClick = onChangeBed) { Text(stringResource(R.string.action_change_bed)) }
        }
    }
}

@Composable
private fun LinkHelp(ui: UiState, vm: BedActions) {
    val ctx = LocalContext.current
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onPermissionsChanged()
    }
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.onPermissionsChanged()
    }
    val askPerms = { perms.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)) }
    when (ui.link) {
        LinkState.NEEDS_PERMISSION -> {
            LaunchedEffect(Unit) { askPerms() }
            HelpText(R.string.msg_no_permission)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = askPerms) { Text(stringResource(R.string.action_grant)) }
                OutlinedButton(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)),
                    )
                }) { Text(stringResource(R.string.action_open_settings)) }
            }
        }
        LinkState.BLUETOOTH_OFF -> {
            HelpText(R.string.msg_bt_off)
            Button(onClick = { enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) {
                Text(stringResource(R.string.action_enable_bt))
            }
        }
        LinkState.CHOOSING -> {
            HelpText(if (ui.found.isEmpty()) R.string.msg_none_found else R.string.msg_choose)
            ui.found.forEach { bed ->
                Text(
                    stringResource(R.string.device_item, bed.name, bed.address),
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable { vm.choose(bed) }
                        .padding(16.dp),
                )
            }
        }
        LinkState.NOT_FOUND -> HelpText(R.string.msg_not_found)
        LinkState.REFUSED -> HelpText(R.string.msg_refused)
        else -> Unit
    }
}

@Composable
private fun HelpText(res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Notice(text: String, onDismiss: () -> Unit) {
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .clickable(onClick = onDismiss)
            .padding(14.dp),
        color = MaterialTheme.colorScheme.onErrorContainer,
    )
}

@Composable
private fun SectionTitle(res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
}

private val MOVE_ROWS = listOf(
    Triple(R.string.row_head, BedCommand.HEAD_UP, BedCommand.HEAD_DOWN),
    Triple(R.string.row_foot, BedCommand.FOOT_UP, BedCommand.FOOT_DOWN),
    Triple(R.string.row_both, BedCommand.BOTH_UP, BedCommand.BOTH_DOWN),
    Triple(R.string.row_tilt, BedCommand.TILT_UP, BedCommand.TILT_DOWN),
)

@Composable
private fun MoveSection(ui: UiState, enabled: Boolean, vm: BedActions) {
    SectionTitle(R.string.section_move)
    Text(stringResource(R.string.hint_hold), style = MaterialTheme.typography.bodySmall)
    MOVE_ROWS.forEach { (label, up, down) ->
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(up to R.string.btn_up, down to R.string.btn_down).forEach { (cmd, text) ->
                HoldButton(
                    text = stringResource(text),
                    enabled = enabled,
                    active = ui.active == cmd,
                    onPress = { vm.press(cmd) },
                    onRelease = { vm.release(cmd) },
                    onCancel = vm::stop,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private val PRESETS = listOf(
    R.string.preset_flat to BedCommand.FLAT,
    R.string.preset_zero_g to BedCommand.ZERO_G,
    R.string.preset_lounge to BedCommand.LOUNGE,
    R.string.preset_tv to BedCommand.TV_PC,
    R.string.preset_anti_snore to BedCommand.ANTI_SNORE,
    R.string.preset_memory to BedCommand.MEMORY,
    R.string.btn_light to BedCommand.LIGHT,
)

private val MASSAGE = listOf(
    R.string.massage_toggle to BedCommand.MASSAGE_TOGGLE,
    R.string.massage_timer to BedCommand.MASSAGE_TIMER,
    R.string.massage_head_up to BedCommand.MASSAGE_HEAD_UP,
    R.string.massage_head_down to BedCommand.MASSAGE_HEAD_DOWN,
    R.string.massage_foot_up to BedCommand.MASSAGE_FOOT_UP,
    R.string.massage_foot_down to BedCommand.MASSAGE_FOOT_DOWN,
    R.string.massage_mode_prev to BedCommand.MASSAGE_MODE_PREV,
    R.string.massage_mode_next to BedCommand.MASSAGE_MODE_NEXT,
)

@Composable
private fun PresetSection(enabled: Boolean, vm: BedActions) {
    SectionTitle(R.string.section_presets)
    TapGrid(PRESETS, columns = 2, enabled, vm)
}

@Composable
private fun MassageSection(enabled: Boolean, vm: BedActions) {
    SectionTitle(R.string.section_massage)
    TapGrid(MASSAGE, columns = 2, enabled, vm)
}

@Composable
private fun TapGrid(items: List<Pair<Int, BedCommand>>, columns: Int, enabled: Boolean, vm: BedActions) {
    items.chunked(columns).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (text, cmd) ->
                TapButton(stringResource(text), enabled, onTap = { vm.press(cmd) }, Modifier.weight(1f))
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
