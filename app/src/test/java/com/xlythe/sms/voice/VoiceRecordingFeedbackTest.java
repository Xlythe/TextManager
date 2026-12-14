package com.xlythe.sms.voice;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.os.Build;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.HapticFeedbackConstantsCompat;
import com.xlythe.sms.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {24, 35})
public class VoiceRecordingFeedbackTest {
    @Test public void recordingAndStoppingUseDifferentFeedbackAndRespectLifecycle() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO);
        try (ActivityController<AppCompatActivity> controller =
                     Robolectric.buildActivity(AppCompatActivity.class).setup()) {
            AppCompatActivity activity = controller.get();
            VoiceNoteComposer composer = new VoiceNoteComposer();
            activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, composer).commitNow();
            View record = composer.requireView().findViewById(R.id.voice_record);
            shadowOf(android.os.Looper.getMainLooper()).idle();
            int start = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstantsCompat.GESTURE_START
                    : HapticFeedbackConstantsCompat.VIRTUAL_KEY;
            int end = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstantsCompat.GESTURE_END
                    : HapticFeedbackConstantsCompat.CONTEXT_CLICK;
            assertEquals(start, shadowOf(record).lastHapticFeedbackPerformed());
            record.performClick();
            assertEquals(end, shadowOf(record).lastHapticFeedbackPerformed());
            record.performClick();
            assertEquals(start, shadowOf(record).lastHapticFeedbackPerformed());
            controller.pause().stop();
            assertEquals(start, shadowOf(record).lastHapticFeedbackPerformed());
        }
    }
}
