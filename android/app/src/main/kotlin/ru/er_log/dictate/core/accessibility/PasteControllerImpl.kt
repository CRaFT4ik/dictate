package ru.er_log.dictate.core.accessibility

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo as Node

/** Replace only the selected range. Leave the clipboard alone on a successful insertion. */
internal class PasteControllerImpl : PasteController {
    override suspend fun paste(text: String, target: InputTarget): PasteResult {
        val service = PasteAccessibilityService.holder.get() ?: return PasteResult.NotAvailable
        return try {
            val node = service.focusedInput() ?: return PasteResult.NoFocus
            if (PasteAccessibilityService.target.value !== target || !target.matches(node)) return PasteResult.NoFocus
            val old = node.text?.toString().orEmpty()
            val edit = insertAtSelection(old, node.textSelectionStart, node.textSelectionEnd, text,
                node.isShowingHintText) ?: return PasteResult.NoFocus
            val changed = node.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, edit.first)
            })
            if (!changed) return PasteResult.NoFocus
            node.performAction(Node.ACTION_SET_SELECTION, Bundle().apply {
                putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT, edit.second)
                putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT, edit.second)
            })
            PasteResult.Success
        } catch (_: IllegalStateException) {
            PasteResult.NoFocus
        } catch (_: SecurityException) {
            PasteResult.NotAvailable
        }
    }
}

internal fun insertAtSelection(old: String, start: Int, end: Int, phrase: String, hint: Boolean): Pair<String, Int>? {
    if (hint || old.isEmpty()) return phrase to phrase.length
    if (start !in 0..old.length || end !in 0..old.length) return null
    val left = minOf(start, end)
    return old.replaceRange(left, maxOf(start, end), phrase) to (left + phrase.length)
}
