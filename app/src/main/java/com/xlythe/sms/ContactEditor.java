package com.xlythe.sms;

import android.content.ContentUris;
import android.content.Intent;
import android.net.Uri;
import android.provider.ContactsContract;
import android.telephony.PhoneNumberUtils;
import android.text.TextUtils;
import android.util.Patterns;

import androidx.annotation.Nullable;

import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import java.util.LinkedHashSet;
import java.util.Set;

final class ContactEditor {
    private ContactEditor() {}

    @Nullable
    static Intent intentFor(Contact contact) {
        Intent intent;
        if (contact.getIdAsLong() >= 0) {
            Uri lookup = ContactsContract.Contacts.getLookupUri(contact.getIdAsLong(), contact.getLookupKey());
            if (lookup == null) {
                lookup = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact.getIdAsLong());
            }
            intent = new Intent(Intent.ACTION_EDIT)
                    .setDataAndType(lookup, ContactsContract.Contacts.CONTENT_ITEM_TYPE);
        } else {
            String address = contact.getNumber();
            if (!isContactAddress(address)) return null;
            boolean email = Patterns.EMAIL_ADDRESS.matcher(address).matches();
            intent = new Intent(Intent.ACTION_INSERT_OR_EDIT)
                    .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                    .putExtra(email ? ContactsContract.Intents.Insert.EMAIL : ContactsContract.Intents.Insert.PHONE,
                            address);
        }
        // Return to the conversation details when the system editor finishes saving.
        return intent.putExtra("finishActivityOnSaveCompleted", true);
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
