package com.xlythe.sms.fragment;

import android.Manifest;
import android.app.Application;
import android.database.MatrixCursor;
import android.os.Build;
import android.provider.MediaStore;

import com.xlythe.sms.adapter.AttachmentAdapter;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
public class GalleryAccessTest {
    @Test
    public void requestsLocationWithReadAccessOnSupportedVersions() {
        List<String> request = Arrays.asList(GalleryFragment.mediaPermissions());
        assertEquals(Build.VERSION.SDK_INT >= 29, request.contains(Manifest.permission.ACCESS_MEDIA_LOCATION));
        assertEquals(Build.VERSION.SDK_INT >= 33, request.contains(Manifest.permission.READ_MEDIA_IMAGES));
        assertEquals(Build.VERSION.SDK_INT >= 34, request.contains(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED));
        assertEquals(Build.VERSION.SDK_INT < 33, request.contains(Manifest.permission.READ_EXTERNAL_STORAGE));
    }

    @Test
    @Config(minSdk = 34)
    public void selectedAccessWithoutFullLibrary() {
        Application app = RuntimeEnvironment.getApplication();
        assertFalse(GalleryFragment.hasGalleryAccess(app));
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        assertTrue(GalleryFragment.hasGalleryAccess(app));
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        assertFalse(GalleryFragment.hasGalleryAccess(app));
    }

    @Test
    @Config(minSdk = 33)
    public void oneMediaTypeSuffices() {
        Application app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        assertTrue(GalleryFragment.hasGalleryAccess(app));
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VIDEO);
        assertTrue(GalleryFragment.hasGalleryAccess(app));
    }

    @Test
    public void contentUrisUseTheMediaCollectionAndLongId() {
        try (MatrixCursor cursor = new MatrixCursor(new String[]{"_id", "media_type"})) {
            cursor.addRow(new Object[]{42L, MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE});
            cursor.addRow(new Object[]{4000000000L, MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO});
            cursor.moveToFirst();
            assertEquals("content://media/external/images/media/42", AttachmentAdapter.getMediaUri(cursor).toString());
            cursor.moveToNext();
            assertEquals("content://media/external/video/media/4000000000", AttachmentAdapter.getMediaUri(cursor).toString());
        }
    }
}
