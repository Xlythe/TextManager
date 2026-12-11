package com.xlythe.sms.codes;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.provider.Telephony.Sms;

import com.xlythe.textmanager.text.Text;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Resolves the specific inbox row selected by a notification action. */
public final class CopyCodeReceiver extends BroadcastReceiver {
    private static final Executor BACKGROUND = Executors.newSingleThreadExecutor();

    public static PendingIntent action(Context context, Text text) {
        Intent intent = new Intent(context, CopyCodeReceiver.class)
                .setData(ContentUris.withAppendedId(Sms.CONTENT_URI, text.getIdAsLong()))
                .putExtra(Sms.DATE, text.getTimestamp());
        return PendingIntent.getBroadcast(context, Long.hashCode(text.getTimestamp()), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (intent.getData() == null || !intent.hasExtra(Sms.DATE)) return;
        PendingResult pending = goAsync();
        BACKGROUND.execute(() -> {
            try (Cursor row = context.getContentResolver().query(intent.getData(), new String[] {Sms.BODY},
                    Sms.TYPE + "=? AND " + Sms.DATE + "=?", new String[] {
                            Integer.toString(Sms.MESSAGE_TYPE_INBOX),
                            Long.toString(intent.getLongExtra(Sms.DATE, -1))
                    }, null)) {
                if (row != null && row.moveToFirst()) {
                    VerificationCode code = VerificationCode.fromBody(row.getString(0));
                    if (code != null) {
                        new android.os.Handler(context.getMainLooper()).post(() -> {
                            try {
                                code.copy(context);
                            } finally {
                                pending.finish();
                            }
                        });
                        return;
                    }
                }
            } catch (SecurityException unavailable) {
                // The default SMS app or its permission may have changed since the notification.
            }
            pending.finish();
        });
    }
}
