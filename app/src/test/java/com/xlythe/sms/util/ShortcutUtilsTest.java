package com.xlythe.sms.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;

import androidx.core.content.pm.ShortcutInfoCompat;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowShortcutManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The platform throws once an app adds more dynamic shortcuts than the launcher allows. Robolectric's
 * ShortcutManager neither throws nor evicts, so these tests stop at API 29, where the compat library
 * does the eviction itself, and assert the limit directly.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 25, maxSdk = 29)
public class ShortcutUtilsTest {
    // A small launcher limit, so a few conversations reach it.
    private static final int LIMIT = 3;

    // The application that publishes the shortcuts.
    private final Context context = RuntimeEnvironment.getApplication();

    // Where the published shortcuts are read back from.
    private ShortcutManager shortcuts;

    @Before
    public void setUp() {
        shortcuts = context.getSystemService(ShortcutManager.class);
        ShadowShortcutManager shadow = Shadow.extract(shortcuts);
        shadow.setMaxShortcutCountPerActivity(LIMIT);
    }

    @Test
    public void aNewConversationAtTheLimitReplacesAnOldOne() {
        ShortcutUtils.publish(context, Arrays.asList(shortcut("3"), shortcut("2"), shortcut("1")));
        assertEquals(LIMIT, shortcuts.getDynamicShortcuts().size());

        ShortcutUtils.publish(context, Collections.singletonList(shortcut("4")));

        assertEquals(LIMIT, shortcuts.getDynamicShortcuts().size());
        assertTrue(ids().contains("4"));
    }

    @Test
    public void manyIncomingConversationsNeverExceedTheLimit() {
        for (int thread = 0; thread < 20; thread++) {
            ShortcutUtils.publish(context, Collections.singletonList(shortcut(Integer.toString(thread))));
            assertTrue(shortcuts.getDynamicShortcuts().size() <= LIMIT);
        }
        assertTrue(ids().contains("19"));
    }

    @Test
    public void republishingAConversationUpdatesItInPlace() {
        ShortcutUtils.publish(context, Arrays.asList(shortcut("2"), shortcut("1")));
        ShortcutUtils.publish(context, Collections.singletonList(shortcut("1")));

        assertEquals(2, shortcuts.getDynamicShortcuts().size());
    }

    private List<String> ids() {
        List<String> ids = new ArrayList<>();
        for (ShortcutInfo shortcut : shortcuts.getDynamicShortcuts()) ids.add(shortcut.getId());
        return ids;
    }

    private ShortcutInfoCompat shortcut(String threadId) {
        return new ShortcutInfoCompat.Builder(context, threadId)
                .setShortLabel("Thread " + threadId)
                .setIntent(new Intent(Intent.ACTION_VIEW))
                .build();
    }
}
