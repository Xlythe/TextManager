package com.xlythe.sms;

import androidx.annotation.IdRes;

import com.xlythe.sms.codes.VerificationCode;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import java.util.ArrayList;
import java.util.List;

enum InboxFilter {
    ALL(R.id.inbox_all),
    UNREAD(R.id.inbox_unread),
    PERSONAL(R.id.inbox_personal),
    CODES(R.id.inbox_codes);

    final int chipId;

    InboxFilter(@IdRes int chipId) {
        this.chipId = chipId;
    }

    static InboxFilter forChip(@IdRes int chipId) {
        for (InboxFilter filter : values()) {
            if (filter.chipId == chipId) return filter;
        }
        return ALL;
    }

    List<Thread> load(TextManager manager) {
        List<Thread> matches = new ArrayList<>();
        try (Thread.ThreadCursor cursor = manager.getThreadCursor()) {
            cursor.moveToPosition(-1);
            while (!java.lang.Thread.currentThread().isInterrupted() && cursor.moveToNext()) {
                Thread thread = cursor.getThread();
                if (matches(manager, thread)) matches.add(thread);
            }
        }
        return matches;
    }

    private boolean matches(TextManager manager, Thread thread) {
        if (this == ALL) return true;
        if (this == UNREAD) return manager.getUnreadCount(thread) > 0;
        Text latest = thread.getLatestMessage();
        if (latest == null) return false;
        if (this == CODES) return VerificationCode.from(latest) != null;
        for (Contact contact : manager.getMembersExceptMe(latest).get()) {
            if (contact.getIdAsLong() >= 0 || contact.getSimRecordUri() != null) return true;
        }
        return false;
    }
}
