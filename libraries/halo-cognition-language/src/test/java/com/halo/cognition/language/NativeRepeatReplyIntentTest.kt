package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class NativeRepeatReplyIntentTest {
    @Test fun recognizesExactRepeatRequestsInTheFourAppLanguages() {
        listOf("Please repeat your last answer.", "Скажи ещё раз!", "Atkārto pēdējo atbildi.", "Powtórz odpowiedź.")
            .forEach { assertEquals(it, NativeRepeatReplyIntent, NativeCommandParser.parse(it)) }
    }

    @Test fun quotationsAndCommandsWithDifferentTargetsDoNotTriggerPlayback() {
        listOf("Explain how to repeat your last answer", "Repeat the chorus", "Repeat my last message",
            "Translate the phrase repeat that", "repeat your last answer on the phone")
            .forEach { assertNotEquals(it, NativeRepeatReplyIntent, NativeCommandParser.parse(it)) }
    }
}
