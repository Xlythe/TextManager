package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.core.graphics.drawable.IconCompat;

import com.xlythe.textmanager.text.Text;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Launchers and bubbles draw a shortcut's plain bitmap icon shrunk onto a white plate, and mask only
 * an adaptive one to their own shape.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 25)
public class ShortcutIconTest {
    // The application that publishes the shortcuts.
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void aConversationShortcutHasAnAdaptiveIcon() {
        Text text = new Text.DebugBuilder().setThreadId(42).setSender("+16505550123").message("hi").build();

        assertEquals(IconCompat.TYPE_ADAPTIVE_BITMAP, ShortcutUtils.createShortcutInfo(context, text).getIcon().getType());
    }

    @Test
    public void aGroupShortcutHasAnAdaptiveIcon() {
        Text text = new Text.DebugBuilder().setThreadId(43).setSender("+16505550123")
                .addRecipients(context, "+16505550124", "+16505550125").message("hi").build();

        assertEquals(IconCompat.TYPE_ADAPTIVE_BITMAP, ShortcutUtils.createShortcutInfo(context, text).getIcon().getType());
    }
}
