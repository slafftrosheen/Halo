package com.halo.app.data

import org.junit.Assert.*
import org.junit.Test

class SavedChatTitleTest {
    @Test fun trimsWhitespaceAndKeepsTheUsersTitle() {
        assertEquals("Plāni · Планы", savedChatTitle("  Plāni · Планы  "))
        val longest = "a".repeat(MAX_SAVED_CHAT_TITLE)
        assertEquals(longest, savedChatTitle(longest))
    }

    @Test fun blankOversizeAndControlCharactersAreRejected() {
        for (invalid in listOf("", "   ", "a".repeat(MAX_SAVED_CHAT_TITLE + 1), "line\nbreak", "Title\r", "a\u007Fb")) {
            assertNull(savedChatTitle(invalid))
        }
    }
}
