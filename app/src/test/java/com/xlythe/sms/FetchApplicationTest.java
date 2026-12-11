package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Build;
import android.view.View;

import androidx.core.view.HapticFeedbackConstantsCompat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public class FetchApplicationTest {
    @Test
    public void failedSendsOnlyVibrateInTheFocusedForegroundWindow() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            View window = activity.getWindow().getDecorView();
            FetchApplication application = (FetchApplication) activity.getApplication();

            controller.windowFocusChanged(true);
            application.onSendFailed();
            int expected = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstantsCompat.REJECT
                    : HapticFeedbackConstantsCompat.LONG_PRESS;
            assertEquals(expected, shadowOf(window).lastHapticFeedbackPerformed());

            controller.windowFocusChanged(false);
            window.performHapticFeedback(HapticFeedbackConstantsCompat.CLOCK_TICK);
            application.onSendFailed();
            assertEquals(HapticFeedbackConstantsCompat.CLOCK_TICK, shadowOf(window).lastHapticFeedbackPerformed());

            controller.pause().windowFocusChanged(true);
            application.onSendFailed();
            assertEquals(HapticFeedbackConstantsCompat.CLOCK_TICK, shadowOf(window).lastHapticFeedbackPerformed());
        }
    }
}
