package com.xlythe.sms;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Fetch's local inbox state, including the recipients needed to identify a restored thread. */
final class ConversationState extends SQLiteOpenHelper {
    static final int MAX_PINNED = 3;
    private static final String TABLE = "conversation_state";
    private static final String[] COLUMNS = {"thread_id", "recipients", "pinned_at", "archived_at", "starred", "spam"};
    private static ConversationState instance;
    private final MutableLiveData<Long> receivedWhileArchived = new MutableLiveData<>();

    static synchronized ConversationState get(Context context) {
        if (instance == null) instance = new ConversationState(context.getApplicationContext());
        return instance;
    }

    ConversationState(Context context) {
        super(context, "conversation-state.db", null, 3);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + "thread_id INTEGER NOT NULL, recipients TEXT NOT NULL UNIQUE, "
                + "pinned_at INTEGER NOT NULL, archived_at INTEGER NOT NULL, "
                + "starred TEXT NOT NULL DEFAULT '', spam INTEGER NOT NULL DEFAULT 0, "
                + "PRIMARY KEY (thread_id, recipients))");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN starred TEXT NOT NULL DEFAULT ''");
        if (oldVersion < 3) db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN spam INTEGER NOT NULL DEFAULT 0");
    }

    List<Row> list() {
        List<Row> rows = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(TABLE, COLUMNS, null, null, null, null, null)) {
            while (cursor.moveToNext()) rows.add(read(cursor));
        }
        return rows;
    }

    boolean hasArchive() {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT 1 FROM " + TABLE + " WHERE archived_at>0 LIMIT 1", null)) {
            return cursor.moveToFirst();
        }
    }

    boolean hasOrganization() {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT 1 FROM " + TABLE + " WHERE archived_at>0 OR pinned_at>0 OR spam=1 LIMIT 1", null)) {
            return cursor.moveToFirst();
        }
    }

    LiveData<Long> receivedWhileArchived() {
        return receivedWhileArchived;
    }

    synchronized void reviveOnDelivery(long thread, String recipients, long arrivedAt) {
        Row row = find(recipients);
        if (row != null && row.archivedAt > 0 && row.archivedAt <= arrivedAt && clearArchive(row)) {
            receivedWhileArchived.postValue(thread);
        }
    }

    synchronized boolean setPinned(long thread, String recipients, boolean pinned, long now) {
        Row previous = find(recipients);
        if (pinned && previous != null && (previous.archivedAt != 0 || previous.spam)) return false;
        if (pinned && (previous == null || previous.pinnedAt == 0)) {
            try (Cursor count = getReadableDatabase().rawQuery(
                    "SELECT COUNT(*) FROM " + TABLE + " WHERE pinned_at > 0", null)) {
                if (count.moveToFirst() && count.getInt(0) >= MAX_PINNED) return false;
            }
        }
        long pinnedAt = pinned ? previous != null && previous.pinnedAt > 0 ? previous.pinnedAt : now : 0;
        write(thread, recipients, pinnedAt, previous == null ? 0 : previous.archivedAt,
                previous != null && previous.spam,
                previous == null ? Collections.emptySet() : previous.starred);
        return true;
    }

    synchronized void setArchived(long thread, String recipients, boolean archived, long now) {
        Row previous = find(recipients);
        if (previous != null && previous.spam) return;
        long pinnedAt = !archived && previous != null ? previous.pinnedAt : 0;
        write(thread, recipients, pinnedAt, archived ? now : 0, false,
                previous == null ? Collections.emptySet() : previous.starred);
    }

    synchronized void setSpam(long thread, String recipients, boolean spam) {
        Row previous = find(recipients);
        if (previous != null && previous.spam == spam) return;
        write(thread, recipients, 0, 0, spam, previous == null ? Collections.emptySet() : previous.starred);
    }

    boolean isSpam(long thread) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT 1 FROM " + TABLE + " WHERE thread_id=? AND spam=1 LIMIT 1",
                new String[]{Long.toString(thread)})) {
            return cursor.moveToFirst();
        }
    }

    boolean isSpam(String recipients) {
        Row row = find(recipients);
        return row != null && row.spam;
    }

    boolean hasSpam() {
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT 1 FROM " + TABLE + " WHERE spam=1 LIMIT 1", null)) {
            return cursor.moveToFirst();
        }
    }

    synchronized void rekey(Row previous, long thread) {
        if (previous.thread == thread) return;
        ContentValues values = new ContentValues();
        values.put("thread_id", thread);
        getWritableDatabase().update(TABLE, values, "thread_id=? AND recipients=?",
                new String[]{Long.toString(previous.thread), previous.recipients});
    }

    synchronized boolean clearArchive(Row previous) {
        Row current = find(previous.recipients);
        if (current == null || current.archivedAt == 0 || current.archivedAt != previous.archivedAt) return false;
        write(current.thread, current.recipients, current.pinnedAt, 0, current.spam, current.starred);
        return true;
    }

    boolean isStarred(long thread, String key) {
        try (Cursor cursor = getReadableDatabase().query(TABLE, COLUMNS, "thread_id=? AND starred!=''",
                new String[]{Long.toString(thread)}, null, null, null)) {
            while (cursor.moveToNext()) if (read(cursor).starred.contains(key)) return true;
            return false;
        }
    }

    synchronized void setStarred(long thread, String recipients, String key, boolean starred) {
        Row previous = find(recipients);
        if (previous == null && !starred) return;
        Set<String> messages = previous == null ? new LinkedHashSet<>() : new LinkedHashSet<>(previous.starred);
        if (starred) messages.add(key);
        else messages.remove(key);
        write(thread, recipients, previous == null ? 0 : previous.pinnedAt,
                previous == null ? 0 : previous.archivedAt, previous != null && previous.spam, messages);
    }

    synchronized void remove(long thread, String recipients) {
        getWritableDatabase().delete(TABLE, "thread_id=? AND recipients=?",
                new String[]{Long.toString(thread), recipients});
    }

    @Nullable private Row find(String recipients) {
        try (Cursor cursor = getReadableDatabase().query(
                TABLE, COLUMNS, "recipients=?", new String[]{recipients}, null, null, null)) {
            return cursor.moveToFirst() ? read(cursor) : null;
        }
    }

    private void write(long thread, String recipients, long pinnedAt, long archivedAt, boolean spam, Set<String> starred) {
        SQLiteDatabase db = getWritableDatabase();
        if (pinnedAt == 0 && archivedAt == 0 && !spam && starred.isEmpty()) {
            db.delete(TABLE, "recipients=?", new String[]{recipients});
            return;
        }
        ContentValues values = new ContentValues();
        values.put("thread_id", thread);
        values.put("recipients", recipients);
        values.put("pinned_at", pinnedAt);
        values.put("archived_at", archivedAt);
        values.put("spam", spam);
        values.put("starred", TextUtils.join("\n", starred));
        db.replaceOrThrow(TABLE, null, values);
    }

    private static Row read(Cursor cursor) {
        String saved = cursor.getString(4);
        Set<String> starred = saved.isEmpty() ? Collections.emptySet() : new LinkedHashSet<>(Arrays.asList(saved.split("\n")));
        return new Row(cursor.getLong(0), cursor.getString(1), cursor.getLong(2), cursor.getLong(3),
                cursor.getInt(5) != 0, starred);
    }

    static final class Row {
        final long thread;
        final String recipients;
        final long pinnedAt;
        final long archivedAt;
        final boolean spam;
        final Set<String> starred;

        private Row(long thread, String recipients, long pinnedAt, long archivedAt, boolean spam, Set<String> starred) {
            this.thread = thread;
            this.recipients = recipients;
            this.pinnedAt = pinnedAt;
            this.archivedAt = archivedAt;
            this.spam = spam;
            this.starred = starred;
        }
    }
}
