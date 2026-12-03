package dev.santi.bed.testkit

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.text.TextLayoutResult

/**
 * Text checks shared by the Robolectric tests and the on-phone ScreenTest (AC-35, AC-45).
 *
 * Why not `TextLayoutResult.hasVisualOverflow`: Compose's GetTextLayoutResult action re-lays the text at the
 * parent's maximum width, so the paragraph is wider than the label's own box and `hasVisualOverflow` is true for
 * every short label (hub v0.1.55: all 44 labels "cut" at every font size). Line breaks are the same in both layouts,
 * so the split-word check stays valid; "cut" compares each line's own width and the text height with the box the
 * user can actually see (the node's bounds clipped by its ancestors, e.g. the rounded key).
 */
private const val SLACK_PX = 1f

private fun texts(provider: SemanticsNodeInteractionsProvider): List<Pair<SemanticsNode, TextLayoutResult>> =
    provider.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            layouts.firstOrNull()?.takeIf { it.layoutInput.text.text.isNotBlank() }?.let { node to it }
        }

/** Labels that break a line inside a word, as "Temporizado|r". */
fun splitWords(provider: SemanticsNodeInteractionsProvider): List<String> = texts(provider).flatMap { (_, layout) ->
    val text = layout.layoutInput.text.text
    (0 until layout.lineCount - 1).mapNotNull { line ->
        val end = layout.getLineEnd(line)
        if (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()) {
            "${text.substring(0, end)}|${text.substring(end)}"
        } else null
    }
}

/** Labels the user can't read in full: a line wider, or the text taller, than the visible box, or lines dropped. */
fun cutTexts(provider: SemanticsNodeInteractionsProvider): List<String> = texts(provider).mapNotNull { (node, layout) ->
    val text = layout.layoutInput.text.text
    val visible = node.boundsInRoot // clipped by every clipping ancestor
    val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
    val tall = layout.getLineBottom(layout.lineCount - 1) - layout.getLineTop(0)
    when {
        layout.multiParagraph.didExceedMaxLines -> "$text (lines dropped)"
        widest > visible.width + SLACK_PX -> "$text (${widest.toInt()} px wide, ${visible.width.toInt()} px visible)"
        tall > visible.height + SLACK_PX -> "$text (${tall.toInt()} px tall, ${visible.height.toInt()} px visible)"
        else -> null
    }
}
