package bed.core

/** Choosing a bed without asking: only when exactly one "Smartbed…" is around. */
object BedChooser {
    fun autoPick(found: List<String>): String? = found.singleOrNull()
}
