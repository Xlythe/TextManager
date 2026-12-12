package com.xlythe.sms;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.AnyThread;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;

/**
 * What the user has typed in a conversation or in New Message. Android can end the app without a chance
 * to save its state, as it does when an app whose code it has loaded is updated or removed, so each
 * change is written as it happens.
 */
public final class Drafts {
    private static final String PREFERENCES = "drafts";
    private static final String NEW_MESSAGE_RECIPIENTS = "new_message_recipients";
    private static final String NEW_MESSAGE_BODY = "new_message_body";

    private Drafts() {}

    /** Returns the conversation's draft, or an empty string if it has none. */
    @AnyThread
    @NonNull
    public static String get(@NonNull Context context, @NonNull String threadId) {
        return preferences(context).getString(threadId, "");
    }

    /** Saves the conversation's draft. An empty draft removes it. */
    @AnyThread
    public static void put(@NonNull Context context, @NonNull String threadId, @NonNull CharSequence draft) {
        SharedPreferences.Editor editor = preferences(context).edit();
        if (draft.length() == 0) {
            editor.remove(threadId);
        } else {
            editor.putString(threadId, draft.toString());
        }
        editor.apply();
    }

    /** Forgets the conversation's draft, as when the conversation is deleted. */
    @AnyThread
    public static void remove(@NonNull Context context, @NonNull String threadId) {
        preferences(context).edit().remove(threadId).apply();
    }

    static final class NewMessage {
        final String recipients;
        final String body;

        NewMessage(String recipients, String body) {
            this.recipients = recipients;
            this.body = body;
        }
    }

    @MainThread
    static NewMessage getNewMessage(Context context) {
        SharedPreferences drafts = preferences(context);
        return new NewMessage(drafts.getString(NEW_MESSAGE_RECIPIENTS, ""),
                drafts.getString(NEW_MESSAGE_BODY, ""));
    }

    @MainThread
    static void putNewMessage(Context context, String recipients, String body) {
        SharedPreferences.Editor editor = preferences(context).edit();
        if (recipients.isEmpty() && body.isEmpty()) {
            editor.remove(NEW_MESSAGE_RECIPIENTS).remove(NEW_MESSAGE_BODY);
        } else {
            editor.putString(NEW_MESSAGE_RECIPIENTS, recipients).putString(NEW_MESSAGE_BODY, body);
        }
        editor.apply();
    }

    @MainThread
    static void clearSentNewMessage(Context context, String recipients, String body) {
        NewMessage draft = getNewMessage(context);
        // An older composer can still be open when another window has saved a newer draft.
        if (draft.recipients.equals(recipients) && draft.body.equals(body)) {
            putNewMessage(context, "", "");
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
