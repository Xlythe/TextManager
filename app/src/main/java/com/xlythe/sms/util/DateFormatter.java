package com.xlythe.sms.util;

import android.content.Context;
import android.content.res.Resources;
import android.icu.text.DateTimePatternGenerator;
import android.text.format.DateFormat;

import com.xlythe.sms.R;
import com.xlythe.textmanager.text.Text;

import java.text.SimpleDateFormat;
import java.util.Locale;

import androidx.annotation.VisibleForTesting;

public class DateFormatter {
    private static final long ONE_MINUTE = 60 * 1000;
    private static final long ONE_HOUR = 60 * ONE_MINUTE;
    private static final long ONE_DAY = 24 * ONE_HOUR;
    private static final long ONE_WEEK = 7 * ONE_DAY;
    private static final long ONE_MONTH = 4 * ONE_WEEK;

    public static String getFormattedDate(Context context, Text text) {
        return getFormattedDate(context, text.getTimestamp(), System.currentTimeMillis());
    }

    @VisibleForTesting
    static String getFormattedDate(Context context, long date, long now) {
        Resources resources = context.getResources();
        Locale locale = resources.getConfiguration().getLocales().get(0);
        // The clock follows the person's 12 or 24 hour setting rather than their language's habit.
        String clock = DateFormat.is24HourFormat(context) ? "Hmm" : "hmm";
        long time = now - date;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", locale);

        if (time < ONE_MINUTE) {
            // Now
            return resources.getString(R.string.date_now);
        } else if (time < ONE_HOUR) {
            // 1 min, 2 mins
            int minutes = (int) (time / ONE_MINUTE);
            return resources.getQuantityString(R.plurals.date_minutes, minutes, minutes);
        } else if (time < ONE_DAY) {
            // 1 hour
            int hours = (int) (time / ONE_HOUR);
            return resources.getQuantityString(R.plurals.date_hours, hours, hours);
        } else if (f.format(date).equals(f.format(now))) {
            // 3:09 PM
            return format(locale, clock, date);
        } else if (time < ONE_WEEK) {
            // Mon 3:09 PM
            return format(locale, "EEE" + clock, date);
        } else if (time < ONE_MONTH) {
            // Apr 15, 3:09 PM
            return format(locale, "MMMd" + clock, date);
        } else {
            // 4/15/14, 3:09 PM
            return format(locale, "yyMMdd" + clock, date);
        }
    }

    /** Formats the date with the fields of the skeleton, in the order and punctuation of the locale. */
    private static String format(Locale locale, String skeleton, long date) {
        String pattern = DateTimePatternGenerator.getInstance(locale).getBestPattern(skeleton);
        return new SimpleDateFormat(pattern, locale).format(date);
    }
}
