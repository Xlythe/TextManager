package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.telephony.SmsManager;

import androidx.work.Configuration;
import androidx.work.testing.SynchronousExecutor;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.xlythe.textmanager.MessageObserver;
import com.xlythe.textmanager.text.util.Utils;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowPendingIntent;
import org.robolectric.shadows.ShadowRoleManager;
import org.robolectric.shadows.ShadowSmsManager;

import java.util.HashMap;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class OutgoingSmsStatusTest {
    // The provider's raw box values, so a test fails if a row lands in the wrong box.
    private static final int INBOX = 1;
    private static final int SENT = 2;
    private static final int OUTBOX = 4;
    private static final int FAILED = 5;
    private static final int QUEUED = 6;

    // The provider's raw delivery report values.
    private static final int STATUS_NONE = -1;
    private static final int STATUS_COMPLETE = 0;
    private static final int STATUS_PENDING = 32;
    private static final int STATUS_FAILED = 64;

    // A SIM other than the default, so the gateway the test inspects is the one the message used.
    private static final int SUBSCRIPTION = 7;

    /** GSM status report for +16505550123 whose TP-Status says the message was delivered. */
    private static final String DELIVERED_REPORT =
            "0006010B916105550521F3" + "62117230000000" + "62117230000000" + "00";

    // Sends the messages and receives their sent and delivered broadcasts.
    private final Context context = RuntimeEnvironment.getApplication();

    // Stands in for the SMS provider and holds the one row each test sends.
    private final SmsBoxes sms = new SmsBoxes();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(RuntimeEnvironment.getApplication());
        app.grantPermissions(Manifest.permission.SEND_SMS);
        ProviderInfo info = new ProviderInfo();
        info.authority = "sms";
        sms.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal("sms", sms);
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        packages.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        ShadowRoleManager roles = Shadow.extract(context.getSystemService(RoleManager.class));
        roles.addAvailableRole(RoleManager.ROLE_SMS);
        roles.addHeldRole(RoleManager.ROLE_SMS);
        WorkManagerTestInitHelper.initializeTestWorkManager(context,
                new Configuration.Builder().setExecutor(new SynchronousExecutor()).build());
    }

    @Test
    public void onlyClearRadioRejectionsCanScheduleAnotherAttempt() {
        assertTrue(SendService.wasRejectedByRadio(SmsManager.RESULT_ERROR_RADIO_OFF));
        assertTrue(SendService.wasRejectedByRadio(SmsManager.RESULT_ERROR_NO_SERVICE));
        assertFalse(SendService.wasRejectedByRadio(SmsManager.RESULT_ERROR_GENERIC_FAILURE));
        assertFalse(SendService.wasRejectedByRadio(SmsManager.RESULT_SYSTEM_ERROR));
    }

    @Test
    public void aRetryClaimsTheExistingFailedRowOnlyOnce() {
        ContentValues values = row(FAILED, STATUS_FAILED);
        values.put("thread_id", 3);
        values.put("date", 4);
        Uri uri = context.getContentResolver().insert(Uri.parse("content://sms/failed"), values);
        SmsRadioRetry.Row failed = SmsRadioRetry.Row.read(context.getContentResolver(), uri.getLastPathSegment());
        assertNotNull(failed);

        assertTrue(failed.claim(context.getContentResolver(), true));
        assertFalse(failed.claim(context.getContentResolver(), true));
        assertEquals(OUTBOX, (int) sms.only().getAsInteger("type"));
    }

    @Test
    public void messageWaitsInTheOutboxUntilItIsSent() {
        send(true);

        ContentValues row = sms.only();
        assertEquals(OUTBOX, (int) row.getAsInteger("type"));
        assertEquals(Status.PENDING, parse(row).getStatus());
    }

    @Test
    public void sentMessageAwaitingItsDeliveryReportIsNotPending() {
        ShadowSmsManager.TextSmsParams params = send(true);

        deliver(new SendService.SmsSentReceiver(), params.getSentIntent(), Activity.RESULT_OK, null);

        ContentValues row = sms.only();
        assertEquals(SENT, (int) row.getAsInteger("type"));
        assertEquals(STATUS_PENDING, (int) row.getAsInteger("status"));
        assertEquals(Status.NONE, parse(row).getStatus());

        deliver(new SendService.SmsDeliveredReceiver(), params.getDeliveryIntent(), Activity.RESULT_OK,
                Utils.hexToBytes(DELIVERED_REPORT));

        assertEquals(SENT, (int) sms.only().getAsInteger("type"));
        assertEquals(Status.COMPLETE, parse(sms.only()).getStatus());
    }

    @Test
    public void messageSentWithoutDeliveryReportsIsFinishedOnceSent() {
        ShadowSmsManager.TextSmsParams params = send(false);
        assertEquals(STATUS_NONE, (int) sms.only().getAsInteger("status"));

        deliver(new SendService.SmsSentReceiver(), params.getSentIntent(), Activity.RESULT_OK, null);

        assertEquals(SENT, (int) sms.only().getAsInteger("type"));
        assertEquals(Status.NONE, parse(sms.only()).getStatus());
    }

    @Test
    public void failedSendMovesTheMessageToTheFailedBox() {
        ShadowSmsManager.TextSmsParams params = send(true);

        deliver(new SendService.SmsSentReceiver(), params.getSentIntent(),
                SmsManager.RESULT_ERROR_NO_SERVICE, null);

        assertEquals(FAILED, (int) sms.only().getAsInteger("type"));
        assertEquals(Status.FAILED, parse(sms.only()).getStatus());
    }

    @Test
    public void failedDeliveryLeavesTheMessageSentButFailed() {
        ShadowSmsManager.TextSmsParams params = send(true);
        deliver(new SendService.SmsSentReceiver(), params.getSentIntent(), Activity.RESULT_OK, null);

        deliver(new SendService.SmsDeliveredReceiver(), params.getDeliveryIntent(), Activity.RESULT_CANCELED, null);

        assertEquals(SENT, (int) sms.only().getAsInteger("type"));
        assertEquals(Status.FAILED, parse(sms.only()).getStatus());
    }

    @Test
    public void statusFoldsInTheBoxOfEachRow() {
        assertEquals(Status.NONE, parse(row(INBOX, STATUS_NONE)).getStatus());
        assertEquals(Status.PENDING, parse(row(OUTBOX, STATUS_NONE)).getStatus());
        assertEquals(Status.PENDING, parse(row(QUEUED, STATUS_PENDING)).getStatus());
        assertEquals(Status.FAILED, parse(row(FAILED, STATUS_NONE)).getStatus());
        assertEquals(Status.FAILED, parse(row(SENT, STATUS_FAILED)).getStatus());
        assertEquals(Status.NONE, parse(row(SENT, STATUS_PENDING)).getStatus());
        assertEquals(Status.COMPLETE, parse(row(SENT, STATUS_COMPLETE)).getStatus());
    }

    @Test
    public void trackedSendsReportTheirExactRowsEvenWithIdenticalBodies() {
        TextManager manager = TextManager.getInstance(context);
        Map<String, Uri> stored = new HashMap<>();
        manager.registerObserver(new MessageObserver() {
            @Override public void notifyDataChanged() {}

            @Override
            public void notifyOutgoingMessageStored(String token, Uri row) {
                stored.put(token, row);
            }
        });
        manager.send("hello").notifyWhenStored("first").usingSubscription(SUBSCRIPTION)
                .to(new Contact("+16505550123"));
        manager.send("hello").notifyWhenStored("second").usingSubscription(SUBSCRIPTION)
                .to(new Contact("+16505550123"));
        ShadowLooper.idleMainLooper();

        assertEquals(2, stored.size());
        assertEquals(Uri.parse("content://sms/1"), stored.get("first"));
        assertEquals(Uri.parse("content://sms/2"), stored.get("second"));
    }

    private ShadowSmsManager.TextSmsParams send(boolean deliveryReports) {
        Text text = new Text.Builder()
                .subscriptionId(SUBSCRIPTION)
                .addRecipient(new Contact("+16505550123"))
                .message("hello")
                .build();
        SendService.schedule(context, text, false, deliveryReports);
        ShadowSmsManager gateway = Shadow.extract(SendService.resolveSmsManager(SUBSCRIPTION));
        return gateway.getLastSentTextMessageParams();
    }

    /** Replays a send callback through the receiver as the radio would, with its result code. */
    private void deliver(BroadcastReceiver receiver, PendingIntent callback, int resultCode, byte[] pdu) {
        ShadowPendingIntent saved = Shadow.extract(callback);
        Intent intent = new Intent(saved.getSavedIntent()).setComponent(null);
        if (pdu != null) intent.putExtra("pdu", pdu).putExtra("format", "3gpp");
        IntentFilter filter = new IntentFilter(intent.getAction());
        filter.addDataScheme("content");
        filter.addDataAuthority("sms", null);
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        context.sendOrderedBroadcast(intent, null, null, null, resultCode, null, null);
        ShadowLooper.idleMainLooper();
        context.unregisterReceiver(receiver);
    }

    private static ContentValues row(int type, int status) {
        ContentValues row = new ContentValues();
        row.put("_id", 1L);
        row.put("address", "+16505550123");
        row.put("body", "hello");
        row.put("type", type);
        row.put("status", status);
        return row;
    }

    private static Text parse(ContentValues row) {
        String[] columns = {Mock.Telephony.MmsSms.TYPE_DISCRIMINATOR_COLUMN, "_id", "thread_id", "date",
                "address", "body", "type", "status"};
        MatrixCursor cursor = new MatrixCursor(columns);
        cursor.addRow(new Object[] {"sms", row.getAsLong("_id"), 3L, 4L, row.getAsString("address"),
                row.getAsString("body"), row.getAsInteger("type"), row.getAsInteger("status")});
        cursor.moveToFirst();
        return new Text(cursor, null);
    }

    /** The SMS provider's box semantics: inserting into a box sets the type, updates match by id. */
    public static final class SmsBoxes extends ContentProvider {
        // Rows by id, the way updates to content://sms/<id> find them.
        private final Map<Long, ContentValues> rows = new HashMap<>();

        // The id the next insert gets, counting up like the provider's.
        private long nextId = 1;

        ContentValues only() {
            assertEquals(1, rows.size());
            return rows.values().iterator().next();
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            String[] columns = projection == null ? new String[] {"_id"} : projection;
            MatrixCursor cursor = new MatrixCursor(columns);
            String id = uri.getLastPathSegment();
            if (id != null && id.matches("\\d+")) {
                ContentValues row = rows.get(Long.parseLong(id));
                if (row != null) {
                    MatrixCursor.RowBuilder entry = cursor.newRow();
                    for (String column : columns) entry.add(row.get(column));
                }
            }
            return cursor;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            ContentValues row = new ContentValues(values);
            long id = nextId++;
            row.put("_id", id);
            Integer type = boxType(uri.getPathSegments().isEmpty() ? "" : uri.getPathSegments().get(0));
            if (type != null) row.put("type", type);
            rows.put(id, row);
            return ContentUris.withAppendedId(Uri.parse("content://sms"), id);
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            String last = uri.getLastPathSegment();
            long id;
            if (last != null && last.matches("\\d+")) {
                id = Long.parseLong(last);
            } else if (args != null && args.length == 1 && args[0].matches("\\d+")) {
                id = Long.parseLong(args[0]);
            } else {
                return 0;
            }
            ContentValues row = rows.get(id);
            if (row == null) return 0;
            if (selection != null && selection.startsWith("date=?")) {
                if (!args[0].equals(row.getAsString("date"))) return 0;
                if (args.length > 1 && !args[1].equals(row.getAsString("type"))) return 0;
            }
            row.putAll(values);
            return 1;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            return 0;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        private static Integer boxType(String box) {
            switch (box) {
                case "inbox": return INBOX;
                case "sent": return SENT;
                case "outbox": return OUTBOX;
                case "failed": return FAILED;
                case "queued": return QUEUED;
                default: return null;
            }
        }
    }
}
