package com.xlythe.sms;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.view.Display;

import com.xlythe.sms.receiver.MessageReceiver;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.TestThreads;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDisplay;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowNotificationManager;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** A bubble shows a conversation inside its notification, and closes when that notification goes. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class})
public class MessageActivityBubbleTest {
    // How long each wait sleeps before it checks again.
    private static final long PAUSE_MILLIS = 10;

    // How long a wait lasts before it gives up.
    private static final long TIMEOUT_MILLIS = TimeUnit.SECONDS.toMillis(10);

    // The application the activity and the notifications run in.
    private final Application context = RuntimeEnvironment.getApplication();

    // The URIs the activity updated to mark messages read, shared by the three providers.
    private final List<Uri> markedRead = new ArrayList<>();

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_SMS,
                Manifest.permission.READ_CONTACTS);
        ShadowTextManager manager = Shadow.extract(TextManager.getInstance(context));
        manager.setSelf("+15550100100");
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            MessageActivityTest.NoConversations provider = new MessageActivityTest.NoConversations(markedRead);
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
        // Tests share a process per Android version, and the receiver posts nothing for a conversation
        // that's on screen, so one another test left open would hide the notifications awaited here.
        assertFalse("Another test left conversation 42 open", MessageActivity.isVisible("42"));
    }

    @Test
    @Config(minSdk = 31)
    public void aConversationOpenInABubbleKeepsTheNotificationTheBubbleLivesOn() {
        Text received = receive(42, "+15550100142");
        assertTrue(await(() -> notifications().size() == 1));

        ActivityController<MessageActivity> controller = open(received, true);
        // The notification library works through one queue, so once a later message is notified,
        // anything the activity asked of it on resume has been done.
        receive(43, "+15550100143");

        assertTrue(await(() -> notifications().size() == 2));
        assertFalse(markedRead.isEmpty());
        controller.pause().stop().destroy();
    }

    @Test
    public void aConversationOpenedOutsideABubbleClearsItsNotification() {
        Text received = receive(42, "+15550100142");
        assertTrue(await(() -> notifications().size() == 1));

        ActivityController<MessageActivity> controller = open(received, false);

        assertTrue(await(() -> notifications().isEmpty()));
        assertFalse(markedRead.isEmpty());
        controller.pause().stop().destroy();
    }

    @Test
    @Config(minSdk = 29)
    public void onlyAPrivateVirtualDisplayIsTakenForABubble() {
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display external = displays.getDisplay(ShadowDisplayManager.addDisplay("w400dp-h480dp"));
        Display bubble = displays.getDisplay(ShadowDisplayManager.addDisplay("w400dp-h480dp"));
        ShadowDisplay shadowBubble = Shadow.extract(bubble);
        shadowBubble.setFlags(Display.FLAG_PRIVATE);

        assertTrue(MessageActivity.isBubbleDisplay(bubble));
        assertFalse(MessageActivity.isBubbleDisplay(external));
        assertFalse(MessageActivity.isBubbleDisplay(displays.getDisplay(Display.DEFAULT_DISPLAY)));
        assertFalse(MessageActivity.isBubbleDisplay(null));
    }

    /** A message arriving in the given conversation, notified as the receiver does. */
    private Text receive(long threadId, String sender) {
        Text text = new Text.DebugBuilder().setThreadId(threadId).setSender(sender).message("hi").build();
        new MessageReceiver().onMessageReceived(context, text);
        return text;
    }

    /** Opens the message's conversation and brings it to the front, in a bubble or in its own window. */
    private ActivityController<MessageActivity> open(Text latest, boolean inBubble) {
        Intent intent = new Intent(context, MessageActivity.class)
                .putExtra(MessageActivity.EXTRA_THREAD, TestThreads.of(Long.parseLong(latest.getThreadId()), latest));
        ActivityController<MessageActivity> controller = Robolectric.buildActivity(MessageActivity.class, intent).create();
        if (inBubble) {
            // Android records this as it starts the activity on 12 and up; nothing reads it before onResume.
            ReflectionHelpers.setField(controller.get(), "mLaunchedFromBubble", true);
        }
        return controller.start().postCreate(null).resume().visible();
    }

    private List<Notification> notifications() {
        ShadowNotificationManager manager = Shadow.extract(context.getSystemService(NotificationManager.class));
        return manager.getAllNotifications();
    }

    /**
     * Runs the main looper until the condition holds or ten seconds pass. The receiver and the
     * notification library post from threads of their own, so the wait is counted in real pauses.
     */
    private static boolean await(BooleanSupplier condition) {
        for (long waited = 0; ; waited += PAUSE_MILLIS) {
            ShadowLooper.idleMainLooper();
            if (condition.getAsBoolean()) return true;
            if (waited >= TIMEOUT_MILLIS) return false;
            try {
                Thread.sleep(PAUSE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }
}
