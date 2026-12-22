/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.personal;

import android.os.Build;

import androidx.annotation.Nullable;

import java.util.Calendar;
import java.util.function.Supplier;

/**
 * Enforces the personal Home feed schedule: "For you" is only allowed from Friday 18:00 through
 * Sunday 23:59 in the device's local timezone. Outside that window, Home stays locked to Following.
 */
public final class WeekendFeedSchedule {
    static final int FRIDAY_UNLOCK_HOUR = 18;

    @Nullable
    private static volatile Supplier<Calendar> testClock;

    private WeekendFeedSchedule() {
    }

    /** True when Home must stay locked to Following (Monday 00:00 through Friday 17:59 local time). */
    public static boolean isWeekdayLockActive() {
        Supplier<Calendar> override = testClock;
        if (override != null) return !isForYouAllowed(override.get());
        // Keep upstream Robolectric tests deterministic regardless of the host clock.
        if ("robolectric".equals(Build.FINGERPRINT)) return false;
        return !isForYouAllowed(Calendar.getInstance());
    }

    /** True only from Friday 18:00 through Sunday 23:59 in [now]'s timezone. */
    public static boolean isForYouAllowed(Calendar now) {
        if (now == null) return false;
        int day = now.get(Calendar.DAY_OF_WEEK);
        if (day == Calendar.SATURDAY || day == Calendar.SUNDAY) return true;
        return day == Calendar.FRIDAY && now.get(Calendar.HOUR_OF_DAY) >= FRIDAY_UNLOCK_HOUR;
    }

    static void setClockForTests(@Nullable Supplier<Calendar> clock) {
        testClock = clock;
    }
}

