package com.xlythe.sms;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.provider.BlockedNumberContract;
import android.provider.BlockedNumberContract.BlockedNumbers;

import com.xlythe.textmanager.text.TextManager;

import java.util.ArrayList;
import java.util.List;

/** Reads and writes Android's shared call and message block list. */
final class BlockedSenders {
    private BlockedSenders() {}

    static boolean available(Context context) {
        return TextManager.getInstance(context).isDefaultSmsPackage()
                && BlockedNumberContract.canCurrentUserBlockNumbers(context);
    }

    static boolean isBlocked(Context context, String address) {
        return BlockedNumberContract.isBlocked(context, address);
    }

    static boolean block(Context context, String address) {
        if (!available(context)) return false;
        if (isBlocked(context, address)) return true;
        ContentValues values = new ContentValues();
        values.put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, address);
        return context.getContentResolver().insert(BlockedNumbers.CONTENT_URI, values) != null;
    }

    static boolean unblock(Context context, String address) {
        if (!available(context)) return false;
        BlockedNumberContract.unblock(context, address);
        return !isBlocked(context, address);
    }

    static List<String> list(Context context) {
        if (!available(context)) throw new IllegalStateException("Blocked numbers are unavailable");
        List<String> addresses = new ArrayList<>();
        try (Cursor rows = context.getContentResolver().query(BlockedNumbers.CONTENT_URI,
                new String[]{BlockedNumbers.COLUMN_ORIGINAL_NUMBER}, null, null, null)) {
            if (rows == null) throw new IllegalStateException("Blocked number provider is unavailable");
            while (rows.moveToNext()) addresses.add(rows.getString(0));
        }
        addresses.sort(String.CASE_INSENSITIVE_ORDER);
        return addresses;
    }
}
