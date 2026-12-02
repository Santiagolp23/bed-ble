package bed.core

import org.junit.Test
import kotlin.test.assertTrue

/**
 * B-2 (review of spec 002, round 1): PARAR must send all-massage-off even when the app thinks massage is off.
 * AC-25 (spec 004) supersedes B-2's "a verified report of off can skip it": it is always sent.
 */
class PararPolicyTest {
    @Test
    fun `B-2 PARAR sends massage off even after the app recorded massage as off`() {
        val model = MassageModel().apply { onMassageOff() } // a first PARAR already happened
        // ...then massage was started with the physical remote, which the app cannot see
        assertTrue(PararPolicy.sendMassageOff(model, bedStatus = null, decoderVerified = false))
    }

    @Test
    fun `B-2 PARAR sends massage off whatever the app model says while the decoder is unverified`() {
        for (on in listOf(null, true, false)) {
            val model = MassageModel().apply {
                onMassageOff()
                if (on == null) reset() else if (on) onSent(BedCommand.MASSAGE_TOGGLE)
            }
            val status = MassageStatus(false, 0, 0, 0)
            assertTrue(PararPolicy.sendMassageOff(model, status, decoderVerified = false), "model on=$on")
        }
    }

    @Test
    fun `AC-25 PARAR sends massage off even when a verified bed report says off`() {
        val model = MassageModel()
        assertTrue(PararPolicy.sendMassageOff(model, MassageStatus(false, 0, 0, 0), decoderVerified = true))
        assertTrue(PararPolicy.sendMassageOff(model, MassageStatus(false, 0, 0, 0, 0, 1), decoderVerified = true))
        assertTrue(PararPolicy.sendMassageOff(model, MassageStatus(true, 10, 1, 1), decoderVerified = true))
        assertTrue(PararPolicy.sendMassageOff(model, MassageStatus.UNKNOWN, decoderVerified = true))
    }

    @Test
    fun `AC-25 PARAR sends massage off for every combination of model, report and verified flag`() {
        val reports = listOf(
            null,
            MassageStatus.UNKNOWN,
            MassageStatus(false, 0, 0, 0, 0, 1),
            MassageStatus(true, 10, 0, 1, 599, 1),
            MassageStatus(true, 30, 3, 3, 1799, 3),
        )
        for (modelOn in listOf(null, true, false)) for (report in reports) for (verified in listOf(true, false)) {
            val model = MassageModel().apply {
                onMassageOff()
                if (modelOn == null) reset() else if (modelOn) onSent(BedCommand.MASSAGE_TOGGLE)
            }
            assertTrue(
                PararPolicy.sendMassageOff(model, report, verified),
                "model on=$modelOn report=$report verified=$verified",
            )
        }
    }
}
