package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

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
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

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

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class MainActivityTest {
    // The application the activity runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // Makes Fetch the default SMS app, and lets a test take that away and give it back.
    private ShadowRoleManager roles;

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
                Manifest.permission.RECEIVE_MMS, Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.POST_NOTIFICATIONS);
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        packages.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        roles = Shadow.extract(context.getSystemService(RoleManager.class));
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
    public void returningToTheListKeepsItsAdapterAndDecorations() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        RecyclerView list = controller.get().findViewById(R.id.list);
        RecyclerView.Adapter<?> adapter = list.getAdapter();
        int decorations = list.getItemDecorationCount();

        // Opening a conversation and coming back.
        controller.pause().stop().restart().start().resume();

        assertSame(adapter, list.getAdapter());
        assertEquals(decorations, list.getItemDecorationCount());
        controller.pause().stop().destroy();
    }

    @Test
    public void becomingTheDefaultAppOutsideTheListHidesItsPrompt() {
        roles.removeHeldRole(RoleManager.ROLE_SMS);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        View prompt = controller.get().findViewById(R.id.layout_default_sms);
        assertEquals(View.VISIBLE, prompt.getVisibility());

        // The user picks this app as the default from the system settings.
        roles.addHeldRole(RoleManager.ROLE_SMS);
        controller.pause().resume();

        assertEquals(View.GONE, prompt.getVisibility());
        assertEquals(View.VISIBLE, controller.get().findViewById(R.id.empty_state).getVisibility());
        controller.pause().stop().destroy();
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
