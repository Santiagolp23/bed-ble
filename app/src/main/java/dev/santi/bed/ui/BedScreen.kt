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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.santi.bed.BedActions
import dev.santi.bed.BedViewModel
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import dev.santi.bed.ble.Links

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
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TopBar(ui.link, onChangeBed = vm::changeBed)
        if (ui.link == LinkState.CHOOSING) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) { LinkHelp(ui, vm) }
        } else {
            LinkHelp(ui, vm)
            // "Se detuvo todo" would deny what the PARAR key is saying.
            ui.message?.takeUnless { ui.pararNotArrived || ui.stopNotSent }?.let { Notice(stringResource(it), onDismiss = vm::dismissMessage) }
            // Key labels stop growing at Android font size 1.0: at 1.15-1.3 they split or were cut on the A06
            // (hub v0.1.52); the status line and help texts above still follow the phone's setting.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1f))) {
                PositionsPanel(ui, connected, vm)
                MassagePanel(ui, connected, vm)
            }
        }
        StopButton(
            stringResource(R.string.btn_stop),
            onStop = vm::stopAll,
            Modifier.fillMaxWidth().testTag("key_STOP_ALL"),
            description = stringResource(R.string.desc_stop),
            notice = when {
                ui.pararNotArrived -> stringResource(R.string.msg_parar_not_arrived)
                ui.stopNotSent -> stringResource(R.string.msg_stop_not_sent) // spec 024; PARAR's own wins
                else -> null
            },
            noticeTag = if (ui.pararNotArrived) "parar_not_arrived" else "stop_not_sent",
        )
    }
}

@Composable
private fun TopBar(link: LinkState, onChangeBed: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(12.dp).clip(CircleShape).background(color))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(label), fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("status_chip"))
        }
        Spacer(Modifier.weight(1f))
        if (Links.SIMULATED) {
            // The simulated app has no bed to change; say loudly what it is instead.
            Text(stringResource(R.string.sim_label), color = Color(0xFFFF5252), fontWeight = FontWeight.Bold, modifier = Modifier.testTag("sim_label"))
        } else if (link != LinkState.CHOOSING && link != LinkState.NEEDS_PERMISSION) {
            TextButton(onClick = { confirming = true }, Modifier.testTag("change_bed")) {
                Text(stringResource(R.string.action_change_bed))
            }
        }
    }
    // Forgetting the bed is rare and was easy to hit by accident: ask first.
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            text = { Text(stringResource(R.string.confirm_forget)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; onChangeBed() }, Modifier.testTag("change_bed_confirm")) {
                    Text(stringResource(R.string.action_forget_yes))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }, Modifier.testTag("change_bed_cancel")) {
                    Text(stringResource(R.string.action_forget_no))
                }
            },
        )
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
    Text(stringResource(res), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 3)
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
            .padding(10.dp),
        color = MaterialTheme.colorScheme.onErrorContainer,
    )
}
