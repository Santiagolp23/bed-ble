package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.LIGHT
import bed.core.BedCommand.MASSAGE_TOGGLE
import bed.core.BedCommand.STOP
import bed.core.BedCommand.TV_PC
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Spec 019 helpers. */
const val OFF_HEX = Frames.ALL_MASSAGE_OFF

val MASSAGE_KEYS: List<BedCommand> = BedCommand.entries.filter { it.name.startsWith("MASSAGE_") }

/** The whole PARAR sequence, begun at [t] on a free link. */
fun sequence(t: Long): List<Pair<Long, String>> = listOf(t to STOP_HEX, t to OFF_HEX, t + 105 to STOP_HEX)

fun RemoteRig.sentFrom(t: Long): List<Pair<Long, String>> = sent.filter { it.first >= t }

/** PARAR touched at [t] with finger 1, lifted 50 ms later. */
fun RemoteRig.parar(t: Long) {
    at(t) { down(1, STOP) }
    at(t + 50) { up(1) }
}

/** A simulated bed that gets every frame written. */
fun RemoteRig.withBed(): FakeBed {
    val bed = FakeBed(looper)
    val before = onWrite
    onWrite = { before(it); bed.receive(hexToBytes(it)) }
    bed.start()
    return bed
}

/** TV at 100 ms: the head travels from 0 to 70 until 17.6 s, time enough for PARAR's 10 s. */
fun RemoteRig.presetTravels() {
    at(0) { down(0, TV_PC) }
    at(100) { up(0) }
}

/** The preset was travelling, and from [from] to 30 s the head does not move. */
fun RemoteRig.assertPresetStopped(bed: FakeBed, from: Long, what: String = "") {
    run(from)
    val head = bed.head
    assertTrue(head > 1 && head < 69, "$what: the preset is half-way at $from ms: head=$head")
    run(30_000)
    assertEquals(head, bed.head, 0.01, "$what: the head kept moving after $from ms")
}

/** One frame written in [range]; returns its time. */
fun assertInRange(range: LongRange, t: Long, what: String) = assertTrue(t in range, "$what at $t ms, expected $range")

/** Things a person or Android can do at [t] (finger 0 and later); none may have any effect while PARAR is pending. */
val TOUCHES: List<UiStop> = listOf(
    UiStop("motor key, lifted") { t -> at(t) { down(0, HEAD_UP) }; at(t + 100) { up(0) } },
    UiStop("motor key, finger stays") { t -> at(t) { down(0, HEAD_UP) }; at(t + 6_000) { up(0) } },
    UiStop("preset, lifted") { t -> at(t) { down(0, FLAT) }; at(t + 100) { up(0) } },
    UiStop("preset, lifted after PARAR arrived") { t -> at(t) { down(0, FLAT) }; at(t + 6_000) { up(0) } },
    UiStop("preset, TalkBack") { t -> at(t) { remote.press(FLAT) } },
    UiStop("massage key") { t -> at(t) { down(0, MASSAGE_TOGGLE) }; at(t + 100) { up(0) } },
    UiStop("light, lifted") { t -> at(t) { down(0, LIGHT) }; at(t + 100) { up(0) } },
    UiStop("light, lifted after PARAR arrived") { t -> at(t) { down(0, LIGHT) }; at(t + 6_000) { up(0) } },
)

val TOUCHES_AND_STOPS: List<UiStop> = TOUCHES +
    listOf("focus", "pause").map { why -> UiStop("stop($why)") { t -> at(t) { remote.stop(why) } } }
