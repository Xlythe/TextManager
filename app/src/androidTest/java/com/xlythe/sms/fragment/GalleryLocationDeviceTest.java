package com.xlythe.sms.fragment;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.UiAutomation;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.exifinterface.media.ExifInterface;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;

import com.xlythe.sms.adapter.AttachmentAdapter;
import com.xlythe.textmanager.text.ImageAttachment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Reads a gallery photo the way an outgoing MMS does, and checks the bytes for the place the photo
 * was taken. A photo small enough for the carrier passes through unchanged, so whatever location
 * the media provider hands over goes out with it.
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29)
public class GalleryLocationDeviceTest {
    /** The latitude the test photo is tagged with. */
    private static final double LATITUDE = 37.4220;

    /** The longitude the test photo is tagged with. */
    private static final double LONGITUDE = -122.0841;

    /** How close a read coordinate must be to count as the original one. */
    private static final double SAME_PLACE = 1e-3;

    /** Fetch's context: the media provider decides what to redact by the reading app. */
    private Context context;

    /** The photo's name, new on every run so that a photo left by an aborted run can't stand in for it. */
    private String name;

    /** The photo in the shared Pictures folder. The shell writes it, so Fetch doesn't own it, as with any camera photo. */
    private File shared;

    @Before
    public void setUp() throws Exception {
        context = ApplicationProvider.getApplicationContext();
        UiAutomation automation = getInstrumentation().getUiAutomation();
        for (String permission : GalleryFragment.mediaPermissions()) {
            automation.grantRuntimePermission(context.getPackageName(), permission);
        }
        name = "fetch-media-location-" + System.currentTimeMillis() + ".jpg";
        File pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        shared = new File(pictures, name);
        // The shell can't read Fetch's own folders on every version, so Fetch stages the photo in
        // Pictures and the shell copies it to a file of its own.
        String stagedName = "staged-" + name;
        Uri staged = insertTaggedPhoto(stagedName);
        try {
            shell("cp " + new File(pictures, stagedName).getAbsolutePath() + " " + shared.getAbsolutePath());
        } finally {
            context.getContentResolver().delete(staged, null, null);
        }
    }

    @After
    public void tearDown() throws Exception {
        if (shared != null) {
            shell("rm -f " + shared.getAbsolutePath());
            scan(shared);
        }
    }

    @Test
    public void galleryPhotosReachMmsWithoutTheirLocation() throws Exception {
        scan(shared);
        Uri photo = galleryUri();
        ExifInterface exif;
        try (InputStream in = new ImageAttachment(photo).asStream(context)) {
            exif = new ExifInterface(in);
        }
        double[] latLong = exif.getLatLong();
        assertFalse("An MMS of " + photo + " carries " + Arrays.toString(latLong), isOriginalPlace(latLong));
    }

    private static boolean isOriginalPlace(double[] latLong) {
        return latLong != null
                && Math.abs(latLong[0] - LATITUDE) < SAME_PLACE
                && Math.abs(latLong[1] - LONGITUDE) < SAME_PLACE;
    }

    /** Finds the photo the way the gallery lists it. */
    private Uri galleryUri() {
        String[] projection = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
        };
        try (Cursor cursor = context.getContentResolver().query(MediaStore.Files.getContentUri("external"),
                projection, MediaStore.Files.FileColumns.DISPLAY_NAME + "=?", new String[] {name}, null)) {
            assertNotNull(cursor);
            assertEquals(1, cursor.getCount());
            cursor.moveToFirst();
            return AttachmentAdapter.getMediaUri(cursor);
        }
    }

    /** Saves a small photo tagged with the test location to Pictures, owned by Fetch. */
    private Uri insertTaggedPhoto(String displayName) throws IOException {
        File file = new File(context.getCacheDir(), displayName);
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        try (OutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out));
        } finally {
            bitmap.recycle();
        }
        ExifInterface exif = new ExifInterface(file.getAbsolutePath());
        exif.setLatLong(LATITUDE, LONGITUDE);
        exif.saveAttributes();
        try (InputStream in = new FileInputStream(file)) {
            assertTrue("The test photo lost its location", isOriginalPlace(new ExifInterface(in).getLatLong()));
        }

        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, displayName);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES);
        ContentResolver resolver = context.getContentResolver();
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        assertNotNull(uri);
        try (InputStream in = new FileInputStream(file); OutputStream out = resolver.openOutputStream(uri)) {
            assertNotNull(out);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } finally {
            assertTrue(file.delete());
        }
        return uri;
    }

    private void scan(File file) throws InterruptedException {
        CountDownLatch scanned = new CountDownLatch(1);
        MediaScannerConnection.scanFile(context, new String[] {file.getAbsolutePath()}, null,
                (path, uri) -> scanned.countDown());
        assertTrue("The media scanner never answered", scanned.await(30, TimeUnit.SECONDS));
    }

    private static void shell(String command) throws IOException {
        ParcelFileDescriptor output = getInstrumentation().getUiAutomation().executeShellCommand(command);
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(output)) {
            byte[] buffer = new byte[1024];
            while (in.read(buffer) != -1) {
                // Reading to the end waits for the command to finish.
            }
        }
    }
}
