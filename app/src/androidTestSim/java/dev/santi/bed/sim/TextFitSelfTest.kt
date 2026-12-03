package dev.santi.bed.sim

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import dev.santi.bed.testkit.cutTexts
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * AC-45 on the phone: ScreenTest's "cut" check flags a label cut on purpose and passes whole labels, with this
 * phone's real text measurement (hub v0.1.55: the old check flagged all 44 labels, so it could not catch a real cut).
 */
class TextFitSelfTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun `AC-45 the cut check flags a cut label and passes a whole one`() {
        rule.setContent {
            Column {
                Text("Plana")
                Box(Modifier.width(70.dp)) { Text("Gravedad cero") } // wraps at the space: fine
                Box(Modifier.width(30.dp).clipToBounds()) { Text("Antirronquido", softWrap = false, maxLines = 1) }
            }
        }
        rule.waitForIdle()
        val cut = cutTexts(rule)
        assertEquals(1, cut.size, "expected only the cut label, got $cut")
        assertTrue(cut.single().startsWith("Antirronquido"), "wrong label flagged: $cut")
    }
}
