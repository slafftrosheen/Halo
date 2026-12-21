package com.halo.app.ui.cards

import com.halo.runtime.cognition.interaction.PresentationNode
import com.halo.runtime.cognition.interaction.StructuredPresentation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HaloCardDataTest {
    private val source = HaloCardSource("Committed reply", "Provider")

    private fun cards(text: String, question: String? = "Question", projection: StructuredPresentation? = null) =
        homeHaloCards("turn", question, text, projection, source)

    @Test fun boundedChooserProjectsTwelveTypesFromSupportedReplyContent() {
        val examples = listOf(
            Triple(HaloCardType.FACT, "How tall?", "The tower is 368 m tall."),
            Triple(HaloCardType.STEPS, "How do I reset this?", "1. Unplug it.\n2. Plug it back in."),
            Triple(HaloCardType.COMPARE, "Compare the options", "|Bus|Taxi|\n|---|---|\n|25 minutes|15 minutes|"),
            Triple(HaloCardType.TIMELINE, "When?", "1918 — Independence\n1991 — Independence restored"),
            Triple(HaloCardType.PLACE, "Где библиотека?", "На улице Бривибас."),
            Triple(HaloCardType.QUICK_CHECK, "Which animal?", "## Quick check: Which animal?\n- [ ] Frog\n- [x] Bat — Bats are mammals."),
            Triple(HaloCardType.FLIP, "What word?", "## Flip\npaldies\nthank you"),
            Triple(HaloCardType.CHART, "Rainfall", "|Day|Rain (mm)|\n|---|---|\n|Mon|2|\n|Tue|12|"),
            Triple(HaloCardType.CHECKLIST, "What should I pack?", "- [ ] Water\n- [x] Hat"),
            Triple(HaloCardType.WORD, "What does kafija mean?", "Kafija\nCoffee."),
            Triple(HaloCardType.PLAN, "Plan the trip", "1. Leave home.\n2. Take the train."),
        )
        examples.forEach { (type, question, text) ->
            val card = cards(text, question).single()
            assertEquals(type, card.type)
            assertEquals(source, card.source)
            assertTrue(card.speak.isNotBlank())
        }
        val visual = StructuredPresentation(root = PresentationNode.ImageReference("node", "workspace-object", "A photograph"))
        val picture = cards("Here is a photograph.", "What does it look like?", visual).single()
        assertEquals(HaloCardType.PICTURES, picture.type)
        assertEquals("workspace-object", (picture.body as HaloCardBody.Pictures).items.single().assetId)
    }

    @Test fun replyProseStaysFirstAndQuickCheckKeyStaysInTheCard() {
        val intro = "Mammals are warm-blooded."
        val text = "$intro\n\n## Quick check: Which one is a mammal?\n- [ ] Frog\n- [x] Bat — Bats are mammals."
        assertEquals(intro, cardPlainReply(text))
        val card = cards(text).single()
        assertEquals("Which one is a mammal?", card.title)
        assertEquals("Bat. Bats are mammals.", cardPracticeAnswer(card))
        assertFalse(card.speak.contains("Bats are mammals"))
    }

    @Test fun quizOnlyHidesTheKeyButUnprojectedFourthSectionStaysReadable() {
        val quiz = "## Quick check: Pick one\n- [ ] A\n- [x] B — Explanation."
        assertEquals("", cardPlainReply(quiz))
        val three = (1..3).joinToString("\n") { "## Fact $it\n$it m" }
        assertTrue(cardPlainReply("$three\n$quiz").contains(quiz))
        assertTrue(cardPlainReply("$quiz\nAdditional prose").contains("Additional prose"))
    }

    @Test fun keepsOnlyThreeBoundedCardsAndDoesNotInventPictureReferences() {
        val text = (1..6).joinToString("\n\n") { index -> "## ${"Long title ".repeat(20)}$index\n${index * 100} m" }
        val projected = cards(text)
        assertEquals(3, projected.size)
        assertTrue(projected.all { it.title.length <= 80 })
        assertEquals(3, projected.map { it.id }.distinct().size)
        assertTrue(cards("![A lynx](https://example.test/lynx.png)", "What does a lynx look like?").isEmpty())
    }

    @Test fun explicitUncertaintyAndIncompleteChoiceDataStayTruthful() {
        assertTrue(cards("368 m\nI'm not sure.", "How tall?").single().uncertainty != null)
        val ungraded = "Try these later.\n## Quick check: Which animal?\n- [ ] Frog\n- [ ] Bat"
        assertEquals(ungraded, cardPlainReply(ungraded))
        assertTrue(cards(ungraded).none { it.type == HaloCardType.QUICK_CHECK })
    }

    @Test fun tableCountsExcludeHeadersAndRetainOriginalNumericTextInTheBoundedChartPreview() {
        val text = "|Day|Rain (mm)|\n|---|---|\n" + (1..30).joinToString("\n") { "|Day $it|0,50|" }
        val chart = cards(text).single().body as HaloCardBody.Chart
        assertEquals(30, chart.sourceTable.totalRows)
        assertEquals(22, chart.points.size)
        assertEquals(listOf("Day", "Rain (mm)"), chart.sourceTable.columns)
        assertEquals(listOf("Day 22", "0,50"), chart.sourceTable.rows.last())
        val mixed = cards("$text\n|Day 31|unknown|").single().body as HaloCardBody.Compare
        assertEquals(31, mixed.totalRows)
        assertEquals(22, mixed.rows.size)
    }

    @Test fun suppressOnlyFullyRepresentedStandaloneChartTables() {
        val table = "|Day|Temp|\n|---|---|\n|Mon|-2|\n|Tue|3|"
        assertEquals("", cardPlainReply(table, "Temperatures?"))
        assertEquals(table, cardPlainReply(table, null))
        for (text in listOf("Source\n$table", "$table\nNote", "$table\n$table",
            "$table\n|Day|unknown|", table + "\n|Day|0|".repeat(21))) {
            assertEquals(text, cardPlainReply(text, "Temperatures?"))
        }
    }

    @Test fun multiColumnChartKeepsOriginalTableAndRejectsPartialNumericSeries() {
        val text = "|Day|Sales|Costs|\n|---|---|---|\n|A|2|1|\n|B|3|0.25|"
        val body = cards(text).single().body as HaloCardBody.Chart
        assertEquals("", cardPlainReply(text, "Compare"))
        assertEquals("B" to 0.25, body.sourceTable.series(2).last())
        assertTrue(cards(text + "\n|C|4|?|").single().body is HaloCardBody.Compare)
        assertEquals(body.sourceTable, consoleChart("Day,Sales,Costs\r\nA,2,1\r\nB,3,0.25\r\n"))
        for (invalid in listOf("A,1\nB,2\nC,3", "x,y\na,1\nb,NaN", "x,y\na,1\nb,2\nextra",
            "x,y\na,1\nb,1e999", "x,y\n" + "a,1\n".repeat(23))) assertEquals(null, consoleChart(invalid))
    }

    @Test fun clippedReplyDoesNotAdvertiseAPartialTableAsComplete() {
        val text = "|a|b|\n|---|---|\n" + "|left|right|\n".repeat(1000)
        assertTrue(cards(text).isEmpty())
    }

    @Test fun fencedCodeKeepsItsLanguageAndCannotBeMistakenForAnAnswerCard() {
        val markdown = listOf("~~~~java", "    class Demo {}  ", "~~~", "~~~~",
            "", "## Checklist", "- [ ] Compile", "- [ ] Test").joinToString("\n")
        val blocks = com.halo.app.ui.glass.components.splitHaloMarkdown(markdown)
        assertEquals("java", blocks.first().language)
        assertEquals("    class Demo {}  \n~~~", blocks.first().text)
        assertEquals(markdown, cardPlainReply(markdown))
        assertEquals(HaloCardType.CHECKLIST, cards(markdown).single().type)
        assertTrue(cards("~~~markdown\n- [ ] Fake item").isEmpty())
    }
}
