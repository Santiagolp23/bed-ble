package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** AC-17: with no saved bed, the only "Smartbed…" found is chosen automatically. */
class BedChooserTest {
    @Test
    fun `AC-17 the only Smartbed found is chosen automatically`() {
        assertEquals("00:11:22:33:44:55", BedChooser.autoPick(listOf("00:11:22:33:44:55")))
    }

    @Test
    fun `AC-17 none or several found means the user picks`() {
        assertNull(BedChooser.autoPick(emptyList()))
        assertNull(BedChooser.autoPick(listOf("00:11:22:33:44:55", "AA:BB:CC:DD:EE:FF")))
    }
}
