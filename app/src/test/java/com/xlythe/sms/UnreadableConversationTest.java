package com.xlythe.sms;

import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ComponentName;
import android.content.IntentFilter;
import android.content.pm.ShortcutManager;
import android.database.MatrixCursor;

import com.xlythe.sms.service.FetchChooserTargetService;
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

import java.util.Collections;

/** A conversation whose newest message can't be read is left out of share targets and shortcuts. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 29, shadows = UnreadableConversationTest.ShadowUnreadableThreads.class)
public class UnreadableConversationTest {
    // The application the activity and service run in; it holds the permissions and providers set up below.
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        TelephonyTestSetup.install(context);
    }

    @Test
    public void shareTargetsSkipIt() {
        FetchChooserTargetService service = Robolectric.setupService(FetchChooserTargetService.class);

        assertTrue(service.onGetChooserTargets(new ComponentName(context, MessageActivity.class), new IntentFilter())
                .isEmpty());
    }

    @Test
    public void theConversationListOpensWithoutItsShortcut() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();

        assertTrue(context.getSystemService(ShortcutManager.class).getDynamicShortcuts().isEmpty());
        controller.pause().stop().destroy();
    }

    /** Lists one conversation whose newest message is missing, as after it fails to load. */
    @Implements(TextManager.class)
    public static class ShadowUnreadableThreads {
        @Implementation
        public Thread.ThreadCursor getThreadCursor() {
            MatrixCursor threads = new MatrixCursor(new String[] {"_id", "thread_id"});
            threads.addRow(new Object[] {42L, 42L});
            return new Thread.ThreadCursor(threads, null, Collections.emptyList());
        }
    }
}
