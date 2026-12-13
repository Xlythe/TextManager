package com.xlythe.sms;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;

import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;
import androidx.core.content.pm.ShortcutInfoCompat;

import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.manager.notifications.messages.NotificationChannel;
import com.xlythe.manager.notifications.messages.NotificationContact;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.util.BitmapUtils;
import com.xlythe.sms.util.ShortcutUtils;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import java.util.Collections;

public final class ConversationNotifications {
    private static final String PREFS = "conversation_notification_mutes";

    private ConversationNotifications() {}

    public static boolean isMuted(Context context, String threadId) {
        return preferences(context).getLong(threadId, 0) > System.currentTimeMillis();
    }

    static void setMutedUntil(Context context, String threadId, long endTime) {
        SharedPreferences.Editor editor = preferences(context).edit();
        if (endTime == 0) editor.remove(threadId);
        else editor.putLong(threadId, endTime);
        editor.apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @RequiresApi(26)
    static void openSettings(Activity activity, Text text) {
        ShortcutInfoCompat shortcut = ShortcutUtils.createShortcutInfo(activity, text);
        if (Build.VERSION.SDK_INT >= 30) {
            ShortcutUtils.publish(activity, Collections.singletonList(shortcut));
        }
        NotificationChannel parent = channel(activity, TextManager.getInstance(activity).getSelf());
        String channelId = MessageBasedNotificationManager.from(activity)
                .configureConversationChannel(parent, text.getThreadId(), shortcut.getShortLabel());
        activity.startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId));
    }

    public static NotificationChannel channel(Context context, Contact self) {
        return new NotificationChannel.Builder()
                .id("messages")
                .appIcon(R.drawable.fetch_icon_notif)
                .accentColor(ContextCompat.getColor(context, R.color.colorPrimary))
                .channelName(R.string.notification_channel_name)
                .channelDescription(R.string.notification_channel_description)
                .self(person(context, self, "self"))
                .build();
    }

    public static NotificationContact person(Context context, Contact contact, String fallback) {
        // Contacts without a saved entry share ID -1. Separate them by phone number in notifications.
        String id = contact.getIdAsLong() >= 0 ? contact.getId()
                : contact.getNumber() != null ? "tel:" + contact.getNumber() : fallback;
        return new NotificationContact.Builder()
                .id(id)
                .phoneNumber(contact.getNumber())
                .name(contact.getDisplayName())
                .icon(BitmapUtils.toBitmap(new ProfileDrawable(context, contact)))
                .build();
    }
}
