package bed.core

import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.LIGHT
import bed.core.BedCommand.STOP

/** Spec 017 helpers: [RemoteRig] scenes, and the spec's list of stops as things a test can do. */
fun RemoteRig.at(t: Long, block: RemoteRig.() -> Unit) = looper.ui(t) { block() }

fun RemoteRig.run(until: Long): RemoteRig = apply { looper.runTo(until) }

/** The BLE thread is busy from 5 ms to about 65 ms: the light's frame is being retried. */
fun RemoteRig.busyWithLight() {
    refuseUntil = 60
    at(0) { down(0, LIGHT) }
    at(5) { up(0) }
}

fun BedCommand.lower(): String = hex.lowercase()

val STOP_HEX: String = STOP.lower()

fun RemoteRig.sentStop(from: Long): Boolean = sent.any { (t, hex) -> t >= from && hex == STOP_HEX }

fun RemoteRig.hexesMoving(from: Long = 0): Set<String> = moving(from).map { it.second }.toSet()

/** A stop on the UI thread at a given time; finger 0 (and nothing else) is down on a motor key. Fingers 1, 2 are free. */
class UiStop(val name: String, val go: RemoteRig.(t: Long) -> Unit)

/** remote.stop(why): what the app calls when a finger slides off, the window loses focus, pauses, the screen goes off... */
val WHY_STOPS: List<UiStop> = listOf("gesture", "focus", "pause", "screen-off", "background").map { why ->
    UiStop("stop($why)") { t -> at(t) { remote.stop(why) } }
}

val PARAR_STOP = UiStop("PARAR") { t -> at(t) { down(1, STOP) } }

/** Every stop of the spec that comes from the UI thread while finger 0 is on a motor key. The first finger stays down. */
val UI_STOPS_FINGER_STAYS: List<UiStop> = WHY_STOPS + PARAR_STOP + listOf(
    UiStop("PARAR, lifted") { t -> at(t) { down(1, STOP) }; at(t + 5) { up(1) } },
    UiStop("second finger, empty space") { t -> at(t) { down(1, null) } },
    UiStop("second finger, empty space, lifted") { t -> at(t) { down(1, null) }; at(t + 5) { up(1) } },
    UiStop("second finger, light key") { t -> at(t) { down(1, LIGHT) } },
    UiStop("second finger, preset key") { t -> at(t) { down(1, BedCommand.FLAT) } },
    UiStop("second finger, massage key") { t -> at(t) { down(1, BedCommand.MASSAGE_TOGGLE) } },
    UiStop("third finger") { t -> at(t - 1) { down(1, FOOT_UP) }; at(t) { down(2, null) } },
    UiStop("third finger, lifted") { t ->
        at(t - 1) { down(1, FOOT_UP) }
        at(t) { down(2, null) }
        at(t + 5) { up(2) }
    },
)

val UI_STOPS: List<UiStop> = UI_STOPS_FINGER_STAYS + UiStop("ACTION_CANCEL") { t -> at(t) { cancelTouch() } }

/** Runs [scene] for each item; returns the first frame that moved the bed, by item name (empty = nothing did). */
fun <T> movedBy(items: List<T>, name: (T) -> String, scene: (T) -> List<Pair<Long, String>>): Map<String, List<Pair<Long, String>>> =
    items.associate { name(it) to scene(it).take(1) }.filterValues { it.isNotEmpty() }
