package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.database.MatrixCursor;
import android.net.Uri;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.ShadowContact;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.Thread;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29, shadows = InboxFiltersTest.ShadowInbox.class)
public class InboxFiltersTest {
    @Before
    public void setup() {
        TelephonyTestSetup.install(RuntimeEnvironment.getApplication());
    }

    @Test
    public void switchingFiltersKeepsTheAdapterAndRestoresTheSelectedFilter() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            RecyclerView list = activity.findViewById(R.id.list);
            RecyclerView.Adapter<?> adapter = list.getAdapter();
            assertEquals(3, adapter.getItemCount());

            activity.findViewById(R.id.inbox_unread).performClick();
            awaitRow(adapter, 42);
            activity.findViewById(R.id.inbox_personal).performClick();
            awaitRow(adapter, 43);
            activity.findViewById(R.id.inbox_codes).performClick();
            awaitRow(adapter, 44);
            assertSame(adapter, list.getAdapter());

            controller.recreate();
            activity = controller.get();
            ChipGroup filters = activity.findViewById(R.id.inbox_filters);
            assertEquals(R.id.inbox_codes, filters.getCheckedChipId());
            list = activity.findViewById(R.id.list);
            awaitRow(list.getAdapter(), 44);
            activity.findViewById(R.id.inbox_all).performClick();
            assertEquals(3, list.getAdapter().getItemCount());
        }
    }

    private static void awaitRow(RecyclerView.Adapter<?> adapter, long id) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            ShadowLooper.idleMainLooper();
            if (adapter.getItemCount() == 1 && adapter.getItemId(0) == id) return;
            java.lang.Thread.sleep(20);
        }
        assertEquals(1, adapter.getItemCount());
        assertEquals(id, adapter.getItemId(0));
    }

    @Implements(TextManager.class)
    public static class ShadowInbox {
        @Implementation
        public Thread.ThreadCursor getThreadCursor() {
            MatrixCursor threads = new MatrixCursor(new String[] {"_id", "thread_id"});
            for (long id : new long[] {42, 43, 44}) threads.addRow(new Object[] {id, id});
            MatrixCursor unread = new MatrixCursor(new String[] {"thread_id"});
            unread.addRow(new Object[] {42L});

            Contact friend = ShadowContact.getInstance("+14155550143", "Casey",
                    Uri.parse("content://com.android.contacts/contacts/1/photo"));
            Text code = new Text.DebugBuilder().setThreadId(44).setSender("+14155550144")
                    .message("Your verification code is 123456").build();
            ReflectionHelpers.setField(code, "mIncoming", true);
            return new Thread.ThreadCursor(threads, unread, Arrays.asList(
                    new Text.DebugBuilder().setThreadId(42).setSender("+14155550142")
                            .message("Did you receive the letter?").build(),
                    new Text.DebugBuilder().setThreadId(43).setSender(friend)
                            .message("Meet me at the park").build(),
                    code
            ));
        }
    }
}
