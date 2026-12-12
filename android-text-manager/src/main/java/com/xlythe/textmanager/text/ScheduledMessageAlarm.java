package com.xlythe.textmanager.text;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;

/** Restores exact alarms and releases the existing work for a due scheduled message. */
public final class ScheduledMessageAlarm extends BroadcastReceiver {
    private static final String TAG = "ScheduledMessageAlarm";
    private static final Executor ALARMS = Executors.newSingleThreadExecutor();

    public static void restorePending(Context context) {
        Context app = context.getApplicationContext();
        ALARMS.execute(() -> {
            try (ScheduledMessageStore store = new ScheduledMessageStore(app)) {
                ScheduledMessageDelivery.restore(app, store);
            } catch (InterruptedException interrupted) {
                java.lang.Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException | RuntimeException failure) {
                Log.w(TAG, "Could not restore scheduled sends", failure);
            }
        });
    }

    @Override public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                && !AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action)
                && !ScheduledMessageDelivery.ACTION_ALARM.equals(action)) return;
        PendingResult result = goAsync();
        ALARMS.execute(() -> {
            try (ScheduledMessageStore store = new ScheduledMessageStore(app)) {
                if (ScheduledMessageDelivery.ACTION_ALARM.equals(action)) {
                    UUID id = UUID.fromString(intent.getData().getLastPathSegment());
                    ScheduledMessage message = store.get(id);
                    if (message != null && !message.sending && !message.failed) {
                        ScheduledMessageDelivery.release(app, message);
                    }
                } else ScheduledMessageDelivery.restore(app, store);
            } catch (InterruptedException interrupted) {
                java.lang.Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException | RuntimeException failure) {
                Log.w(TAG, "Could not run the scheduled send alarm", failure);
            } finally {
                result.finish();
            }
        });
    }
}
