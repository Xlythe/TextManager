package com.xlythe.textmanager.text;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.telephony.ServiceState;
import android.telephony.TelephonyManager;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import androidx.work.BackoffPolicy;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.xlythe.textmanager.R;
import com.xlythe.textmanager.text.sms.SmsSendRequest;

import java.util.concurrent.TimeUnit;

final class SmsRadioRetry {
    static final String MESSAGE_ID = "radio_retry_message_id";
    static final String FAILED_DATE = "radio_retry_failed_date";
    static final String SUBSCRIPTION = "radio_retry_subscription";

    private SmsRadioRetry() {}

    static boolean enabled(Context context, int subscription) {
        return optedIn(context) && subscription >= 0
                && TelephonyPermissions.canSendSms(context)
                && TelephonyPermissions.has(context, Manifest.permission.READ_PHONE_STATE)
                && TextManager.getInstance(context).isDefaultSmsPackage();
    }

    private static boolean optedIn(Context context) {
        return Build.VERSION.SDK_INT >= 26
                && context.getResources().getBoolean(R.bool.textmanager_retry_sms_when_radio_returns);
    }

    static void schedule(Context context, String messageId, int subscription, Data.Builder options) {
        if (!enabled(context, subscription)) return;
        WorkManager manager = workManager(context);
        if (manager == null) return;
        Row row = Row.read(context.getContentResolver(), messageId);
        if (row == null) return;
        OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(SendService.class)
                .addTag(SendService.WORK_TAG)
                .addTag(tag(row.threadId))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
                .setInputData(options.putString(MESSAGE_ID, messageId)
                        .putLong(FAILED_DATE, row.date)
                        .putInt(SUBSCRIPTION, subscription)
                        .build())
                .build();
        manager.enqueueUniqueWork(workName(messageId, row.date), ExistingWorkPolicy.KEEP, work);
    }

    static void cancel(Context context, Text message) {
        if (message.isMms() || message.getIdAsLong() <= 0 || !optedIn(context)) return;
        WorkManager manager = workManager(context);
        if (manager != null) manager.cancelUniqueWork(workName(message.getId(), message.getTimestamp()));
    }

    static LiveData<Boolean> waiting(Context context, Thread thread) {
        WorkManager manager = optedIn(context) ? workManager(context) : null;
        if (manager == null) return new MutableLiveData<>(false);
        return Transformations.map(manager.getWorkInfosByTagLiveData(tag(thread.getId())), work -> {
            for (WorkInfo request : work) {
                if (!request.getState().isFinished()) return true;
            }
            return false;
        });
    }

    @Nullable
    private static WorkManager workManager(Context context) {
        try {
            return WorkManager.getInstance(context);
        } catch (IllegalStateException notInitialized) {
            // A conversation can be read without the background send queue.
            return null;
        }
    }

    private static String tag(String threadId) {
        return "com.xlythe.textmanager.text.RADIO_RETRY." + threadId;
    }

    private static String workName(String messageId, long date) {
        return "radio-retry-sms-" + messageId + "-" + date;
    }

    @RequiresApi(26)
    @SuppressLint("MissingPermission") // Checked by enabled() before the worker queries telephony.
    static boolean inService(Context context, int subscription) {
        TelephonyManager phone = context.getSystemService(TelephonyManager.class);
        if (phone == null) return false;
        ServiceState state = phone.createForSubscriptionId(subscription).getServiceState();
        return state != null && state.getState() == ServiceState.STATE_IN_SERVICE;
    }

    static Uri rowUri(String messageId) {
        return Uri.withAppendedPath(Mock.Telephony.Sms.CONTENT_URI, messageId);
    }

    static final class Row {
        final Uri uri;
        final String threadId;
        final long date;
        final SmsSendRequest request;

        private Row(Uri uri, String threadId, long date, SmsSendRequest request) {
            this.uri = uri;
            this.threadId = threadId;
            this.date = date;
            this.request = request;
        }

        @Nullable
        static Row read(ContentResolver resolver, String messageId) {
            Uri uri = rowUri(messageId);
            try (Cursor cursor = resolver.query(uri, new String[]{Mock.Telephony.Sms.THREAD_ID,
                    Mock.Telephony.Sms.DATE, Mock.Telephony.Sms.ADDRESS, Mock.Telephony.Sms.BODY,
                    Mock.Telephony.Sms.TYPE}, null, null, null)) {
                if (cursor == null || !cursor.moveToFirst()
                        || cursor.getInt(4) != Mock.Telephony.TextBasedSmsColumns.MESSAGE_TYPE_FAILED) return null;
                return new Row(uri, cursor.getString(0), cursor.getLong(1),
                        new SmsSendRequest(messageId, cursor.getString(2), cursor.getString(3)));
            }
        }

        boolean claim(ContentResolver resolver, boolean deliveryReports) {
            ContentValues staged = new ContentValues();
            staged.put(Mock.Telephony.Sms.TYPE, Mock.Telephony.TextBasedSmsColumns.MESSAGE_TYPE_OUTBOX);
            staged.put(Mock.Telephony.Sms.STATUS, deliveryReports
                    ? Mock.Telephony.Sms.STATUS_PENDING : Mock.Telephony.Sms.STATUS_NONE);
            staged.put(Mock.Telephony.Sms.DATE, Math.max(System.currentTimeMillis(), date + 1));
            return resolver.update(uri, staged, Mock.Telephony.Sms.DATE + "=? AND " + Mock.Telephony.Sms.TYPE + "=?",
                    new String[]{Long.toString(date),
                            Integer.toString(Mock.Telephony.TextBasedSmsColumns.MESSAGE_TYPE_FAILED)}) == 1;
        }
    }
}
