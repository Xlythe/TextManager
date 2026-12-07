package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.provider.Settings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.TimeZone;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS")
public class DateFormatterTest {
    // Durations in milliseconds, for placing messages relative to now.
    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;

    // The JVM default before the test pinned it, restored afterwards so other tests are unaffected.
    private TimeZone timeZone;

    @Before
    public void pinZone() {
        timeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
    }

    @After
    public void restoreZone() {
        TimeZone.setDefault(timeZone);
    }

    @Test
    public void recentMessagesUseRelativeTime() {
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("Now", format(now - 30_000, now));
        assertEquals("1 min", format(now - MINUTE, now));
        assertEquals("5 mins", format(now - 5 * MINUTE, now));
        assertEquals("1 hour", format(now - HOUR, now));
        assertEquals("23 hours", format(now - 23 * HOUR, now));
    }

    @Test
    public void messagesFromTheFutureAreNow() {
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("Now", format(now + 5 * MINUTE, now));
    }

    @Test
    public void olderMessagesShowWeekdayThenDateThenYear() {
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("Sun 3:09 PM", format(now - 3 * DAY, now));
        assertEquals("Mar 8, 3:09 PM", format(now - 10 * DAY, now));
        assertEquals("01/17/26, 3:09 PM", format(now - 60 * DAY + HOUR, now));
    }

    @Test
    public void theLongDayAtTheEndOfDaylightSavingKeepsItsClockTime() {
        // November 1st 2026 has 25 hours in Los Angeles, so a message can be a day old and still today.
        long midnight = at(2026, Calendar.NOVEMBER, 1, 0, 10);
        long lateEvening = at(2026, Calendar.NOVEMBER, 1, 23, 30);
        assertEquals(DAY + 20 * MINUTE, lateEvening - midnight);
        assertEquals("12:10 AM", format(midnight, lateEvening));
    }

    @Test
    public void theTwentyFourHourSettingChangesTheClockButNotTheLanguage() {
        Settings.System.putString(context().getContentResolver(), Settings.System.TIME_12_24, "24");
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("Sun 15:09", format(now - 3 * DAY, now));
        assertEquals("Mar 8, 15:09", format(now - 10 * DAY, now));
    }

    @Test
    @Config(qualifiers = "de-rDE")
    public void germanDatesUseGermanOrderAndNames() {
        Settings.System.putString(context().getContentResolver(), Settings.System.TIME_12_24, "24");
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("So., 15:09", format(now - 3 * DAY, now));
        assertEquals("8. März, 15:09", format(now - 10 * DAY, now));
        assertEquals("17.01.26, 15:09", format(now - 60 * DAY + HOUR, now));
    }

    @Test
    @Config(qualifiers = "en-rGB")
    public void britishDatesPutTheDayFirst() {
        Settings.System.putString(context().getContentResolver(), Settings.System.TIME_12_24, "24");
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("8 Mar, 15:09", format(now - 10 * DAY, now));
        assertEquals("17/01/26, 15:09", format(now - 60 * DAY + HOUR, now));
    }

    @Test
    @Config(qualifiers = "ja-rJP")
    public void japaneseDatesUseJapaneseOrder() {
        Settings.System.putString(context().getContentResolver(), Settings.System.TIME_12_24, "24");
        long now = at(2026, Calendar.MARCH, 18, 15, 9);
        assertEquals("3月8日 15:09", format(now - 10 * DAY, now));
        assertEquals("26/01/17 15:09", format(now - 60 * DAY + HOUR, now));
    }

    private static Context context() {
        return RuntimeEnvironment.getApplication();
    }

    /** Formats the date, with the narrow spaces some locales put before AM and PM made plain. */
    private static String format(long date, long now) {
        return DateFormatter.getFormattedDate(context(), date, now).replace('\u202f', ' ');
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(year, month, day, hour, minute);
        return calendar.getTimeInMillis();
    }
}
