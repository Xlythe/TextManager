package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.MatrixCursor;

import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = InboxOrganizationTest.RestoredThreads.class)
public class InboxOrganizationTest {
    private static final String CASEY = "+14155550143";
    private static final String MORGAN = "+14155550145";
    private ConversationState state;
    private InboxOrganization inbox;

    @Before public void setUp() {
        Application context = RuntimeEnvironment.getApplication();
        TelephonyTestSetup.install(context);
        state = ConversationState.get(context);
        inbox = new InboxOrganization(context, TextManager.getInstance(context));
    }

    @After public void clearState() {
        for (ConversationState.Row row : state.list()) state.remove(row.thread, row.recipients);
        RestoredThreads.messages = Collections.emptyList();
    }

    @Test public void thePinFollowsTheRecipientsWhenTheProviderReusesAnId() {
        assertTrue(state.setPinned(42, CASEY, true, 100));
        RestoredThreads.messages = Arrays.asList(text(42, MORGAN, 101, true), text(100, CASEY, 100, true));

        InboxOrganization.Result visible = inbox.load(InboxFilter.ALL, InboxOrganization.Folder.INBOX);
        assertEquals(Collections.singleton(100L), visible.pinned);
        assertEquals(100L, visible.threads.get(0).getIdAsLong());
        assertEquals(42L, visible.threads.get(1).getIdAsLong());
        assertEquals(100L, state.list().get(0).thread);
    }

    @Test public void newIncomingMessageReturnsAnArchivedThreadToTheInbox() {
        state.setArchived(42, CASEY, true, 100);
        RestoredThreads.messages = Collections.singletonList(text(42, CASEY, 99, true));
        assertTrue(inbox.load(InboxFilter.ALL, InboxOrganization.Folder.INBOX).threads.isEmpty());
        assertEquals(42L, inbox.load(InboxFilter.ALL, InboxOrganization.Folder.ARCHIVE).threads.get(0).getIdAsLong());

        RestoredThreads.messages = Collections.singletonList(text(42, CASEY, 101, true));
        assertEquals(42L, inbox.load(InboxFilter.ALL, InboxOrganization.Folder.INBOX).threads.get(0).getIdAsLong());
        assertTrue(inbox.load(InboxFilter.ALL, InboxOrganization.Folder.ARCHIVE).threads.isEmpty());
    }

    @Test public void unpinningMakesRoomForAnotherConversation() {
        assertTrue(state.setPinned(42, CASEY, true, 100));
        assertTrue(state.setPinned(43, MORGAN, true, 100));
        assertTrue(state.setPinned(44, "5550146", true, 100));
        assertFalse(state.setPinned(45, "5550147", true, 100));
        assertTrue(state.setPinned(42, CASEY, false, 101));
        assertTrue(state.setPinned(45, "5550147", true, 102));
    }

    @Test public void deliveryRevivesAnArchiveEvenWhenTheStoredDateIsRoundedDown() {
        state.setArchived(42, CASEY, true, 100);
        InboxOrganization.onReceived(RuntimeEnvironment.getApplication(), text(42, CASEY, 95, true), 105);
        assertTrue(state.list().isEmpty());
    }

    @Test public void spamStaysInItsFolderAfterDeliveryAndKeepsStarredMessages() {
        state.setStarred(42, CASEY, "sms:17:99", true);
        state.setArchived(42, CASEY, true, 100);
        state.setSpam(42, CASEY, true);
        Text received = text(42, CASEY, 101, true);
        RestoredThreads.messages = Collections.singletonList(received);

        assertTrue(InboxOrganization.onReceived(RuntimeEnvironment.getApplication(), received, 101));
        assertTrue(inbox.load(InboxFilter.ALL, InboxOrganization.Folder.INBOX).threads.isEmpty());
        assertTrue(inbox.load(InboxFilter.ALL, InboxOrganization.Folder.ARCHIVE).threads.isEmpty());
        assertEquals(42L, inbox.load(InboxFilter.ALL, InboxOrganization.Folder.SPAM).threads.get(0).getIdAsLong());

        state.setSpam(42, CASEY, false);
        assertFalse(InboxOrganization.onReceived(RuntimeEnvironment.getApplication(), received, 102));
        assertEquals(42L, inbox.load(InboxFilter.ALL, InboxOrganization.Folder.INBOX).threads.get(0).getIdAsLong());
        assertTrue(state.isStarred(42, "sms:17:99"));
    }

    private static Text text(long thread, String address, long timestamp, boolean incoming) {
        Text message = new Text.DebugBuilder().setThreadId(thread).setSender(address).message("Hello").build();
        ReflectionHelpers.setField(message, "mDate", timestamp);
        ReflectionHelpers.setField(message, "mIncoming", incoming);
        return message;
    }

    @Implements(TextManager.class)
    public static class RestoredThreads {
        static List<Text> messages = Collections.emptyList();

        @Implementation public Thread.ThreadCursor getThreadCursor() {
            MatrixCursor threads = new MatrixCursor(new String[]{"_id", "thread_id"});
            for (Text message : messages) {
                long id = message.getThreadIdAsLong();
                threads.addRow(new Object[]{id, id});
            }
            return new Thread.ThreadCursor(threads, null, messages);
        }
    }
}
