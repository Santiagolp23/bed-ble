package bed.core

import bed.core.MassageState.Source
import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * INV-3: for any sequence of keys and replies, MassageState shows either the last accepted reply or a
 * prediction made from it, and a prediction never outlives 1500 ms once a reply arrives.
 * Model-based: the test tracks the last accepted reply, the prediction chain built on it, and whether a
 * query was sent after the latest key (B-3: replies are not paired with queries by count, because the bed
 * sometimes answers twice and replies can be lost), with fixed seeds.
 */
class MassageStatePropertyTest {
    private val runs = 300
    private val massageKeys = BedCommand.entries.filter { it.name.startsWith("MASSAGE_") }

    private class Run(seed: Int) {
        val rnd = Random(seed)
        var now = 0L
        var op = 0L
        val changes = mutableListOf<Pair<MassageStatus, Source>>()
        val sut = MassageState(clock = { now }) { s, src -> changes += s to src }
        val log = mutableListOf<String>()

        var base: MassageStatus? = null // last accepted reply
        var chain: MassageStatus? = null // prediction built on base, while one is pending
        var keyOp = -1L // op index of the latest key / all-off
        var keyAt = 0L
        var lastQueryOp = -1L // op index of the latest query sent
    }

    private fun randomStatus(rnd: Random): MassageStatus {
        if (rnd.nextInt(5) == 0) return MassageStatus(false, 0, 0, 0, 0, rnd.nextInt(1, 4))
        val sec = rnd.nextInt(1, 1800)
        val timer = when {
            sec <= 600 -> 10
            sec <= 1200 -> 20
            else -> 30
        }
        return MassageStatus(true, timer, rnd.nextInt(0, 4), rnd.nextInt(0, 4), sec, rnd.nextInt(1, 4))
    }

    private fun predict(run: Run, update: (MassageStatus) -> MassageStatus) {
        val from = run.sut.status
        run.chain = update(from)
        run.keyOp = run.op
        run.keyAt = run.now
    }

    private fun reply(run: Run, s: MassageStatus) {
        val queriedAfterKey = run.lastQueryOp > run.keyOp
        val pending = run.chain != null // a key since the last accepted reply
        val before = run.sut.status to run.sut.source
        run.sut.onReply(s)
        val age = run.now - run.keyAt
        val mustAccept = !pending || age > 1500 || queriedAfterKey
        val mustIgnore = pending && age <= 1500 && !queriedAfterKey
        val accepted = run.sut.source == Source.BED && run.sut.status == s
        if (mustAccept) assertTrue(accepted, "reply $s must be shown (prediction pending=$pending age=$age)")
        if (mustIgnore) assertEquals(before, run.sut.status to run.sut.source, "reply to a pre-key query must be ignored")
        if (accepted) {
            run.base = s
            run.chain = null
        } else {
            assertEquals(before, run.sut.status to run.sut.source, "a reply that is not shown changes nothing")
        }
    }

    private fun step(run: Run) {
        val sut = run.sut
        when (run.rnd.nextInt(20)) {
            in 0..4 -> run.log.add("query").also { run.lastQueryOp = run.op; sut.onQuerySent() }
            in 5..9 -> randomStatus(run.rnd).let { run.log += "reply($it)"; reply(run, it) }
            in 10..12 -> massageKeys[run.rnd.nextInt(massageKeys.size)].let { k ->
                run.log += "key($k)"
                predict(run) { MassagePredict.after(it, k) }
                sut.onKey(k)
            }
            13 -> run.log.add("allOff").also { predict(run) { MassagePredict.allOff(it) }; sut.onAllOff() }
            in 14..17 -> run.rnd.nextLong(1, 2500).let { run.log += "wait($it)"; run.now += it }
            else -> run.log.add("tick").also { sut.tick() }
        }
        run.op++
    }

    private fun checkShown(run: Run) {
        val sut = run.sut
        when (sut.source) {
            Source.NONE -> {
                assertEquals(null, run.base, "NONE after a reply was shown")
                assertEquals(MassageStatus.UNKNOWN, sut.status, "NONE shows UNKNOWN")
            }
            Source.BED -> assertEquals(run.base, sut.status, "BED shows the last accepted reply")
            Source.STALE -> assertTrue(
                sut.status == run.base || (run.chain != null && sut.status == run.chain),
                "STALE shows the last accepted reply or the prediction built on it: ${sut.status}",
            )
            Source.PREDICTED -> assertEquals(run.chain, sut.status, "PREDICTED shows the prediction built on the last reply")
        }
    }

    // AC-32 (spec 006): the pending marker ("…") is shown too, so a pending change is a change of what is shown.
    private fun checkChanges(run: Run, before: Pair<MassageStatus, Source>, callsBefore: Int, pendingBefore: BedCommand?) {
        val after = run.sut.status to run.sut.source
        val fired = run.changes.drop(callsBefore)
        if (after == before && run.sut.pending == pendingBefore) {
            assertEquals(emptyList(), fired, "onChange fired with nothing new shown")
        } else {
            assertEquals(listOf(after), fired, "onChange must fire once with what is now shown")
        }
    }

    @Test
    fun `INV-3 MassageState shows the last accepted reply or a prediction made from it`() {
        for (seed in 0 until runs) {
            val run = Run(seed)
            try {
                repeat(1 + run.rnd.nextInt(120)) {
                    val before = run.sut.status to run.sut.source
                    val calls = run.changes.size
                    val pendingBefore = run.sut.pending
                    step(run)
                    checkShown(run)
                    checkChanges(run, before, calls, pendingBefore)
                }
            } catch (e: Throwable) {
                fail("seed $seed: ${e.message}\nops: ${run.log.joinToString("; ")}", e)
            }
        }
    }

    @Test
    fun `INV-3 the generator exercises ignored and late replies`() {
        var predictedReplies = 0
        for (seed in 0 until runs) {
            val run = Run(seed)
            var lastKeyIdx = -100
            repeat(1 + run.rnd.nextInt(120)) { i ->
                val op = run.rnd.nextInt(20)
                if (op in 10..13) lastKeyIdx = i
                if (op in 5..9 && i - lastKeyIdx <= 3) predictedReplies++
                if (op in 5..9) randomStatus(run.rnd)
                if (op in 10..12) run.rnd.nextInt(massageKeys.size)
                if (op in 14..17) run.rnd.nextLong(1, 2500)
            }
        }
        assertTrue(predictedReplies > 500, "replies soon after a key: $predictedReplies")
    }
}
