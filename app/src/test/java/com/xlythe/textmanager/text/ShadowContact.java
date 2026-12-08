package com.xlythe.textmanager.text;

import android.content.Context;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.ContactsContract;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;

import java.util.List;

@Implements(Contact.class)
public class ShadowContact {
    public static Contact getInstance(String number) {
        return new Contact(number);
    }

    public static Contact getInstance(String number, String displayName) {
        return new Contact(number, displayName);
    }

    /** A saved contact with a photo, as the contacts provider returns one. */
    public static Contact getInstance(String number, String displayName, Uri photo) {
        MatrixCursor cursor = new MatrixCursor(new String[] {
                ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.Contacts.PHOTO_URI});
        cursor.addRow(new Object[] {1L, displayName, photo.toString()});
        cursor.moveToFirst();
        return new Contact(number, cursor);
    }
}
