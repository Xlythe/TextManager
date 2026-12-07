package com.xlythe.textmanager.text.pdu;

import static org.junit.Assert.assertEquals;

import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.Telephony;

import com.xlythe.textmanager.text.util.CharacterSets;
import com.xlythe.textmanager.text.util.EncodedStringValue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class PduPersisterRepersistTest {
    // Stands in for the MMS provider, so the test can count the parts and addresses left behind.
    private final MmsTables provider = new MmsTables();

    // Writes each message through the provider above.
    private PduPersister persister;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        ProviderInfo info = new ProviderInfo();
        info.authority = "mms";
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal("mms", provider);
        persister = PduPersister.getPduPersister(context);
    }

    @Test
    public void persistingOverAnExistingMessageReplacesItsPartsAndAddresses() throws Exception {
        Uri saved = persister.persist(request("hi"), Telephony.Mms.Sent.CONTENT_URI, false, false, null);
        long id = ContentUris.parseId(saved);
        assertEquals(1, provider.partsOf(id).size());
        int addresses = provider.addressesOf(id).size();

        // Resending a failed message persists it again over its own row.
        persister.persist(request("hello"), saved, false, false, null);

        assertEquals(1, provider.partsOf(id).size());
        assertEquals("hello", provider.partsOf(id).get(0).getAsString(Telephony.Mms.Part.TEXT));
        assertEquals(addresses, provider.addressesOf(id).size());
    }

    private static SendReq request(String text) {
        SendReq request = new SendReq();
        request.setTo(new EncodedStringValue[] {new EncodedStringValue("+16505550123")});
        PduPart part = new PduPart();
        part.setContentType("text/plain".getBytes(StandardCharsets.US_ASCII));
        part.setCharset(CharacterSets.UTF_8);
        part.setData(text.getBytes(StandardCharsets.UTF_8));
        PduBody body = new PduBody();
        body.addPart(part);
        request.setBody(body);
        return request;
    }

    /** The message, part and address tables of the MMS provider, keyed the way it keys them. */
    private static final class MmsTables extends ContentProvider {
        // Parts by part id, since parts are updated through content://mms/part/<id>; MSG_ID names the message.
        private final Map<Long, ContentValues> parts = new HashMap<>();

        // Address rows in insertion order; MSG_ID names the message each belongs to.
        private final List<ContentValues> addresses = new ArrayList<>();

        // The id the next insert gets, shared by every table like the provider's row ids.
        private long nextId = 1;

        List<ContentValues> partsOf(long messageId) {
            List<ContentValues> rows = new ArrayList<>();
            for (ContentValues part : parts.values()) {
                if (part.getAsLong(Telephony.Mms.Part.MSG_ID) == messageId) rows.add(part);
            }
            return rows;
        }

        List<ContentValues> addressesOf(long messageId) {
            List<ContentValues> rows = new ArrayList<>();
            for (ContentValues address : addresses) {
                if (address.getAsLong(Telephony.Mms.Addr.MSG_ID) == messageId) rows.add(address);
            }
            return rows;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public synchronized Uri insert(Uri uri, ContentValues values) {
            List<String> path = uri.getPathSegments();
            long id = nextId++;
            if (path.size() == 2 && "part".equals(path.get(1))) {
                ContentValues part = new ContentValues(values);
                part.put(Telephony.Mms.Part.MSG_ID, Long.parseLong(path.get(0)));
                parts.put(id, part);
                return ContentUris.withAppendedId(Uri.parse("content://mms/part"), id);
            }
            if (path.size() == 2 && "addr".equals(path.get(1))) {
                ContentValues address = new ContentValues(values);
                address.put(Telephony.Mms.Addr.MSG_ID, Long.parseLong(path.get(0)));
                addresses.add(address);
                return ContentUris.withAppendedId(uri, id);
            }
            return ContentUris.withAppendedId(uri, id);
        }

        @Override
        public synchronized int update(Uri uri, ContentValues values, String where, String[] args) {
            List<String> path = uri.getPathSegments();
            if (path.size() == 2 && "part".equals(path.get(0))) {
                ContentValues part = parts.get(Long.parseLong(path.get(1)));
                if (part == null) return 0;
                part.putAll(values);
                return 1;
            }
            if (path.size() == 2 && "part".equals(path.get(1))) {
                long from = Long.parseLong(path.get(0));
                int moved = 0;
                for (ContentValues part : parts.values()) {
                    if (part.getAsLong(Telephony.Mms.Part.MSG_ID) == from) {
                        part.putAll(values);
                        moved++;
                    }
                }
                return moved;
            }
            return 1;
        }

        @Override
        public synchronized int delete(Uri uri, String where, String[] args) {
            List<String> path = uri.getPathSegments();
            if (path.size() != 2) return 0;
            long messageId = Long.parseLong(path.get(0));
            int deleted = 0;
            if ("part".equals(path.get(1))) {
                for (ContentValues part : partsOf(messageId)) {
                    parts.values().remove(part);
                    deleted++;
                }
            } else if ("addr".equals(path.get(1))) {
                for (ContentValues address : addressesOf(messageId)) {
                    addresses.remove(address);
                    deleted++;
                }
            }
            return deleted;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
            return new MatrixCursor(columns == null ? new String[] {"_id"} : columns);
        }
    }
}
