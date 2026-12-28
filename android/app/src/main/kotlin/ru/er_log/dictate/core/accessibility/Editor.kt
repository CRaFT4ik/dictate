package ru.er_log.dictate.core.accessibility

import android.text.InputType

// An input restart (e.g. after deleting the last character) belongs to the
// same editor. A fresh input session, even in the same window, never does.
internal class InputSession(val owner: String, val fieldId: Int)

internal fun passwordType(type: Int): Boolean = when (type and InputType.TYPE_MASK_CLASS) {
    InputType.TYPE_CLASS_TEXT -> when (type and InputType.TYPE_MASK_VARIATION) {
        InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> true
        else -> false
    }
    InputType.TYPE_CLASS_NUMBER -> (type and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    else -> false
}

// Never retain nodes, editor text, selections or EditorInfo.
internal class InputTarget(val window: Int, val node: Int?, val session: InputSession?) {
    fun sameEditor(other: InputTarget): Boolean {
        if (window != other.window || session !== other.session) return false
        if (node != null && other.node != null) return node == other.node
        return session != null
    }
}

internal data class Editor(val target: InputTarget?, val keyboardVisible: Boolean)

// A missing node with an open keyboard is inconclusive while an editor is
// rebuilding. It must not turn into a valid recording or insertion target.
internal enum class OverlayState(val visible: Boolean, val settleMs: Long) {
    BLOCKED(false, 0), REBUILDING(false, 280), CLOSING(false, 80), READY(true, 240)
}

internal fun overlayState(editor: Editor?, keyboardOnly: Boolean): OverlayState = when {
    editor == null -> OverlayState.BLOCKED
    editor.target == null -> OverlayState.REBUILDING
    keyboardOnly && !editor.keyboardVisible -> OverlayState.CLOSING
    else -> OverlayState.READY
}
