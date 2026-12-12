package com.xlythe.sms.receiver;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import com.bumptech.glide.Glide;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.manager.notifications.messages.NotificationChannel;
import com.xlythe.manager.notifications.messages.NotificationContact;
import com.xlythe.manager.notifications.messages.NotificationMessage;
import com.xlythe.manager.notifications.messages.NotificationThread;
import com.xlythe.sms.MessageActivity;
import com.xlythe.sms.R;
import com.xlythe.sms.SmartReplies;
import com.xlythe.sms.codes.CodeCleanupJob;
import com.xlythe.sms.codes.CopyCodeReceiver;
import com.xlythe.sms.codes.VerificationCode;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.util.BitmapUtils;
import com.xlythe.sms.util.ShortcutUtils;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.TextReceiver;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.core.app.TaskStackBuilder;

public class MessageReceiver extends TextReceiver {
    private static final String TAG = "Fetch";
    private static final String MESSAGE_CHANNEL_ID = "messages";
    private static final String ACTION_MARK_AS_READ = "com.xlythe.sms.action.MARK_AS_READ";

    // Notification work loads contacts, images and threads, so it runs off the main thread, in order.
    private static final Executor BACKGROUND = Executors.newSingleThreadExecutor();

    @Override
    public void onMessageReceived(Context context, Text text) {
        if (text == null) {
            Log.w(TAG, "Ignoring an empty message callback");
            return;
        }
        CodeCleanupJob.remember(context, text);
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Notification permission is unavailable");
            return;
        }
        if (MessageActivity.isVisible(text.getThreadId())) {
            Log.w(TAG, "Received message, but not showing a notification because the thread is already visible to the user");
            return;
        }

        // The broadcast stays open until the notification is posted, so the process is not reclaimed first.
        PendingResult pending = goAsync();
        Task<List<String>> replies = SmartReplies.suggest(context, text);
        BACKGROUND.execute(() -> {
            try {
                notify(context, text, replies);
            } finally {
                if (pending != null) pending.finish();
            }
        });
    }

    @WorkerThread
    private void notify(Context context, Text text, Task<List<String>> replies) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        TextManager textManager = TextManager.getInstance(context);
        MessageBasedNotificationManager notificationManager = MessageBasedNotificationManager.from(context);

        Contact sender = textManager.getSender(text).get();
        Contact self = textManager.getSelf();

        // Contact state.
        NotificationContact notificationContact = new NotificationContact.Builder()
                .id(personId(sender, "sender"))
                .phoneNumber(sender.getNumber())
                .name(sender.getDisplayName())
                .icon(BitmapUtils.toBitmap(new ProfileDrawable(context, sender)))
                .build();
        NotificationContact selfContact = new NotificationContact.Builder()
                .id(personId(self, "self"))
                .phoneNumber(self.getNumber())
                .name(self.getDisplayName())
                .icon(BitmapUtils.toBitmap(new ProfileDrawable(context, self)))
                .build();

        // Global state for all notifications
        NotificationChannel notificationChannel = new NotificationChannel.Builder()
                .id(MESSAGE_CHANNEL_ID)
                .appIcon(R.drawable.fetch_icon_notif)
                .accentColor(context.getResources().getColor(R.color.colorPrimary))
                .channelName(R.string.notification_channel_name)
                .channelDescription(R.string.notification_channel_description)
                .self(selfContact)
                .build();

        // State specific to the conversation
        NotificationThread notificationThread = new NotificationThread.Builder(notificationChannel)
                .id(text.getThreadId())
                .icon(BitmapUtils.toBitmap(new ProfileDrawable(context, textManager.getMembersExceptMe(text).get())))
                .setOnClickIntent(createOnClickIntent(context, text.getThreadId()))
                .setOnDismissIntent(createOnDismissIntent(context, text))
                .setMarkReadIntent(createReadIntent(context, text, ACTION_MARK_AS_READ))
                .setOnQuickReplyIntent(createQuickReplyIntent(context, text))
                .setShortcutIntent(createShortcutIntent(context, text.getThreadId()))
                .build();

        // State specific to the single text
        NotificationMessage.Builder notificationMessage = new NotificationMessage.Builder(notificationThread)
                .id(text.getId())
                .sender(notificationContact)
                .body(body(context, text))
                .image(asBitmap(context, text)) // Null is acceptable
                .setOnDismissIntent(createOnDismissIntent(context, text));
        if (VerificationCode.from(text) != null && text.getIdAsLong() >= 0) {
            notificationMessage.setPrivateCopyAction(context.getString(R.string.action_copy_code),
                    CopyCodeReceiver.action(context, text));
        }

        // Keep notifications prompt while the optional model is loading or unavailable.
        List<String> replyChoices = notificationReplies(replies);
        if (!MessageActivity.isVisible(text.getThreadId())) {
            notificationManager.notify(notificationMessage.build(), replyChoices);
        }

        // Make sure we have a shortcut for this thread.
        if (Build.VERSION.SDK_INT >= 25) {
            ShortcutUtils.publish(context, Collections.singletonList(ShortcutUtils.createShortcutInfo(context, text)));
        }
    }

    @WorkerThread
    private static List<String> notificationReplies(Task<List<String>> replies) {
        try {
            return Tasks.await(replies, 2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            java.lang.Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException unavailable) {
            // A reply can still be typed when the model has no timely suggestions.
        }
        return Collections.emptyList();
    }

    /**
     * Identifies a person in a notification. Everyone without a contacts entry shares id -1, and the
     * notification library treats matching ids as the same person, so they are told apart by number.
     */
    private static String personId(Contact contact, String fallback) {
        if (contact.getIdAsLong() >= 0) {
            return contact.getId();
        }
        return contact.getNumber() != null ? "tel:" + contact.getNumber() : fallback;
    }

    static PendingIntent createOnClickIntent(Context context, String threadId) {
        Intent intent = new Intent(context, MessageActivity.class);
        intent.putExtra(MessageActivity.EXTRA_THREAD_ID, threadId);

        TaskStackBuilder stackBuilder = TaskStackBuilder.create(context);
        stackBuilder.addParentStack(MessageActivity.class);
        stackBuilder.addNextIntent(intent);
        return stackBuilder.getPendingIntent(threadId.hashCode(),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @VisibleForTesting
    static PendingIntent createOnDismissIntent(Context context, Text text) {
        return createReadIntent(context, text, null);
    }

    private static PendingIntent createReadIntent(Context context, Text text, @Nullable String action) {
        Intent intent = new Intent(context, OnDismissReceiver.class).setAction(action);

        // Note: The extras get lost when sending the broadcast, but the data is preserved.
        // Not sure why, but we avoid the problem if we just stick to using the data uri. Meh.
        intent.setData(Uri.parse("sms://threads/" + text.getThreadId()));

        // Both read actions are immutable and the action keeps their tokens distinct.
        return PendingIntent.getBroadcast(context, text.getThreadId().hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent createQuickReplyIntent(Context context, Text text) {
        Intent intent = new Intent(context, OnQuickReplyReceiver.class);

        // Note: The extras get lost when sending the broadcast, but the data is preserved.
        // Not sure why, but we avoid the problem if we just stick to using the data uri. Meh.
        intent.setData(Uri.parse("sms://threads/" + text.getThreadId()));

        return PendingIntent.getBroadcast(context, text.getThreadId().hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
    }

    private Intent createShortcutIntent(Context context, String threadId) {
        Intent intent = new Intent(context, MessageActivity.class);
        intent.setAction(Intent.ACTION_VIEW);
        intent.putExtra(MessageActivity.EXTRA_THREAD_ID, threadId);
        return intent;
    }

    @Nullable
    static String body(Context context, Text text) {
        if (VerificationCode.from(text) != null) {
            return context.getString(R.string.verification_code_received);
        }
        if (text.getBody() != null) {
            return text.getBody();
        }
        if (text.getAttachment() != null) {
            int typeString;
            switch (text.getAttachment().getType()) {
                case IMAGE:
                    // fall through
                case HIGH_RES_IMAGE:
                    typeString = R.string.notification_label_picture;
                    break;
                case VIDEO:
                    typeString = R.string.notification_label_video;
                    break;
                case VOICE:
                    typeString = R.string.notification_label_voice;
                    break;
                default:
                    typeString = R.string.notification_label_file;
                    break;
            }
            return italic(context.getString(typeString));
        }

        return null;
    }

    @WorkerThread
    @Nullable
    private Bitmap asBitmap(Context context, Text text) {
        if (text.getAttachment() != null) {
            switch (text.getAttachment().getType()) {
                case IMAGE:
                    // fall through
                case HIGH_RES_IMAGE:
                    // fall through
                case VIDEO:
                    try {
                        return Glide
                                .with(context)
                                .asBitmap()
                                .load(text.getAttachment().getUri())
                                .submit(1024, 512)
                                .get();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException e) {
                        Log.e(TAG, "Failed to download attachment as a bitmap", e);
                    }
                    break;
                default:
                    Log.w(TAG, "Unable to attach an attachment of type " + text.getAttachment().getType() + " to a notification");
                    break;
            }
        }
        return null;
    }

    private static String italic(String string) {
        return "<i>" + string + "</i>";
    }

    /** Reads the thread id from a notification action's {@code sms://threads/<id>} data. */
    @Nullable
    private static Long threadId(Intent intent) {
        Uri data = intent.getData();
        if (data == null) {
            return null;
        }
        try {
            return Long.parseLong(data.getLastPathSegment());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static final class OnDismissReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            Long threadId = threadId(intent);
            if (threadId == null) {
                Log.w(TAG, "Attempted to mark thread as read, but the original text was forgotten");
                setResultCode(Activity.RESULT_CANCELED);
                return;
            }

            // Marking read needs only the id. Loading the thread would fail once it is deleted.
            PendingResult pending = goAsync();
            BACKGROUND.execute(() -> {
                try {
                    TextManager.getInstance(context).markThreadAsRead(threadId);
                    if (ACTION_MARK_AS_READ.equals(intent.getAction())) {
                        MessageBasedNotificationManager.from(context).cancelThread(Long.toString(threadId));
                    }
                    Log.d(TAG, "Marked notified thread as read.");
                } finally {
                    if (pending != null) pending.finish();
                }
            });
        }
    }

    public static final class OnQuickReplyReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            Long threadId = threadId(intent);
            String reply = intent.getStringExtra(MessageBasedNotificationManager.EXTRA_REPLY);
            if (threadId == null || reply == null || reply.trim().isEmpty()) {
                Log.w(TAG, "Attempted to send a reply, but the conversation or the reply is missing");
                setResultCode(Activity.RESULT_CANCELED);
                return;
            }

            PendingResult pending = goAsync();
            BACKGROUND.execute(() -> {
                try {
                    reply(context, threadId, reply, pending);
                } finally {
                    if (pending != null) pending.finish();
                }
            });
        }

        @WorkerThread
        private static void reply(Context context, long threadId, String reply, @Nullable PendingResult pending) {
            TextManager textManager = TextManager.getInstance(context);
            com.xlythe.textmanager.text.Thread thread = textManager.getThread(threadId).get();
            if (thread == null) {
                Log.w(TAG, "Attempted to reply to a conversation that no longer exists");
                if (pending != null) pending.setResultCode(Activity.RESULT_CANCELED);
                return;
            }
            textManager.markAsRead(thread);
            textManager.send(reply).to(thread);
            Log.d(TAG, "Reply successfully sent");

            // We don't know the message ID of the reply yet, so just make one up.
            if (pending != null) pending.setResultData(Long.toString(System.currentTimeMillis()));
        }
    }
}
