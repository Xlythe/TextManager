package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;

import com.google.android.material.slider.Slider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SettingsActivityTest {
    private final Application context = RuntimeEnvironment.getApplication();

    @Before public void setup() {
        TelephonyTestSetup.install(context);
        resetPreferences();
    }

    @After public void resetPreferences() {
        context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit()
                .remove("request_bubble_permissions").commit();
        MessageTextList.setTextScale(context, 1f);
    }

    @Test public void dismissingTheCardKeepsTheBubblesControlAvailable() {
        try (ActivityController<SettingsActivity> screen = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = screen.get();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.settings_bubble_card).getVisibility());
            activity.findViewById(R.id.settings_dismiss_bubbles).performClick();
            assertEquals(View.GONE, activity.findViewById(R.id.settings_bubble_card).getVisibility());
            screen.recreate();
            assertEquals(View.GONE, screen.get().findViewById(R.id.settings_bubble_card).getVisibility());
            assertEquals(View.VISIBLE, screen.get().findViewById(R.id.settings_bubbles).getVisibility());
        }
    }

    @Test public void existingDismissalCarriesOverAndBubblesOpensAndroidSettings() {
        context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit()
                .putBoolean("request_bubble_permissions", true).commit();
        try (ActivityController<SettingsActivity> screen = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = screen.get();
            assertEquals(View.GONE, activity.findViewById(R.id.settings_bubble_card).getVisibility());
            activity.findViewById(R.id.settings_bubbles).performClick();
            Intent launched = shadowOf(activity).getNextStartedActivity();
            assertNotNull(launched);
            assertEquals(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS, launched.getAction());
            assertEquals(context.getPackageName(), launched.getStringExtra(Settings.EXTRA_APP_PACKAGE));
        }
    }

    @Test public void theSliderReadsTheSameTextScaleAsTheTranscript() {
        MessageTextList.setTextScale(context, 1.35f);
        try (ActivityController<SettingsActivity> screen = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            Slider slider = screen.get().findViewById(R.id.settings_text_size);
            assertEquals(1.35f, slider.getValue(), 0.001f);
        }
    }
}
