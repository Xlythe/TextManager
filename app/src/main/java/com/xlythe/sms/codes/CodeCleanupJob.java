package com.xlythe.sms.codes;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.provider.Telephony.Sms;
import android.util.Log;

import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Expires only SMS rows recorded while the user had code deletion enabled. */
public final class CodeCleanupJob extends JobService {
    private static final String TAG = "CodeCleanup";
    private static final String PREFERENCES = "verification_code_cleanup";
    private static final String ENABLED = "enabled";
    private static final int JOB_ID = 0x434F4445;
    private static final long RETENTION = TimeUnit.HOURS.toMillis(24);
    private Thread worker;

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    public static synchronized boolean setEnabled(Context context, boolean enabled) {
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        if (enabled && !schedule(context, jobs)) return false;
        SharedPreferences.Editor setting = preferences(context).edit();
        if (enabled) {
            setting.putBoolean(ENABLED, true).apply();
        } else {
            setting.clear().apply();
            if (jobs != null) jobs.cancel(JOB_ID);
        }
        return true;
    }

    public static synchronized void ensureScheduled(Context context) {
        if (isEnabled(context)) schedule(context, context.getSystemService(JobScheduler.class));
    }

    private static boolean schedule(Context context, JobScheduler jobs) {
        if (jobs == null) return false;
        if (jobs.getPendingJob(JOB_ID) != null) return true;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, CodeCleanupJob.class))
                .setPeriodic(TimeUnit.MINUTES.toMillis(15))
                .setPersisted(true)
                .build();
        return jobs.schedule(job) == JobScheduler.RESULT_SUCCESS;
    }

    public static void remember(Context context, Text classifiedMessage) {
        remember(context, classifiedMessage, System.currentTimeMillis());
    }

    static synchronized void remember(Context context, Text classifiedMessage, long now) {
        if (!isEnabled(context) || classifiedMessage.getIdAsLong() < 0
                || VerificationCode.from(classifiedMessage) == null) return;
        SharedPreferences preferences = preferences(context);
        String id = classifiedMessage.getId();
        if (preferences.contains(id)) return;
        String record = (now + RETENTION) + ":" + classifiedMessage.getTimestamp()
                + ":" + fingerprint(classifiedMessage.getBody());
        preferences.edit().putString(id, record).apply();
    }

    @Override public boolean onStartJob(JobParameters parameters) {
        worker = new Thread(() -> {
            try {
                prune(this, System.currentTimeMillis());
            } finally {
                if (!Thread.currentThread().isInterrupted()) jobFinished(parameters, false);
            }
        }, "verification-code-cleanup");
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters parameters) {
        if (worker != null) worker.interrupt();
        return isEnabled(this);
    }

    static void prune(Context context, long now) {
        if (!isEnabled(context) || !TextManager.getInstance(context).isDefaultSmsPackage()) return;
        for (Map.Entry<String, ?> record : preferences(context).getAll().entrySet()) {
            if (Thread.currentThread().isInterrupted()) return;
            if (record.getValue() instanceof String) {
                prune(context, record.getKey(), (String) record.getValue(), now);
            }
        }
    }

    private static synchronized void prune(Context context, String id, String record, long now) {
        SharedPreferences preferences = preferences(context);
        if (!isEnabled(context) || !record.equals(preferences.getString(id, null))) return;
        String[] fields = record.split(":", 3);
        try {
            if (fields.length != 3 || Long.parseLong(id) < 0) {
                preferences.edit().remove(id).apply();
                return;
            }
            if (now < Long.parseLong(fields[0])) return;
            if (deleteIfUnchanged(context, Long.parseLong(id), fields[1], fields[2])) {
                preferences.edit().remove(id).apply();
            }
        } catch (NumberFormatException invalidRecord) {
            preferences.edit().remove(id).apply();
        } catch (SecurityException unavailable) {
            Log.w(TAG, "SMS access was unavailable during code cleanup");
        }
    }

    /** Returns false when the provider couldn't be reached or an eligible deletion can be retried. */
    private static boolean deleteIfUnchanged(Context context, long id, String date, String fingerprint) {
        String selection = Sms._ID + "=? AND " + Sms.TYPE + "=? AND " + Sms.DATE + "=? AND " + Sms.LOCKED + "=0";
        String[] args = {Long.toString(id), Integer.toString(Sms.MESSAGE_TYPE_INBOX), date};
        String body;
        try (Cursor row = context.getContentResolver().query(
                Sms.CONTENT_URI, new String[] {Sms.BODY}, selection, args, null)) {
            if (row == null) return false;
            if (!row.moveToFirst()) return true;
            body = row.getString(0);
        }
        if (VerificationCode.fromBody(body) == null || !fingerprint.equals(fingerprint(body))) return true;
        // Android's single-row URI ignores delete predicates. Use the collection URI with
        // the row ID, body and metadata in the selection so the check is atomic with deletion.
        int deleted = context.getContentResolver().delete(Sms.CONTENT_URI, selection + " AND " + Sms.BODY + "=?",
                new String[] {args[0], args[1], args[2], body});
        if (deleted == 0) return false;
        MessageBasedNotificationManager.from(context).cancelMessage(Long.toString(id));
        return true;
    }

    private static String fingerprint(String body) {
        try {
            return android.util.Base64.encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)),
                    android.util.Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
