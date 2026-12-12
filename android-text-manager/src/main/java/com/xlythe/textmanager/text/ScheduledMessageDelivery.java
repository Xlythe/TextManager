package com.xlythe.textmanager.text;

import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.AlarmManagerCompat;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class ScheduledMessageDelivery {
    static final String MESSAGE_ID = "scheduled_message_id";
    static final String ACTION_ALARM = "com.xlythe.textmanager.action.SCHEDULED_MESSAGE";

    private ScheduledMessageDelivery() {}

    static boolean canSetExactAlarm(Context context) {
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        return alarm != null && (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms());
    }

    static void enqueue(Context context, ScheduledMessage message) {
        long delay = Math.max(0, message.sendAt - System.currentTimeMillis());
        try {
            WorkManager.getInstance(context).enqueueUniqueWork(MESSAGE_ID + "." + message.id,
                    ExistingWorkPolicy.KEEP, work(message.id, message.threadId, delay))
                    .getResult().get(6, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            java.lang.Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while scheduling the message", interrupted);
        } catch (ExecutionException | TimeoutException failed) {
            throw new IllegalStateException("Could not queue the scheduled message", failed);
        }
        setAlarm(context, message);
    }

    @SuppressLint("ScheduleExactAlarm") // The permission can be revoked between the check and call.
    static void setAlarm(Context context, ScheduledMessage message) {
        if (message.sendAt <= System.currentTimeMillis() || !canSetExactAlarm(context)) return;
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        try {
            AlarmManagerCompat.setExactAndAllowWhileIdle(
                    alarm, AlarmManager.RTC_WAKEUP, message.sendAt, operation(context, message.id));
        } catch (SecurityException revoked) {
            // The delayed work remains queued for this message.
        }
    }

    static void release(Context context, ScheduledMessage message)
            throws ExecutionException, InterruptedException, TimeoutException {
        // Remove the delay from the same request. The alarm and delayed work share a single send.
        WorkManager.getInstance(context).updateWork(work(message.id, message.threadId, 0))
                .get(6, TimeUnit.SECONDS);
    }

    static void restore(Context context, ScheduledMessageStore store)
            throws ExecutionException, InterruptedException, TimeoutException {
        for (ScheduledMessage message : store.waiting()) {
            WorkInfo existing = WorkManager.getInstance(context)
                    .getWorkInfoById(message.id).get(2, TimeUnit.SECONDS);
            if (existing == null) enqueue(context, message);
            else setAlarm(context, message);
        }
    }

    static void cancel(Context context, UUID id) {
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarm != null) {
            PendingIntent operation = operation(context, id);
            alarm.cancel(operation);
            operation.cancel();
        }
        WorkManager.getInstance(context).cancelWorkById(id);
    }

    static String tag(String threadId) {
        return "com.xlythe.textmanager.scheduled." + threadId;
    }

    private static OneTimeWorkRequest work(UUID id, String threadId, long delay) {
        return new OneTimeWorkRequest.Builder(SendService.class)
                .setId(id)
                .addTag(tag(threadId))
                .setInputData(new Data.Builder().putString(MESSAGE_ID, id.toString()).build())
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build();
    }

    @SuppressLint("InlinedApi")
    private static PendingIntent operation(Context context, UUID id) {
        Intent intent = new Intent(context, ScheduledMessageAlarm.class)
                .setAction(ACTION_ALARM)
                .setData(Uri.parse("textmanager-schedule://message/" + id));
        return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
