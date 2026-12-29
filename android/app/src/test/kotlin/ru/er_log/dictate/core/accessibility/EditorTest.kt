package ru.er_log.dictate.core.accessibility

import android.text.InputType
import org.junit.Assert.*
import org.junit.Test

class EditorTest {
    private val session = InputSession("chat", 0)
    private val field = InputTarget(1, 42, session)

    @Test fun virtualChildCanDisappearButASecondChatCannotInheritTheTarget() {
        assertTrue(field.sameEditor(InputTarget(1, null, session)))
        assertFalse(field.sameEditor(InputTarget(1, 43, session)))
        assertFalse(field.sameEditor(InputTarget(2, 42, session)))
        assertFalse(field.sameEditor(InputTarget(1, 42, InputSession("chat", 0))))
        assertFalse(InputTarget(1, 42, null).sameEditor(InputTarget(1, null, null)))
    }

    @Test fun keyboardAndEditorHaveSeparateLifetimes() {
        val retained = Editor(field, false)
        assertEquals(OverlayState.CLOSING, overlayState(retained, true))
        assertEquals(OverlayState.READY, overlayState(retained, false))
        assertEquals(OverlayState.READY, overlayState(Editor(field, true), true))
        assertEquals(OverlayState.REBUILDING, overlayState(Editor(null, true), true))
        assertEquals(OverlayState.REBUILDING, overlayState(Editor(null, false), false))
        assertEquals(OverlayState.CLOSING, overlayState(Editor(null, false), true))
        assertEquals(OverlayState.BLOCKED, overlayState(null, false))
    }

    @Test fun passwordVariationsAreBlockedEvenWithAdditionalImeFlags() {
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            assertTrue(passwordType(InputType.TYPE_CLASS_TEXT or variation or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        }
        assertTrue(passwordType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(passwordType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE))
        assertFalse(passwordType(InputType.TYPE_CLASS_NUMBER))
    }
}
