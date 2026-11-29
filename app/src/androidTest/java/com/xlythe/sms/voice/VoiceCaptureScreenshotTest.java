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

import com.xlythe.textmanager.text.pdu.MultimediaMessagePdu;
import com.xlythe.textmanager.text.pdu.SendReq;
import com.xlythe.textmanager.text.pdu.RetrieveConf;
import com.xlythe.textmanager.text.pdu.PduPart;
import com.xlythe.textmanager.text.pdu.PduBody;
import com.xlythe.textmanager.text.pdu.PduPersister;
import com.xlythe.textmanager.text.util.EncodedStringValue;
import java.nio.charset.StandardCharsets;

import android.view.accessibility.AccessibilityNodeInfo;
import java.util.concurrent.atomic.AtomicBoolean;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import com.xlythe.sms.util.ColorUtils;
import android.graphics.PorterDuff;
import android.widget.ImageView;
import android.os.Bundle;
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

    @Test public void sentMemoInConversation() throws Exception {
        captureMms(true);
    }

    @Test public void receivedMemoInConversation() throws Exception {
        captureMms(false);
    }

    private void captureMms(boolean outgoing) throws Exception {
        Context context = getInstrumentation().getTargetContext();
        String address = "+12025550148";
        long thread = Telephony.Threads.getOrCreateThreadId(context, address);
        MultimediaMessagePdu pdu = outgoing ? new SendReq() : new RetrieveConf();
        if (outgoing) pdu.addTo(new EncodedStringValue(address));
        else pdu.setFrom(new EncodedStringValue(address));
        pdu.setDate(System.currentTimeMillis() / 1000);
        PduPart part = new PduPart();
        part.setContentType("audio/amr".getBytes(StandardCharsets.US_ASCII));
        try (InputStream in = getInstrumentation().getContext().getAssets().open("voice/voice-fixture.amr")) {
            part.setData(in.readAllBytes());
        }
        PduBody body = new PduBody();
        body.addPart(part);
        pdu.setBody(body);
        Uri folder = outgoing ? Telephony.Mms.Sent.CONTENT_URI : Telephony.Mms.Inbox.CONTENT_URI;
        Uri fixture = PduPersister.getPduPersister(context).persist(pdu, folder, true, false, null);
        ContentValues prompt = new ContentValues();
        prompt.put(Telephony.Sms.THREAD_ID, thread);
        prompt.put(Telephony.Sms.ADDRESS, address);
        prompt.put(Telephony.Sms.BODY, "Can you send me a voice note?");
        prompt.put(Telephony.Sms.DATE, System.currentTimeMillis() - 2000);
        prompt.put(Telephony.Sms.READ, 1);
        Uri text = context.getContentResolver().insert(
                outgoing ? Telephony.Sms.Inbox.CONTENT_URI : Telephony.Sms.Sent.CONTENT_URI, prompt);
        Intent intent = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD_ID, Long.toString(thread));
        try (ActivityScenario<MessageActivity> scenario = ActivityScenario.launch(intent)) {
            capturePlayback(scenario, outgoing);
        } finally {
            if (text != null) context.getContentResolver().delete(text, null, null);
            context.getContentResolver().delete(fixture, null, null);
        }
    }

    private void capturePlayback(ActivityScenario<MessageActivity> scenario, boolean outgoing) throws Exception {
        String side = outgoing ? "sender" : "receiver";
        awaitPosition(scenario, 0);
        capture(scenario, side, false, false);
        click(scenario, R.id.voice_transport);
        awaitPosition(scenario, 600);
        click(scenario, R.id.voice_transport);
        scenario.onActivity(activity -> {
            VoiceTimeline timeline = activity.findViewById(R.id.voice_timeline);
            assertTrue(timeline.getProgress() >= 600);
            assertEquals(activity.getString(R.string.voice_play),
                    activity.findViewById(R.id.voice_transport).getContentDescription());
        });
        click(scenario, R.id.voice_transport);
        awaitPosition(scenario, 1500);
        capture(scenario, side + "-playing", false, true);
        scenario.onActivity(activity -> {
            VoiceTimeline bar = activity.findViewById(R.id.voice_timeline);
            Bundle args = new Bundle();
            args.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,
                    bar.getMax() - 500);
            assertTrue(bar.performAccessibilityAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), args));
        });
        long deadline = SystemClock.elapsedRealtime() + 3500;
        AtomicBoolean finished = new AtomicBoolean();
        do {
            scenario.onActivity(activity -> {
                VoiceTimeline bar = activity.findViewById(R.id.voice_timeline);
                finished.set(bar.getProgress() == 0 && activity.getString(R.string.voice_play).contentEquals(
                        activity.findViewById(R.id.voice_transport).getContentDescription()));
            });
            if (finished.get()) return;
            SystemClock.sleep(40);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Seeking to the end did not restore the play control");
    }

    private void awaitPosition(ActivityScenario<MessageActivity> scenario, int minimum) {
        long deadline = SystemClock.elapsedRealtime() + 8000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity(a -> {
                VoiceTimeline bar = a.findViewById(R.id.voice_timeline);
                ready.set(bar != null && bar.isEnabled() && bar.getMax() > 2000 && bar.getProgress() >= minimum);
            });
            if (ready.get()) return;
            SystemClock.sleep(40);
        }
        throw new AssertionError("The voice timeline did not reach " + minimum + " ms");
    }

    private void click(ActivityScenario<MessageActivity> scenario, int id) {
        scenario.onActivity(activity -> activity.findViewById(id).performClick());
        getInstrumentation().waitForIdleSync();
    }

    private void capture(ActivityScenario<MessageActivity> scenario, String state,
                         boolean ready, boolean playing) throws IOException {
        AtomicReference<Bitmap> result = new AtomicReference<>();
        scenario.onActivity(activity -> {
            boolean composing = "recording".equals(state) || "ready".equals(state) || "preview".equals(state);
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
                if (state.startsWith("sender") || state.startsWith("receiver")) {
                    // The provider assigns a new thread ID (and thus a new contact color) on every run.
                    ImageView profile = activity.findViewById(R.id.profile_image);
                    int color = ColorUtils.getColor(7);
                    profile.setImageDrawable(new LayerDrawable(
                            new Drawable[] {
                                new ColorDrawable(color),
                                activity.getDrawable(R.drawable.ic_profile)
                            }));
                    if (state.startsWith("sender")) {
                        View frame = ((View) profile.getParent()).findViewById(R.id.frame);
                        frame.getBackground().setColorFilter(color, PorterDuff.Mode.MULTIPLY);
                    }
                }
                if (state.endsWith("-playing")) {
                    assertEquals(activity.getString(R.string.voice_pause),
                            activity.findViewById(R.id.voice_transport).getContentDescription());
                    // Freeze only the playhead at a reproducible instant for the golden.
                    ((VoiceMessageView) activity.findViewById(R.id.voice_playback)).render(1500, 0);
                }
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
                if (!expected.sameAs(image)) {
                    File actual = new File(getInstrumentation().getTargetContext().getExternalFilesDir(null), "actual-" + name);
                    try (FileOutputStream output = new FileOutputStream(actual)) {
                        image.compress(Bitmap.CompressFormat.PNG, 100, output);
                    }
                    throw new AssertionError(name + " differs from the checked-in screenshot: " + actual);
                }
                expected.recycle();
            }
        }
        image.recycle();
    }
}
