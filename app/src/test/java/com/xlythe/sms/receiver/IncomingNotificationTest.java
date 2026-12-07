package com.xlythe.sms.receiver;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;

import androidx.core.app.NotificationCompat;

import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowNotificationManager;

import java.util.concurrent.TimeUnit;

/** Runs on every supported SDK, because the notification library takes a different path on each. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class})
public class IncomingNotificationTest {
    // How long each wait sleeps before it checks again.
    private static final long PAUSE_MILLIS = 20;

    // The application the receiver runs in.
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        ShadowTextManager manager = Shadow.extract(TextManager.getInstance(context));
        manager.setSelf("+16505550100");
    }

    @Test
    public void incomingMessagesAreNotified() {
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();

        new MessageReceiver().onMessageReceived(context, text);

        assertTrue(awaitNotification());
    }

    @Test
    public void messagesFromPeopleOutsideContactsAreNotShownAsYours() {
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();

        new MessageReceiver().onMessageReceived(context, text);

        assertTrue(awaitNotification());
        NotificationCompat.MessagingStyle.Message message = null;
        for (Notification notification : notifications().getAllNotifications()) {
            NotificationCompat.MessagingStyle style =
                    NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification);
            if (style != null && !style.getMessages().isEmpty()) message = style.getMessages().get(0);
        }
        assertNotNull(message);
        // A message without a person is drawn as the user's own.
        assertNotNull(message.getPerson());
    }

    /**
     * The notification library posts on its own thread, so this waits up to ten seconds for it.
     * Robolectric's clock stands still while the main looper idles, so the time is counted in pauses.
     */
    private boolean awaitNotification() {
        ShadowNotificationManager notifications = notifications();
        for (long waited = 0; ; waited += PAUSE_MILLIS) {
            ShadowLooper.idleMainLooper();
            if (!notifications.getAllNotifications().isEmpty()) return true;
            if (waited >= TimeUnit.SECONDS.toMillis(10)) return false;
            try {
                Thread.sleep(PAUSE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private ShadowNotificationManager notifications() {
        return Shadow.extract(context.getSystemService(NotificationManager.class));
    }
}
