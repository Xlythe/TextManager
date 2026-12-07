package com.xlythe.sms.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.xlythe.textmanager.text.Text;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowPendingIntent;

/** The intent a conversation's notification sends when the user swipes it away. */
@RunWith(RobolectricTestRunner.class)
public class DismissIntentTest {
    /** The app the notification belongs to. */
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void noOtherAppCanRewriteADismissal() {
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+12025550147").message("Hi").build();
        ShadowPendingIntent dismiss = Shadow.extract(MessageReceiver.createOnDismissIntent(context, text));
        assertTrue(dismiss.isBroadcast());
        assertTrue((dismiss.getFlags() & PendingIntent.FLAG_IMMUTABLE) != 0);
        Intent intent = dismiss.getSavedIntent();
        assertEquals(MessageReceiver.OnDismissReceiver.class.getName(), intent.getComponent().getClassName());
        assertEquals("sms://threads/42", intent.getDataString());
    }
}
