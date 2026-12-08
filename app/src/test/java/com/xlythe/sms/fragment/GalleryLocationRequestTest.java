package com.xlythe.sms.fragment;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Looper;
import android.view.View;

import androidx.fragment.app.FragmentActivity;

import com.xlythe.sms.R;
import com.xlythe.textmanager.text.ShadowContact;
import com.xlythe.textmanager.text.Text;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

/**
 * The default SMS role grants the media permissions, so the gallery opens without asking for
 * anything. It must still ask for where photos were taken, or every photo is sent without it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class GalleryLocationRequestTest {
    // The application whose permissions the role granted.
    private final Application app = RuntimeEnvironment.getApplication();

    // The conversation screen hosting the gallery.
    private FragmentActivity activity;

    @Before
    public void setUp() {
        // As the default SMS role leaves them: photos and videos, but not their location.
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION);
        ActivityController<FragmentActivity> controller = Robolectric.buildActivity(FragmentActivity.class);
        controller.get().setTheme(R.style.AppTheme);
        activity = controller.setup().get();
    }

    @Test
    public void aGalleryTheRoleOpenedAsksForWherePhotosWereTaken() {
        open();

        ShadowActivity.PermissionsRequest request = shadowOf(activity).getLastRequestedPermission();
        assertNotNull("The gallery never asked for the photos' location", request);
        assertArrayEquals(new String[] {Manifest.permission.ACCESS_MEDIA_LOCATION}, request.requestedPermissions);
    }

    @Test
    public void aRefusalIsNotAskedAgainInALoop() {
        GalleryFragment gallery = open();
        ShadowActivity.PermissionsRequest first = shadowOf(activity).getLastRequestedPermission();

        // The answer refreshes the gallery, which must not ask again straight away.
        gallery.onRequestPermissionsResult(first.requestCode, first.requestedPermissions,
                new int[] {PackageManager.PERMISSION_DENIED});

        assertSame(first, shadowOf(activity).getLastRequestedPermission());
    }

    @Test
    public void aGrantedLocationIsNotAskedFor() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION);

        open();

        assertNull(shadowOf(activity).getLastRequestedPermission());
    }

    @Test
    public void withoutGalleryAccessTheGalleryAsksForTheMediaFirst() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_EXTERNAL_STORAGE);

        open();

        // The prompt on screen asks for the media and the location together, when tapped.
        assertNull(shadowOf(activity).getLastRequestedPermission());
        assertEquals(View.VISIBLE,
                activity.findViewById(R.id.layout_permissions).getVisibility());
    }

    @Test
    public void locationRefusedAlongsideTheMediaIsNotAskedForAgain() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_EXTERNAL_STORAGE);
        GalleryFragment gallery = open();
        activity.findViewById(R.id.request_permissions).performClick();
        ShadowActivity.PermissionsRequest media = shadowOf(activity).getLastRequestedPermission();

        // The user allows the photos but not where they were taken.
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        int[] results = new int[media.requestedPermissions.length];
        for (int i = 0; i < results.length; i++) {
            results[i] = Manifest.permission.ACCESS_MEDIA_LOCATION.equals(media.requestedPermissions[i])
                    ? PackageManager.PERMISSION_DENIED : PackageManager.PERMISSION_GRANTED;
        }
        gallery.onRequestPermissionsResult(media.requestCode, media.requestedPermissions, results);

        assertSame(media, shadowOf(activity).getLastRequestedPermission());
    }

    private GalleryFragment open() {
        Text conversation = new Text.Builder().addRecipient(ShadowContact.getInstance("+15550100190")).build();
        GalleryFragment gallery = GalleryFragment.newInstance(conversation, Color.BLUE);
        activity.getSupportFragmentManager().beginTransaction()
                .add(android.R.id.content, gallery).commitNow();
        shadowOf(Looper.getMainLooper()).idle();
        return gallery;
    }
}
