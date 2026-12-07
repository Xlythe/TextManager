package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

public class DateFormatterTest {
    // Durations in milliseconds, for placing messages relative to now.
    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;

    // The JVM defaults before the test pinned them, restored afterwards so other tests are unaffected.
    private Locale locale;
    private TimeZone timeZone;

    @Before
    public void pinLocaleAndZone() {
        locale = Locale.getDefault();
        timeZone = TimeZone.getDefault();
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
    }

    @After
    public void restoreLocaleAndZone() {
        Locale.setDefault(locale);
        TimeZone.setDefault(timeZone);
    }

    @Test
    public void recentMessagesUseRelativeTime() {
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("Now", DateFormatter.getFormattedDate(now - 30_000, now));
        assertEquals("1 min", DateFormatter.getFormattedDate(now - MINUTE, now));
        assertEquals("5 mins", DateFormatter.getFormattedDate(now - 5 * MINUTE, now));
        assertEquals("1 hour", DateFormatter.getFormattedDate(now - HOUR, now));
        assertEquals("23 hours", DateFormatter.getFormattedDate(now - 23 * HOUR, now));
    }

    @Test
    public void messagesFromTheFutureAreNow() {
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("Now", DateFormatter.getFormattedDate(now + 5 * MINUTE, now));
    }

    @Test
    public void olderMessagesShowWeekdayThenDateThenYear() {
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("Sun 3:09PM", DateFormatter.getFormattedDate(now - 3 * DAY, now));
        assertEquals("Mar 8, 3:09PM", DateFormatter.getFormattedDate(now - 10 * DAY, now));
        assertEquals("01/17/26 3:09PM", DateFormatter.getFormattedDate(now - 60 * DAY + HOUR, now));
    }

    @Test
    public void theLongDayAtTheEndOfDaylightSavingKeepsItsClockTime() {
        // November 1st 2026 has 25 hours in Los Angeles, so a message can be a day old and still today.
        long midnight = at(2026, Calendar.NOVEMBER, 1, 0, 10);
        long lateEvening = at(2026, Calendar.NOVEMBER, 1, 23, 30);
        assertEquals(DAY + 20 * MINUTE, lateEvening - midnight);
        assertEquals("12:10 AM", DateFormatter.getFormattedDate(midnight, lateEvening));
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(year, month, day, hour, minute);
        return calendar.getTimeInMillis();
    }
}
