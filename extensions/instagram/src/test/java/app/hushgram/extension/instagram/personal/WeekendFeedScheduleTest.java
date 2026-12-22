/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.personal;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;
import java.util.GregorianCalendar;

import org.junit.After;
import org.junit.Test;

public class WeekendFeedScheduleTest {

    @After
    public void resetClock() {
        WeekendFeedSchedule.setClockForTests(null);
    }

    private static Calendar at(int year, int month, int day, int hour, int minute) {
        return new GregorianCalendar(year, month, day, hour, minute, 0);
    }

    @Test
    public void blocksForYouFromMondayThroughFridayBefore18() {
        // 2026-12-21 is Monday; 2026-12-25 is Friday.
        assertFalse(WeekendFeedSchedule.isForYouAllowed(at(2026, Calendar.DECEMBER, 21, 0, 0)));
        assertFalse(WeekendFeedSchedule.isForYouAllowed(at(2026, Calendar.DECEMBER, 23, 14, 30)));
        assertFalse(WeekendFeedSchedule.isForYouAllowed(at(2026, Calendar.DECEMBER, 25, 17, 59)));
    }

    @Test
    public void allowsForYouFromFriday18ThroughSundayMidnight() {
        // 2026-12-25 is Friday; 2026-12-26 is Saturday; 2026-12-27 is Sunday.
        assertTrue(WeekendFeedSchedule.isForYouAllowed(at(2026, Calendar.DECEMBER, 25, 18, 0)));
        assertTrue(WeekendFeedSchedule.isForYouAllowed(at(2026, Calendar.DECEMBER, 26, 12, 0)));
        assertTrue(WeekendFeedSchedule.isForYouAllowed(at(2026, Calendar.DECEMBER, 27, 23, 59)));
    }

    @Test
    public void locksAgainAtMondayMidnight() {
        // 2026-12-28 is Monday.
        assertFalse(WeekendFeedSchedule.isForYouAllowed(at(2026, Calendar.DECEMBER, 28, 0, 0)));
    }

    @Test
    public void weekdayLockReflectsInjectedClock() {
        WeekendFeedSchedule.setClockForTests(() -> at(2026, Calendar.DECEMBER, 25, 17, 59));
        assertTrue(WeekendFeedSchedule.isWeekdayLockActive());

        WeekendFeedSchedule.setClockForTests(() -> at(2026, Calendar.DECEMBER, 25, 18, 0));
        assertFalse(WeekendFeedSchedule.isWeekdayLockActive());
    }
}

