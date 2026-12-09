package com.xlythe.sms;

import static androidx.test.platform.app.InstrumentationRegistry.getArguments;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Telephony;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.xlythe.sms.adapter.MessageAdapter;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.pdu.MultimediaMessagePdu;
import com.xlythe.textmanager.text.pdu.PduBody;
import com.xlythe.textmanager.text.pdu.PduPart;
import com.xlythe.textmanager.text.pdu.PduPersister;
import com.xlythe.textmanager.text.pdu.RetrieveConf;
import com.xlythe.textmanager.text.pdu.SendReq;
import com.xlythe.textmanager.text.util.EncodedStringValue;
import com.xlythe.view.camera.viewer.MediaView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/**
 * MMS pictures, animations and videos show in their bubbles through the real store and
 * conversation, and open full screen, where a video plays. Fetch must be the default SMS app.
 */
@RunWith(AndroidJUnit4.class)
public class MmsMediaDeviceTest {
    @Rule public final GrantPermissionRule permissions = GrantPermissionRule.grant(
            Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS);

    // How long each wait lasts before it gives up.
    private static final long TIMEOUT_MILLIS = 15_000;

    // The other side of the conversation, used by no other test.
    private static final String ADDRESS = "+12025550161";

    // The app under test.
    private final Context context = getInstrumentation().getTargetContext();

    // The messages the test stored, deleted after it.
    private final List<Uri> stored = new ArrayList<>();

    // The conversation the messages are in.
    private long thread;

    // The open conversation's list of messages.
    private RecyclerView list;

    @Before
    public void storeMessages() throws IOException {
        assertTrue("Set Fetch as the default SMS app on the test emulator",
                TextManager.getInstance(context).isDefaultSmsPackage());
        thread = Telephony.Threads.getOrCreateThreadId(context, ADDRESS);
        long now = System.currentTimeMillis() / 1000;
        store(false, "image/jpeg", asset("mms/received-photo.jpg"), now - 400);
        store(true, "image/jpeg", asset("mms/sent-photo.jpg"), now - 300);
        store(false, "image/gif", asset("mms/sticker.gif"), now - 200);
        store(false, "video/3gpp", asset("mms/clip.3gp"), now - 100);
        // A picture that arrived broken.
        store(false, "image/jpeg", new byte[] {1, 2, 3, 4}, now);
    }

    @After
    public void deleteMessages() {
        for (Uri uri : stored) {
            context.getContentResolver().delete(uri, null, null);
        }
    }

    @Test
    public void eachPartShowsAsWhatItIs() throws Exception {
        try (ActivityScenario<MessageActivity> scenario = open()) {
            assertEquals(5, (int) onMain(() -> list.getAdapter().getItemCount()));
            int[] expected = {MediaView.PICTURE, MediaView.PICTURE, MediaView.ANIMATION, MediaView.VIDEO};
            for (int i = 0; i < expected.length; i++) {
                int position = i;
                // Once it shows, it drops the grey square that stood in for it.
                await(() -> {
                    MediaView media = bubble(position);
                    return onMain(() -> media.getBackground() == null);
                });
                MediaView media = bubble(position);
                assertEquals("bubble " + i, expected[i], (int) onMain(media::getMediaType));
            }
            // The broken picture keeps its grey square, with the error mark in it.
            SystemClock.sleep(2000);
            MediaView broken = bubble(4);
            assertTrue(onMain(() -> broken.getBackground() instanceof ColorDrawable));
            screenshot("conversation-bottom");
            bubble(0);
            screenshot("conversation-top");
        }
    }

    @Test
    public void aTappedVideoOpensFullScreenAndPlays() throws Exception {
        try (ActivityScenario<MessageActivity> scenario = open()) {
            await(() -> {
                MediaView media = bubble(3);
                return onMain(media::getMediaType) == MediaView.VIDEO;
            });
            MediaView video = bubble(3);
            getInstrumentation().runOnMainSync(video::performClick);
            MediaView full = awaitFullScreen();
            await(() -> onMain(() -> full.isPlaying() && full.getMediaType() == MediaView.VIDEO));
            SystemClock.sleep(1500);
            screenshot("video-full-screen");
            // A tap pauses it.
            getInstrumentation().runOnMainSync(full::performClick);
            assertTrue(onMain(() -> !full.isPlaying()));
            getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        }
    }

    @Test
    public void aTappedPictureOpensFullScreen() throws Exception {
        try (ActivityScenario<MessageActivity> scenario = open()) {
            MediaView picture = bubble(0);
            getInstrumentation().runOnMainSync(picture::performClick);
            MediaView full = awaitFullScreen();
            await(() -> onMain(() -> full.getMediaType() == MediaView.PICTURE));
            SystemClock.sleep(1000);
            screenshot("picture-full-screen");
            getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        }
    }

    @Test
    public void aHeldBubbleSelectsItsMessageAndTheRestStayAsTheyAre() throws Exception {
        try (ActivityScenario<MessageActivity> scenario = open()) {
            bubble(4);
            // The bubbles on screen, once the pictures among them have shown.
            Map<Integer, MediaView> before = new HashMap<>();
            await(() -> {
                before.clear();
                for (int i = 0; i < 4; i++) {
                    MediaView media = shown(i);
                    if (media == null) {
                        continue;
                    }
                    if (!onMain(() -> media.getBackground() == null)) {
                        return false;
                    }
                    before.put(i, media);
                }
                return before.containsKey(2);
            });

            getInstrumentation().runOnMainSync(before.get(2)::performLongClick);
            await(() -> {
                MediaView media = shown(2);
                return media != null && onMain(media::getLayerType) == View.LAYER_TYPE_HARDWARE;
            });
            assertUnchanged(before);
            screenshot("selected");

            getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(() -> {
                MediaView media = shown(2);
                return media != null && onMain(media::getLayerType) == View.LAYER_TYPE_NONE;
            });
            assertUnchanged(before);
        }
    }

    /** Each bubble still shows its picture in the same view, so nothing was loaded again. */
    private void assertUnchanged(Map<Integer, MediaView> before) {
        for (Map.Entry<Integer, MediaView> entry : before.entrySet()) {
            MediaView media = shown(entry.getKey());
            assertSame("bubble " + entry.getKey(), entry.getValue(), media);
            assertTrue("bubble " + entry.getKey(), onMain(() -> media.getBackground() == null));
        }
    }

    /** The MediaView of the message at a position, if it's on screen. */
    @Nullable
    private MediaView shown(int position) {
        return onMain(() -> {
            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
            return holder instanceof MessageAdapter.AttachmentViewHolder && holder.itemView.isShown()
                    ? holder.itemView.findViewById(R.id.image) : null;
        });
    }

    @Test
    public void aPictureScrolledAwayAndBackShowsAgain() throws Exception {
        try (ActivityScenario<MessageActivity> scenario = open()) {
            await(() -> {
                MediaView media = bubble(0);
                return onMain(() -> media.getBackground() == null);
            });
            bubble(4);
            await(() -> shown(0) == null);

            long start = SystemClock.uptimeMillis();
            MediaView media = bubble(0);
            screenshot("scrolled-back");
            long until = start + TIMEOUT_MILLIS;
            while (!onMain(() -> drawsAPicture(media))) {
                assertTrue("The picture never came back", SystemClock.uptimeMillis() < until);
                SystemClock.sleep(8);
            }
            Log.i("MmsMediaDeviceTest", "Picture back after "
                    + (SystemClock.uptimeMillis() - start) + " ms");
            screenshot("scrolled-back-shown");
        }
    }

    /** Whether the view draws something opaque at its centre, as a picture would. */
    private static boolean drawsAPicture(View view) {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return Color.alpha(bitmap.getPixel(view.getWidth() / 2, view.getHeight() / 2)) == 255;
    }

    private ActivityScenario<MessageActivity> open() {
        Intent intent = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD_ID, Long.toString(thread));
        ActivityScenario<MessageActivity> scenario = ActivityScenario.launch(intent);
        getInstrumentation().waitForIdleSync();
        scenario.onActivity(activity -> list = activity.findViewById(R.id.list));
        return scenario;
    }

    /** The MediaView of the message at a position, scrolled into view. */
    private MediaView bubble(int position) {
        getInstrumentation().runOnMainSync(() -> list.scrollToPosition(position));
        getInstrumentation().waitForIdleSync();
        return onMain(() -> {
            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
            assertTrue(String.valueOf(holder), holder instanceof MessageAdapter.AttachmentViewHolder);
            return holder.itemView.findViewById(R.id.image);
        });
    }

    /** The full-screen MediaView, once MediaActivity is in front. */
    private static MediaView awaitFullScreen() throws Exception {
        AtomicReference<MediaView> media = new AtomicReference<>();
        await(() -> {
            getInstrumentation().runOnMainSync(() -> {
                for (Activity activity : ActivityLifecycleMonitorRegistry.getInstance()
                        .getActivitiesInStage(Stage.RESUMED)) {
                    if (activity instanceof MediaActivity) {
                        media.set(activity.findViewById(R.id.media));
                    }
                }
            });
            return media.get() != null;
        });
        return media.get();
    }

    /** Stores an MMS with one part in the conversation, as received or as sent. */
    private void store(boolean sent, String contentType, byte[] data, long date) {
        MultimediaMessagePdu pdu = sent ? new SendReq() : new RetrieveConf();
        if (sent) {
            pdu.addTo(new EncodedStringValue(ADDRESS));
        } else {
            pdu.setFrom(new EncodedStringValue(ADDRESS));
        }
        pdu.setDate(date);
        PduPart part = new PduPart();
        part.setContentType(contentType.getBytes(StandardCharsets.US_ASCII));
        part.setData(data);
        PduBody body = new PduBody();
        body.addPart(part);
        pdu.setBody(body);
        Uri folder = sent ? Telephony.Mms.Sent.CONTENT_URI : Telephony.Mms.Inbox.CONTENT_URI;
        try {
            Uri uri = PduPersister.getPduPersister(context).persist(pdu, folder, true, false, null);
            assertNotNull(uri);
            stored.add(uri);
        } catch (Exception e) {
            throw new AssertionError("Failed to store a " + contentType + " message", e);
        }
    }

    private static byte[] asset(String name) throws IOException {
        try (InputStream in = getInstrumentation().getContext().getAssets().open(name);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int read; (read = in.read(buffer)) != -1; ) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static <T> T onMain(Callable<T> callable) {
        AtomicReference<T> result = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> {
            try {
                result.set(callable.call());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        return result.get();
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long until = SystemClock.uptimeMillis() + TIMEOUT_MILLIS;
        while (!condition.call()) {
            if (SystemClock.uptimeMillis() > until) {
                throw new AssertionError("Timed out");
            }
            SystemClock.sleep(100);
        }
    }

    private static void screenshot(String name) {
        if (!"true".equals(getArguments().getString("screenshots"))) {
            return;
        }
        getInstrumentation().waitForIdleSync();
        Bitmap bitmap = getInstrumentation().getUiAutomation().takeScreenshot();
        File directory = getInstrumentation().getTargetContext().getExternalFilesDir("screenshots");
        try (FileOutputStream output = new FileOutputStream(new File(directory, "mms-" + name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (IOException e) {
            throw new AssertionError("Failed to save " + name, e);
        }
    }
}
