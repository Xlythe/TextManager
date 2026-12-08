package com.xlythe.sms.util;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.telephony.PhoneNumberUtils;
import android.text.TextUtils;
import android.util.Log;
import android.util.LruCache;

import androidx.annotation.AnyThread;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Picks the colour of a contact's avatar: the colour of their conversation when they have one.
 * It only looks conversations up. Asking the provider for a thread id ({@code mms-sms/threadID})
 * creates the conversation when it is missing, so an avatar drawn for a search result, a group
 * member or the user themself would leave an empty conversation behind.
 */
public final class ContactColors {
    private static final String TAG = ContactColors.class.getSimpleName();

    /** Every address the telephony provider has seen, each with the id threads refer to it by. */
    @VisibleForTesting
    static final Uri CANONICAL_ADDRESSES = Uri.parse("content://mms-sms/canonical-addresses");

    /** The threads table itself, without joining each thread's latest message. */
    @VisibleForTesting
    static final Uri THREADS = Uri.parse("content://mms-sms/conversations?simple=true");

    /** How long a contact without a conversation keeps its fallback colour before it is looked up again. */
    @VisibleForTesting
    static final long NO_THREAD_RECHECK_MS = 10_000;

    /** Phone numbers whose last this-many digits match are taken as one number, as the provider does. */
    private static final int MIN_MATCH = 7;

    /** Colours of contacts found to have a conversation, by address. Thread ids don't change. */
    private static final LruCache<String, Integer> THREAD_COLORS = new LruCache<>(50);

    /**
     * When each address without a conversation was last looked up. A list redraws its avatars on
     * every bind, so a miss is remembered for a while rather than queried again each time, and is
     * then looked up again in case a conversation has started since.
     */
    private static final LruCache<String, Long> NO_THREAD = new LruCache<>(50);

    private ContactColors() {}

    /** Returns the avatar colour for an address. Never creates a conversation. */
    @AnyThread
    public static int get(Context context, @Nullable String address) {
        if (TextUtils.isEmpty(address)) return ColorUtils.getColor(context, -1);
        Integer color = THREAD_COLORS.get(address);
        if (color != null) return ColorUtils.inTheme(context, color);

        long now = SystemClock.elapsedRealtime();
        Long checked = NO_THREAD.get(address);
        if (checked == null || now - checked >= NO_THREAD_RECHECK_MS) {
            long threadId = findThreadId(context, address);
            if (threadId >= 0) {
                color = ColorUtils.getColor(threadId);
                THREAD_COLORS.put(address, color);
                NO_THREAD.remove(address);
                return ColorUtils.inTheme(context, color);
            }
            NO_THREAD.put(address, now);
        }
        return ColorUtils.getColor(context, fallbackKey(address));
    }

    /**
     * Returns the id of the one-to-one conversation with an address, or -1 when there is none or
     * the provider can't be read.
     */
    @AnyThread
    @VisibleForTesting
    static long findThreadId(Context context, String address) {
        try {
            List<String> ids = canonicalIds(context, address);
            if (ids.isEmpty()) return -1;
            String selection = "recipient_ids IN (" + TextUtils.join(",", Collections.nCopies(ids.size(), "?")) + ")";
            try (Cursor threads = context.getContentResolver().query(
                    THREADS, new String[] {"_id"}, selection, ids.toArray(new String[0]), null)) {
                if (threads != null && threads.moveToFirst()) return threads.getLong(0);
            }
        } catch (RuntimeException e) {
            // Some providers refuse these tables; the avatar then takes its fallback colour.
            Log.w(TAG, "Unable to look up the conversation for an address", e);
        }
        return -1;
    }

    /** Returns the ids of every stored address that is the same phone number or email as this one. */
    private static List<String> canonicalIds(Context context, String address) {
        List<String> ids = new ArrayList<>();
        try (Cursor addresses = context.getContentResolver().query(
                CANONICAL_ADDRESSES, new String[] {"_id", "address"}, null, null, null)) {
            if (addresses == null) return ids;
            while (addresses.moveToNext()) {
                if (sameAddress(context, address, addresses.getString(1))) ids.add(addresses.getString(0));
            }
        }
        return ids;
    }

    private static boolean sameAddress(Context context, String a, @Nullable String b) {
        if (b == null) return false;
        if (a.contains("@") || b.contains("@")) return a.equalsIgnoreCase(b);
        return PhoneNumberUtils.compare(context, a, b);
    }

    /**
     * Returns a stable number for an address without a conversation: its last digits, so the
     * same phone number written two ways gets one colour, or else a hash of the address.
     */
    @VisibleForTesting
    static long fallbackKey(String address) {
        String digits = address.replaceAll("[^0-9]", "");
        if (digits.length() >= MIN_MATCH && !address.contains("@")) {
            return Long.parseLong(digits.substring(digits.length() - MIN_MATCH));
        }
        return address.toLowerCase(Locale.ROOT).hashCode() & 0x7fffffffL;
    }

    /** Forgets every looked-up colour, so each test starts with an empty cache. */
    @VisibleForTesting
    static void clearCache() {
        THREAD_COLORS.evictAll();
        NO_THREAD.evictAll();
    }
}
