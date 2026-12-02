package bed.core

import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse

/** B-2 (review of spec 002, round 1): PARAR must send all-massage-off even when the app thinks massage is off. */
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
    fun `B-2 only a verified bed report of off can skip it`() {
        val model = MassageModel()
        assertFalse(PararPolicy.sendMassageOff(model, MassageStatus(false, 0, 0, 0), decoderVerified = true))
        assertTrue(PararPolicy.sendMassageOff(model, MassageStatus(true, 10, 1, 1), decoderVerified = true))
        assertTrue(PararPolicy.sendMassageOff(model, MassageStatus.UNKNOWN, decoderVerified = true))
    }
}
