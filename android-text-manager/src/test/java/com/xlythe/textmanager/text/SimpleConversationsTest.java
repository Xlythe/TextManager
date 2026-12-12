package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import com.xlythe.textmanager.text.Mock.Telephony;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBuild;
import org.robolectric.shadows.ShadowContentResolver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class SimpleConversationsTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final ConversationRows provider = new ConversationRows();

    @Before
    public void setup() {
        ShadowBuild.setManufacturer("Samsung");
        for (String authority : Arrays.asList("mms-sms", "sms", "mms")) {
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @Test
    public void skipsOnlyConfirmedEmptyRowsAndKeepsTheCursorInProviderOrder() {
        provider.ids.addAll(Arrays.asList(41L, 42L, 43L, 44L, 45L, 46L));
        provider.firstMessageStored = true;
        provider.attachmentStored = true;
        provider.detailUnavailable = true;
        provider.draftStored = true;
        // 41 and 46 only reserve IDs. 44 has an unavailable detail query rather than an empty one.
        try (Thread.ThreadCursor cursor = TextManager.getInstance(context).getThreadCursor()) {
            assertEquals(4, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals(42, cursor.getThread().getIdAsLong());
            assertEquals(1, cursor.getThread().getUnreadCount());
            assertEquals("First message", cursor.getThread().getLatestMessage().getBody());
            assertTrue(cursor.moveToNext());
            assertEquals(43, cursor.getThread().getIdAsLong());
            Text mms = cursor.getThread().getLatestMessage();
            assertTrue(mms.isIncoming());
            assertTrue(mms.isMms());
            assertNotNull(mms.getAttachment());
            assertTrue(cursor.moveToLast());
            assertEquals(45, cursor.getThread().getIdAsLong());
            assertNotNull(cursor.getThread().getLatestMessage());
            assertFalse(cursor.moveToNext());
            assertTrue(cursor.isAfterLast());
            assertTrue(cursor.moveToPrevious());
            assertTrue(cursor.isLast());
            assertTrue(cursor.move(-1));
            assertEquals(44, cursor.getThread().getIdAsLong());
            assertNull(cursor.getThread().getLatestMessage());
            assertEquals(2, cursor.getPosition());
            assertFalse(cursor.moveToPosition(-1));
            assertTrue(cursor.isBeforeFirst());
        }
        assertTrue(provider.summary.isClosed());
        assertTrue(provider.unread.isClosed());
    }

    @Test
    public void aReservedThreadAppearsAsSoonAsItsFirstMessageIsStored() {
        provider.ids.add(42L);
        TextManager manager = TextManager.getInstance(context);
        try (Thread.ThreadCursor cursor = manager.getThreadCursor()) {
            assertEquals(0, cursor.getCount());
            assertFalse(cursor.moveToFirst());
            assertFalse(cursor.moveToLast());
            assertTrue(cursor.isBeforeFirst());
            assertTrue(cursor.isAfterLast());
        }
        assertTrue(manager.getThreads().get().isEmpty());

        provider.firstMessageStored = true;
        List<Thread> threads = manager.getThreads().get();
        assertEquals(1, threads.size());
        assertEquals(42, threads.get(0).getIdAsLong());
        assertEquals("First message", threads.get(0).getLatestMessage().getBody());
    }

    private static final class ConversationRows extends ContentProvider {
        final List<Long> ids = new ArrayList<>();
        boolean firstMessageStored;
        boolean attachmentStored;
        boolean detailUnavailable;
        boolean draftStored;
        MatrixCursor summary;
        MatrixCursor unread;

        @Override public boolean onCreate() { return true; }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            if ("sms".equals(uri.getAuthority())) {
                unread = new MatrixCursor(projection);
                if (firstMessageStored) unread.addRow(new Object[] {42L});
                return unread;
            }
            if ("mms".equals(uri.getAuthority())) {
                MatrixCursor parts = new MatrixCursor(projection);
                parts.newRow().add("_id", 913L).add("ct", "image/jpeg").add("mid", 143L);
                return parts;
            }
            if ("true".equals(uri.getQueryParameter("simple"))) {
                summary = new MatrixCursor(new String[] {"_id", "thread_id", "date", "type"});
                for (long id : ids) summary.addRow(new Object[] {id, id, 1700000000000L, 0});
                return summary;
            }

            long id = Long.parseLong(uri.getLastPathSegment());
            if (id == 44 && detailUnavailable) return null;
            MatrixCursor messages = new MatrixCursor(projection);
            if (id == 42 && firstMessageStored) {
                messages.newRow().add("transport_type", "sms").add("_id", 142L)
                        .add("thread_id", 42L).add("date", 1700000000000L)
                        .add("address", "+16505550142").add("body", "First message")
                        .add("type", Telephony.Sms.MESSAGE_TYPE_INBOX);
            } else if (id == 43 && attachmentStored) {
                messages.newRow().add("transport_type", "mms").add("_id", 143L)
                        .add("thread_id", 43L).add("date", 1700000000L)
                        .add("msg_box", Telephony.Mms.MESSAGE_BOX_INBOX);
            } else if (id == 45 && draftStored) {
                messages.newRow().add("transport_type", "sms").add("_id", 145L)
                        .add("thread_id", 45L).add("date", 1700000000000L)
                        .add("address", "+16505550145").add("type", Telephony.Sms.MESSAGE_TYPE_DRAFT);
            }
            return messages;
        }

        @Override public Uri insert(Uri uri, ContentValues values) { throw new AssertionError("Unexpected insert"); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
            throw new AssertionError("Unexpected update");
        }
        @Override public int delete(Uri uri, String selection, String[] args) {
            throw new AssertionError("Unexpected delete");
        }
        @Override public String getType(Uri uri) { return null; }
    }
}
