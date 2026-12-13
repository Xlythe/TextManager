package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.graphics.Color;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.Calendar;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicLong;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 35, 37}, qualifiers = "en-rUS-w412dp-h844dp")
public class SchedulePickerTest {
    @Test public void midnightNoonAnd24HourTimesAreMinuteAligned() {
        Calendar day = Calendar.getInstance();
        day.set(2030, Calendar.JUNE, 7, 16, 25, 33);
        Calendar result = (Calendar) day.clone();
        result.setTimeInMillis(SchedulePicker.resolve(day, "12", "05", false, false));
        assertEquals(0, result.get(Calendar.HOUR_OF_DAY));
        assertEquals(5, result.get(Calendar.MINUTE));
        assertEquals(0, result.get(Calendar.SECOND));
        assertEquals(0, result.get(Calendar.MILLISECOND));
        result.setTimeInMillis(SchedulePicker.resolve(day, "12", "05", false, true));
        assertEquals(12, result.get(Calendar.HOUR_OF_DAY));
        result.setTimeInMillis(SchedulePicker.resolve(day, "23", "59", true, false));
        assertEquals(23, result.get(Calendar.HOUR_OF_DAY));
        assertEquals(59, result.get(Calendar.MINUTE));
        assertEquals(16, day.get(Calendar.HOUR_OF_DAY));
    }

    @Test public void invalidTimesAndASkippedLocalHourAreRejected() {
        Calendar day = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
        day.set(2026, Calendar.MARCH, 8, 12, 0);
        assertEquals(-1, SchedulePicker.resolve(day, "02", "30", true, false));
        assertEquals(-1, SchedulePicker.resolve(day, "00", "00", false, false));
        assertEquals(-1, SchedulePicker.resolve(day, "24", "00", true, false));
        assertEquals(-1, SchedulePicker.resolve(day, "13", "10", false, false));
        assertEquals(-1, SchedulePicker.resolve(day, "11", "60", false, true));
        assertEquals(-1, SchedulePicker.resolve(day, "", "00", true, true));
        assertTrue(SchedulePicker.resolve(day, "03", "30", true, false) > 0);
    }

    @Test public void selectingNextJanuaryKeepsTheTimeAndRequiresConfirmation() {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme);
            controller.setup();
            Settings.System.putString(activity.getContentResolver(), Settings.System.TIME_12_24, "12");
            Calendar day = Calendar.getInstance();
            day.set(day.get(Calendar.YEAR) + 1, Calendar.DECEMBER, 31, 8, 15);
            AtomicLong accepted = new AtomicLong();
            new SchedulePicker(activity, day.getTimeInMillis(), Color.BLUE, null, false, accepted::set).show();
            Dialog dialog = ShadowDialog.getLatestDialog();
            dialog.findViewById(R.id.schedule_next).performClick();
            assertFalse(dialog.findViewById(R.id.schedule_confirm).isEnabled());
            LinearLayout days = dialog.findViewById(R.id.schedule_days);
            LinearLayout week = (LinearLayout) days.getChildAt(1);
            for (int column = 0; column < 7; column++) {
                TextView cell = (TextView) week.getChildAt(column);
                if ("1".contentEquals(cell.getText())) cell.performClick();
            }
            EditText minute = dialog.findViewById(R.id.schedule_minute);
            minute.setText("65");
            assertFalse(dialog.findViewById(R.id.schedule_confirm).isEnabled());
            minute.setText("45");
            dialog.findViewById(R.id.schedule_pm).performClick();
            assertTrue(((TextView) dialog.findViewById(R.id.schedule_summary)).getText().toString()
                    .startsWith("Around "));
            assertEquals(0, accepted.get());
            dialog.findViewById(R.id.schedule_confirm).performClick();
            day.add(Calendar.DAY_OF_MONTH, 1);
            assertEquals(SchedulePicker.resolve(day, "20", "45", true, false), accepted.get());
            assertFalse(dialog.isShowing());
        }
    }

    @Test @Config(qualifiers = "en-rUS-w374dp-h360dp")
    public void twentyFourHourModeHidesPeriodAndCancelLeavesTheDraftAlone() {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme);
            controller.setup();
            Settings.System.putString(activity.getContentResolver(), Settings.System.TIME_12_24, "24");
            AtomicLong accepted = new AtomicLong();
            new SchedulePicker(activity, System.currentTimeMillis() - 60000, Color.BLUE,
                    null, true, accepted::set).show();
            Dialog dialog = ShadowDialog.getLatestDialog();
            assertEquals(View.GONE, dialog.findViewById(R.id.schedule_period).getVisibility());
            assertEquals(View.GONE, dialog.findViewById(R.id.schedule_days).getVisibility());
            dialog.findViewById(R.id.schedule_expand).performClick();
            assertEquals(View.VISIBLE, dialog.findViewById(R.id.schedule_days).getVisibility());
            assertFalse(dialog.findViewById(R.id.schedule_confirm).isEnabled());
            dialog.findViewById(R.id.schedule_cancel).performClick();
            assertFalse(dialog.isShowing());
            assertEquals(0, accepted.get());
        }
    }
}
