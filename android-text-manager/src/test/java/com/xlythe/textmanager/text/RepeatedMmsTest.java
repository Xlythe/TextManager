package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;

import android.Manifest;
import android.app.Activity;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import com.xlythe.textmanager.text.mms.MmsPduStore;

import androidx.work.Data;
import androidx.work.ListenableWorker;
import androidx.work.testing.TestListenableWorkerBuilder;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A carrier that misses the response to a push sends the same message again. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class RepeatedMmsTest {
    /** The app receiving the message. */
    private final Context context = RuntimeEnvironment.getApplication();

    /** The message store, which answers whether a message ID is already in it. */
    private final MessageStore store = new MessageStore();

    @Before
    public void setUp() {
        ((ShadowApplication) Shadow.extract(RuntimeEnvironment.getApplication()))
                .grantPermissions(Manifest.permission.RECEIVE_MMS);
        ProviderInfo info = new ProviderInfo();
        info.authority = "mms";
        store.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal("mms", store);
    }

    @Test
    public void aMessageAlreadyInTheInboxIsNotStoredAgain() throws Exception {
        store.received.add("20260101-0001@mmsc.example");

        assertEquals(ListenableWorker.Result.success(), download(retrieveConf("20260101-0001@mmsc.example")));

        assertEquals(0, store.messages.size());
    }

    @Test
    public void aNewMessageIsStored() throws Exception {
        store.received.add("20260101-0001@mmsc.example");

        assertEquals(ListenableWorker.Result.success(), download(retrieveConf("20260101-0002@mmsc.example")));

        assertEquals(1, store.messages.size());
    }

    @Test
    public void aMessageWithoutAnIdIsStored() throws Exception {
        assertEquals(ListenableWorker.Result.success(), download(retrieveConf(null)));

        assertEquals(1, store.messages.size());
    }

    /** Finishes a download the carrier started for a new push, with the bytes it fetched. */
    private ListenableWorker.Result download(byte[] pdu) throws Exception {
        Uri file = MmsPduStore.write(context, pdu);
        Data input = new Data.Builder().putString("raw_pdu_uri", file.toString())
                .putInt("result_code", Activity.RESULT_OK).build();
        return TestListenableWorkerBuilder.from(context, MmsReceiveService.class)
                .setInputData(input).build().doWork();
    }

    /** An m-retrieve-conf holding the text "ok", with the sender's message ID if it has one. */
    private static byte[] retrieveConf(String messageId) {
        ByteArrayOutputStream pdu = new ByteArrayOutputStream();
        pdu.write(0x8c);
        pdu.write(0x84);
        pdu.write(0x8d);
        pdu.write(0x92);
        if (messageId != null) {
            pdu.write(0x8b);
            byte[] id = messageId.getBytes(StandardCharsets.US_ASCII);
            pdu.write(id, 0, id.length);
            pdu.write(0);
        }
        byte[] rest = {(byte) 0x85, 1, 17, (byte) 0x84, (byte) 0xa3, 1, 1, 2, (byte) 0x83, 'o', 'k'};
        pdu.write(rest, 0, rest.length);
        return pdu.toByteArray();
    }

    /** The telephony provider's MMS table, reduced to what receiving a message touches. */
    public static final class MessageStore extends ContentProvider {
        /** The message IDs of the messages already in the inbox. */
        final Set<String> received = new HashSet<>();

        /** The messages stored during the test. */
        final List<ContentValues> messages = new ArrayList<>();

        /** The next row ID the store hands out. */
        private long nextId = 1;

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
            MatrixCursor rows = new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
            if (selection != null && selection.startsWith(Mock.Telephony.Mms.MESSAGE_ID)
                    && args != null && received.contains(args[0])) {
                rows.addRow(new Object[projection == null ? 1 : projection.length]);
            }
            return rows;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            if ("/inbox".equals(uri.getPath())) messages.add(values);
            return Uri.withAppendedPath(uri, Long.toString(nextId++));
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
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
    }
}
