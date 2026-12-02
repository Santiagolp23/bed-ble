package bed.core

/**
 * Whether PARAR also sends ALL_MASSAGE_OFF. That frame can only turn massage off, so it is sent
 * every time, unless a verified decoder says the bed itself reports massage off. The app's own
 * record ([model]) never skips it: the remote or the box timer can change massage without us.
 */
object PararPolicy {
    @Suppress("UNUSED_PARAMETER") // kept so callers pass what they know; the model must not decide
    fun sendMassageOff(model: MassageModel, bedStatus: MassageStatus?, decoderVerified: Boolean): Boolean =
        !(decoderVerified && bedStatus?.on == false)
}
