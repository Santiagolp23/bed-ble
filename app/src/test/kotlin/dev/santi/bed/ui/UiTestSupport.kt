package dev.santi.bed.ui

import bed.core.BedCommand
import dev.santi.bed.BedActions
import dev.santi.bed.ble.FoundBed

/** Records what the screen asked for, as readable strings. */
class RecordingActions : BedActions {
    val calls = mutableListOf<String>()
    override fun press(cmd: BedCommand) { calls += "press ${cmd.name}" }
    override fun release(cmd: BedCommand) { calls += "release ${cmd.name}" }
    override fun stop() { calls += "stop" }
    override fun stopAll() { calls += "stopAll" }
    override fun onPermissionsChanged() { calls += "permissions" }
    override fun choose(bed: FoundBed) { calls += "choose ${bed.address}" }
    override fun changeBed() { calls += "changeBed" }
    override fun dismissMessage() { calls += "dismiss" }
}
