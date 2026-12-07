package com.xlythe.textmanager.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.telephony.TelephonyManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowTelephonyManager;

/** The user's own contact, which a conversation draws beside every message the user sent. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SelfContactTest {
    /** The user's number, which the SIM reports. */
    private static final String NUMBER = "+12025550123";

    /** The app reading the user's contact. */
    private final Context context = RuntimeEnvironment.getApplication();

    /** The contacts, which hold the user's own card. */
    private final Contacts contacts = new Contacts();

    @Before
    public void setUp() {
        ProviderInfo info = new ProviderInfo();
        info.authority = ContactsContract.AUTHORITY;
        contacts.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, contacts);
        ShadowTelephonyManager phone = Shadow.extract(context.getSystemService(TelephonyManager.class));
        phone.setLine1Number(NUMBER);
        phone.setSimCountryIso("us");
        grant(Manifest.permission.READ_PHONE_STATE);
    }

    @Test
    public void theUserIsLookedUpOnceForAWholeConversation() {
        grant(Manifest.permission.READ_CONTACTS);
        TextManager manager = TextManager.getInstance(context);

        assertEquals("Me", manager.getSelf().getDisplayName());
        assertEquals("Me", manager.getSelf().getDisplayName());
        assertEquals("Me", manager.getSelf().getDisplayName());

        assertEquals(1, contacts.queries);
    }

    @Test
    public void aChangedContactIsLookedUpAgain() {
        grant(Manifest.permission.READ_CONTACTS);
        TextManager manager = TextManager.getInstance(context);
        manager.getSelf();

        contacts.name = "Ada";
        context.getContentResolver().notifyChange(ContactsContract.Contacts.CONTENT_URI, null);

        assertEquals("Ada", manager.getSelf().getDisplayName());
    }

    @Test
    public void contactsAllowedLaterAreRead() {
        TextManager manager = TextManager.getInstance(context);
        assertFalse(manager.getSelf().hasName());

        grant(Manifest.permission.READ_CONTACTS);

        assertEquals("Me", manager.getSelf().getDisplayName());
    }

    private void grant(String permission) {
        ShadowApplication app = Shadow.extract(RuntimeEnvironment.getApplication());
        app.grantPermissions(permission);
    }

    /** The contacts provider, answering a number lookup with the user's card. */
    public static final class Contacts extends ContentProvider {
        /** The name on the user's card. */
        String name = "Me";

        /** How many lookups it answered. */
        int queries;

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
            queries++;
            MatrixCursor rows = new MatrixCursor(new String[] {ContactsContract.PhoneLookup._ID,
                    ContactsContract.PhoneLookup.NUMBER, ContactsContract.PhoneLookup.DISPLAY_NAME});
            rows.addRow(new Object[] {1L, NUMBER, name});
            return rows;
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
