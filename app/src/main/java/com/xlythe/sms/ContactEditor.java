package com.xlythe.sms;

import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.OperationApplicationException;
import android.database.Cursor;
import android.net.Uri;
import android.os.RemoteException;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;
import android.telephony.PhoneNumberUtils;
import android.text.TextUtils;
import android.util.Patterns;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ContactEditor {
    static final String ADDRESS = "contact.address";
    static final String CONVERSATION = "contact.conversation";
    static final String PARTICIPANT = "contact.participant";

    private ContactEditor() {}

    @Nullable
    static Intent intentFor(Context context, Contact contact, long conversation) {
        String address = contact.getNumber();
        Intent intent = new Intent(context, ContactEditorActivity.class)
                .putExtra(ADDRESS, address)
                .putExtra(PARTICIPANT, contact)
                .putExtra(CONVERSATION, conversation);
        if (contact.getIdAsLong() >= 0) {
            Uri lookup = Contacts.getLookupUri(contact.getIdAsLong(), contact.getLookupKey());
            if (lookup == null) {
                lookup = ContentUris.withAppendedId(Contacts.CONTENT_URI, contact.getIdAsLong());
            }
            return intent.setData(lookup);
        }
        return isContactAddress(address) ? intent : null;
    }

    @WorkerThread
    static List<Source> load(ContentResolver resolver, @Nullable Uri lookup, @Nullable String address) {
        if (lookup == null) {
            Source source = new Source(-1, null);
            if (isContactAddress(address)) {
                boolean email = Patterns.EMAIL_ADDRESS.matcher(address).matches();
                source.fields.add(Field.newAddress(email, address));
            }
            return java.util.Collections.singletonList(source);
        }

        Uri contact = Contacts.lookupContact(resolver, lookup);
        if (contact == null) return java.util.Collections.emptyList();
        String id = Long.toString(ContentUris.parseId(contact));
        Map<Long, Source> byId = new LinkedHashMap<>();
        try (Cursor cursor = resolver.query(RawContacts.CONTENT_URI,
                new String[]{RawContacts._ID, RawContacts.ACCOUNT_NAME},
                RawContacts.CONTACT_ID + "=? AND " + RawContacts.DELETED + "=0",
                new String[]{id}, RawContacts._ID)) {
            if (cursor == null) return java.util.Collections.emptyList();
            while (cursor.moveToNext()) {
                long rawId = cursor.getLong(0);
                byId.put(rawId, new Source(rawId, cursor.getString(1)));
            }
        }
        // Some Contacts providers omit the read-only flag from their public projection.
        // The provider still enforces access on the write, including the expected row count.
        try (Cursor cursor = resolver.query(Data.CONTENT_URI, null,
                Data.CONTACT_ID + "=? AND (" + Data.MIMETYPE + "=? OR " + Data.MIMETYPE
                        + "=? OR " + Data.MIMETYPE + "=?)",
                new String[]{id, StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE},
                Data.IS_PRIMARY + " DESC, " + Data._ID)) {
            if (cursor == null) return java.util.Collections.emptyList();
            int dataId = cursor.getColumnIndexOrThrow(Data._ID);
            int rawId = cursor.getColumnIndexOrThrow(Data.RAW_CONTACT_ID);
            int type = cursor.getColumnIndexOrThrow(Data.MIMETYPE);
            int value = cursor.getColumnIndexOrThrow(Data.DATA1);
            int secondary = cursor.getColumnIndexOrThrow(Data.DATA2);
            int tertiary = cursor.getColumnIndexOrThrow(Data.DATA3);
            int version = cursor.getColumnIndexOrThrow(Data.DATA_VERSION);
            int readOnlyColumn = cursor.getColumnIndex(Data.IS_READ_ONLY);
            while (cursor.moveToNext()) {
                Source source = byId.get(cursor.getLong(rawId));
                if (source == null) continue;
                boolean readOnly = readOnlyColumn >= 0 && cursor.getInt(readOnlyColumn) != 0;
                String mime = cursor.getString(type);
                if (StructuredName.CONTENT_ITEM_TYPE.equals(mime)) {
                    if (source.name == null) {
                        source.name = new Name(cursor.getLong(dataId), cursor.getLong(version),
                                nonNull(cursor.getString(secondary)), nonNull(cursor.getString(tertiary)), readOnly);
                    }
                } else {
                    boolean email = Email.CONTENT_ITEM_TYPE.equals(mime);
                    Field field = new Field(cursor.getLong(dataId), cursor.getLong(version), email,
                            cursor.getInt(secondary), cursor.getString(tertiary), nonNull(cursor.getString(value)), readOnly);
                    source.fields.add(field);
                    source.matchesConversation |= sameAddress(address, field);
                }
            }
        }
        List<Source> sources = new ArrayList<>(byId.values());
        sources.sort((left, right) -> Boolean.compare(right.matchesConversation, left.matchesConversation));
        return sources;
    }

    @WorkerThread
    static void save(ContentResolver resolver, Source source, String given, String family,
                     List<Field> fields) throws RemoteException, OperationApplicationException {
        List<ContentProviderOperation> changes = new ArrayList<>();
        if (source.id < 0) {
            changes.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                    .withValue(RawContacts.ACCOUNT_NAME, null)
                    .withValue(RawContacts.ACCOUNT_TYPE, null)
                    .build());
        }
        Name name = source.name;
        if (name == null || (!name.readOnly && (!given.equals(name.given) || !family.equals(name.family)))) {
            if (name != null || !given.isEmpty() || !family.isEmpty() || source.id < 0) {
                ContentProviderOperation.Builder change = name == null
                        ? insertData(source.id, StructuredName.CONTENT_ITEM_TYPE)
                        : updateData(name.id, name.version).withValue(StructuredName.DISPLAY_NAME, null);
                changes.add(change.withValue(StructuredName.GIVEN_NAME, emptyToNull(given))
                        .withValue(StructuredName.FAMILY_NAME, emptyToNull(family)).build());
            }
        }
        for (Field field : fields) {
            if (field.readOnly || field.value.equals(field.originalValue) && field.id >= 0) continue;
            if (field.value.isEmpty() && field.id >= 0) {
                changes.add(ContentProviderOperation.newDelete(ContentUris.withAppendedId(Data.CONTENT_URI, field.id))
                        .withSelection(Data.DATA_VERSION + "=?", new String[]{Long.toString(field.version)})
                        .withExpectedCount(1).build());
            } else if (field.id < 0 && !field.value.isEmpty()) {
                changes.add(insertData(source.id, field.email ? Email.CONTENT_ITEM_TYPE : Phone.CONTENT_ITEM_TYPE)
                        .withValue(Data.DATA1, field.value)
                        .withValue(Data.DATA2, field.kind).build());
            } else if (field.id >= 0) {
                changes.add(updateData(field.id, field.version).withValue(Data.DATA1, field.value).build());
            }
        }
        if (!changes.isEmpty()) resolver.applyBatch(ContactsContract.AUTHORITY, new ArrayList<>(changes));
    }

    private static ContentProviderOperation.Builder insertData(long source, String mime) {
        ContentProviderOperation.Builder row = ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValue(Data.MIMETYPE, mime);
        return source < 0 ? row.withValueBackReference(Data.RAW_CONTACT_ID, 0)
                : row.withValue(Data.RAW_CONTACT_ID, source);
    }

    private static ContentProviderOperation.Builder updateData(long id, long version) {
        return ContentProviderOperation.newUpdate(ContentUris.withAppendedId(Data.CONTENT_URI, id))
                .withSelection(Data.DATA_VERSION + "=?", new String[]{Long.toString(version)})
                .withExpectedCount(1);
    }

    private static boolean sameAddress(@Nullable String address, Field field) {
        return address != null && (field.email ? address.equalsIgnoreCase(field.value)
                : PhoneNumberUtils.compare(address, field.value));
    }

    private static String nonNull(@Nullable String value) {
        return value == null ? "" : value;
    }

    @Nullable
    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }

    static final class Source {
        final long id;
        @Nullable final String account;
        final List<Field> fields = new ArrayList<>();
        @Nullable Name name;
        boolean matchesConversation;

        Source(long id, @Nullable String account) {
            this.id = id;
            this.account = account;
        }
    }

    static final class Name {
        final long id;
        final long version;
        final String given;
        final String family;
        final boolean readOnly;

        Name(long id, long version, String given, String family, boolean readOnly) {
            this.id = id;
            this.version = version;
            this.given = given;
            this.family = family;
            this.readOnly = readOnly;
        }
    }

    static final class Field {
        final long id;
        final long version;
        final boolean email;
        final int kind;
        @Nullable final String label;
        final String originalValue;
        final String value;
        final boolean readOnly;

        Field(long id, long version, boolean email, int kind, @Nullable String label,
              String value, boolean readOnly) {
            this(id, version, email, kind, label, value, value, readOnly);
        }

        private Field(long id, long version, boolean email, int kind, @Nullable String label,
                      String originalValue, String value, boolean readOnly) {
            this.id = id;
            this.version = version;
            this.email = email;
            this.kind = kind;
            this.label = label;
            this.originalValue = originalValue;
            this.value = value;
            this.readOnly = readOnly;
        }

        static Field newAddress(boolean email, String value) {
            return new Field(-1, -1, email, email ? Email.TYPE_OTHER : Phone.TYPE_MOBILE, null, value, false);
        }

        Field withValue(String value) {
            return new Field(id, version, email, kind, label, originalValue, value, readOnly);
        }
    }

    /** Resolves the existing conversation addresses against the updated contacts. */
    static Set<Contact> refreshParticipants(TextManager manager, Text latest) {
        Set<Contact> updated = new LinkedHashSet<>();
        for (Contact contact : manager.getMembersExceptMe(latest).get()) {
            String address = contact.getNumber();
            updated.add(isContactAddress(address) ? manager.lookupContact(address, latest.getSubscriptionId())
                    : contact);
        }
        return updated;
    }

    private static boolean isContactAddress(@Nullable String address) {
        return !TextUtils.isEmpty(address) && (Patterns.EMAIL_ADDRESS.matcher(address).matches()
                || PhoneNumberUtils.isWellFormedSmsAddress(address));
    }
}
