package com.xlythe.textmanager.text;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

/** A conversation's unread count, which the conversation list and notifications show. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class UnreadCountTest {
    /** The app reading its conversations. */
    private final Context context = RuntimeEnvironment.getApplication();

    /** The SMS inbox, holding unread messages in two conversations. */
    private final Inbox inbox = new Inbox();

    @Before
    public void setUp() {
        register("sms", inbox);
        register("mms-sms", new Conversations());
        register("mms", new Conversations());
        inbox.unread(7, 3);
        inbox.unread(9, 5);
    }

    @Test
    public void aConversationCountsOnlyItsOwnUnreadMessages() {
        Thread thread = TextManager.getInstance(context).getThread(7).get();

        assertEquals(3, thread.getUnreadCount());
    }

    @Test
    public void aConversationReadsOnlyItsOwnUnreadMessagesAndOnlyTheirConversation() {
        TextManager.getInstance(context).getThread(7).get();

        assertEquals(3, inbox.returned);
        assertArrayEquals(new String[] {Mock.Telephony.Sms.THREAD_ID}, inbox.projection);
    }

    private void register(String authority, ContentProvider provider) {
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
    }

    /** The SMS inbox. It honours a thread_id condition, as the telephony provider does. */
    public static final class Inbox extends ReadOnlyProvider {
        /** Every column a message row has here. */
        private static final String[] COLUMNS = {"_id", "thread_id", "read"};

        /** The unread messages, as rows of {@link #COLUMNS}. */
        private final MatrixCursor messages = new MatrixCursor(COLUMNS);

        /** How many rows the last query returned. */
        int returned;

        /** The columns the last query asked for. */
        String[] projection;

        /** Adds unread messages to a conversation. */
        void unread(long threadId, int count) {
            for (int i = 0; i < count; i++) messages.addRow(new Object[] {messages.getCount() + 1L, threadId, 0});
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
            this.projection = projection;
            String[] columns = projection == null ? COLUMNS : projection;
            MatrixCursor rows = new MatrixCursor(columns);
            boolean oneThread = selection != null && selection.contains("thread_id") && args != null;
            for (messages.moveToPosition(-1); messages.moveToNext(); ) {
                long threadId = messages.getLong(1);
                if (oneThread && threadId != Long.parseLong(args[0])) continue;
                Object[] row = new Object[columns.length];
                for (int i = 0; i < columns.length; i++) {
                    int column = messages.getColumnIndex(columns[i]);
                    row[i] = column < 0 ? null : messages.getLong(column);
                }
                rows.addRow(row);
            }
            returned = rows.getCount();
            return rows;
        }
    }

    /** The conversation and MMS tables, holding one conversation and no messages. */
    public static final class Conversations extends ReadOnlyProvider {
        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
            if (projection != null) return new MatrixCursor(projection);
            MatrixCursor conversation = new MatrixCursor(new String[] {Thread.THREAD_ID});
            conversation.addRow(new Object[] {7L});
            return conversation;
        }
    }

    /** A provider that only answers queries. */
    public abstract static class ReadOnlyProvider extends ContentProvider {
        @Override
        public boolean onCreate() {
            return true;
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
