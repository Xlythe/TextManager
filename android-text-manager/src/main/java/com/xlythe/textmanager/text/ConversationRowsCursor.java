package com.xlythe.textmanager.text;

import android.database.Cursor;
import android.database.CursorWrapper;

import java.util.List;

/** Presents the retained conversation rows in provider order, with contiguous cursor positions. */
final class ConversationRowsCursor extends CursorWrapper {
    private final List<Integer> rows;
    private int position = -1;

    ConversationRowsCursor(Cursor cursor, List<Integer> rows) {
        super(cursor);
        this.rows = rows;
        cursor.moveToPosition(-1);
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public int getPosition() {
        return position;
    }

    @Override
    public boolean moveToPosition(int requestedPosition) {
        position = Math.max(-1, Math.min(requestedPosition, getCount()));
        if (position < 0) return super.moveToPosition(-1);
        if (position == getCount()) return super.moveToPosition(super.getCount());
        return super.moveToPosition(rows.get(position));
    }

    @Override
    public boolean move(int offset) {
        return moveToPosition(position + offset);
    }

    @Override
    public boolean moveToFirst() {
        return moveToPosition(0);
    }

    @Override
    public boolean moveToLast() {
        return moveToPosition(getCount() - 1);
    }

    @Override
    public boolean moveToNext() {
        return move(1);
    }

    @Override
    public boolean moveToPrevious() {
        return move(-1);
    }

    @Override
    public boolean isFirst() {
        return getCount() > 0 && position == 0;
    }

    @Override
    public boolean isLast() {
        return getCount() > 0 && position == getCount() - 1;
    }

    @Override
    public boolean isBeforeFirst() {
        return getCount() == 0 || position < 0;
    }

    @Override
    public boolean isAfterLast() {
        return getCount() == 0 || position == getCount();
    }

    @Deprecated
    @Override
    public boolean requery() {
        // A fresh thread query has to check again which conversations hold messages.
        return false;
    }
}
