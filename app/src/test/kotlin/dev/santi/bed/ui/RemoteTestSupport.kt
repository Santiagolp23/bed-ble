package dev.santi.bed.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.rules.ActivityScenarioRule
import java.io.File

typealias ActivityRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/** Half a pixel of rounding slack for layout comparisons. */
const val EPS = 0.5f

fun hasTagPrefix(prefix: String) = SemanticsMatcher("testTag starts with $prefix") {
    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
}

/** Every node (unmerged tree) whose test tag starts with [prefix], by tag. */
fun ActivityRule.tagged(prefix: String): Map<String, SemanticsNode> =
    onAllNodes(hasTagPrefix(prefix), useUnmergedTree = true).fetchSemanticsNodes()
        .associateBy { it.config[SemanticsProperties.TestTag] }

fun ActivityRule.bounds(tag: String): Rect {
    val node = tagged(tag)[tag] ?: error("no node tagged $tag")
    return node.boundsInRoot
}

fun ActivityRule.rootBounds(): Rect = onRoot().fetchSemanticsNode().boundsInRoot

/** All text in a node and its children (unmerged), joined. */
fun allText(node: SemanticsNode): String {
    val own = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: ""
    return (listOf(own) + node.children.map(::allText)).filter { it.isNotBlank() }.joinToString(" ")
}

fun ActivityRule.shot(name: String) {
    val dir = File("../proof/screenshots").apply { mkdirs() }
    File(dir, "$name.png").outputStream().use {
        waitForIdle()
        activity.window.decorView.drawToBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
    }
}
