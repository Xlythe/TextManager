package com.xlythe.sms.util;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.PhoneLookup;

import androidx.annotation.Nullable;
import androidx.annotation.AnyThread;
import androidx.core.content.ContextCompat;

/** What the contacts call a phone number: Mobile, Home, Work, or a label the user typed. */
public final class PhoneTypes {
    private PhoneTypes() {}

    /**
     * The kind of number the contacts save {@code number} as, in the user's language, or null when no
     * contact has it or the contacts can't be read.
     */
    @AnyThread
    @Nullable
    public static CharSequence of(Context context, String number) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        Uri lookup = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
        try (Cursor rows = context.getContentResolver().query(lookup,
                new String[] {PhoneLookup.TYPE, PhoneLookup.LABEL}, null, null, null)) {
            if (rows == null || !rows.moveToFirst() || rows.isNull(0)) {
                return null;
            }
            return Phone.getTypeLabel(context.getResources(), rows.getInt(0), rows.getString(1));
        } catch (SecurityException revoked) {
            return null;
        }
    }
}
