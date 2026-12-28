package ru.er_log.dictate.core.accessibility

import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.er_log.dictate.core.diagnostics.Journal

internal class PasteControllerImpl : PasteController {
    override suspend fun paste(text: String, target: InputTarget): PasteResult {
        val service = PasteAccessibilityService.holder.get() ?: return PasteResult.NotAvailable
        fun focused() = service.focusedInput()?.takeIf {
            service.sameSession(target) && it.windowId == target.window && it.hashCode() == target.node
        }
        return try {
            val node = focused()
            if (node == null) {
                // A virtual editor may not expose text to Accessibility. Commit
                // only to the same live input session, without a second write.
                if (Build.VERSION.SDK_INT < 33 || !service.stillFocused(target)) return PasteResult.NoFocus
                return withContext(Dispatchers.Main.immediate) {
                    if (commit(service, target, target.session?.owner, text)) PasteResult.Success
                    else PasteResult.NoFocus
                }
            }
            val old = node.text?.toString().orEmpty()
            val edit = insertAtSelection(old, node.textSelectionStart, node.textSelectionEnd, text,
                node.isShowingHintText)
            // Let the editor handle its own composing region, formatting and selection.
            // AccessibilityInputConnection is main-thread only and commitText returns void.
            if (Build.VERSION.SDK_INT >= 33 && withContext(Dispatchers.Main.immediate) {
                    commit(service, target, node.packageName?.toString(), text)
                }) {
                repeat(6) {
                    delay(60)
                    val after = focused() ?: return PasteResult.NoFocus
                    if (after.text?.toString().orEmpty() != old || edit?.first == old) {
                        Journal.event("Editor committed dictation")
                        return PasteResult.Success
                    }
                }
            }
            // Never replace an unknown selection, a stale snapshot or a changed field.
            val current = focused() ?: return PasteResult.NoFocus
            if (edit == null || current.text?.toString().orEmpty() != old ||
                current.textSelectionStart != node.textSelectionStart ||
                current.textSelectionEnd != node.textSelectionEnd) return PasteResult.NoFocus
            if (!current.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, edit.first)
                })) return PasteResult.NoFocus
            repeat(5) {
                delay(50)
                val updated = focused() ?: return PasteResult.NoFocus
                if (updated.text?.toString() == edit.first) {
                    updated.performAction(Node.ACTION_SET_SELECTION, Bundle().apply {
                        putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT, edit.second)
                        putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT, edit.second)
                    })
                    Journal.event("Editor accepted text action")
                    return PasteResult.Success
                }
            }
            PasteResult.NoFocus
        } catch (_: IllegalStateException) {
            PasteResult.NoFocus
        } catch (_: SecurityException) {
            PasteResult.NotAvailable
        }
    }

    @RequiresApi(33)
    private fun commit(service: PasteAccessibilityService, target: InputTarget, owner: String?, text: String): Boolean {
        if (owner == null || !service.sameSession(target)) return false
        val input = service.inputMethod ?: return false
        if (!input.currentInputStarted || input.currentInputEditorInfo?.packageName != owner) {
            return false
        }
        val connection = input.currentInputConnection ?: return false
        connection.commitText(text, 1, null)
        return true
    }
}

internal fun insertAtSelection(old: String, start: Int, end: Int, phrase: String, hint: Boolean): Pair<String, Int>? {
    if (hint || old.isEmpty()) return phrase to phrase.length
    if (start !in 0..old.length || end !in 0..old.length) return null
    val left = minOf(start, end)
    return old.replaceRange(left, maxOf(start, end), phrase) to (left + phrase.length)
}
