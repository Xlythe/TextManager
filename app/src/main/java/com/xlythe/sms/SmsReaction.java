package com.xlythe.sms;

import android.database.Cursor;
import android.provider.Telephony;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** The English text forms SMS uses for message reactions. */
public enum SmsReaction {
    LOVE("❤️", "Loved", "Removed a heart from"),
    LIKE("👍", "Liked", "Removed a like from"),
    DISLIKE("👎", "Disliked", "Removed a dislike from"),
    LAUGH("😂", "Laughed at", "Removed a laugh from"),
    EMPHASIZE("‼️", "Emphasized", "Removed an exclamation from"),
    QUESTION("❓", "Questioned", "Removed a question mark from"),
    SURPRISE("😮"),
    SAD("😢"),
    THANKS("🙏"),
    CELEBRATE("🎉"),
    FIRE("🔥"),
    EYES("👀");

    public final String emoji;
    private final String add;
    private final String remove;

    SmsReaction(String emoji) {
        this(emoji, "Reacted " + emoji + " to", "Removed " + emoji + " from");
    }

    SmsReaction(String emoji, String add, String remove) {
        this.emoji = emoji;
        this.add = add;
        this.remove = remove;
    }

    public String message(String quote) {
        return add + " “" + quote + "”";
    }

    public String removal(String quote) {
        return remove + " “" + quote + "”";
    }

    public String target(String description) {
        return add + " " + description;
    }

    @Nullable
    private static Event parse(@Nullable String body) {
        if (body == null || !body.endsWith("”") && !body.endsWith("\"")) return null;
        int start = body.indexOf(body.endsWith("”") ? " “" : " \"");
        if (start < 0 || start + 3 >= body.length()) return null;
        String prefix = body.substring(0, start);
        String quote = body.substring(start + 2, body.length() - 1);
        for (SmsReaction reaction : values()) {
            if (reaction.add.equals(prefix) || ("Reacted " + reaction.emoji + " to").equals(prefix)) return new Event(reaction, quote, false);
            if (reaction.remove.equals(prefix) || ("Removed " + reaction.emoji + " from").equals(prefix)) return new Event(reaction, quote, true);
        }
        return null;
    }

    private static final class Event {
        final SmsReaction reaction;
        final String quote;
        final boolean removal;

        Event(SmsReaction reaction, String quote, boolean removal) {
            this.reaction = reaction;
            this.quote = quote;
            this.removal = removal;
        }
    }

    /** Maps the adapter's visible positions to the provider rows it still shows. */
    public static final class Index {
        private final int count;
        @Nullable private final int[] rows;
        private final Map<Integer, String> reactions;

        private final Map<Integer, SmsReaction> mine = new HashMap<>();

        @Nullable public SmsReaction mineAt(int position) {
            return mine.get(row(position));
        }

        private Index(int count, @Nullable int[] rows, Map<Integer, String> reactions) {
            this.count = count;
            this.rows = rows;
            this.reactions = reactions;
        }

        public int size() {
            return count;
        }

        public int row(int position) {
            return rows == null ? position : rows[position];
        }

        @Nullable public String emojiAt(int position) {
            return reactions.get(row(position));
        }
    }

    /** Finds reactions in conversation order using the provider's lightweight SMS columns. */
    public static Index index(Cursor cursor) {
        int position = cursor.getPosition();
        try {
            return readIndex(cursor);
        } finally {
            cursor.moveToPosition(position);
        }
    }

    private static Index readIndex(Cursor cursor) {
        int count = cursor.getCount();
        int transport = cursor.getColumnIndex(Telephony.MmsSms.TYPE_DISCRIMINATOR_COLUMN);
        int type = cursor.getColumnIndex(Telephony.Sms.TYPE);
        int body = cursor.getColumnIndex(Telephony.Sms.BODY);
        int address = cursor.getColumnIndex(Telephony.Sms.ADDRESS);
        Map<Integer, Event> events = new HashMap<>();
        Set<String> targets = new HashSet<>();
        if (transport >= 0 && type >= 0 && body >= 0 && address >= 0) {
            cursor.moveToPosition(-1);
            while (cursor.moveToNext()) {
                if (!"sms".equals(cursor.getString(transport))) continue;
                int kind = cursor.getInt(type);
                if (kind != Telephony.Sms.MESSAGE_TYPE_INBOX && kind != Telephony.Sms.MESSAGE_TYPE_SENT) continue;
                Event event = parse(cursor.getString(body));
                if (event == null) continue;
                events.put(cursor.getPosition(), event);
                targets.add(event.quote);
            }
        }
        if (events.isEmpty()) return new Index(count, null, new HashMap<>());

        Map<String, Integer> latest = new HashMap<>();
        Map<Integer, Map<String, SmsReaction>> active = new HashMap<>();
        int[] rows = new int[count];
        int visible = 0;
        cursor.moveToPosition(-1);
        while (cursor.moveToNext()) {
            int row = cursor.getPosition();
            Event event = events.get(row);
            Integer target = event == null ? null : latest.get(event.quote);
            if (target != null) {
                String sender = cursor.getInt(type) == Telephony.Sms.MESSAGE_TYPE_INBOX
                        ? cursor.getString(address) : "";
                Map<String, SmsReaction> bySender = active.computeIfAbsent(target, key -> new LinkedHashMap<>());
                if (event.removal) bySender.remove(sender, event.reaction);
                else bySender.put(sender, event.reaction);
                continue;
            }
            rows[visible++] = row;
            if ("sms".equals(cursor.getString(transport))) {
                String text = cursor.getString(body);
                if (targets.contains(text)) latest.put(text, row);
            }
        }

        Map<Integer, String> reactions = new HashMap<>();
        Index index = new Index(visible, rows, reactions);
        active.forEach((row, bySender) -> {
            if (bySender.isEmpty()) return;
            if (bySender.containsKey("")) index.mine.put(row, bySender.get(""));
            Set<String> emoji = new LinkedHashSet<>();
            for (SmsReaction reaction : bySender.values()) emoji.add(reaction.emoji);
            reactions.put(row, android.text.TextUtils.join("  ", emoji));
        });
        return index;
    }
}
