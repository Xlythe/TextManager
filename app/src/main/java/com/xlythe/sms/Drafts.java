package com.xlythe.sms;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.AnyThread;
import androidx.annotation.NonNull;

/**
 * What the user has typed but not sent, per conversation. Android can end the app without a chance
 * to save its state, as it does when an app whose code it has loaded is updated or removed, so each
 * change is written as it happens.
 */
public final class Drafts {
    private static final String PREFERENCES = "drafts";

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

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
