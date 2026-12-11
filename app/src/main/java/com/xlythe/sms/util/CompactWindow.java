package com.xlythe.sms.util;

import android.content.res.Configuration;

/** Window sizes that need cover-screen spacing for the inbox and new-message flow. */
public final class CompactWindow {
    private CompactWindow() {}

    public static boolean isCoverSized(Configuration configuration) {
        // Use the app's window so the same layout also works in a compact pop-up or split screen.
        return configuration.screenWidthDp > 0 && configuration.screenWidthDp < 480
                && configuration.screenHeightDp > 0 && configuration.screenHeightDp < 400;
    }
}
