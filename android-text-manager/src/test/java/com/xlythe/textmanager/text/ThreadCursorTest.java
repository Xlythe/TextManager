package com.xlythe.textmanager.text;

import static org.junit.Assert.assertTrue;

import android.database.MatrixCursor;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

/** Every conversation list and every thread lookup opens a cursor over all unread messages. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class ThreadCursorTest {
    @Test
    public void closingTheThreadsClosesTheirUnreadMessages() {
        MatrixCursor threads = new MatrixCursor(new String[] {"_id"});
        MatrixCursor unread = new MatrixCursor(new String[] {"thread_id"});

        new Thread.ThreadCursor(threads, unread, Collections.emptyList()).close();

        assertTrue(threads.isClosed());
        assertTrue(unread.isClosed());
    }

    @Test
    public void threadsWithoutUnreadMessagesStillClose() {
        MatrixCursor threads = new MatrixCursor(new String[] {"_id"});

        new Thread.ThreadCursor(threads, null, Collections.emptyList()).close();

        assertTrue(threads.isClosed());
    }
}
