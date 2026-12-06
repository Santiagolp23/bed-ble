package dev.santi.bed.testkit

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Text checks shared by the Robolectric tests and the on-phone ScreenTest (AC-35, AC-45).
 *
 * Why not `TextLayoutResult.hasVisualOverflow` from the GetTextLayoutResult action: that action re-creates the layout
 * at the parent's maximum width, so the paragraph is wider than the label's own box and `hasVisualOverflow` was true
 * for every short label (hub v0.1.55: all 44 labels "cut" at every font size); under Robolectric its line metrics
 * also ignore the screen density. So each label is measured again here with [TextMeasurer], at the node's density,
 * with the same text, style, wrapping and max lines and its parent's maximum width, and compared with the box the
 * user can actually see (the node's bounds clipped by its ancestors, e.g. the rounded key).
 */
private const val SLACK_PX = 1f

private fun measured(provider: SemanticsNodeInteractionsProvider): List<Pair<SemanticsNode, TextLayoutResult>> {
    val resolver = createFontFamilyResolver(InstrumentationRegistry.getInstrumentation().targetContext)
    return provider.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val input = layouts.firstOrNull()?.layoutInput ?: return@mapNotNull null
            if (input.text.text.isBlank()) return@mapNotNull null
            val info = node.layoutInfo
            val maxWidth = if (input.constraints.hasBoundedWidth) input.constraints.maxWidth else Constraints.Infinity
            node to TextMeasurer(resolver, info.density, info.layoutDirection).measure(
                input.text, input.style, input.overflow, input.softWrap, input.maxLines,
                constraints = Constraints(maxWidth = maxWidth),
            )
        }
}

/** Labels that break a line inside a word, as "Temporizado|r". */
fun splitWords(provider: SemanticsNodeInteractionsProvider): List<String> = measured(provider).flatMap { (_, layout) ->
    val text = layout.layoutInput.text.text
    (0 until layout.lineCount - 1).mapNotNull { line ->
        val end = layout.getLineEnd(line)
        if (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()) {
            "${text.substring(0, end)}|${text.substring(end)}"
        } else null
    }
}

/** Text of every label the user can't read in full: a line wider, or the text taller, than its visible box, or lines dropped. */
fun cutTexts(provider: SemanticsNodeInteractionsProvider): List<String> = measured(provider).mapNotNull { (node, layout) ->
    val visible = node.boundsInRoot // clipped by every clipping ancestor
    val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
    val tall = layout.multiParagraph.height
    val cut = layout.multiParagraph.didExceedMaxLines ||
        widest > visible.width + SLACK_PX ||
        tall > visible.height + SLACK_PX
    if (cut) layout.layoutInput.text.text else null
}

/** Labels laid out on more than one line (spec 014, AC-64), measured like [cutTexts]. */
fun wrappedTexts(provider: SemanticsNodeInteractionsProvider): List<String> = measured(provider).mapNotNull { (_, layout) ->
    if (layout.lineCount > 1) "${layout.layoutInput.text.text} (${layout.lineCount} lines)" else null
}
