package com.xlythe.sms.codes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.role.RoleManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.Telephony.Sms;

import com.xlythe.textmanager.text.Text;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowRoleManager;
import org.robolectric.util.ReflectionHelpers;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CodeCleanupJobTest {
    private static final long RECEIVED = 1700000000000L;
    private static final long EXPIRES = RECEIVED + TimeUnit.HOURS.toMillis(24);
    private static final String CODE = "Your code is 451920";
    private static final String ORDER = "Order number 451920";

    private final Application context = RuntimeEnvironment.getApplication();
    private final SmsRows rows = new SmsRows();
    private ShadowRoleManager roles;

    @Before public void setUp() {
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        packages.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        ProviderInfo info = new ProviderInfo();
        info.authority = "sms";
        rows.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal("sms", rows);
    }

    @Test public void onlyAnUnchangedClassifiedRowReceivedAfterOptInCanExpire() {
        assertFalse(CodeCleanupJob.isEnabled(context));
        CodeCleanupJob.remember(context, add(1, CODE), RECEIVED);
        assertTrue(CodeCleanupJob.setEnabled(context, true));
        CodeCleanupJob.remember(context, add(2, CODE), RECEIVED);
        CodeCleanupJob.remember(context, add(3, ORDER), RECEIVED);
        CodeCleanupJob.remember(context, add(4, CODE), RECEIVED);
        rows.bodies.put(4L, "Your code is 989898");

        CodeCleanupJob.prune(context, EXPIRES - 1);
        assertEquals(4, rows.bodies.size());
        CodeCleanupJob.prune(context, EXPIRES);
        assertEquals(3, rows.bodies.size());
        assertFalse(rows.bodies.containsKey(2L));
    }

    @Test public void roleLossPreventsDeletionAndTurningOffDiscardsTheQueue() {
        assertTrue(CodeCleanupJob.setEnabled(context, true));
        CodeCleanupJob.remember(context, add(1, CODE), RECEIVED);
        roles.removeHeldRole(RoleManager.ROLE_SMS);
        CodeCleanupJob.prune(context, EXPIRES);
        assertTrue(rows.bodies.containsKey(1L));

        CodeCleanupJob.setEnabled(context, false);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        assertTrue(CodeCleanupJob.setEnabled(context, true));
        CodeCleanupJob.prune(context, EXPIRES);
        assertTrue(rows.bodies.containsKey(1L));
    }

    private Text add(long id, String body) {
        rows.bodies.put(id, body);
        Text text = new Text.DebugBuilder().setSender("+14155550162").message(body).build();
        ReflectionHelpers.setField(text, "mId", id);
        ReflectionHelpers.setField(text, "mDate", RECEIVED);
        ReflectionHelpers.setField(text, "mIncoming", true);
        return text;
    }

    private static final class SmsRows extends ContentProvider {
        private final Map<Long, String> bodies = new HashMap<>();

        @Override public boolean onCreate() { return true; }

        @Override public Cursor query(Uri uri, String[] projection, String where, String[] args, String sort) {
            MatrixCursor cursor = new MatrixCursor(projection);
            String body = bodies.get(Long.parseLong(args[0]));
            if (body != null) cursor.addRow(new Object[] {body});
            return cursor;
        }

        @Override public int delete(Uri uri, String where, String[] args) {
            assertEquals(Sms.CONTENT_URI, uri);
            assertEquals(Sms._ID + "=? AND " + Sms.TYPE + "=? AND " + Sms.DATE
                    + "=? AND " + Sms.LOCKED + "=0 AND " + Sms.BODY + "=?", where);
            long id = Long.parseLong(args[0]);
            assertEquals(Integer.toString(Sms.MESSAGE_TYPE_INBOX), args[1]);
            assertEquals(Long.toString(RECEIVED), args[2]);
            assertEquals(bodies.get(id), args[3]);
            bodies.remove(id);
            return 1;
        }

        @Override public String getType(Uri uri) { return null; }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
            throw new UnsupportedOperationException();
        }
    }
}
