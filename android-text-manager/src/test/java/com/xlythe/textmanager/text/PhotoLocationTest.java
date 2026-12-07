package com.xlythe.textmanager.text;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.exifinterface.media.ExifInterface;

import com.xlythe.textmanager.text.pdu.PduPart;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A photo keeps where it was taken when Fetch reads and sends it. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, manifest = Config.NONE)
public class PhotoLocationTest {
    /** Synthetic coordinates in the open ocean, so no real place is named. */
    private static final double LATITUDE = 12.3456;

    private static final double LONGITUDE = -45.6789;

    private final Context context = RuntimeEnvironment.getApplication();

    private final List<File> files = new ArrayList<>();

    @After
    public void deleteFiles() {
        for (File file : files) file.delete();
    }

    @Test
    public void aResizedPhotoKeepsItsLocation() throws Exception {
        File photo = photo(1280, 960, Bitmap.CompressFormat.JPEG, true);
        byte[] sent = send(Uri.fromFile(photo));
        assertTrue("The photo is resized to the carrier's 640x480", width(sent) <= 640);
        assertLocation(sent);
    }

    @Test
    public void aResizedTransparentImageKeepsItsLocation() throws Exception {
        File photo = photo(1280, 960, Bitmap.CompressFormat.PNG, true);
        byte[] sent = send(Uri.fromFile(photo));
        assertTrue("The image is resized to the carrier's 640x480", width(sent) <= 640);
        assertLocation(sent);
    }

    @Test
    public void aPhotoThatFitsIsSentWithItsLocation() throws Exception {
        File photo = photo(320, 240, Bitmap.CompressFormat.JPEG, true);
        byte[] sent = send(Uri.fromFile(photo));
        assertArrayEquals(read(photo), sent);
        assertLocation(sent);
    }

    @Test
    public void aResizedPhotoWithoutALocationGainsNone() throws Exception {
        File photo = photo(1280, 960, Bitmap.CompressFormat.JPEG, false);
        byte[] sent = send(Uri.fromFile(photo));
        assertNull(new ExifInterface(new ByteArrayInputStream(sent)).getLatLong());
    }

    @Test
    @Config(sdk = 29)
    public void android10ReadsTheOriginalPhotoWhenAllowedItsLocation() throws Exception {
        allowLocation();
        MediaProvider media = media(false);
        readAll(new ImageAttachment(MediaProvider.PHOTO));
        assertEquals(Collections.singletonList(MediaStore.setRequireOriginal(MediaProvider.PHOTO)), media.opened);
    }

    @Test
    @Config(sdk = 29)
    public void withoutTheLocationPermissionThePhotoIsReadAsShared() throws Exception {
        MediaProvider media = media(false);
        readAll(new ImageAttachment(MediaProvider.PHOTO));
        assertEquals(Collections.singletonList(MediaProvider.PHOTO), media.opened);
    }

    @Test
    @Config(sdk = 28)
    public void android9ReadsThePhotoAsShared() throws Exception {
        MediaProvider media = media(false);
        readAll(new ImageAttachment(MediaProvider.PHOTO));
        assertEquals(Collections.singletonList(MediaProvider.PHOTO), media.opened);
    }

    @Test
    @Config(sdk = 29)
    public void aRefusedOriginalFallsBackToTheSharedPhoto() throws Exception {
        allowLocation();
        MediaProvider media = media(true);
        assertArrayEquals(read(media.photo), readAll(new ImageAttachment(MediaProvider.PHOTO)));
        assertEquals(MediaProvider.PHOTO, media.opened.get(media.opened.size() - 1));
    }

    @Test
    public void otherAppsMediaIsReadAsShared() throws Exception {
        allowLocation();
        MediaProvider files = register("com.example.files", new MediaProvider(photo(16, 12, Bitmap.CompressFormat.JPEG, true), false));
        Uri shared = Uri.parse("content://com.example.files/photo.jpg");
        readAll(new ImageAttachment(shared));
        assertEquals(Collections.singletonList(shared), files.opened);
    }

    private static void allowLocation() {
        // shadowOf(Application) names framework classes compileSdk 37 no longer ships.
        ShadowApplication application = Shadow.extract(RuntimeEnvironment.getApplication());
        application.grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION);
    }

    /** Prepares the photo for the default carrier limits and returns the bytes that go out. */
    private byte[] send(Uri uri) throws IOException {
        MmsMedia media = new MmsMedia(null);
        MmsMedia.Item item = new MmsMedia.Item(context, new ImageAttachment(uri), new PduPart());
        media.prepare(context, Collections.singletonList(item), media.maxBytes);
        assertNotNull(item.part.getData());
        return item.part.getData();
    }

    private File photo(int width, int height, Bitmap.CompressFormat format, boolean located) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        // A gradient keeps the encoder honest; a flat fill would compress to almost nothing.
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int alpha = format == Bitmap.CompressFormat.PNG ? 128 + (x % 128) : 255;
                bitmap.setPixel(x, y, Color.argb(alpha, x % 256, y % 256, (x * y) % 256));
            }
        }
        File file = File.createTempFile("located-", format == Bitmap.CompressFormat.PNG ? ".png" : ".jpg", context.getCacheDir());
        files.add(file);
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(format, 90, out));
        }
        bitmap.recycle();
        if (located) {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            exif.setLatLong(LATITUDE, LONGITUDE);
            exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "120/1");
            exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, "0");
            exif.saveAttributes();
        }
        return file;
    }

    private static void assertLocation(byte[] image) throws IOException {
        ExifInterface exif = new ExifInterface(new ByteArrayInputStream(image));
        double[] location = exif.getLatLong();
        assertNotNull("The sent image has no location", location);
        assertEquals(LATITUDE, location[0], 1e-4);
        assertEquals(LONGITUDE, location[1], 1e-4);
        assertEquals(120, exif.getAltitude(0), 1e-6);
    }

    private static int width(byte[] image) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, bounds);
        return bounds.outWidth;
    }

    private MediaProvider media(boolean refuseOriginals) throws IOException {
        return register(MediaStore.AUTHORITY, new MediaProvider(photo(16, 12, Bitmap.CompressFormat.JPEG, true), refuseOriginals));
    }

    private MediaProvider register(String authority, MediaProvider provider) {
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
        return provider;
    }

    private byte[] readAll(Attachment attachment) throws IOException {
        try (InputStream in = attachment.asStream(context)) {
            return readAll(in);
        }
    }

    private static byte[] read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return readAll(in);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    /** Serves one photo and records which URIs were opened, as the media provider would. */
    private static final class MediaProvider extends ContentProvider {
        static final Uri PHOTO = Uri.parse("content://media/external/images/media/7");

        /** The photo every URI opens. */
        final File photo;

        /** Whether asking for the original fails, as it does for media the provider can't unredact. */
        final boolean refuseOriginals;

        /** Every URI opened, in order. */
        final List<Uri> opened = new ArrayList<>();

        MediaProvider(File photo, boolean refuseOriginals) {
            this.photo = photo;
            this.refuseOriginals = refuseOriginals;
        }

        @Override
        public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            opened.add(uri);
            if (refuseOriginals && uri.getQueryParameter("requireOriginal") != null) {
                throw new UnsupportedOperationException("No original for this media");
            }
            return ParcelFileDescriptor.open(photo, ParcelFileDescriptor.MODE_READ_ONLY);
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            return null;
        }

        @Override
        public String getType(Uri uri) {
            return "image/jpeg";
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int delete(Uri uri, String selection, String[] selectionArgs) {
            return 0;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            return 0;
        }
    }
}
