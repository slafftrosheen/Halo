package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class ReminderCommandTest {
    @Test fun timingPausesDoNotChangeTheReminderText() {
        val commands = mapOf(
            "remind me to call Mother ,tomorrow at 10 am..." to "call Mother",
            "Set a reminder for tomorrow at 10 a.m. to call Mother!" to "call Mother",
            "Remind me to pick up tea, milk and eggs;tomorrow at 10am" to "pick up tea, milk and eggs",
            "Remind me to meet at the shop tomorrow at ten am" to "meet at the shop",
            "Reminder tomorrow at 10:00: call Mother" to "call Mother",
            "Remind me to call Mother at ten am, tomorrow." to "call Mother",
        )
        for ((text, expected) in commands) {
            val reminder = requireNotNull(ReminderCommand.parse(text))
            assertEquals(text, expected, reminder.message)
            assertEquals(text, "tomorrow at 10:00",
                ReminderTemporalValidation.canonical(requireNotNull(reminder.temporalExpression)))
        }
    }

    @Test fun onlyExplicitCommandsWithARealMessageCanEnterTheReminderRoute() {
        for (text in listOf("Call Mother tomorrow at 10 am", "What did you remind me to do?",
            "Set an alarm tomorrow at ten", "Remind me to", "Remind me to call\u001FMother at ten")) {
            assertNull(text, ReminderCommand.parse(text))
        }
        val incomplete = requireNotNull(ReminderCommand.parse("remind me to call Mother"))
        assertEquals("call Mother", incomplete.message)
        assertNull(incomplete.temporalExpression)
    }
}
