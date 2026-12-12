package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.OperationApplicationException;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class ContactEditorTest {
    private final RecordingContacts contacts = new RecordingContacts();
    private ContentResolver resolver;

    @Before
    public void setUp() {
        TelephonyTestSetup.register(RuntimeEnvironment.getApplication(), ContactsContract.AUTHORITY, contacts);
        resolver = RuntimeEnvironment.getApplication().getContentResolver();
    }

    @Test
    public void anEditUpdatesOnlyChangedWritableRows() throws Exception {
        ContactEditor.Source source = new ContactEditor.Source(8, "casey@example.com");
        source.name = new ContactEditor.Name(11, 3, "Casey", "Rowan", false);
        ContactEditor.Field phone = new ContactEditor.Field(12, 4, false,
                Phone.TYPE_MOBILE, null, "+12025550197", false);
        ContactEditor.Field otherAccountField = new ContactEditor.Field(13, 1, false,
                Phone.TYPE_WORK, null, "+12025550198", true);
        source.fields.add(phone);
        source.fields.add(otherAccountField);

        ContactEditor.save(resolver, source, "Casey", "Reed",
                Arrays.asList(phone, otherAccountField.withValue("")));

        assertEquals(1, contacts.updates.size());
        assertEquals(ContentUris.withAppendedId(Data.CONTENT_URI, 11), contacts.updates.get(0));
        assertEquals("Reed", contacts.written.get(0).getAsString(StructuredName.FAMILY_NAME));
        assertEquals("3", contacts.version);
        assertFalse(contacts.written.get(0).containsKey(StructuredName.MIDDLE_NAME));
        assertEquals(0, contacts.deletions);
    }

    @Test
    public void aNewContactLinksTheNameAndNumberToTheSameLocalContact() throws Exception {
        ContactEditor.Source source = new ContactEditor.Source(-1, null);
        ContactEditor.Field phone = ContactEditor.Field.newAddress(false, "+12025550197");
        ContactEditor.save(resolver, source, "Casey", "Reed", Arrays.asList(phone));

        assertEquals(Arrays.asList(RawContacts.CONTENT_URI, Data.CONTENT_URI, Data.CONTENT_URI), contacts.inserts);
        assertEquals(Long.valueOf(71), contacts.written.get(1).getAsLong(Data.RAW_CONTACT_ID));
        assertEquals(Long.valueOf(71), contacts.written.get(2).getAsLong(Data.RAW_CONTACT_ID));
        assertEquals("+12025550197", contacts.written.get(2).getAsString(Phone.NUMBER));
    }

    @Test(expected = OperationApplicationException.class)
    public void aContactChangedByAnotherAppRejectsTheStaleUpdate() throws Exception {
        ContactEditor.Source source = new ContactEditor.Source(8, "casey@example.com");
        source.name = new ContactEditor.Name(11, 3, "Casey", "Rowan", false);
        contacts.updateCount = 0;
        ContactEditor.save(resolver, source, "Casey", "Reed", new ArrayList<>());
    }

    private static final class RecordingContacts extends ContentProvider {
        final List<Uri> updates = new ArrayList<>();
        final List<Uri> inserts = new ArrayList<>();
        final List<ContentValues> written = new ArrayList<>();
        int deletions;
        int updateCount = 1;
        String version;

        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return null; }
        @Override public Cursor query(Uri uri, String[] columns, String selection, String[] args, String order) {
            return null;
        }
        @Override public Uri insert(Uri uri, ContentValues values) {
            inserts.add(uri);
            written.add(new ContentValues(values));
            return ContentUris.withAppendedId(uri, 70 + inserts.size());
        }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
            updates.add(uri);
            written.add(new ContentValues(values));
            version = args[0];
            return updateCount;
        }
        @Override public int delete(Uri uri, String selection, String[] args) {
            deletions++;
            return 1;
        }
    }
}
