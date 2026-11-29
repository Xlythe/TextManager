package com.xlythe.sms.voice;

import static androidx.test.platform.app.InstrumentationRegistry.getArguments;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.*;

import android.Manifest;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.rule.GrantPermissionRule;

import com.xlythe.sms.MainActivity;
import com.xlythe.sms.R;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicReference;

/** Golden images use the API 37 emulator, US English, mdpi, and default font scale. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 37, maxSdkVersion = 37)
public class VoiceCaptureScreenshotTest {
    @Rule public final GrantPermissionRule microphone = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO);

    @Test
    public void recordStopAndPreview() throws Exception {
        VoiceNoteDialog recorder = new VoiceNoteDialog();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> recorder.showNow(activity.getSupportFragmentManager(), "voice"));
            getInstrumentation().waitForIdleSync();
            capture(recorder, "idle", 0, R.string.voice_record, R.string.voice_limit, false, false);
            click(recorder, R.id.voice_record);
            SystemClock.sleep(1500); // Allow an encoded packet before calling MediaRecorder.stop().
            capture(recorder, "recording", 1, R.string.voice_stop, R.string.voice_recording, false, false);
            click(recorder, R.id.voice_record);
            capture(recorder, "ready", 1, R.string.voice_again, R.string.voice_ready, true, false);
            click(recorder, R.id.voice_preview);
            capture(recorder, "preview", 1, R.string.voice_again, R.string.voice_ready, true, true);
        }
    }

    private void click(VoiceNoteDialog recorder, int id) {
        getInstrumentation().runOnMainSync(() -> recorder.requireDialog().findViewById(id).performClick());
    }

    private void capture(VoiceNoteDialog recorder, String state, int seconds, int recordLabel,
                         int statusLabel, boolean ready, boolean playing) throws IOException {
        AtomicReference<Bitmap> result = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> {
            AlertDialog dialog = (AlertDialog) recorder.requireDialog();
            Button record = dialog.findViewById(R.id.voice_record);
            TextView status = dialog.findViewById(R.id.voice_status);
            VoiceNoteButton preview = dialog.findViewById(R.id.voice_preview);
            assertEquals(recorder.getString(recordLabel), record.getText());
            assertEquals(recorder.getString(statusLabel), status.getText());
            assertEquals(ready, dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            assertEquals(ready, preview.getVisibility() == View.VISIBLE);
            if (ready) assertEquals(recorder.getString(playing ? R.string.voice_stop_playing : R.string.voice_play), preview.getText());

            // Freeze only the elapsed-time label. All controls come from the running recorder.
            Chronometer elapsed = dialog.findViewById(R.id.voice_elapsed);
            elapsed.setText(DateUtils.formatElapsedTime(seconds));
            View panel = dialog.findViewById(androidx.appcompat.R.id.parentPanel);
            panel.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            panel.layout(0, 0, panel.getMeasuredWidth(), panel.getMeasuredHeight());
            panel.jumpDrawablesToCurrentState();
            Bitmap image = Bitmap.createBitmap(panel.getWidth(), panel.getHeight(), Bitmap.Config.ARGB_8888);
            TypedValue background = new TypedValue();
            dialog.getContext().getTheme().resolveAttribute(android.R.attr.colorBackgroundFloating, background, true);
            Canvas canvas = new Canvas(image);
            canvas.drawColor(background.data);
            panel.draw(canvas);
            result.set(image);
        });
        Bitmap image = result.get();
        String name = "voice-" + state + ".png";
        if ("true".equals(getArguments().getString("recordGoldens"))) {
            File file = new File(getInstrumentation().getTargetContext().getExternalFilesDir(null), name);
            try (FileOutputStream output = new FileOutputStream(file)) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output));
            }
        } else {
            try (InputStream input = getInstrumentation().getContext().getAssets().open("voice/" + name)) {
                Bitmap expected = BitmapFactory.decodeStream(input);
                assertTrue(name + " differs from the checked-in screenshot", expected.sameAs(image));
                expected.recycle();
            }
        }
        image.recycle();
    }
}
