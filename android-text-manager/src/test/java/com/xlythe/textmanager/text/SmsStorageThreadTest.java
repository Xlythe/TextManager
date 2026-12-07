package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;

import com.xlythe.textmanager.text.receiver.SmsReceiver;
import com.xlythe.textmanager.text.util.Utils;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Where an incoming SMS is written, which must not be the main thread. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class SmsStorageThreadTest {
    /** The app receiving the message. */
    private final Context context = RuntimeEnvironment.getApplication();

    /** The SMS inbox, which notes the thread that wrote to it. */
    private final Inbox inbox = new Inbox();

    @Before
    public void setUp() {
        for (String authority : new String[] {"sms", "mms-sms"}) {
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            ContentProvider provider = authority.equals("sms") ? inbox : new Inbox();
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @Test
    public void anIncomingMessageIsStoredOffTheMainThreadAndStillAnnounced() throws Exception {
        context.registerReceiver(new SmsReceiver(), new IntentFilter("android.provider.Telephony.SMS_DELIVER"),
                Context.RECEIVER_NOT_EXPORTED);
        byte[] pdu = Utils.hexToBytes("00000B916105550521F30008621172300000000400410042");
        context.sendBroadcast(new Intent("android.provider.Telephony.SMS_DELIVER")
                .setPackage(context.getPackageName())
                .putExtra("format", "3gpp").putExtra("pdus", new byte[][] {pdu}));
        ShadowLooper.idleMainLooper();

        java.lang.Thread writer = inbox.awaitInsert();
        assertNotNull("The message was never stored", writer);
        assertNotEquals(Looper.getMainLooper().getThread(), writer);
        assertEquals(1, announcements());
    }

    private int announcements() throws InterruptedException {
        ShadowApplication app = Shadow.extract(RuntimeEnvironment.getApplication());
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            int count = 0;
            for (Intent intent : app.getBroadcastIntents()) {
                if (TextReceiver.ACTION_TEXT_RECEIVED.equals(intent.getAction())) count++;
            }
            if (count > 0) return count;
            java.lang.Thread.sleep(10);
        }
        return 0;
    }

    /** The SMS inbox and thread table, reduced to what storing one message touches. */
    public static final class Inbox extends ContentProvider {
        /** Opens when a message is stored. */
        private final CountDownLatch inserted = new CountDownLatch(1);

        /** The message as stored. */
        private volatile ContentValues saved;

        /** The thread that stored it. */
        private volatile java.lang.Thread writer;

        java.lang.Thread awaitInsert() throws InterruptedException {
            return inserted.await(5, TimeUnit.SECONDS) ? writer : null;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
            MatrixCursor rows = new MatrixCursor(projection);
            if ("mms-sms".equals(uri.getAuthority())) {
                rows.addRow(new Object[] {42L});
            } else if (saved != null && selection == null) {
                Object[] row = new Object[projection.length];
                for (int i = 0; i < row.length; i++) {
                    row[i] = "_id".equals(projection[i]) ? 12 : saved.get(projection[i]);
                }
                rows.addRow(row);
            }
            return rows;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            saved = new ContentValues(values);
            writer = java.lang.Thread.currentThread();
            inserted.countDown();
            return ContentUris.withAppendedId(uri, 12);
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
