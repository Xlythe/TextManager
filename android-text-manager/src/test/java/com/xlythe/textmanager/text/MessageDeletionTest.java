package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;

import java.util.HashMap;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class MessageDeletionTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final MessageRows sms = new MessageRows();
    private final MessageRows mms = new MessageRows();
    private TextManager manager;

    @Before
    public void setup() {
        register("sms", sms);
        register("mms", mms);
        manager = TextManager.getInstance(context);
    }

    @Test
    public void aSuccessfulItemDeleteUsesOnlyTheItemUri() {
        sms.rows.put(9L, 41L);

        manager.delete(storedMessage(9, 41));

        assertFalse(sms.rows.containsKey(9L));
        assertEquals(1, sms.itemDeletes);
        assertEquals(0, sms.filteredDeletes);
    }

    @Test
    public void whenTheSmsItemUriDoesNothingTheFallbackDeletesOnlyTheRequestedSms() {
        sms.ignoreItemDeletes = true;
        sms.rows.put(9L, 41L);
        sms.rows.put(10L, 41L);
        sms.rows.put(11L, 42L);
        mms.rows.put(9L, 41L);

        manager.delete(storedMessage(9, 41));

        assertFalse(sms.rows.containsKey(9L));
        assertTrue(sms.rows.containsKey(10L));
        assertTrue(sms.rows.containsKey(11L));
        assertTrue(mms.rows.containsKey(9L));
        assertEquals(1, sms.itemDeletes);
        assertEquals(1, sms.filteredDeletes);
    }

    @Test
    public void anUnsupportedMmsItemUriFallsBackToTheMmsIdInTheSameConversation() {
        mms.itemFailure = new UnsupportedOperationException();
        mms.rows.put(9L, 41L);
        mms.rows.put(12L, 41L);
        sms.rows.put(12L, 41L);
        Text message = storedMessage(9, 41);
        ReflectionHelpers.setField(message, "mIsMms", true);
        ReflectionHelpers.setField(message, "mMmsId", 12L);

        manager.delete(message);

        assertFalse(mms.rows.containsKey(12L));
        assertTrue(mms.rows.containsKey(9L));
        assertTrue(sms.rows.containsKey(12L));
        assertEquals(1, mms.filteredDeletes);
    }

    @Test
    public void theFallbackLeavesAnIdThatBelongsToADifferentConversation() {
        sms.ignoreItemDeletes = true;
        sms.rows.put(9L, 42L);

        manager.delete(storedMessage(9, 41));

        assertTrue(sms.rows.containsKey(9L));
        assertEquals(1, sms.filteredDeletes);
    }

    @Test
    public void aPermissionDenialDoesNotTriggerTheFallback() {
        sms.itemFailure = new SecurityException();
        sms.rows.put(9L, 41L);

        manager.delete(storedMessage(9, 41));

        assertTrue(sms.rows.containsKey(9L));
        assertEquals(0, sms.filteredDeletes);
    }

    @Test
    public void anUnstoredMessageNeverReachesTheProvider() {
        manager.delete(storedMessage(-1, 41));

        assertEquals(0, sms.itemDeletes);
        assertEquals(0, sms.filteredDeletes);
    }

    private void register(String authority, ContentProvider provider) {
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
    }

    private static Text storedMessage(long id, long thread) {
        Text message = new Text.DebugBuilder().setThreadId(thread).message("See you later").build();
        ReflectionHelpers.setField(message, "mId", id);
        return message;
    }

    private static final class MessageRows extends ContentProvider {
        final Map<Long, Long> rows = new HashMap<>();
        int itemDeletes;
        int filteredDeletes;
        boolean ignoreItemDeletes;
        RuntimeException itemFailure;

        @Override public boolean onCreate() { return true; }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            if (!uri.getPathSegments().isEmpty()) {
                itemDeletes++;
                if (itemFailure != null) throw itemFailure;
                if (ignoreItemDeletes) return 0;
                return rows.remove(Long.valueOf(uri.getLastPathSegment())) == null ? 0 : 1;
            }
            filteredDeletes++;
            assertEquals("_id=? AND thread_id=?", selection);
            assertEquals(2, args.length);
            return rows.remove(Long.valueOf(args[0]), Long.valueOf(args[1])) ? 1 : 0;
        }

        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            throw new AssertionError("Unexpected query");
        }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new AssertionError("Unexpected insert"); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
            throw new AssertionError("Unexpected update");
        }
        @Override public String getType(Uri uri) { return null; }
    }
}
