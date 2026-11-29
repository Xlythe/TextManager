package com.xlythe.sms.voice;

import static androidx.test.platform.app.InstrumentationRegistry.getArguments;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Telephony;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.rule.GrantPermissionRule;

import com.xlythe.sms.MessageActivity;
import com.xlythe.sms.R;
import com.xlythe.textmanager.text.TextManager;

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
    @Rule public final GrantPermissionRule permissions = GrantPermissionRule.grant(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.READ_SMS);

    @Test
    public void recordStopAndPreview() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assertTrue("Set Fetch as the default SMS app on the test emulator",
                TextManager.getInstance(context).isDefaultSmsPackage());
        String address = "+12025550147";
        long thread = Telephony.Threads.getOrCreateThreadId(context, address);
        ContentValues values = new ContentValues();
        values.put(Telephony.Sms.ADDRESS, address);
        values.put(Telephony.Sms.BODY, "I’ll send you a voice memo.");
        values.put(Telephony.Sms.DATE, System.currentTimeMillis());
        values.put(Telephony.Sms.THREAD_ID, thread);
        values.put(Telephony.Sms.READ, 1);
        Uri fixture = context.getContentResolver().insert(Telephony.Sms.Sent.CONTENT_URI, values);
        assertNotNull(fixture);
        Intent intent = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD_ID, Long.toString(thread));
        try (ActivityScenario<MessageActivity> scenario = ActivityScenario.launch(intent)) {
            getInstrumentation().waitForIdleSync();
            capture(scenario, "idle", false, false);
            scenario.onActivity(activity -> ((EditText) activity.findViewById(R.id.edit_text)).setText("On my way"));
            click(scenario, R.id.mic);
            SystemClock.sleep(2000);
            capture(scenario, "recording", false, false);
            click(scenario, R.id.voice_record);
            capture(scenario, "ready", true, false);
            scenario.recreate();
            getInstrumentation().waitForIdleSync();
            click(scenario, R.id.voice_preview);
            capture(scenario, "preview", true, true);
            click(scenario, R.id.voice_discard);
            getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> {
                EditText draft = activity.findViewById(R.id.edit_text);
                assertTrue(draft.isShown());
                assertEquals("On my way", draft.getText().toString());
            });
        } finally {
            context.getContentResolver().delete(fixture, null, null);
        }
    }

    private void click(ActivityScenario<MessageActivity> scenario, int id) {
        scenario.onActivity(activity -> activity.findViewById(id).performClick());
        getInstrumentation().waitForIdleSync();
    }

    private void capture(ActivityScenario<MessageActivity> scenario, String state,
                         boolean ready, boolean playing) throws IOException {
        AtomicReference<Bitmap> result = new AtomicReference<>();
        scenario.onActivity(activity -> {
            boolean composing = !"idle".equals(state);
            assertEquals(!composing, activity.findViewById(R.id.edit_text).isShown());
            if (composing) {
                TextView status = activity.findViewById(R.id.voice_status);
                assertEquals(activity.getString(ready ? R.string.voice_ready : R.string.voice_recording), status.getText());
                assertEquals(ready, activity.findViewById(R.id.voice_send).isShown());
                VoiceNoteButton preview = activity.findViewById(R.id.voice_preview);
                assertEquals(ready, preview.isShown());
                if (ready) assertEquals(activity.getString(playing ? R.string.voice_stop_playing : R.string.voice_play),
                        preview.getContentDescription());
                Chronometer elapsed = activity.findViewById(R.id.voice_elapsed);
                elapsed.setText(DateUtils.formatElapsedTime(2));
                // The microphone input and timer are the only nondeterministic parts of the composer.
                float[] peaks = new float[64];
                for (int i = 0; i < 20; i++) peaks[peaks.length - 1 - i] = (float) Math.abs(Math.sin(i * .8) * Math.cos(i * .2));
                ((VoiceWaveform) activity.findViewById(R.id.voice_wave)).restore(peaks);
            } else {
                ((EditText) activity.findViewById(R.id.edit_text)).setCursorVisible(false);
            }
            ViewGroup content = activity.findViewById(android.R.id.content);
            View panel = content.getChildAt(0);
            panel.jumpDrawablesToCurrentState();
            Bitmap image = Bitmap.createBitmap(panel.getWidth(), panel.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(image);
            TypedValue background = new TypedValue();
            activity.getTheme().resolveAttribute(android.R.attr.windowBackground, background, true);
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
