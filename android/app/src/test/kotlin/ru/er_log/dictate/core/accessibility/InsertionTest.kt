package ru.er_log.dictate.core.accessibility

import org.junit.Assert.*
import org.junit.Test

class InsertionTest {
    @Test fun preservesTextAroundCursorAndReversedSelection() {
        assertEquals("до тест после" to 8, insertAtSelection("до после", 3, 3, "тест ", false))
        assertEquals("A🌊 test B" to 8, insertAtSelection("A🌊 old B", 7, 4, "test", false))
    }

    @Test fun unknownSelectionNeverOverwritesContent() {
        assertNull(insertAtSelection("important", -1, -1, "test", false))
        assertNull(insertAtSelection("abc", 1, 4, "test", false))
        assertEquals("test" to 4, insertAtSelection("hint", -1, -1, "test", true))
    }
}
