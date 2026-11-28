package com.halo.app.wallpaper

import com.halo.app.ui.theme.HaloLookMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperSelectionTest {
    @Test fun gallerySelectionChangesTheCurrentSlotAndRetainsTheOtherSlots() {
        val paper = WallpaperOptions(wallpaper = HaloWallpaper.PAPER,
            schedule = WallpaperSchedule(enabled = true, morning = HaloWallpaper.PAPER, night = HaloWallpaper.PAPER))

        val changed = paper.chooseGalleryScene(HaloWallpaper.AURORA, WallpaperPeriod.NIGHT)

        assertTrue(changed.inApp)
        assertEquals(HaloWallpaper.AURORA, changed.wallpaperAt(WallpaperPeriod.NIGHT))
        assertEquals(HaloWallpaper.PAPER, changed.wallpaperAt(WallpaperPeriod.MORNING))
        assertEquals(HaloWallpaper.PAPER, changed.wallpaperAt(WallpaperPeriod.DAY))
    }

    @Test fun galleryChangesTheMainSceneWhenSchedulingIsOff() {
        val changed = WallpaperOptions(wallpaper = HaloWallpaper.PAPER)
            .chooseGalleryScene(HaloWallpaper.RAIN_GLASS, WallpaperPeriod.NIGHT)
        WallpaperPeriod.entries.forEach { assertEquals(HaloWallpaper.RAIN_GLASS, changed.wallpaperAt(it)) }
    }

    @Test fun daytimeSlotStartsExactlyAtNoonAndAnAllDayChoiceKeepsTheScheduleForLater() {
        val scheduled = WallpaperOptions(wallpaper = HaloWallpaper.DRIFT,
            schedule = WallpaperSchedule(enabled = true, day = HaloWallpaper.EMBER_TERRACE))
        assertEquals(HaloWallpaper.DRIFT, scheduled.wallpaperAt(wallpaperPeriod(719f / 1440)))
        assertEquals(HaloWallpaper.EMBER_TERRACE, scheduled.wallpaperAt(wallpaperPeriod(720f / 1440)))
        val allDay = scheduled.useSceneAllDay(HaloWallpaper.EMBER_TERRACE)
        WallpaperPeriod.entries.forEach { assertEquals(HaloWallpaper.EMBER_TERRACE, allDay.wallpaperAt(it)) }
        assertEquals(scheduled.schedule, allDay.schedule.copy(enabled = true))
    }

    @Test fun liveScenesFollowTheSelectedSpeedAndRespectReducedMotion() {
        val sky = WallpaperOptions(followSky = true, motion = WallpaperMotion.VIVID)
        assertEquals(HaloLookMotion.FULL, sky.renderMotion(HaloLookMotion.GENTLE))
        assertEquals(HaloLookMotion.STILL, sky.renderMotion(HaloLookMotion.STILL))
        assertEquals(HaloLookMotion.STILL, sky.copy(motion = WallpaperMotion.STILL).renderMotion(HaloLookMotion.FULL))
        assertEquals(HaloLookMotion.GENTLE, WallpaperOptions().renderMotion(HaloLookMotion.GENTLE))
    }
}
