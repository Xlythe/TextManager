package com.xlythe.sms;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.xlythe.textmanager.text.ImageAttachment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.file.Files;
import java.util.Random;

@RunWith(RobolectricTestRunner.class)
public class AttachmentSaverTest {
    @Test
    public void thePhotoKeepsItsOriginalNameAndBytesAfterRotation() throws Exception {
        try (ActivityController<SaverActivity> controller = Robolectric.buildActivity(SaverActivity.class).setup()) {
            SaverActivity activity = controller.get();
            File source = new File(activity.getCacheDir(), "picture.png");
            byte[] original = new byte[96 * 1024];
            new Random(42).nextBytes(original);
            Files.write(source.toPath(), original);
            activity.saver.chooseDestination(new ImageAttachment(Uri.fromFile(source)));

            ShadowActivity.IntentForResult request = shadowOf(activity).getNextStartedActivityForResult();
            assertNotNull(request);
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.getAction());
            assertEquals("image/png", request.intent.getType());
            assertEquals("picture.png", request.intent.getStringExtra(Intent.EXTRA_TITLE));

            controller.recreate();
            File destination = new File(activity.getCacheDir(), "saved-picture.png");
            Intent saved = new Intent().setData(Uri.fromFile(destination));
            assertTrue(controller.get().getActivityResultRegistry().dispatchResult(
                    request.requestCode, Activity.RESULT_OK, saved));

            for (int poll = 0; poll < 250 && destination.length() != original.length; poll++) {
                ShadowLooper.idleMainLooper();
                Thread.sleep(20);
            }
            assertArrayEquals(original, Files.readAllBytes(destination.toPath()));
        }
    }

    @Test
    public void cancellingTheFilePickerClearsThePendingSave() {
        try (ActivityController<SaverActivity> controller = Robolectric.buildActivity(SaverActivity.class).setup()) {
            SaverActivity activity = controller.get();
            ImageAttachment photo = new ImageAttachment(Uri.fromFile(new File(activity.getCacheDir(), "photo.png")));
            activity.saver.chooseDestination(photo);
            ShadowActivity.IntentForResult request = shadowOf(activity).getNextStartedActivityForResult();
            assertNotNull(request);
            activity.saver.chooseDestination(photo);
            assertNull(shadowOf(activity).getNextStartedActivityForResult());

            File cancelled = new File(activity.getCacheDir(), "cancelled.png");
            Intent result = new Intent().setData(Uri.fromFile(cancelled));
            assertTrue(activity.getActivityResultRegistry().dispatchResult(
                    request.requestCode, Activity.RESULT_CANCELED, result));
            ShadowLooper.idleMainLooper();
            assertFalse(cancelled.exists());
            activity.saver.chooseDestination(photo);
            assertNotNull(shadowOf(activity).getNextStartedActivityForResult());
        }
    }

    public static class SaverActivity extends AppCompatActivity {
        private AttachmentSaver saver;

        @Override
        protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme);
            super.onCreate(state);
            saver = new AttachmentSaver(this);
        }
    }
}
