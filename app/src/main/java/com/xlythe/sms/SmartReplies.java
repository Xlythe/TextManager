package com.xlythe.sms;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.nl.smartreply.SmartReply;
import com.google.mlkit.nl.smartreply.SmartReplyGenerator;
import com.google.mlkit.nl.smartreply.SmartReplySuggestion;
import com.google.mlkit.nl.smartreply.SmartReplySuggestionResult;
import com.google.mlkit.nl.smartreply.TextMessage;
import com.xlythe.sms.codes.VerificationCode;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Builds a short conversation history for the optional on-device reply model. */
public final class SmartReplies {
    private static final int HISTORY_SIZE = 10;
    private static final Executor WORKER = Executors.newSingleThreadExecutor();

    private SmartReplies() {}

    public static boolean canSuggest(@Nullable Text text) {
        return text != null && text.isIncoming() && usable(text);
    }

    public static Task<List<String>> suggest(Context context, @Nullable Text latest) {
        if (!canSuggest(latest)) return Tasks.forResult(Collections.emptyList());
        Context app = context.getApplicationContext();
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) != ConnectionResult.SUCCESS) {
            return Tasks.forResult(Collections.emptyList());
        }
        return Tasks.call(WORKER, () -> history(TextManager.getInstance(app), latest))
                .onSuccessTask(WORKER, SmartReplies::suggest);
    }

    private static List<TextMessage> history(TextManager manager, Text latest) {
        List<TextMessage> conversation = new ArrayList<>(HISTORY_SIZE);
        try (Text.TextCursor cursor = manager.getMessageCursor(latest.getThreadId())) {
            if (!cursor.moveToLast() || !latest.getId().equals(cursor.getText().getId())) {
                return conversation;
            }
            do {
                Text text = cursor.getText();
                if (!usable(text)) continue;
                if (!text.isIncoming()) {
                    conversation.add(TextMessage.createForLocalUser(text.getBody(), text.getTimestamp()));
                } else {
                    Contact sender = manager.getSender(text).get();
                    String user = sender == null ? null : sender.getNumber();
                    conversation.add(TextMessage.createForRemoteUser(text.getBody(), text.getTimestamp(),
                            user == null ? "peer" : user));
                }
            } while (conversation.size() < HISTORY_SIZE && cursor.moveToPrevious());
        }
        Collections.reverse(conversation);
        return conversation;
    }

    private static boolean usable(Text text) {
        return text.getBody() != null && !text.getBody().trim().isEmpty()
                && VerificationCode.from(text) == null;
    }

    private static Task<List<String>> suggest(List<TextMessage> conversation) {
        if (conversation.isEmpty()) return Tasks.forResult(Collections.emptyList());
        SmartReplyGenerator model = SmartReply.getClient();
        return model.suggestReplies(conversation).continueWith(WORKER, task -> {
            try {
                if (!task.isSuccessful() || task.getResult().getStatus() != SmartReplySuggestionResult.STATUS_SUCCESS) {
                    return Collections.emptyList();
                }
                List<String> replies = new ArrayList<>();
                for (SmartReplySuggestion suggestion : task.getResult().getSuggestions()) {
                    replies.add(suggestion.getText());
                }
                return replies;
            } finally {
                model.close();
            }
        });
    }
}
