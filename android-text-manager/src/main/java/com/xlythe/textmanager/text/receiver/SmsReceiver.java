package com.xlythe.textmanager.text.receiver;

import android.content.Context;
import android.content.Intent;

import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextReceiver;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import androidx.annotation.AnyThread;
import androidx.annotation.MainThread;

/**
 * Stores incoming SMS and tells the app about each one with {@link #ACTION_TEXT_RECEIVED}. Storing
 * writes to the telephony provider, which is too slow for the main thread, so it happens on a
 * background thread while the broadcast is kept open.
 */
public class SmsReceiver extends TextReceiver {
    /** Stores incoming messages one at a time, in the order they arrive. */
    private static final Executor STORAGE = Executors.newSingleThreadExecutor();

    @MainThread
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult broadcast = goAsync();
        if (broadcast == null) {
            // Called directly rather than for a broadcast, so there is nothing to keep open.
            super.onReceive(context, intent);
            return;
        }
        STORAGE.execute(() -> {
            try {
                super.onReceive(context, intent);
            } finally {
                broadcast.finish();
            }
        });
    }

    @AnyThread
    @Override
    public void onMessageReceived(Context context, Text text) {
        Intent intent = new Intent(ACTION_TEXT_RECEIVED);
        intent.setPackage(context.getPackageName());
        intent.putExtra(EXTRA_TEXT, text);
        context.sendBroadcast(intent);
    }
}
