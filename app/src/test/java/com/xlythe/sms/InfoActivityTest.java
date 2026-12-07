package com.xlythe.sms;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.BlockedNumberContract;
import android.view.View;
import android.widget.CompoundButton;

import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.Thread;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowRoleManager;

import java.util.Collections;

/** The conversation details screen offers blocking only while Fetch may block numbers. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29)
public class InfoActivityTest {
    // The application the screen runs in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    // Makes Fetch the default SMS app, and lets a test take that away.
    private ShadowRoleManager roles;

    // Stands in for the system's blocked numbers, which refuse any app but the default SMS app.
    private RefusingBlockedNumbers blockedNumbers;

    @Before
    public void setUp() {
        roles = TelephonyTestSetup.install(context);
        blockedNumbers = new RefusingBlockedNumbers();
        TelephonyTestSetup.register(context, BlockedNumberContract.AUTHORITY, blockedNumbers);
    }

    @Test
    public void anotherDefaultSmsAppHidesBlocking() {
        roles.removeHeldRole(RoleManager.ROLE_SMS);

        ActivityController<InfoActivity> controller = open();

        assertEquals(View.GONE, controller.get().findViewById(R.id.block).getVisibility());
        assertEquals(0, blockedNumbers.refused);
        controller.pause().stop().destroy();
    }

    @Test
    public void losingTheDefaultRoleWhileOpenDoesNotCrashBlocking() {
        ActivityController<InfoActivity> controller = open();
        CompoundButton blocked = controller.get().findViewById(R.id.is_blocked);

        // Another app becomes the default SMS app, so the system refuses the change.
        roles.removeHeldRole(RoleManager.ROLE_SMS);
        blocked.setChecked(true);

        assertEquals(2, blockedNumbers.refused);
        controller.pause().stop().destroy();
    }

    private ActivityController<InfoActivity> open() {
        Text latest = new Text.Builder().addRecipient(context, "+12025550147").message("Hi").build();
        MatrixCursor threads = new MatrixCursor(new String[] {"_id", "thread_id"});
        threads.addRow(new Object[] {latest.getThreadIdAsLong(), latest.getThreadIdAsLong()});
        Thread thread;
        try (Thread.ThreadCursor cursor = new Thread.ThreadCursor(threads, null, Collections.singletonList(latest))) {
            cursor.moveToFirst();
            thread = cursor.getThread();
        }
        Intent intent = new Intent(context, InfoActivity.class).putExtra(MessageActivity.EXTRA_THREAD, thread);
        return Robolectric.buildActivity(InfoActivity.class, intent).setup();
    }

    /** Answers whether numbers can be blocked at all, and refuses every read and change. */
    private static final class RefusingBlockedNumbers extends ContentProvider {
        /** How many reads and changes were refused. */
        int refused;

        @Override
        public Bundle call(String method, String arg, Bundle extras) {
            if ("can_current_user_block_numbers".equals(method)) {
                Bundle result = new Bundle();
                result.putBoolean("can_block", true);
                return result;
            }
            throw refuse();
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            throw refuse();
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            throw refuse();
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            throw refuse();
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            throw refuse();
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        private SecurityException refuse() {
            refused++;
            return new SecurityException("Caller must be system, default dialer or default SMS app");
        }
    }
}
