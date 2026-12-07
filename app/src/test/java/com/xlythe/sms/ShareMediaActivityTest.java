package com.xlythe.sms;

import static org.junit.Assert.assertEquals;

import android.Manifest;
import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowRoleManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Another app picks what a share points at; Fetch must not read its own private files for it. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class ShareMediaActivityTest {
    /** The application the activity runs in; it holds the permissions and providers set up below. */
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
                Manifest.permission.RECEIVE_MMS, Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.POST_NOTIFICATIONS);
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        packages.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        ShadowRoleManager roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            NoConversations provider = new NoConversations();
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @Test
    public void aSharedFileFromFetchsPrivateStorageIsNotShown() throws IOException {
        File photo = new File(context.getFilesDir(), "private.png");
        try (FileOutputStream out = new FileOutputStream(photo)) {
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out);
        }

        assertEquals(View.GONE, mediaVisibility(Uri.fromFile(photo)));
    }

    @Test
    public void aSharedGalleryPhotoIsShown() {
        assertEquals(View.VISIBLE, mediaVisibility(Uri.parse("content://media/external/images/media/7")));
    }

    private int mediaVisibility(Uri stream) {
        Intent share = new Intent(context, ShareMediaActivity.class)
                .setAction(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, stream);
        ActivityController<ShareMediaActivity> controller = Robolectric.buildActivity(ShareMediaActivity.class, share)
                .setup();
        try {
            return controller.get().findViewById(R.id.media).getVisibility();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /** A telephony provider without any conversations. */
    public static final class NoConversations extends ContentProvider {
        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            return new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            return 0;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            return 0;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }
    }
}
