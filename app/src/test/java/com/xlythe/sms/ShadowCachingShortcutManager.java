package com.xlythe.sms;

import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.os.Build;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowShortcutManager;
import org.robolectric.util.ReflectionHelpers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The shortcut manager as Android 11 and later run it, where the system caches a long-lived
 * shortcut it has shown, for a conversation notification or a bubble, and keeps that copy after
 * the app removes the dynamic shortcut. Only removeLongLivedShortcuts drops the copy.
 * Robolectric's own shadow keeps no cache and ignores removeLongLivedShortcuts, so it can't tell
 * the two removals apart.
 */
@Implements(value = ShortcutManager.class, minSdk = Build.VERSION_CODES.R)
public class ShadowCachingShortcutManager extends ShadowShortcutManager {
    /**
     * The long-lived shortcuts the system still holds after the app removed them from its dynamic
     * shortcuts, by id. getShortcuts returns them for FLAG_MATCH_CACHED.
     */
    private final Map<String, ShortcutInfo> cached = new HashMap<>();

    @Implementation
    @Override
    protected void removeDynamicShortcuts(List<String> shortcutIds) {
        for (ShortcutInfo shortcut : getDynamicShortcuts()) {
            // ShortcutInfo hides isLongLived from apps.
            boolean longLived = ReflectionHelpers.callInstanceMethod(shortcut, "isLongLived");
            if (longLived && shortcutIds.contains(shortcut.getId())) {
                cached.put(shortcut.getId(), shortcut);
            }
        }
        super.removeDynamicShortcuts(shortcutIds);
    }

    @Implementation
    @Override
    protected void removeLongLivedShortcuts(List<String> shortcutIds) {
        super.removeDynamicShortcuts(shortcutIds);
        cached.keySet().removeAll(shortcutIds);
    }

    @Implementation
    @Override
    protected List<ShortcutInfo> getShortcuts(int matchFlags) {
        List<ShortcutInfo> shortcuts = super.getShortcuts(matchFlags);
        if ((matchFlags & ShortcutManager.FLAG_MATCH_CACHED) != 0) {
            shortcuts.addAll(cached.values());
        }
        return shortcuts;
    }
}
