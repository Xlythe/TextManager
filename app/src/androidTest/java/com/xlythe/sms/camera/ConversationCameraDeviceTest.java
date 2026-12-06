package com.xlythe.sms.camera;

import static androidx.test.platform.app.InstrumentationRegistry.getArguments;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.Manifest;
import android.app.Activity;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Telephony;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.xlythe.sms.MessageActivity;
import com.xlythe.sms.R;
import com.xlythe.sms.fragment.CameraFragment;
import com.xlythe.sms.fragment.ConversationCameraView;
import com.xlythe.textmanager.text.TextManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Drives the conversation's inline camera as a person does: open it, tap for a picture, hold for a
 * video, throw one away, rotate, and back out to the keyboard. Every capture must reach the thread
 * as an MMS, and none may reach the gallery. Fetch must be the default SMS app.
 *
 * <p>With {@code -e screenshots true}, screenshots go to the app's external files folder.</p>
 */
@RunWith(AndroidJUnit4.class)
public class ConversationCameraDeviceTest {
    private static final long TIMEOUT_MILLIS = 30_000;
    private static final String ADDRESS = "+12025550149";
    /** The panel's CameraView, whose id the library declares. */
    private static final int CAMERA = com.xlythe.view.camera.R.id.camera;
    /** The library's confirm button, which the app's layout places but doesn't declare. */
    private static final int CONFIRM = com.xlythe.view.camera.R.id.confirm;

    private Context mContext;
    private long mThreadId;
    private Uri mFixture;
    private int mGalleryItemsBefore;

    @Before
    public void setUp() {
        mContext = getInstrumentation().getTargetContext();
        UiAutomation automation = getInstrumentation().getUiAutomation();
        for (String permission : new String[] {Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS,
                Manifest.permission.READ_PHONE_STATE, Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.READ_EXTERNAL_STORAGE}) {
            try {
                automation.grantRuntimePermission(mContext.getPackageName(), permission);
            } catch (RuntimeException notHere) {
                // Not a runtime permission at this API level, or not declared.
            }
        }
        assertTrue("Set Fetch as the default SMS app on the test emulator",
                TextManager.getInstance(mContext).isDefaultSmsPackage());
        mThreadId = Telephony.Threads.getOrCreateThreadId(mContext, ADDRESS);
        ContentValues values = new ContentValues();
        values.put(Telephony.Sms.ADDRESS, ADDRESS);
        values.put(Telephony.Sms.BODY, "Send me a picture of it?");
        values.put(Telephony.Sms.DATE, System.currentTimeMillis());
        values.put(Telephony.Sms.THREAD_ID, mThreadId);
        values.put(Telephony.Sms.READ, 1);
        mFixture = mContext.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, values);
        assertNotNull(mFixture);
        mGalleryItemsBefore = galleryItems();
    }

    @After
    public void tearDown() {
        mContext.getContentResolver().delete(
                Uri.parse("content://mms-sms/conversations/" + mThreadId), null, null);
    }

    @Test
    public void picturesAndVideosReachTheThread() throws Exception {
        Intent intent = new Intent(mContext, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD_ID, Long.toString(mThreadId));
        try (ActivityScenario<MessageActivity> scenario = ActivityScenario.launch(intent)) {
            openCamera();
            screenshot("camera-open");

            // A tap takes a picture, which waits to be confirmed.
            click(R.id.shutter);
            awaitVisible(CONFIRM);
            screenshot("photo-confirm");
            click(CONFIRM);
            awaitParts("image/", 1);

            // A picture thrown away sends nothing.
            awaitVisible(R.id.shutter);
            click(R.id.shutter);
            awaitVisible(R.id.cancel);
            click(R.id.cancel);
            awaitVisible(R.id.shutter);

            // A hold records until it is let go.
            hold(3000, () -> screenshot("recording"));
            awaitVisible(CONFIRM);
            click(CONFIRM);
            awaitParts("video/", 1);
            long length = durationMillis(parts("video/").get(0));
            // Recording starts once the press turns into a hold, and an emulator's recorder is slow to
            // start, so a three second press keeps a little over one second at worst.
            assertTrue("A three second hold recorded " + length + "ms",
                    length >= 1000 && length <= 4500);

            // A hold past the limit stops at ten seconds.
            awaitVisible(R.id.shutter);
            hold(12_500, null);
            awaitVisible(CONFIRM);
            click(CONFIRM);
            awaitParts("video/", 2);
            for (Uri video : parts("video/")) {
                long cappedLength = durationMillis(video);
                assertTrue("A held video ran " + cappedLength + "ms", cappedLength <= 10_600);
            }
            SystemClock.sleep(1500);
            screenshot("sent");
            assertEquals(1, parts("image/").size());

            // The camera comes back after a rotation and still sends.
            onActivity(activity ->
                    activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            openCamera();
            screenshot("camera-landscape");
            click(R.id.shutter);
            awaitVisible(CONFIRM);
            click(CONFIRM);
            awaitParts("image/", 2);
            onActivity(activity ->
                    activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            openCamera();
            screenshot("camera-portrait-again");

            // Back leaves the camera for the keyboard.
            getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(() -> cameraFragment() == null);
            onActivity(activity -> assertTrue(activity.findViewById(R.id.edit_text).isShown()));
            screenshot("keyboard");
        }
        assertEquals("A capture reached the gallery", mGalleryItemsBefore, galleryItems());
    }

    private void openCamera() throws Exception {
        getInstrumentation().waitForIdleSync();
        await(() -> {
            AtomicReference<Boolean> shown = new AtomicReference<>(false);
            getInstrumentation().runOnMainSync(() -> shown.set(currentActivity() != null));
            return shown.get();
        });
        if (cameraFragment() == null) {
            onActivity(activity -> activity.findViewById(R.id.camera_button).performClick());
        }
        await(() -> {
            AtomicReference<Boolean> open = new AtomicReference<>(false);
            onActivity(activity -> {
                Fragment fragment = cameraFragment(activity);
                if (fragment != null && fragment.getView() != null) {
                    ConversationCameraView camera = fragment.getView().findViewById(CAMERA);
                    open.set(camera != null && camera.isOpen());
                }
            });
            return open.get();
        });
        // Give the preview a moment to draw its first frames.
        SystemClock.sleep(1500);
    }

    private static Fragment cameraFragment() {
        AtomicReference<Fragment> result = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> {
            FragmentActivity activity = currentActivity();
            result.set(activity == null ? null : cameraFragment(activity));
        });
        return result.get();
    }

    /**
     * Runs on the main thread with the conversation on screen now, which a rotation replaces.
     */
    private static void onActivity(Consumer<MessageActivity> action) {
        getInstrumentation().runOnMainSync(() -> {
            MessageActivity activity = currentActivity();
            if (activity == null) {
                throw new AssertionError("No conversation is on screen");
            }
            action.accept(activity);
        });
    }

    /** The resumed conversation, or null between a rotation's two activities. */
    private static MessageActivity currentActivity() {
        for (Activity activity : ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)) {
            if (activity instanceof MessageActivity) {
                return (MessageActivity) activity;
            }
        }
        return null;
    }

    private static Fragment cameraFragment(FragmentActivity activity) {
        for (Fragment fragment : activity.getSupportFragmentManager().getFragments()) {
            if (fragment instanceof CameraFragment && fragment.isAdded()) {
                return fragment;
            }
        }
        return null;
    }

    private static void click(int id) {
        onActivity(activity -> {
            View view = cameraFragment(activity).requireView().findViewById(id);
            assertTrue(view.performClick());
        });
        getInstrumentation().waitForIdleSync();
    }

    /** Presses the shutter with real touches, holding it down for a while. */
    private static void hold(long millis,
            Runnable whileHeld) {
        int[] center = new int[2];
        onActivity(activity -> {
            View shutter = cameraFragment(activity).requireView().findViewById(R.id.shutter);
            int[] location = new int[2];
            shutter.getLocationOnScreen(location);
            center[0] = location[0] + shutter.getWidth() / 2;
            center[1] = location[1] + shutter.getHeight() / 2;
        });
        long down = SystemClock.uptimeMillis();
        touch(down, down, MotionEvent.ACTION_DOWN, center);
        long end = down + millis;
        boolean screenshotTaken = whileHeld == null;
        while (SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(200);
            touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, center);
            if (!screenshotTaken && SystemClock.uptimeMillis() - down > 2000) {
                whileHeld.run();
                screenshotTaken = true;
            }
        }
        touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, center);
        getInstrumentation().waitForIdleSync();
    }

    private static void touch(long downTime, long eventTime, int action, int[] point) {
        MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, point[0], point[1], 0);
        getInstrumentation().sendPointerSync(event);
        event.recycle();
    }

    private static void awaitVisible(int id)
            throws Exception {
        await(() -> {
            AtomicReference<Boolean> shown = new AtomicReference<>(false);
            onActivity(activity -> {
                Fragment fragment = cameraFragment(activity);
                if (fragment != null && fragment.getView() != null) {
                    View view = fragment.getView().findViewById(id);
                    shown.set(view != null && view.isShown());
                }
            });
            return shown.get();
        });
    }

    private void awaitParts(String contentType, int count) throws Exception {
        await(() -> parts(contentType).size() >= count);
        assertEquals(count, parts(contentType).size());
    }

    /** This thread's MMS parts whose content type starts with a prefix, oldest first. */
    private List<Uri> parts(String contentTypePrefix) {
        List<Uri> found = new ArrayList<>();
        try (Cursor messages = mContext.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                new String[] {Telephony.Mms._ID}, Telephony.Mms.THREAD_ID + "=?",
                new String[] {Long.toString(mThreadId)}, Telephony.Mms.DATE + " ASC")) {
            while (messages != null && messages.moveToNext()) {
                Uri partsUri = Uri.parse("content://mms/" + messages.getLong(0) + "/part");
                try (Cursor parts = mContext.getContentResolver().query(partsUri,
                        new String[] {Telephony.Mms.Part._ID, Telephony.Mms.Part.CONTENT_TYPE},
                        null, null, null)) {
                    while (parts != null && parts.moveToNext()) {
                        String type = parts.getString(1);
                        if (type != null && type.startsWith(contentTypePrefix)) {
                            found.add(Uri.parse("content://mms/part/" + parts.getLong(0)));
                        }
                    }
                }
            }
        }
        return found;
    }

    private long durationMillis(Uri video) throws Exception {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(mContext, video);
            return Long.parseLong(retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION));
        } finally {
            retriever.release();
        }
    }

    /** How many pictures and videos this app has put in the gallery. */
    private int galleryItems() {
        int count = 0;
        for (Uri collection : new Uri[] {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI}) {
            String selection = Build.VERSION.SDK_INT >= 29
                    ? MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=?" : null;
            String[] args = Build.VERSION.SDK_INT >= 29 ? new String[] {mContext.getPackageName()} : null;
            try (Cursor cursor = mContext.getContentResolver().query(
                    collection, new String[] {MediaStore.MediaColumns._ID}, selection, args, null)) {
                count += cursor == null ? 0 : cursor.getCount();
            }
        }
        return count;
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = SystemClock.uptimeMillis() + TIMEOUT_MILLIS;
        while (SystemClock.uptimeMillis() < deadline) {
            try {
                if (condition.call()) {
                    return;
                }
            } catch (AssertionError betweenActivities) {
                // A rotation is replacing the conversation; look again.
            }
            SystemClock.sleep(100);
        }
        fail("Timed out");
    }

    private static void screenshot(String name) {
        if (!"true".equals(getArguments().getString("screenshots"))) {
            return;
        }
        getInstrumentation().waitForIdleSync();
        Bitmap bitmap = getInstrumentation().getUiAutomation().takeScreenshot();
        File directory = getInstrumentation().getTargetContext().getExternalFilesDir("screenshots");
        try (FileOutputStream output = new FileOutputStream(new File(directory, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (java.io.IOException e) {
            throw new AssertionError("Failed to save " + name, e);
        }
    }
}
