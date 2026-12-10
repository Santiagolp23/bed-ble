package bed.core

import bed.core.BedCommand.MASSAGE_FOOT_UP
import bed.core.BedCommand.MASSAGE_HEAD_UP
import bed.core.BedCommand.MASSAGE_TOGGLE
import bed.core.BedCommand.STOP
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** H-8, AC-95 (spec 019): massage after PARAR, and what the screen predicts. */
class PararMassageTest {
    // --- a massage key waiting in the queue ------------------------------------------------------------------------

    private fun massageOnAtTheEnd(key: BedCommand, wasOn: Boolean, busy: Boolean): Boolean {
        val rig = RemoteRig()
        val bed = rig.withBed()
        if (wasOn) bed.receive(MASSAGE_TOGGLE.frame)
        if (busy) rig.busyWithLight() // the BLE thread retries a write from 5 to about 65 ms
        rig.at(20) { down(0, key) }
        rig.at(25) { up(0) }
        rig.at(30) { down(0, STOP) }
        rig.at(40) { up(0) }
        rig.run(5_000)
        return bed.massageOn
    }

    private val turnOn = listOf(MASSAGE_TOGGLE, MASSAGE_HEAD_UP, MASSAGE_FOOT_UP)

    @Test
    fun `H-8 AC-95 a massage key queued before PARAR does not turn massage on after it`() {
        for (key in turnOn) for (wasOn in listOf(false, true)) {
            assertFalse(massageOnAtTheEnd(key, wasOn, busy = false), "control: BLE thread free, $key wasOn=$wasOn")
        }
        val on = turnOn.flatMap { key -> listOf(false, true).filter { massageOnAtTheEnd(key, it, busy = true) }.map { "$key wasOn=$it" } }
        assertEquals(emptyList(), on, "massage is ON 5 s after PARAR")
    }

    // --- a massage key being retried -------------------------------------------------------------------------------

    /** Writes refused until 70 ms; [key] touched at 0 and PARAR at 20. */
    private fun retried(key: BedCommand) = RemoteRig().apply {
        refuseUntil = 70
        at(0) { down(0, key) }
        at(10) { up(0) }
        parar(20)
    }

    @Test
    fun `H-8 AC-95 a massage key being retried when PARAR is touched is never written, PARAR is`() {
        val wrong = MASSAGE_KEYS.associateWith { retried(it).run(5_000).sent.map { s -> s.second } }.filterValues { hexes ->
            hexes.any { it != STOP_HEX && it != OFF_HEX } || hexes.count { it == OFF_HEX } != 1 ||
                hexes.first() != STOP_HEX || hexes.last() != STOP_HEX
        }
        assertEquals(emptyMap(), wrong)
    }

    @Test
    fun `H-8 AC-95 a massage key dropped by PARAR is not predicted`() {
        assertEquals(emptyList(), retried(MASSAGE_TOGGLE).run(5_000).pressed, "retried")
        val queued = RemoteRig()
        queued.busyWithLight()
        queued.at(20) { down(0, MASSAGE_TOGGLE) }
        queued.parar(30)
        assertEquals(emptyList(), queued.run(5_000).pressed.filter { it.second == MASSAGE_TOGGLE }, "queued")
    }

    @Test
    fun `H-8 AC-95 the same massage key before and after PARAR, only the second one goes out`() {
        val rig = retried(MASSAGE_TOGGLE)
        rig.at(30) { down(0, MASSAGE_TOGGLE) } // PARAR's finger is still down
        rig.run(5_000)
        val hexes = rig.sent.map { it.second }
        assertEquals(1, hexes.count { it == MASSAGE_TOGGLE.lower() }, "$hexes")
        assertTrue(hexes.indexOf(OFF_HEX) in 0 until hexes.indexOf(MASSAGE_TOGGLE.lower()), "after massage-off: $hexes")
        assertEquals(1, rig.pressed.size)
    }

    // --- what still works ------------------------------------------------------------------------------------------

    @Test
    fun `AC-95 a massage key touched after PARAR works`() {
        for (key in MASSAGE_KEYS) for (busy in listOf(false, true)) {
            val rig = RemoteRig()
            if (busy) rig.busyWithLight() // PARAR and the key both wait until 65 ms
            rig.at(20) { down(0, STOP) }
            rig.at(25) { up(0) }
            rig.at(30) { down(0, key) }
            rig.at(40) { up(0) }
            rig.run(5_000)
            assertEquals(1, rig.sent.count { it.second == key.lower() }, "$key busy=$busy: ${rig.sent}")
            assertEquals(1, rig.pressed.count { it.second == key }, "$key busy=$busy: predicted")
        }
    }

    @Test
    fun `AC-95 the other stops keep a massage key that is waiting or being retried`() {
        for (why in listOf("focus", "pause", "gesture", "screen-off")) {
            val retry = RemoteRig()
            retry.refuseUntil = 70 // only the 6th try, at 75 ms, gets through
            retry.at(0) { down(0, MASSAGE_TOGGLE) }
            retry.at(20) { remote.stop(why) }
            assertEquals(75L to MASSAGE_TOGGLE.lower(), retry.run(2_000).sent.first(), "$why, retried")

            val queued = RemoteRig()
            queued.busyWithLight()
            queued.at(20) { down(0, MASSAGE_TOGGLE) }
            queued.at(30) { remote.stop(why) }
            assertTrue(queued.run(2_000).sent.any { it.second == MASSAGE_TOGGLE.lower() }, "$why, queued")
        }
    }

    // --- "off" only if massage-off was accepted --------------------------------------------------------------------

    /** How many times the prediction was told, PARAR's frames being refused at the sink. */
    private fun told(until: Long = 1_000, refuse: (String) -> Boolean): Int {
        val looper = FakeLooper()
        var told = 0
        val sent = mutableListOf<String>()
        val remote = BedRemote(
            queue = looper,
            scheduler = looper,
            sink = { f -> if (refuse(f.toHex())) throw IOException("refused") else sent += f.toHex() },
            ready = { true },
            onAllOff = { told++ },
        )
        remote.onConnected(true)
        remote.stopAll()
        looper.runTo(until)
        assertEquals(false, OFF_HEX in sent)
        return told
    }

    @Test
    fun `H-8 AC-95 PARAR whose STOP is refused does not tell the prediction`() {
        assertEquals(0, told { true })
        assertEquals(0, told(until = 30_000) { true }, "also once expired")
    }

    @Test
    fun `H-8 AC-95 PARAR whose massage-off frame is refused does not tell the prediction`() {
        assertEquals(0, told { it == OFF_HEX })
        assertEquals(0, told(until = 30_000) { it == OFF_HEX }, "also once expired")
    }

    @Test
    fun `H-8 AC-95 massage-off accepted late tells the prediction then, once`() {
        val late = mapOf<String, RemoteRig.() -> Unit>(
            "free" to { },
            "busy" to { at(1_000) { refuseUntil = 2_000 } },
            "only massage-off refused" to { refuseIf = { it == OFF_HEX && looper.now() < 2_000 } },
            "no connection" to { at(500) { drop() }; at(2_000) { reconnect() } },
        )
        for ((name, fault) in late) {
            val rig = RemoteRig()
            rig.fault()
            rig.parar(1_000)
            rig.run(30_000)
            val off = rig.sent.filter { it.second == OFF_HEX }.map { it.first }
            assertEquals(1, off.size, "$name: massage-off written")
            assertEquals(off, rig.allOff, "$name: told when it was accepted")
        }
    }

    @Test
    fun `H-8 AC-95 a key that Bluetooth refused is not predicted, one accepted is`() {
        for (key in MASSAGE_KEYS) {
            val refused = RemoteRig()
            refused.refuseUntil = 500
            refused.at(0) { down(0, key) }
            refused.at(100) { up(0) }
            assertEquals(emptyList(), refused.run(5_000).pressed, "$key refused")

            val late = RemoteRig()
            late.refuseUntil = 40
            late.at(0) { down(0, key) }
            assertEquals(listOf(45L to key), late.run(5_000).pressed, "$key accepted at the 4th try")
        }
    }

    @Test
    fun `H-8 AC-95 a key whose previous action's STOP was refused is not predicted`() {
        val rig = RemoteRig()
        rig.at(0) { down(0, MASSAGE_TOGGLE) }
        rig.at(20) { up(0) }
        rig.at(30) { refuseUntil = 500; down(0, MASSAGE_HEAD_UP) } // the first key still owes its STOP
        rig.run(5_000)
        assertEquals(listOf(0L to MASSAGE_TOGGLE), rig.pressed)
    }
}
