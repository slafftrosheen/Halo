package com.halo.app.everyday

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.data.AppDatabase
import com.halo.app.data.everyday.RoomOrganizerRepository
import com.halo.app.everyday.organizer.*
import com.halo.app.everyday.organizer.android.PlannerCalendarSync
import com.halo.cognition.language.NativeCommandParser
import com.halo.cognition.language.NativePlannerIntent
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class PlannerDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun bookingRace() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val clock = Clock.fixed(Instant.parse("2026-11-03T12:00:00Z"), ZoneOffset.UTC)
            val repo = RoomOrganizerRepository(db, clock)
            val use = OrganizerUseCases(repo, clock, { ZoneOffset.UTC }, { 1000L }, { "boot" })
            val slots = use.freeTimes(30, 1, ZoneOffset.UTC, tomorrow = true,
                window = com.halo.app.ui.planner.v13.PlannerWindow.AFTERNOON)
            assertEquals(3, slots.size)
            val candidate = OrganizerTime(slots[1].start, slots[1].end, "UTC")
            val jobs = (1..2).map { index ->
                async {
                    try {
                        use.create(OrganizerKind.EVENT, "Review $index", time = candidate, requireFree = true)
                        true
                    } catch (_: SlotUnavailable) { false }
                }
            }
            assertEquals(1, jobs.map { it.await() }.count { it })
            assertEquals(1, repo.records().size)
        } finally { db.close() }
    }

    @Test fun isolatedPlanner() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val now = Instant.parse("2026-11-03T12:00:00Z")
            val clock = Clock.fixed(now, ZoneOffset.UTC)
            val repo = RoomOrganizerRepository(db, clock)
            val use = OrganizerUseCases(repo, clock, { ZoneOffset.UTC }, { 1000L }, { "boot" })
            suspend fun target(text: String) = use.voiceTarget(NativeCommandParser.parse(text) as NativePlannerIntent, now, 1000L, "boot")
            val timer = use.create(OrganizerKind.TIMER, "Tea", timerDurationMs = 300000)
            val ref = requireNotNull(target("Pause timer"))
            assertEquals(timer.id, ref["id"])
            val paused = use.pauseTimer(timer.id, timer.version)
            assertNull(paused.timer?.startedAt)
            assertTrue(runCatching { use.resumeTimer(timer.id, timer.version) }.isFailure)
            assertEquals(paused.version, target("Resume timer")?.get("version"))
            use.resumeTimer(timer.id, paused.version)
            use.create(OrganizerKind.TIMER, "Coffee", timerDurationMs = 120000)
            assertNull(target("Stop timer"))
            assertEquals(timer.id, target("Stop timer called Tea")?.get("id"))
            val task = use.create(OrganizerKind.TASK, "Buy milk")
            assertEquals(task.id, target("Complete task Buy milk")?.get("id"))
            use.completeTask(task.id, task.version)
            assertNull(target("Complete task Buy milk"))
            assertEquals(task.id, target("Reopen task Buy milk")?.get("id"))
        } finally { db.close() }
    }

    /** Only run against a seeded, isolated emulator. Never read or edit a user's calendar. */
    @Test fun calendarProvider() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("syntheticCalendar") == "true" &&
            android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val before = PlannerCalendarSync.enabled(context)
        try {
            PlannerCalendarSync.set(context, true)
            val date = LocalDate.of(2026, 11, 3)
            val ranges = requireNotNull(PlannerCalendarSync.read(context, date, 1, ZoneOffset.UTC))
            assertEquals(listOf(com.halo.app.ui.planner.v13.Busy(date.atTime(12, 0), date.atTime(13, 30))), ranges)
            PlannerCalendarSync.set(context, false)
            assertNull(PlannerCalendarSync.read(context, date, 1, ZoneOffset.UTC))
        } finally { PlannerCalendarSync.set(context, before) }
    }
}
