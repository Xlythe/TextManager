package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import android.widget.ImageView;

import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.view.camera.viewer.MediaView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** A message's picture or video opens full screen in a MediaView. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 26)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MediaActivityTest {
    // How long a wait for MediaView to work out a file lasts before it gives up.
    private static final long TIMEOUT_MILLIS = 5_000;

    // The application the file is written for.
    private final Application context = RuntimeEnvironment.getApplication();

    // The activity under test.
    private ActivityController<MediaActivity> controller;

    @After
    public void tearDown() {
        if (controller != null) {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void aPictureFillsTheScreenAsAPicture() throws IOException {
        Intent intent = new Intent(context, MediaActivity.class)
                .putExtra(MediaActivity.EXTRA_ATTACHMENT, new ImageAttachment(png("photo.png")));
        controller = Robolectric.buildActivity(MediaActivity.class, intent).setup();

        MediaView media = controller.get().findViewById(R.id.media);
        assertNotNull(media);
        assertEquals(View.VISIBLE, media.getVisibility());
        assertEquals(ImageView.ScaleType.FIT_CENTER, media.getScaleType());
        long until = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (media.getMediaType() != MediaView.PICTURE && System.currentTimeMillis() < until) {
            ShadowLooper.idleMainLooper();
            sleep();
        }
        assertEquals(MediaView.PICTURE, media.getMediaType());
        // Leaving pauses whatever plays; a picture has nothing to pause.
        controller.pause();
        assertFalse(media.isPlaying());
        controller.resume();
    }

    private Uri png(String name) throws IOException {
        File file = new File(context.getCacheDir(), name);
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        try (OutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return Uri.fromFile(file);
    }

    private static void sleep() {
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
