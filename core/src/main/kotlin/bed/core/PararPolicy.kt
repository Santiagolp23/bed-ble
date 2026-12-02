package bed.core

/**
 * Whether PARAR also sends ALL_MASSAGE_OFF: always. The frame is confirmed on the bed to only turn
 * massage off (spec 002 A-8), and a status report can be up to 2 s old, so no report may skip it
 * (spec 004 AC-25).
 */
object PararPolicy {
    @Suppress("UNUSED_PARAMETER") // callers pass what they know; nothing they know may skip the frame
    fun sendMassageOff(model: MassageModel, bedStatus: MassageStatus?, decoderVerified: Boolean): Boolean = true
}
