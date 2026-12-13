package com.xlythe.sms;

import android.Manifest;
import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;

import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowRoleManager;

/** Gives the app what its screens need to open: permissions, a phone, the SMS role and empty message stores. */
final class TelephonyTestSetup {
    private TelephonyTestSetup() {}

    /** Sets up the app and returns the roles, so a test can take the SMS role away. */
    static ShadowRoleManager install(Application context) {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
                Manifest.permission.RECEIVE_MMS, Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.POST_NOTIFICATIONS);
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        packages.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            register(context, authority, new NoMessages());
        }
        // Older devices ask Telephony.Sms for the default app instead.
        if (Build.VERSION.SDK_INT < 29) return null;
        ShadowRoleManager roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        return roles;
    }

    static void register(Application context, String authority, ContentProvider provider) {
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
    }

    /** A telephony provider without any messages. */
    static final class NoMessages extends ContentProvider {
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
