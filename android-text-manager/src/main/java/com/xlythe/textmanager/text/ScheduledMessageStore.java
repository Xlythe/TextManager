package com.xlythe.textmanager.text;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class ScheduledMessageStore extends SQLiteOpenHelper {
    private static final String TABLE = "scheduled_messages";
    private static final int WAITING = 0;
    private static final int SENDING = 1;
    private static final int FAILED = 2;
    private static final String[] DISPLAY_COLUMNS = {
            "id", "thread_id", "body", "send_at", "attachment_count", "state"
    };

    ScheduledMessageStore(Context context) {
        super(context.getApplicationContext(), "scheduled-messages.db", null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + "id TEXT PRIMARY KEY, thread_id TEXT NOT NULL, body TEXT NOT NULL, "
                + "send_at INTEGER NOT NULL, attachment_count INTEGER NOT NULL, "
                + "state INTEGER NOT NULL, payload BLOB NOT NULL)");
        db.execSQL("CREATE INDEX scheduled_messages_thread ON " + TABLE + " (thread_id, send_at)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}

    void insert(UUID id, String threadId, Text text, long sendAt) {
        ContentValues values = new ContentValues();
        values.put("id", id.toString());
        values.put("thread_id", threadId);
        values.put("body", text.getBody() == null ? "" : text.getBody());
        values.put("send_at", sendAt);
        values.put("attachment_count", text.getAttachments().size());
        values.put("state", WAITING);
        values.put("payload", text.toBytes());
        getWritableDatabase().insertOrThrow(TABLE, null, values);
    }

    List<ScheduledMessage> list(String threadId) {
        return list("thread_id=?", new String[]{threadId});
    }

    List<ScheduledMessage> waiting() {
        return list("state=?", new String[]{Integer.toString(WAITING)});
    }

    @Nullable ScheduledMessage get(UUID id) {
        List<ScheduledMessage> messages = list("id=?", new String[]{id.toString()});
        return messages.isEmpty() ? null : messages.get(0);
    }

    private List<ScheduledMessage> list(String selection, String[] args) {
        List<ScheduledMessage> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(
                TABLE, DISPLAY_COLUMNS, selection, args, null, null, "send_at, id")) {
            while (cursor.moveToNext()) {
                int state = cursor.getInt(5);
                result.add(new ScheduledMessage(UUID.fromString(cursor.getString(0)), cursor.getString(1),
                        cursor.getString(2), cursor.getLong(3), cursor.getInt(4),
                        state == SENDING, state == FAILED));
            }
        }
        return result;
    }

    boolean reschedule(UUID id, UUID replacement, @Nullable String body, long sendAt) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String filter = "id=? AND state!=?";
            String[] args = {id.toString(), Integer.toString(SENDING)};
            try (Cursor cursor = db.query(TABLE, new String[]{"payload"}, filter, args, null, null, null)) {
                if (!cursor.moveToFirst()) return false;
                ContentValues values = state(WAITING);
                values.put("id", replacement.toString());
                values.put("send_at", sendAt);
                if (body != null) {
                    Text text = Text.fromBytes(cursor.getBlob(0));
                    text.editScheduledBody(body);
                    values.put("body", body);
                    values.put("payload", text.toBytes());
                }
                boolean changed = db.update(TABLE, values, filter, args) == 1;
                db.setTransactionSuccessful();
                return changed;
            }
        } finally {
            db.endTransaction();
        }
    }

    @Nullable Text claim(UUID id, long now) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String[] args = {id.toString(), Integer.toString(WAITING), Long.toString(now)};
            try (Cursor cursor = db.query(TABLE, new String[]{"payload"},
                    "id=? AND state=? AND send_at<=?", args, null, null, null)) {
                if (!cursor.moveToFirst()) return null;
                Text text = Text.fromBytes(cursor.getBlob(0));
                db.update(TABLE, state(SENDING), "id=?", new String[]{id.toString()});
                db.setTransactionSuccessful();
                return text;
            }
        } finally {
            db.endTransaction();
        }
    }

    void finished(UUID id, boolean sent) {
        String[] args = {id.toString(), Integer.toString(SENDING)};
        if (sent) getWritableDatabase().delete(TABLE, "id=? AND state=?", args);
        else getWritableDatabase().update(TABLE, state(FAILED), "id=? AND state=?", args);
    }

    @Nullable Text delete(UUID id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String filter = "id=? AND state!=?";
            String[] args = {id.toString(), Integer.toString(SENDING)};
            try (Cursor cursor = db.query(TABLE, new String[]{"payload"}, filter, args, null, null, null)) {
                if (!cursor.moveToFirst()) return null;
                Text text = Text.fromBytes(cursor.getBlob(0));
                db.delete(TABLE, filter, args);
                db.setTransactionSuccessful();
                return text;
            }
        } finally {
            db.endTransaction();
        }
    }

    private static ContentValues state(int state) {
        ContentValues values = new ContentValues();
        values.put("state", state);
        return values;
    }
}
