package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StarredMessageStateTest {
    private static final String DATABASE = "conversation-state.db";
    private static final String RECIPIENT = "+14155550142";
    private static final String STAR = "sms:17:100";
    private final Application context = RuntimeEnvironment.getApplication();

    @Before public void clearDatabase() {
        context.deleteDatabase(DATABASE);
    }

    @After public void removeDatabase() {
        context.deleteDatabase(DATABASE);
    }

    @Test public void updatingFromArchiveAndPinKeepsTheirData() {
        try (SQLiteDatabase old = context.openOrCreateDatabase(DATABASE, Application.MODE_PRIVATE, null)) {
            old.execSQL("CREATE TABLE conversation_state (thread_id INTEGER NOT NULL, recipients TEXT NOT NULL UNIQUE, "
                    + "pinned_at INTEGER NOT NULL, archived_at INTEGER NOT NULL, PRIMARY KEY (thread_id, recipients))");
            old.execSQL("INSERT INTO conversation_state VALUES (7, ?, 50, 0)", new String[]{RECIPIENT});
            old.setVersion(1);
        }
        try (ConversationState state = new ConversationState(context)) {
            assertEquals(50L, state.list().get(0).pinnedAt);
            assertFalse(state.isStarred(7, STAR));
            state.setStarred(7, RECIPIENT, STAR, true);
            assertTrue(state.isStarred(7, STAR));
            assertEquals(50L, state.list().get(0).pinnedAt);
        }
    }

    @Test public void movingAConversationOutOfArchiveKeepsItsStars() {
        try (ConversationState state = new ConversationState(context)) {
            state.setStarred(7, RECIPIENT, STAR, true);
            assertFalse(state.hasOrganization());
            state.setArchived(7, RECIPIENT, true, 101);
            assertTrue(state.hasOrganization());
            state.reviveOnDelivery(7, RECIPIENT, 102);
            assertTrue(state.isStarred(7, STAR));
            assertFalse(state.hasOrganization());

            state.setStarred(7, RECIPIENT, STAR, false);
            assertTrue(state.list().isEmpty());
        }
    }
}
