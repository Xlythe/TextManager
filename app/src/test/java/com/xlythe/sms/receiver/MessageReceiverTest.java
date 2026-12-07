package com.xlythe.sms.receiver;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.pm.ShortcutInfoCompat;

import com.xlythe.sms.MessageActivity;
import com.xlythe.sms.R;
import com.xlythe.sms.util.ShortcutUtils;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.FileAttachment;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.VideoAttachment;
import com.xlythe.textmanager.text.VoiceAttachment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowNotificationManager;
import org.robolectric.shadows.ShadowPendingIntent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class MessageReceiverTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void notificationTapOpensTheRightThreadWithAnImmutableIntent() {
        PendingIntent tap = MessageReceiver.createOnClickIntent(context, "42");
        ShadowPendingIntent pending = Shadow.extract(tap);
        assertTrue((pending.getFlags() & PendingIntent.FLAG_IMMUTABLE) != 0);
        Intent intent = pending.getSavedIntent();
        assertEquals(MessageActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals("42", intent.getStringExtra(MessageActivity.EXTRA_THREAD_ID));
    }

    @Test
    @Config(minSdk = 25)
    public void fileOnlyMessageHasANotificationBodyAndConversationShortcut() {
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("FAMILY")
                .attach(new FileAttachment(Uri.parse("content://mms/part/4"), "application/pdf"))
                .build();
        assertEquals("<i>File</i>", MessageReceiver.body(context, text));
        ShortcutInfoCompat shortcut = ShortcutUtils.createShortcutInfo(context, text);
        assertEquals("FAMILY", shortcut.getShortLabel().toString());
        assertEquals("42", shortcut.getId());
    }

    @Test
    @Config(minSdk = 25)
    public void missingConversationMembersStillGiveTheShortcutALabel() {
        Text text = new Text.DebugBuilder().setThreadId(42).build();
        assertEquals(context.getString(R.string.notification_channel_name),
                ShortcutUtils.createShortcutInfo(context, text).getShortLabel().toString());
    }

    @Test
    @Config(minSdk = 33)
    public void messagesAreNotNotifiedWithoutPermission() {
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();

        new MessageReceiver().onMessageReceived(context, text);
        ShadowLooper.idleMainLooper();

        assertTrue(notifications().getAllNotifications().isEmpty());
    }

    @Test
    public void emptyCallbacksAreIgnored() {
        new MessageReceiver().onMessageReceived(context, null);
        ShadowLooper.idleMainLooper();

        assertTrue(notifications().getAllNotifications().isEmpty());
    }

    @Test
    public void attachmentsAreDescribedByTheirType() {
        Uri part = Uri.parse("content://mms/part/4");
        assertEquals("hi", MessageReceiver.body(context, new Text.DebugBuilder().message("hi").build()));
        assertEquals("<i>Picture</i>", MessageReceiver.body(context, attached(new ImageAttachment(part))));
        assertEquals("<i>Picture</i>", MessageReceiver.body(context,
                attached(new ImageAttachment(part, Attachment.Type.HIGH_RES_IMAGE))));
        assertEquals("<i>Video</i>", MessageReceiver.body(context, attached(new VideoAttachment(part))));
        assertEquals("<i>Voice</i>", MessageReceiver.body(context, attached(new VoiceAttachment(part))));
        assertNull(MessageReceiver.body(context, new Text.DebugBuilder().build()));
    }

    private static Text attached(Attachment attachment) {
        return new Text.DebugBuilder().setThreadId(42).attach(attachment).build();
    }

    private ShadowNotificationManager notifications() {
        return Shadow.extract(context.getSystemService(NotificationManager.class));
    }
}
