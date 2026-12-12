package com.xlythe.textmanager.text;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.BaseColumns;
import android.text.TextUtils;

import com.xlythe.textmanager.text.Mock.Telephony;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Searches both provider tables without depending on the combined index grouping by thread. */
final class TextSearch {
    private static final int MMS_BATCH_SIZE = 200;
    private static final Uri MMS_PARTS = Uri.withAppendedPath(Telephony.Mms.CONTENT_URI, "part");
    private static final String[] SMS_COLUMNS = columns(BaseColumns._ID, Telephony.Sms.THREAD_ID,
            Telephony.Sms.DATE, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.TYPE,
            Telephony.Sms.STATUS);
    private static final String[] MMS_COLUMNS = columns(BaseColumns._ID, Telephony.Mms.THREAD_ID,
            Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.STATUS);
    private static final String[] MMS_PART_COLUMNS = {BaseColumns._ID, Telephony.Mms.Part.CONTENT_TYPE,
            Telephony.Mms.Part.TEXT, Telephony.Mms.Part.MSG_ID};

    private TextSearch() {}

    static List<Text> find(ContentResolver resolver, String query) {
        String trimmed = query.trim();
        if (trimmed.isEmpty()) return Collections.emptyList();
        // A typed %, _ or backslash is part of the message text.
        String pattern = "%" + trimmed.replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_") + "%";
        List<Text> matches = new ArrayList<>();
        findSms(resolver, pattern, matches);
        List<String> mmsIds = findMmsIds(resolver, pattern);
        for (int start = 0; start < mmsIds.size(); start += MMS_BATCH_SIZE) {
            int end = Math.min(start + MMS_BATCH_SIZE, mmsIds.size());
            readMms(resolver, mmsIds.subList(start, end), matches);
        }
        checkCancelled();
        Collections.sort(matches, (left, right) -> Long.compare(right.getTimestamp(), left.getTimestamp()));
        return matches;
    }

    private static void findSms(ContentResolver resolver, String pattern, List<Text> matches) {
        String selection = Telephony.Sms.BODY + " LIKE ? ESCAPE '\\' AND "
                + Telephony.Sms.TYPE + " != " + Telephony.Sms.MESSAGE_TYPE_DRAFT;
        try (Cursor rows = resolver.query(Telephony.Sms.CONTENT_URI, SMS_COLUMNS, selection,
                new String[] {pattern}, null)) {
            if (rows == null) return;
            while (rows.moveToNext()) {
                checkCancelled();
                matches.add(new Text(rows, false));
            }
        }
    }

    private static List<String> findMmsIds(ContentResolver resolver, String pattern) {
        checkCancelled();
        String selection = Telephony.Mms.Part.CONTENT_TYPE + " IN (?, ?) AND "
                + Telephony.Mms.Part.TEXT + " LIKE ? ESCAPE '\\'";
        Set<String> ids = new LinkedHashSet<>();
        try (Cursor parts = resolver.query(MMS_PARTS, new String[] {Telephony.Mms.Part.MSG_ID},
                selection, new String[] {"text/plain", "text/html", pattern}, null)) {
            if (parts != null) {
                while (parts.moveToNext()) {
                    checkCancelled();
                    ids.add(parts.getString(0));
                }
            }
        }
        return new ArrayList<>(ids);
    }

    private static void readMms(ContentResolver resolver, List<String> ids, List<Text> matches) {
        checkCancelled();
        String in = " IN (" + TextUtils.join(",", Collections.nCopies(ids.size(), "?")) + ")";
        String[] args = ids.toArray(new String[0]);
        Map<Long, Text> batch = new LinkedHashMap<>();
        try (Cursor rows = resolver.query(Telephony.Mms.CONTENT_URI, MMS_COLUMNS,
                BaseColumns._ID + in + " AND " + Telephony.Mms.MESSAGE_BOX + " != "
                        + Telephony.Mms.MESSAGE_BOX_DRAFTS, args, null)) {
            if (rows == null) return;
            while (rows.moveToNext()) {
                checkCancelled();
                Text message = new Text(rows, true);
                batch.put(message.getIdAsLong(), message);
            }
        }
        if (batch.isEmpty()) return;
        try (Cursor parts = resolver.query(MMS_PARTS, MMS_PART_COLUMNS,
                Telephony.Mms.Part.MSG_ID + in, args, null)) {
            if (parts == null) return;
            int owner = parts.getColumnIndexOrThrow(Telephony.Mms.Part.MSG_ID);
            while (parts.moveToNext()) {
                checkCancelled();
                Text message = batch.get(parts.getLong(owner));
                if (message != null) message.readPart(parts);
            }
        }
        for (Text message : batch.values()) {
            if (!TextUtils.isEmpty(message.getBody())) matches.add(message);
        }
    }

    private static String[] columns(String... base) {
        if (Build.VERSION.SDK_INT < 22) return base;
        String[] result = Arrays.copyOf(base, base.length + 1);
        result[base.length] = Telephony.Sms.SUBSCRIPTION_ID;
        return result;
    }

    private static void checkCancelled() {
        if (java.lang.Thread.currentThread().isInterrupted()) throw new CancellationException();
    }
}
