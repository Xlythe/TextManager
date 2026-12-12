package com.xlythe.sms.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import androidx.core.content.ContextCompat;

import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.sms.R;
import com.xlythe.textmanager.text.ShadowTextManager;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.TextReceiver;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowNotificationManager;
import org.robolectric.shadows.ShadowPendingIntent;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Notification callbacks arrive as broadcasts, which end the moment onReceive returns unless kept open. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {ShadowTextManager.class})
public class NotificationActionsTest {
    // How long each wait sleeps before it checks again.
    private static final long PAUSE_MILLIS = 10;

    // The application the receivers run in.
    private final Application context = RuntimeEnvironment.getApplication();

    // Rows the receivers marked read, as recorded by the empty telephony providers.
    private final List<Uri> updates = new ArrayList<>();

    // Supplies the user's own number and holds it back when a test needs work to stay in progress.
    private ShadowTextManager manager;

    @Before
    public void setUp() {
        ShadowApplication app = Shadow.extract(context);
        app.grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS);
        manager = Shadow.extract(TextManager.getInstance(context));
        manager.setSelf("+16505550100");
        for (String authority : new String[] {"sms", "mms", "mms-sms"}) {
            EmptyTelephony provider = new EmptyTelephony(updates);
            ProviderInfo info = new ProviderInfo();
            info.authority = authority;
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(authority, provider);
        }
    }

    @Test
    public void codeDigitsStayOutOfTheNotificationBody() {
        String message = "Your verification code is 451920";
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message(message).build();
        ReflectionHelpers.setField(text, "mIncoming", true);
        assertEquals(context.getString(R.string.verification_code_received), MessageReceiver.body(context, text));
        ReflectionHelpers.setField(text, "mIncoming", false);
        assertEquals(message, MessageReceiver.body(context, text));
    }

    @Test
    public void incomingMessageKeepsItsBroadcastOpenUntilItIsNotified() {
        // Building the notification asks for the user's own contact, so holding that holds the work.
        CountDownLatch gate = new CountDownLatch(1);
        manager.holdSelfUntil(gate);
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();
        Intent received = new Intent(TextReceiver.ACTION_TEXT_RECEIVED).putExtra(TextReceiver.EXTRA_TEXT, text);
        MessageReceiver receiver = new MessageReceiver();

        Result result = send(receiver, received, new IntentFilter(TextReceiver.ACTION_TEXT_RECEIVED));
        await(result, 500);
        boolean finishedEarly = result.finished;
        gate.countDown();
        await(result, TimeUnit.SECONDS.toMillis(10));
        context.unregisterReceiver(receiver);

        assertFalse(finishedEarly);
        assertTrue(result.finished);
        assertTrue(awaitNotificationsPresent(true));
    }

    @Test
    @Config(minSdk = 29)
    public void markingReadFromTheNotificationMarksItsThreadAndClearsTheAlert() throws Exception {
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123")
                .message("See you at the station").build();
        new MessageReceiver().onMessageReceived(context, text);
        assertTrue(awaitNotificationsPresent(true));

        ShadowNotificationManager notifications =
                Shadow.extract(context.getSystemService(NotificationManager.class));
        Notification.Action action = notifications.getAllNotifications().stream()
                .filter(notification -> notification.actions != null)
                .flatMap(notification -> Arrays.stream(notification.actions))
                .filter(item -> item.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .findFirst().orElse(null);
        assertNotNull(action);
        ShadowPendingIntent pending = Shadow.extract(action.actionIntent);
        assertEquals(Uri.parse("sms://threads/42"), pending.getSavedIntent().getData());
        assertTrue((pending.getFlags() & PendingIntent.FLAG_IMMUTABLE) != 0);

        action.actionIntent.send();
        assertTrue(awaitNotificationsPresent(false));
        synchronized (updates) {
            assertTrue(updates.contains(Uri.parse("content://sms/inbox")));
            assertTrue(updates.contains(Uri.parse("content://mms/inbox")));
        }
    }

    @Test
    public void dismissingADeletedConversationStillMarksItRead() {
        Result result = broadcast(new MessageReceiver.OnDismissReceiver(), thread("42"), threadFilter());

        assertTrue(result.finished);
        assertTrue(updates.contains(Uri.parse("content://sms/inbox")));
        assertTrue(updates.contains(Uri.parse("content://mms/inbox")));
    }

    @Test
    public void replyingToADeletedConversationIsRefused() {
        Intent reply = thread("42").putExtra(MessageBasedNotificationManager.EXTRA_REPLY, "On my way");

        Result result = broadcast(new MessageReceiver.OnQuickReplyReceiver(), reply, threadFilter());

        assertTrue(result.finished);
        assertEquals(Activity.RESULT_CANCELED, result.code);
    }

    @Test
    public void blankRepliesAreRefused() {
        Intent reply = thread("42").putExtra(MessageBasedNotificationManager.EXTRA_REPLY, "  ");

        Result result = broadcast(new MessageReceiver.OnQuickReplyReceiver(), reply, threadFilter());

        assertTrue(result.finished);
        assertEquals(Activity.RESULT_CANCELED, result.code);
    }

    private static Intent thread(String id) {
        return new Intent().setData(Uri.parse("sms://threads/" + id));
    }

    private static IntentFilter threadFilter() {
        IntentFilter filter = new IntentFilter();
        filter.addDataScheme("sms");
        filter.addDataAuthority("threads", null);
        return filter;
    }

    /** Sends the intent as an ordered broadcast and waits until the receiver lets it finish. */
    private Result broadcast(BroadcastReceiver receiver, Intent intent, IntentFilter filter) {
        Result result = send(receiver, intent, filter);
        await(result, TimeUnit.SECONDS.toMillis(10));
        context.unregisterReceiver(receiver);
        return result;
    }

    /** Registers the receiver and sends it the intent as an ordered broadcast. */
    private Result send(BroadcastReceiver receiver, Intent intent, IntentFilter filter) {
        if (intent.getAction() == null) {
            intent.setAction("test.NOTIFICATION_ACTION");
            filter.addAction("test.NOTIFICATION_ACTION");
        }
        Result result = new Result();
        // Exported, because androidx guards unexported receivers before API 33 with a permission tests do not hold.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED);
        context.sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                result.finished = true;
                result.code = getResultCode();
            }
        }, null, Activity.RESULT_OK, null, null);
        return result;
    }

    /**
     * Runs the main looper until the broadcast finishes or the time runs out. Robolectric's clock
     * stands still while the main looper idles, so the time is counted in pauses.
     */
    private static void await(Result result, long millis) {
        for (long waited = 0; ; waited += PAUSE_MILLIS) {
            ShadowLooper.idleMainLooper();
            if (result.finished || waited >= millis || !pause()) return;
        }
    }

    /** The notification library posts on its own thread, so this waits up to ten seconds for it. */
    private boolean awaitNotificationsPresent(boolean present) {
        ShadowNotificationManager notifications =
                Shadow.extract(context.getSystemService(NotificationManager.class));
        for (long waited = 0; ; waited += PAUSE_MILLIS) {
            ShadowLooper.idleMainLooper();
            boolean hasNotifications = !notifications.getAllNotifications().isEmpty();
            if (hasNotifications == present) return true;
            if (waited >= TimeUnit.SECONDS.toMillis(10) || !pause()) return false;
        }
    }

    /** Sleeps in real time for {@link #PAUSE_MILLIS}. Returns false if interrupted. */
    private static boolean pause() {
        try {
            Thread.sleep(PAUSE_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return true;
    }

    /** The outcome an ordered broadcast's final receiver sees. */
    private static final class Result {
        /** Whether every receiver, including any that went async, has finished. */
        boolean finished;
        /** The result code left by the receiver. */
        int code;
    }

    /** A telephony provider with no conversations that records the rows it is asked to update. */
    public static final class EmptyTelephony extends ContentProvider {
        // Where each update is recorded, owned by the test.
        private final List<Uri> updates;

        EmptyTelephony(List<Uri> updates) {
            this.updates = updates;
        }

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            return new MatrixCursor(projection == null ? new String[] {"_id"} : projection);
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            synchronized (updates) {
                updates.add(uri);
            }
            return 0;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            return 0;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }
    }
}
