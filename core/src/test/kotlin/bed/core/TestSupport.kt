package bed.core

import java.io.File
import java.io.IOException

/** Virtual clock: tasks run only when the test advances time, in (due time, scheduling order). */
class FakeScheduler(start: Long = 0) : Scheduler {
    private class Task(val due: Long, val seq: Long, val run: () -> Unit) {
        var cancelled = false
    }

    private var clock = start
    private var seq = 0L
    private val tasks = mutableListOf<Task>()

    override fun now(): Long = clock

    override fun schedule(delayMs: Long, task: () -> Unit): Cancellable {
        val t = Task(clock + maxOf(0L, delayMs), seq++, task)
        tasks += t
        return Cancellable { t.cancelled = true }
    }

    /** Runs every due task (including ones scheduled while running) up to [target], then sets now = target. */
    fun advanceTo(target: Long) {
        require(target >= clock) { "time goes forward only ($clock -> $target)" }
        while (true) {
            tasks.removeAll { it.cancelled }
            val next = tasks.filter { it.due <= target }.minWithOrNull(compareBy({ it.due }, { it.seq })) ?: break
            tasks.remove(next)
            clock = next.due
            next.run()
        }
        clock = target
    }

    fun advanceBy(ms: Long) = advanceTo(clock + ms)
}

data class Sent(val t: Long, val hex: String, val ok: Boolean)

/** Records every send attempt as (time, hex); [failWhen] makes chosen attempts throw. */
class RecordingSink(private val clock: () -> Long) : FrameSink {
    val attempts = mutableListOf<Sent>()
    val thrown = mutableListOf<IOException>()
    var failWhen: (index: Int, hex: String) -> Boolean = { _, _ -> false }

    override fun send(frame: ByteArray) {
        val hex = frame.toHex()
        val index = attempts.size
        val fail = failWhen(index, hex)
        attempts += Sent(clock(), hex, ok = !fail)
        if (fail) {
            val e = IOException("fake send failure #$index")
            thrown += e
            throw e
        }
    }

    /** Successfully sent frames as (time, hex). */
    fun sent(): List<Pair<Long, String>> = attempts.filter { it.ok }.map { it.t to it.hex }

    fun sentAfter(t: Long): List<Pair<Long, String>> = sent().filter { it.first > t }
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

/** Expected (time, hex) list for readable assertions. */
fun frames(vararg items: Pair<Long, BedCommand>): List<Pair<Long, String>> = items.map { (t, c) -> t to c.hex.lowercase() }

fun repeated(cmd: BedCommand, times: LongProgression): List<Pair<Long, String>> = times.map { it to cmd.hex.lowercase() }

val MOTORS = listOf(
    BedCommand.HEAD_UP, BedCommand.HEAD_DOWN, BedCommand.FOOT_UP, BedCommand.FOOT_DOWN,
    BedCommand.BOTH_UP, BedCommand.BOTH_DOWN, BedCommand.TILT_UP, BedCommand.TILT_DOWN,
)

/** A controller wired to a fake clock, a recording sink and an event list. */
class Rig(timing: Timing? = null) {
    val sched = FakeScheduler()
    val sink = RecordingSink { sched.now() }
    val events = mutableListOf<ControllerEvent>()
    val ctl: BedController = if (timing == null) {
        BedController(sink, sched, listener = { events += it })
    } else {
        BedController(sink, sched, timing) { events += it }
    }
}

/** Parses the "## Codes" table of docs/okin-cb2442-codes.md into (codeName, hex) pairs. */
object CodesFile {
    fun locate(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val f = File(dir, "docs/okin-cb2442-codes.md")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("docs/okin-cb2442-codes.md not found above ${System.getProperty("user.dir")}")
    }

    fun parse(text: String = locate().readText()): List<Pair<String, String>> {
        val section = text.substringAfter("## Codes").substringBefore("\n## ")
        return section.lines()
            .map { it.trim() }
            .filter { it.startsWith("|") }
            .map { row -> row.trim('|').split("|").map { it.trim() } }
            .filter { cells -> cells.size >= 2 && cells[1].matches(Regex("[0-9a-fA-F]+( / [0-9a-fA-F]+)?")) }
            .flatMap { (name, frame) -> splitRow(name, frame) }
    }

    /** "HEAD up / down" + "A / B" -> ("HEAD up", A), ("HEAD down", B). */
    private fun splitRow(name: String, frame: String): List<Pair<String, String>> {
        val frames = frame.split(" / ")
        if (frames.size == 1) return listOf(name to frame)
        val (first, second) = name.split(" / ")
        val prefix = first.substringBeforeLast(' ')
        return listOf(first to frames[0], "$prefix $second" to frames[1])
    }
}
