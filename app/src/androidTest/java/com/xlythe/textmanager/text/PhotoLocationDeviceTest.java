package com.xlythe.textmanager.text;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.exifinterface.media.ExifInterface;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;

import com.xlythe.sms.adapter.AttachmentAdapter;
import com.xlythe.textmanager.text.pdu.PduBody;
import com.xlythe.textmanager.text.pdu.PduParser;
import com.xlythe.textmanager.text.pdu.PduPart;
import com.xlythe.textmanager.text.pdu.SendReq;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Sends a gallery photo someone else took through the MMS pipeline and reads where it was taken
 * back out of the encoded message, both when the photo fits the carrier as-is and when Fetch has
 * to shrink it.
 */
@RunWith(AndroidJUnit4.class)
public class PhotoLocationDeviceTest {
    /** Synthetic coordinates in the open ocean, so no real place is named. */
    private static final double LATITUDE = 12.3456;

    private static final double LONGITUDE = -45.6789;

    /** The gallery permissions Fetch asks for on this version of Android. */
    @Rule
    public final GrantPermissionRule permissions = GrantPermissionRule.grant(galleryPermissions());

    /** Fetch's context: the media provider decides what to redact by the reading app. */
    private final Context context = ApplicationProvider.getApplicationContext();

    /** Every photo put in the shared Pictures folder, removed after each test. */
    private final List<File> shared = new ArrayList<>();

    @After
    public void removePhotos() throws Exception {
        for (File file : shared) {
            shell("rm -f " + file.getAbsolutePath());
            scan(file);
        }
    }

    @Test
    public void aGalleryPhotoThatFitsIsSentWithItsLocation() throws Exception {
        byte[] sent = send(galleryPhoto(320, 240));
        assertEquals("The photo is sent as it is", 320, width(sent));
        assertLocation(sent);
    }

    @Test
    public void aShrunkGalleryPhotoIsSentWithItsLocation() throws Exception {
        byte[] sent = send(galleryPhoto(1600, 1200));
        assertTrue("The photo is shrunk to the carrier's 640x480", width(sent) <= 640);
        assertLocation(sent);
    }

    private static String[] galleryPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[] {
                    Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.ACCESS_MEDIA_LOCATION,
            };
        } else if (Build.VERSION.SDK_INT >= 29) {
            return new String[] {
                    Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION,
            };
        }
        // Before Android 10 the test writes the photo straight into Pictures.
        return new String[] {
                Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE,
        };
    }

    /** Builds an MMS with the photo for a 300 KB, 640x480 carrier and returns the image as it goes out. */
    private byte[] send(Uri photo) {
        Bundle config = new Bundle();
        config.putInt("maxMessageSize", 300 * 1024);
        config.putInt("maxImageWidth", 640);
        config.putInt("maxImageHeight", 480);
        Text text = new Text.Builder().addRecipient(new Contact("+12025550147"))
                .attach(new ImageAttachment(photo)).message("Here").build();
        text.getSendRequest(context, null, false, false, new MmsMedia(config));
        SendReq sent = (SendReq) new PduParser(text.getByteData(), true).parse();
        assertNotNull("The encoded MMS doesn't parse", sent);
        PduBody body = sent.getBody();
        for (int i = 0; i < body.getPartsNum(); i++) {
            PduPart part = body.getPart(i);
            if (new String(part.getContentType(), StandardCharsets.US_ASCII).startsWith("image/")) return part.getData();
        }
        throw new AssertionError("The encoded MMS has no image");
    }

    /**
     * Puts a photo tagged with the test location in Pictures, owned by the shell rather than by
     * Fetch, as any camera photo is, and returns the URI the gallery lists it under.
     */
    private Uri galleryPhoto(int width, int height) throws Exception {
        String name = "fetch-location-" + System.currentTimeMillis() + "-" + width + ".jpg";
        File pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        File photo = new File(pictures, name);
        File tagged = taggedPhoto(width, height);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                // The shell can't read Fetch's own folders, so Fetch stages the photo in Pictures
                // and the shell copies it to a file of its own.
                Uri staged = insert("staged-" + name, tagged);
                try {
                    shared.add(photo);
                    shell("cp " + new File(pictures, "staged-" + name).getAbsolutePath() + " " + photo.getAbsolutePath());
                } finally {
                    context.getContentResolver().delete(staged, null, null);
                }
            } else {
                assertTrue(pictures.isDirectory() || pictures.mkdirs());
                shared.add(photo);
                copy(tagged, photo);
            }
        } finally {
            assertTrue(tagged.delete());
        }
        scan(photo);
        return galleryUri(photo);
    }

    /** A noisy photo, so it can't be squeezed under the carrier limit without shrinking it. */
    private File taggedPhoto(int width, int height) throws IOException {
        File file = File.createTempFile("tagged-", ".jpg", context.getCacheDir());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[width * height];
        Random noise = new Random(42);
        for (int i = 0; i < pixels.length; i++) pixels[i] = noise.nextInt() | 0xff000000;
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        try (OutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out));
        } finally {
            bitmap.recycle();
        }
        ExifInterface exif = new ExifInterface(file.getAbsolutePath());
        exif.setLatLong(LATITUDE, LONGITUDE);
        exif.saveAttributes();
        try (InputStream in = new FileInputStream(file)) {
            assertLocation(new ExifInterface(in));
        }
        return file;
    }

    private Uri insert(String displayName, File source) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, displayName);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES);
        ContentResolver resolver = context.getContentResolver();
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        assertNotNull(uri);
        try (InputStream in = new FileInputStream(source); OutputStream out = resolver.openOutputStream(uri)) {
            assertNotNull(out);
            copy(in, out);
        }
        return uri;
    }

    /** Finds the photo the way the gallery lists it. */
    @SuppressWarnings("deprecation") // DATA is the only way to name a file before Android 10.
    private Uri galleryUri(File photo) {
        String[] projection = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
        };
        String selection = Build.VERSION.SDK_INT >= 29
                ? MediaStore.Files.FileColumns.DISPLAY_NAME + "=?" : MediaStore.Files.FileColumns.DATA + "=?";
        String argument = Build.VERSION.SDK_INT >= 29 ? photo.getName() : photo.getAbsolutePath();
        try (Cursor cursor = context.getContentResolver().query(MediaStore.Files.getContentUri("external"),
                projection, selection, new String[] {argument}, null)) {
            assertNotNull(cursor);
            assertEquals(1, cursor.getCount());
            cursor.moveToFirst();
            return AttachmentAdapter.getMediaUri(cursor);
        }
    }

    private static void assertLocation(byte[] image) throws IOException {
        assertLocation(new ExifInterface(new ByteArrayInputStream(image)));
    }

    private static void assertLocation(ExifInterface exif) {
        double[] location = exif.getLatLong();
        assertNotNull("The photo has no location", location);
        assertEquals(Arrays.toString(location), LATITUDE, location[0], 1e-4);
        assertEquals(Arrays.toString(location), LONGITUDE, location[1], 1e-4);
    }

    private static int width(byte[] image) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, bounds);
        return bounds.outWidth;
    }

    private static void copy(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            copy(in, out);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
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
