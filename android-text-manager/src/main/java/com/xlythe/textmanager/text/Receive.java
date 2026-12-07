package com.xlythe.textmanager.text;

import java.util.ArrayList;
import java.util.List;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import java.util.Arrays;
import android.provider.BaseColumns;
import android.telephony.SmsMessage;
import android.text.TextUtils;

import java.util.Calendar;
import java.util.Collections;
import java.util.GregorianCalendar;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Receive {
    private static final String TAG = Receive.class.getSimpleName();

    public static final String[] SMS_PROJECTION = new String[] {
            // Base item ID
            BaseColumns._ID,
            // Conversation (thread) ID
            Mock.Telephony.Sms.Conversations.THREAD_ID,
            // Date values
            Mock.Telephony.Sms.DATE,
            Mock.Telephony.Sms.DATE_SENT,
            // For SMS only
            Mock.Telephony.Sms.ADDRESS,
            Mock.Telephony.Sms.BODY,
            Mock.Telephony.Sms.TYPE,
            Mock.Telephony.Sms.STATUS
    };

    // Email Address Pattern.
    private static final Pattern EMAIL_ADDRESS_PATTERN = Pattern.compile(
            "[a-zA-Z0-9\\+\\.\\_\\%\\-]{1,256}" + "\\@" + "[a-zA-Z0-9][a-zA-Z0-9\\-]{0,64}" +
            "(" + "\\." + "[a-zA-Z0-9][a-zA-Z0-9\\-]{0,25}" + ")+"
    );

    // Name Address Email Pattern.
    private static final Pattern NAME_ADDR_EMAIL_PATTERN = Pattern.compile("\\s*(\"[^\"]*\"|[^<>\"]+)\\s*<([^<>]+)>\\s*");

    static Text fromBroadcast(Context context, SmsMessage[] messages) {
        SmsMessage first = messages[0];
        String address = first.getDisplayOriginatingAddress();
        long thread = address == null ? -1 : getOrCreateThreadId(context, address);
        return fromBroadcast(messages, thread);
    }

    static Text fromBroadcast(SmsMessage[] messages, long thread) {
        SmsMessage first = messages[0];
        String address = first.getDisplayOriginatingAddress();
        return new Text(-1, thread, checkDate(first), -1, Mock.Telephony.Sms.STATUS_NONE,
                messageBody(messages), true, false, address, Collections.singleton(address), null);
    }

    private static String messageBody(SmsMessage[] messages) {
        StringBuilder body = new StringBuilder();
        for (SmsMessage part : messages) {
            if (part.getDisplayMessageBody() != null) body.append(part.getDisplayMessageBody());
        }
        return replaceFormFeeds(body.toString());
    }

    /**
     * Store message in the content provider.
     * @param context Context
     * @param msgs Array of SMS Messages
     * @param error Error code
     */
    public static Text storeMessage(Context context, SmsMessage[] msgs, int error) {
        return storeMessage(context, msgs, error, -1);
    }

    static Text storeMessage(Context context, SmsMessage[] msgs, int error, int subscription) {
        SmsMessage sms = msgs[0];

        // Add everything but the message body
        ContentValues values = extractContentValues(sms);
        values.put(Mock.Telephony.Sms.ERROR_CODE, error);
        if (Build.VERSION.SDK_INT >= 22 && subscription >= 0) values.put(Mock.Telephony.Sms.SUBSCRIPTION_ID, subscription);

        // Add the message body
        values.put(Mock.Telephony.Sms.Inbox.BODY, messageBody(msgs));

        // The phone delivers a message again if the app stopped after storing it but before
        // finishing its broadcast, so a message already in the inbox isn't stored or shown twice.
        if (isAlreadyStored(context, values)) return null;

        // Make sure there is a thread id.
        Long threadId = values.getAsLong(Mock.Telephony.Sms.THREAD_ID);
        String address = values.getAsString(Mock.Telephony.Sms.ADDRESS);

        // If it doesn't exist, create a thread id.
        if(((threadId == null) || (threadId == 0)) && (address != null)) {
            threadId = getOrCreateThreadId(context, address);
            if (threadId >= 0) values.put(Mock.Telephony.Sms.THREAD_ID, threadId);
        }

        // Add to content provider
        Uri msg = context.getContentResolver().insert(Mock.Telephony.Sms.Inbox.CONTENT_URI, values);
        if (msg == null) return null;
        String[] projection = SMS_PROJECTION;
        if (Build.VERSION.SDK_INT >= 22) {
            projection = Arrays.copyOf(SMS_PROJECTION, SMS_PROJECTION.length + 1);
            projection[SMS_PROJECTION.length] = Mock.Telephony.Sms.SUBSCRIPTION_ID;
        } else if (Build.VERSION.SDK_INT < 16) {
            List<String> columns = new ArrayList<>(Arrays.asList(SMS_PROJECTION));
            columns.remove(Mock.Telephony.Sms.DATE_SENT);
            projection = columns.toArray(new String[0]);
        }
        try (Cursor c = context.getContentResolver().query(msg, projection, null, null, null)) {
            return c != null && c.moveToFirst() ? new Text(c, null) : null;
        }
    }

    /** Whether the inbox holds a message from the same sender, sent at the same time, saying the same. */
    private static boolean isAlreadyStored(Context context, ContentValues values) {
        String address = values.getAsString(Mock.Telephony.Sms.ADDRESS);
        Long sent = values.getAsLong(Mock.Telephony.Sms.DATE_SENT);
        if (address == null || sent == null || sent <= 0) return false;
        String selection = Mock.Telephony.Sms.ADDRESS + "=? AND " + Mock.Telephony.Sms.DATE_SENT + "=? AND "
                + Mock.Telephony.Sms.BODY + "=?";
        String[] args = {address, Long.toString(sent), values.getAsString(Mock.Telephony.Sms.BODY)};
        try (Cursor rows = context.getContentResolver().query(Mock.Telephony.Sms.Inbox.CONTENT_URI,
                new String[] {BaseColumns._ID}, selection, args, null)) {
            return rows != null && rows.moveToFirst();
        }
    }

    /**
     * Some providers send formfeeds in their messages. Convert those formfeeds to newlines.
     * @param s String of the message body
     * @return The message with newlines instead of formfeeds
     */
    private static String replaceFormFeeds(String s) {
        return s == null ? "" : s.replace('\f', '\n');
    }

    /**
     * Adds values except for message body.
     * @param sms SMS message
     * @return Content values
     */
    private static ContentValues extractContentValues(SmsMessage sms) {
        ContentValues values = new ContentValues();
        values.put(Mock.Telephony.Sms.Inbox.ADDRESS, sms.getDisplayOriginatingAddress());
        values.put(Mock.Telephony.Sms.Inbox.DATE, checkDate(sms));
        values.put(Mock.Telephony.Sms.Inbox.DATE_SENT, sms.getTimestampMillis());
        values.put(Mock.Telephony.Sms.Inbox.PROTOCOL, sms.getProtocolIdentifier());
        values.put(Mock.Telephony.Sms.Inbox.READ, 0);
        values.put(Mock.Telephony.Sms.Inbox.SEEN, 0);
        if(sms.getPseudoSubject().length() > 0) {
            values.put(Mock.Telephony.Sms.Inbox.SUBJECT, sms.getPseudoSubject());
        }
        values.put(Mock.Telephony.Sms.Inbox.REPLY_PATH_PRESENT, sms.isReplyPathPresent() ? 1 : 0);
        values.put(Mock.Telephony.Sms.Inbox.SERVICE_CENTER, sms.getServiceCenterAddress());
        return values;
    }

    /**
     * Check to make sure the date isn't fake
     * @param sms SMS message
     * @return date
     */
    private static long checkDate(SmsMessage sms){
        Calendar buildDate = new GregorianCalendar(2011, 8, 18); // 18 Sep 2011
        Calendar nowDate = new GregorianCalendar();
        long now = System.currentTimeMillis();
        nowDate.setTimeInMillis(now);
        if(nowDate.before(buildDate)) {
            now = sms.getTimestampMillis();
        }
        return now;
    }

    /**
     * Create thread id.
     * @param context Context
     * @param recipient Recipient
     * @return Thread id
     */
    public static long getOrCreateThreadId(Context context, String recipient) {
        Uri.Builder uriBuilder = Uri.parse("content://mms-sms/threadID").buildUpon();
        if (isEmailAddress(recipient)) {
            recipient = extractAddrSpec(recipient);
        }

        uriBuilder.appendQueryParameter("recipient", recipient);

        Uri uri = uriBuilder.build();
        Cursor cursor = context.getContentResolver().query(uri, new String[]{Mock.Telephony.MmsSms._ID}, null, null, null);
        if (cursor != null) {
            try {
                if (cursor.moveToFirst()) {
                    return cursor.getLong(0);
                }
            } finally {
                cursor.close();
            }
        }

        return -1L;
    }

    /**
     * Check if it is an email address
     * @param address Address
     * @return Boolean
     */
    private static boolean isEmailAddress(String address) {
        if (TextUtils.isEmpty(address)) {
            return false;
        }
        String s = extractAddrSpec(address);
        Matcher match = EMAIL_ADDRESS_PATTERN.matcher(s);
        return match.matches();
    }

    /**
     * Get the name of the address
     * @param address Address
     * @return String
     */
    private static String extractAddrSpec(String address) {
        Matcher match = NAME_ADDR_EMAIL_PATTERN.matcher(address);

        if (match.matches()) {
            return match.group(2);
        }
        return address;
    }
}
