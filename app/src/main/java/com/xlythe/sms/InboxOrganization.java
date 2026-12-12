package com.xlythe.sms;

import android.content.Context;
import android.telephony.PhoneNumberUtils;
import android.text.TextUtils;

import androidx.annotation.WorkerThread;

import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Applies local organization to the provider's current set of conversations. */
public final class InboxOrganization {
    enum Folder {
        INBOX(R.string.app_name, R.string.inbox_empty),
        ARCHIVE(R.string.inbox_archive, R.string.inbox_archive_empty),
        SPAM(R.string.inbox_spam, R.string.inbox_spam_empty);

        final int title;
        final int empty;

        Folder(int title, int empty) {
            this.title = title;
            this.empty = empty;
        }

        static Folder named(String value) {
            for (Folder folder : values()) if (folder.name().equals(value)) return folder;
            return INBOX;
        }
    }

    private final ConversationState store;
    private final TextManager manager;

    InboxOrganization(Context context, TextManager manager) {
        this.store = ConversationState.get(context);
        this.manager = manager;
    }

    /** Returns whether a new arrival belongs to Spam. Also restores archived conversations. */
    @WorkerThread
    public static boolean onReceived(Context context, Text message, long arrivedAt) {
        if (!message.isIncoming() || message.getThreadIdAsLong() <= 0) return false;
        ConversationState state = ConversationState.get(context);
        boolean archive = state.hasArchive();
        if (!archive && !state.hasSpam()) return false;
        TextManager manager = TextManager.getInstance(context);
        String recipients = recipients(manager, message);
        if (recipients.isEmpty()) return false;
        if (state.isSpam(recipients)) return true;
        if (archive) state.reviveOnDelivery(message.getThreadIdAsLong(), recipients, arrivedAt);
        return false;
    }

    boolean hasSavedState() {
        return store.hasOrganization();
    }

    Result load(InboxFilter filter, Folder folder) {
        List<ConversationState.Row> saved = store.list();
        saved.removeIf(row -> row.archivedAt == 0 && row.pinnedAt == 0 && !row.spam);
        if (saved.isEmpty()) {
            return new Result(folder == Folder.INBOX ? filter.load(manager) : Collections.emptyList(), Collections.emptySet());
        }
        List<Thread> threads = InboxFilter.ALL.load(manager);
        Map<Long, ConversationState.Row> state = match(threads, saved);
        List<Thread> visible = new ArrayList<>();
        Set<Long> pinned = new HashSet<>();
        for (Thread thread : threads) {
            long id = thread.getIdAsLong();
            ConversationState.Row row = state.get(id);
            boolean archived = row != null && row.archivedAt > 0 && !unarchiveIfReceived(thread, row);
            Folder destination = row != null && row.spam ? Folder.SPAM : archived ? Folder.ARCHIVE : Folder.INBOX;
            if (destination != folder || (folder == Folder.INBOX && !filter.matches(manager, thread))) continue;
            if (row != null && row.pinnedAt > 0) pinned.add(id);
            visible.add(thread);
        }
        if (!pinned.isEmpty()) {
            // The provider's time order remains intact within the pinned and regular sections.
            visible.sort((left, right) -> Boolean.compare(pinned.contains(right.getIdAsLong()),
                    pinned.contains(left.getIdAsLong())));
        }
        return new Result(visible, pinned);
    }

    boolean isStarred(Text message) {
        return store.isStarred(message.getThreadIdAsLong(), messageKey(message));
    }

    @WorkerThread
    boolean setStarred(Thread thread, Text message, boolean starred) {
        String recipients = recipients(thread);
        if (recipients.isEmpty()) return false;
        store.setStarred(thread.getIdAsLong(), recipients, messageKey(message), starred);
        return true;
    }

    @WorkerThread
    List<Text> starredMessages() {
        List<ConversationState.Row> saved = store.list();
        saved.removeIf(row -> row.starred.isEmpty());
        if (saved.isEmpty()) return Collections.emptyList();

        List<Thread> threads = InboxFilter.ALL.load(manager);
        Map<Long, ConversationState.Row> state = match(threads, saved);
        List<Text> messages = new ArrayList<>();
        for (Thread thread : threads) {
            ConversationState.Row row = state.get(thread.getIdAsLong());
            if (row == null) continue;
            Set<String> remaining = new HashSet<>(row.starred);
            try (Text.TextCursor cursor = manager.getMessageCursor(thread)) {
                cursor.moveToPosition(cursor.getCount());
                while (!java.lang.Thread.currentThread().isInterrupted() && !remaining.isEmpty()
                        && cursor.moveToPrevious()) {
                    Text message = cursor.getText();
                    if (remaining.remove(messageKey(message))) messages.add(message);
                }
            }
        }
        messages.sort((left, right) -> Long.compare(right.getTimestamp(), left.getTimestamp()));
        return messages;
    }

    private static String messageKey(Text message) {
        return (message.isMms() ? "mms:" : "sms:") + message.getIdAsLong() + ":" + message.getTimestamp();
    }

    boolean setPinned(Thread thread, boolean pinned) {
        String recipients = recipients(thread);
        return !recipients.isEmpty()
                && store.setPinned(thread.getIdAsLong(), recipients, pinned, System.currentTimeMillis());
    }

    boolean setArchived(Thread thread, boolean archive) {
        String recipients = recipients(thread);
        if (recipients.isEmpty()) return false;
        store.setArchived(thread.getIdAsLong(), recipients, archive, System.currentTimeMillis());
        return true;
    }

    boolean isSpam(Thread thread) {
        if (!store.isSpam(thread.getIdAsLong())) return false;
        try {
            return store.isSpam(recipients(thread));
        } catch (SecurityException revoked) {
            return false;
        }
    }

    @WorkerThread
    boolean setSpam(Thread thread, boolean spam) {
        String recipients = recipients(thread);
        if (recipients.isEmpty()) return false;
        store.setSpam(thread.getIdAsLong(), recipients, spam);
        return true;
    }

    void remove(Thread thread) {
        String recipients = recipients(thread);
        if (!recipients.isEmpty()) store.remove(thread.getIdAsLong(), recipients);
    }

    private Map<Long, ConversationState.Row> match(List<Thread> threads, List<ConversationState.Row> saved) {
        Map<Long, Thread> byId = new HashMap<>();
        for (Thread thread : threads) byId.put(thread.getIdAsLong(), thread);
        Map<Long, String> identities = new HashMap<>();
        Map<Long, ConversationState.Row> result = new HashMap<>();
        List<ConversationState.Row> missing = new ArrayList<>();
        for (ConversationState.Row row : saved) {
            Thread thread = byId.get(row.thread);
            if (thread != null && row.recipients.equals(identity(identities, thread))) result.put(row.thread, row);
            else missing.add(row);
        }
        if (missing.isEmpty()) return result;

        // A provider restore can reuse an old id for somebody else. Move only an unambiguous match.
        Map<String, Long> candidates = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (Thread thread : threads) {
            if (java.lang.Thread.currentThread().isInterrupted()) return result;
            long id = thread.getIdAsLong();
            if (result.containsKey(id)) continue;
            String recipients = identity(identities, thread);
            if (!recipients.isEmpty() && candidates.putIfAbsent(recipients, id) != null) ambiguous.add(recipients);
        }
        for (ConversationState.Row row : missing) {
            Long id = candidates.get(row.recipients);
            if (id == null || ambiguous.contains(row.recipients)) continue;
            store.rekey(row, id);
            result.put(id, row);
        }
        return result;
    }

    private String identity(Map<Long, String> identities, Thread thread) {
        return identities.computeIfAbsent(thread.getIdAsLong(), ignored -> recipients(thread));
    }

    private boolean unarchiveIfReceived(Thread thread, ConversationState.Row row) {
        Text latest = thread.getLatestMessage();
        if (latest == null || latest.getTimestamp() <= row.archivedAt) return false;
        if (latest.isIncoming()) return store.clearArchive(row);
        // Catch a new incoming message even if a later reply already heads the restored thread.
        try (Text.TextCursor cursor = manager.getMessageCursor(thread)) {
            if (cursor.moveToLast()) {
                do {
                    Text message = cursor.getText();
                    if (message.getTimestamp() <= row.archivedAt) break;
                    if (message.isIncoming()) return store.clearArchive(row);
                } while (!java.lang.Thread.currentThread().isInterrupted() && cursor.moveToPrevious());
            }
        }
        return false;
    }

    private String recipients(Thread thread) {
        Text latest = thread.getLatestMessage();
        return latest == null ? "" : recipients(manager, latest);
    }

    private static String recipients(TextManager manager, Text latest) {
        Set<String> parts = new TreeSet<>();
        for (Contact member : manager.getMembersExceptMe(latest).get()) {
            String address = member.getNumber();
            if (TextUtils.isEmpty(address)) continue;
            String trimmed = address.trim();
            String normalized = trimmed.matches("[+0-9(). -]+")
                    ? PhoneNumberUtils.normalizeNumber(trimmed) : trimmed.toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty()) parts.add(normalized);
        }
        return TextUtils.join("\n", parts);
    }

    static final class Result {
        final List<Thread> threads;
        final Set<Long> pinned;

        Result(List<Thread> threads, Set<Long> pinned) {
            this.threads = threads;
            this.pinned = pinned;
        }
    }
}
