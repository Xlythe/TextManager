package com.xlythe.textmanager.text;

import android.annotation.SuppressLint;
import android.database.Cursor;
import android.database.CursorWrapper;
import android.os.Parcel;
import android.os.Parcelable;
import android.provider.BaseColumns;

import com.xlythe.textmanager.MessageThread;
import com.xlythe.textmanager.text.util.PreKitKatUtils;
import com.xlythe.textmanager.text.util.Utils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

/**
 * An SMS conversation
 */
public final class Thread implements MessageThread<Text>, Parcelable {

    private final long mThreadId;
    private Integer mCount;
    private final Integer mUnreadCount;
    private Text mText;

    // Thread ID isn't always different so need to change it here only
    // Maybe just change the conversations thread ID but that would be confusing
    static final String THREAD_ID;
    static {
        if(PreKitKatUtils.requiresKitKatApis()) {
            THREAD_ID = BaseColumns._ID;
        } else {
            THREAD_ID = Mock.Telephony.Sms.Conversations.THREAD_ID;
        }
    }

    @SuppressLint("Range")
    Thread(Cursor cursor) {
        mThreadId = cursor.getLong(cursor.getColumnIndexOrThrow(THREAD_ID));

        ThreadCursor threads = (ThreadCursor) cursor;
        mText = threads.mLatestByThread.get(mThreadId);
        mUnreadCount = threads.unreadCount(mThreadId);
    }

    @VisibleForTesting
    Thread(long id, int count, int unreadCount, Text text) {
        mThreadId = id;
        mCount = count;
        mUnreadCount = unreadCount;
        mText = text;
    }

    private Thread(Parcel in) {
        mThreadId = in.readLong();
        mCount = (Integer) in.readSerializable();
        mUnreadCount = (Integer) in.readSerializable();
        mText = in.readParcelable(Text.class.getClassLoader());
    }

    @Override
    public String getId(){
        return Long.toString(mThreadId);
    }

    public long getIdAsLong() {
        return mThreadId;
    }

    int getUnreadCount() {
        return mUnreadCount;
    }

    public Text getLatestMessage() {
        return mText;
    }

    @Override
    public boolean equals(Object o) {
        if (o instanceof Thread) {
            Thread a = (Thread) o;
            return Utils.equals(mThreadId, a.mThreadId)
                    && Utils.equals(mCount, a.mCount)
                    && Utils.equals(mUnreadCount, a.mUnreadCount)
                    && Utils.equals(mText, a.mText);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Utils.hashCode(mThreadId)
                + Utils.hashCode(mCount)
                + Utils.hashCode(mUnreadCount)
                + Utils.hashCode(mText);
    }

    @NonNull
    @Override
    public String toString() {
        return String.format("Thread{id=%s, count=%s, unread_count=%s, text=%s}",
                mThreadId, mCount, mUnreadCount, mText);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel out, int flags) {
        out.writeLong(mThreadId);
        out.writeSerializable(mCount);
        out.writeSerializable(mUnreadCount);
        out.writeParcelable(mText, Utils.describeContents(mText));
    }

    public static final Parcelable.Creator<Thread> CREATOR = new Parcelable.Creator<Thread>() {
        public Thread createFromParcel(Parcel in) {
            return new Thread(in);
        }

        public Thread[] newArray(int size) {
            return new Thread[size];
        }
    };

    public static class ThreadCursor extends CursorWrapper {
        // The two cursors describe the same inbox snapshot and close together.
        private final Cursor mUnreadCursor;
        private final Map<Long, Text> mLatestByThread = new HashMap<>();
        private Map<Long, Integer> mUnreadByThread;

        public ThreadCursor(Cursor cursor, Cursor unreadCursor, List<Text> texts) {
            super(cursor);
            mUnreadCursor = unreadCursor;
            for (Text text : texts) mLatestByThread.put(text.getThreadIdAsLong(), text);
        }

        @Override
        public void close() {
            super.close();
            if (mUnreadCursor != null) {
                mUnreadCursor.close();
            }
        }

        private int unreadCount(long threadId) {
            if (mUnreadByThread == null) {
                mUnreadByThread = new HashMap<>();
                if (mUnreadCursor != null && mUnreadCursor.moveToFirst()) {
                    int column = mUnreadCursor.getColumnIndexOrThrow(Mock.Telephony.Sms.THREAD_ID);
                    do {
                        long id = mUnreadCursor.getLong(column);
                        Integer count = mUnreadByThread.get(id);
                        mUnreadByThread.put(id, count == null ? 1 : count + 1);
                    } while (mUnreadCursor.moveToNext());
                }
            }
            Integer count = mUnreadByThread.get(threadId);
            return count == null ? 0 : count;
        }

        public Thread getThread() {
            return new Thread(this);
        }
    }


}
