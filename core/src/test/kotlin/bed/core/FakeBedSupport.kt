package bed.core

import kotlin.test.assertTrue
import kotlin.test.fail

/** The three actuators of the simulated bed. */
enum class Axis { HEAD, FOOT, TILT }

data class Pos(val head: Double, val foot: Double, val tilt: Double) {
    fun of(axis: Axis): Double = when (axis) {
        Axis.HEAD -> head
        Axis.FOOT -> foot
        Axis.TILT -> tilt
    }

    fun near(other: Pos, eps: Double = 0.5): Boolean = Axis.entries.all { kotlin.math.abs(of(it) - other.of(it)) <= eps }
}

/** Which axes a motor key moves and in which direction (+1 up, -1 down). */
val MOTOR_AXES: Map<BedCommand, Pair<Set<Axis>, Int>> = mapOf(
    BedCommand.HEAD_UP to (setOf(Axis.HEAD) to 1),
    BedCommand.HEAD_DOWN to (setOf(Axis.HEAD) to -1),
    BedCommand.FOOT_UP to (setOf(Axis.FOOT) to 1),
    BedCommand.FOOT_DOWN to (setOf(Axis.FOOT) to -1),
    BedCommand.BOTH_UP to (setOf(Axis.HEAD, Axis.FOOT) to 1),
    BedCommand.BOTH_DOWN to (setOf(Axis.HEAD, Axis.FOOT) to -1),
    BedCommand.TILT_UP to (setOf(Axis.TILT) to 1),
    BedCommand.TILT_DOWN to (setOf(Axis.TILT) to -1),
)

val PRESETS = listOf(
    BedCommand.FLAT, BedCommand.ZERO_G, BedCommand.LOUNGE, BedCommand.TV_PC, BedCommand.ANTI_SNORE, BedCommand.MEMORY,
)

fun upKey(axis: Axis): BedCommand = when (axis) {
    Axis.HEAD -> BedCommand.HEAD_UP
    Axis.FOOT -> BedCommand.FOOT_UP
    Axis.TILT -> BedCommand.TILT_UP
}

fun downKey(axis: Axis): BedCommand = when (axis) {
    Axis.HEAD -> BedCommand.HEAD_DOWN
    Axis.FOOT -> BedCommand.FOOT_DOWN
    Axis.TILT -> BedCommand.TILT_DOWN
}

/** A started FakeBed on a fake clock, recording its log lines and notifications. */
class SimRig(val latencyMs: Long = 200) {
    val sched = FakeScheduler()
    val logs = mutableListOf<String>()
    val replies = mutableListOf<Pair<Long, ByteArray>>()
    val bed = FakeBed(sched, latencyMs, log = { logs += it }, notify = { replies += sched.now() to it.copyOf() })

    init {
        bed.start()
    }

    val now: Long get() = sched.now()

    fun pos() = Pos(bed.head, bed.foot, bed.tilt)

    fun send(cmd: BedCommand) = bed.receive(cmd.frame)

    fun sendHex(hex: String) = bed.receive(Frames.bytes(hex))

    fun waitMs(ms: Long) = sched.advanceBy(ms)

    /**
     * Sends [cmd] every [periodMs] for [ms] like a held key, calling [onFrame] after each frame. Time is left at
     * the last frame, which is returned.
     */
    fun hold(cmd: BedCommand, ms: Long, periodMs: Long = 300, onFrame: () -> Unit = {}): Long {
        val start = now
        var t = start
        var last = start
        while (t < start + ms) {
            sched.advanceTo(t)
            send(cmd)
            onFrame()
            last = t
            t += periodMs
        }
        return last
    }

    /** Sends a status query and returns the raw reply bytes. */
    fun queryRaw(): ByteArray {
        val before = replies.size
        sendHex(Frames.STATUS_QUERY)
        waitMs(latencyMs)
        assertTrue(replies.size > before, "no reply to 00b0 within $latencyMs ms")
        return replies.last().second
    }

    /** Sends a status query and returns the decoded reply that arrives after the latency. */
    fun query(): MassageStatus {
        val before = replies.size
        sendHex(Frames.STATUS_QUERY)
        waitMs(latencyMs)
        assertTrue(replies.size > before, "no reply to 00b0 within $latencyMs ms")
        return StatusDecoder.decode(replies.last().second)
    }

    /** Waits until no axis changes for one second; fails if that takes more than 10 minutes. */
    fun settle(): Pos {
        val limit = now + 600_000
        var last = pos()
        while (now < limit) {
            waitMs(1000)
            val p = pos()
            if (p == last) return p
            last = p
        }
        fail("the bed was still moving after 10 minutes: $last")
    }

    /** Moves every axis away from [target] (towards the far end) for [ms] each, then waits for it to stop. */
    fun moveAwayFrom(target: Pos, ms: Long = 3000) {
        for (axis in Axis.entries) {
            hold(if (target.of(axis) < 50) upKey(axis) else downKey(axis), ms)
            waitMs(1000)
        }
    }
}
