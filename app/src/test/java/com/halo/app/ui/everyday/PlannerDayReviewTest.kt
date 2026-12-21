package com.halo.app.ui.everyday

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.everyday.organizer.OrganizerKind
import com.halo.app.everyday.organizer.OrganizerOccurrence
import com.halo.app.everyday.organizer.OrganizerRecord
import com.halo.app.ui.theme.HostlessHaloTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class PlannerDayReviewTest {
    @get:Rule val compose = createComposeRule()
    private val now = Instant.parse("2026-03-16T13:00:00Z")
    private val day = LocalDate.of(2026, 3, 16)

    private fun row(name: String, start: Long, end: Long? = null, kind: OrganizerKind = OrganizerKind.EVENT): OrganizerOccurrence {
        val record = OrganizerRecord(name, kind, name, createdAt = now)
        val time = now.plusSeconds(start)
        return OrganizerOccurrence(record, time, time, end?.let(now::plusSeconds))
    }

    @Test fun liveEventWinsOverFutureAndCompletedOrAllDayItemsStayInTheList() {
        val live = row("Live", -3600, 60)
        val entries = listOf(row("Upcoming", 900), row("Finished", -7200, 0), live,
            row("All day", -10000, 20000).copy(allDay = true), row("Done", -7000, 60).copy(completed = true))
        val review = plannerDayReview(entries, emptySet(), now)
        assertSame(live, review.next)
        assertEquals(entries, review.entries(PlannerDayFilter.ALL))
        assertEquals("Upcoming", plannerDayReview(entries, emptySet(), now.plusSeconds(60)).next?.record?.title)
        assertNull(plannerDayReview(entries, emptySet(), now.plusSeconds(1000)).next)
    }

    @Test fun occurrenceIdentityKeepsConflictsAndUnfinishedTasksSeparate() {
        val missed = row("Call", -300, kind = OrganizerKind.TASK)
        val done = row("Done", 400, kind = OrganizerKind.TASK).copy(completed = true)
        val event = row("Series", 600, 900)
        val moved = event.copy(originalStart = now.minusSeconds(86400))
        val review = plannerDayReview(listOf(missed, done, event, moved), setOf(moved.key, "hidden"), now)
        assertEquals(listOf(missed), review.entries(PlannerDayFilter.TASKS))
        assertEquals(listOf(moved), review.entries(PlannerDayFilter.OVERLAPS))
        assertEquals(moved.key, review.overlapKeys.single())
    }

    @Test fun aSelectedSundayStaysReachableWhenOtherWeekendsAreHidden() {
        val sunday = day.plusDays(6)
        assertEquals(7, plannerWeekDates(day, true).size)
        assertEquals(5, plannerWeekDates(day, false).size)
        assertEquals(plannerWeekDates(day, false) + sunday, plannerWeekDates(sunday, false))
    }

    @Test fun previewWrapsAndOpensOnlyOnExplicitTap() {
        val event = row("Planning meeting", 600, 1800)
        val review = plannerDayReview(listOf(event), setOf(event.key), now)
        var taps = 0
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.width(250.dp)) {
                    PlannerDayPreview(review, day, now, ZoneOffset.UTC, Locale.US, true) { taps++ }
                }
            }
        }
        compose.onNodeWithText("Planning meeting").assertIsDisplayed()
        compose.onNodeWithText("Overlapping events · 1").assertIsDisplayed()
        assertEquals(0, taps)
        compose.onNodeWithText("Review day · 1").performClick()
        assertEquals(1, taps)
    }
}
