package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.BlockedNumberContract;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

/** Only the default SMS app may use the blocked numbers, and asking as any other app doesn't crash. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class BlockedNumbersTest {
    private final Context context = RuntimeEnvironment.getApplication();

    private final Contact contact = new Contact("+12025550147");

    private RefusingProvider provider;

    @Before
    public void setUp() {
        provider = new RefusingProvider();
        ProviderInfo info = new ProviderInfo();
        info.authority = BlockedNumberContract.AUTHORITY;
        provider.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(BlockedNumberContract.AUTHORITY, provider);
    }

    @Test
    public void anotherAppSeesNoNumberBlocked() {
        assertFalse(TextManager.getInstance(context).isBlocked(contact));
        assertEquals(1, provider.refused);
    }

    @Test
    public void anotherAppCantBlockANumber() {
        TextManager.getInstance(context).block(contact);
        assertEquals(1, provider.refused);
    }

    @Test
    public void anotherAppCantUnblockANumber() {
        TextManager.getInstance(context).unblock(contact);
        assertEquals(1, provider.refused);
    }

    /**
     * Answers whether this user may block numbers at all, and refuses everything else, as the
     * blocked numbers provider does for an app that isn't the default SMS app.
     */
    private static final class RefusingProvider extends ContentProvider {
        /** How many requests were refused. */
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
