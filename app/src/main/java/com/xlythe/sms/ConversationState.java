package com.xlythe.sms;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.List;

/** Fetch's local inbox state, including the recipients needed to identify a restored thread. */
final class ConversationState extends SQLiteOpenHelper {
    static final int MAX_PINNED = 3;
    private static final String TABLE = "conversation_state";
    private static final String[] COLUMNS = {"thread_id", "recipients", "pinned_at", "archived_at"};
    private static ConversationState instance;
    private final MutableLiveData<Long> receivedWhileArchived = new MutableLiveData<>();

    static synchronized ConversationState get(Context context) {
        if (instance == null) instance = new ConversationState(context.getApplicationContext());
        return instance;
    }

    ConversationState(Context context) {
        super(context, "conversation-state.db", null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + "thread_id INTEGER NOT NULL, recipients TEXT NOT NULL UNIQUE, "
                + "pinned_at INTEGER NOT NULL, archived_at INTEGER NOT NULL, "
                + "PRIMARY KEY (thread_id, recipients))");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}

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

    LiveData<Long> receivedWhileArchived() {
        return receivedWhileArchived;
    }

    synchronized void reviveOnDelivery(long thread, String recipients, long arrivedAt) {
        int changed = getWritableDatabase().delete(TABLE,
                "recipients=? AND archived_at>0 AND archived_at<=? AND pinned_at=0",
                new String[]{recipients, Long.toString(arrivedAt)});
        if (changed > 0) receivedWhileArchived.postValue(thread);
    }

    synchronized boolean setPinned(long thread, String recipients, boolean pinned, long now) {
        Row previous = find(recipients);
        if (pinned && previous != null && previous.archivedAt != 0) return false;
        if (pinned && (previous == null || previous.pinnedAt == 0)) {
            try (Cursor count = getReadableDatabase().rawQuery(
                    "SELECT COUNT(*) FROM " + TABLE + " WHERE pinned_at > 0", null)) {
                if (count.moveToFirst() && count.getInt(0) >= MAX_PINNED) return false;
            }
        }
        long pinnedAt = pinned ? previous != null && previous.pinnedAt > 0 ? previous.pinnedAt : now : 0;
        write(thread, recipients, pinnedAt, previous == null ? 0 : previous.archivedAt);
        return true;
    }

    synchronized void setArchived(long thread, String recipients, boolean archived, long now) {
        Row previous = find(recipients);
        long pinnedAt = !archived && previous != null ? previous.pinnedAt : 0;
        write(thread, recipients, pinnedAt, archived ? now : 0);
    }

    synchronized void rekey(Row previous, long thread) {
        if (previous.thread == thread) return;
        ContentValues values = new ContentValues();
        values.put("thread_id", thread);
        getWritableDatabase().update(TABLE, values, "thread_id=? AND recipients=?",
                new String[]{Long.toString(previous.thread), previous.recipients});
    }

    synchronized boolean clearArchive(Row previous) {
        return getWritableDatabase().delete(TABLE, "recipients=? AND archived_at=? AND pinned_at=0",
                new String[]{previous.recipients, Long.toString(previous.archivedAt)}) == 1;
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

    private void write(long thread, String recipients, long pinnedAt, long archivedAt) {
        SQLiteDatabase db = getWritableDatabase();
        if (pinnedAt == 0 && archivedAt == 0) {
            db.delete(TABLE, "recipients=?", new String[]{recipients});
            return;
        }
        ContentValues values = new ContentValues();
        values.put("thread_id", thread);
        values.put("recipients", recipients);
        values.put("pinned_at", pinnedAt);
        values.put("archived_at", archivedAt);
        db.replaceOrThrow(TABLE, null, values);
    }

    private static Row read(Cursor cursor) {
        return new Row(cursor.getLong(0), cursor.getString(1), cursor.getLong(2), cursor.getLong(3));
    }

    static final class Row {
        final long thread;
        final String recipients;
        final long pinnedAt;
        final long archivedAt;

        private Row(long thread, String recipients, long pinnedAt, long archivedAt) {
            this.thread = thread;
            this.recipients = recipients;
            this.pinnedAt = pinnedAt;
            this.archivedAt = archivedAt;
        }
    }
}
