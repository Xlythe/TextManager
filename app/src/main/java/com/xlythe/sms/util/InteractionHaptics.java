package com.xlythe.sms.util;

import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.core.view.ViewCompat;

/** Action feedback that follows the system's haptics preference. */
public final class InteractionHaptics {
    private InteractionHaptics() {}

    public static void confirm(@Nullable View view) {
        if (view != null) {
            ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.CONFIRM);
        }
    }

    public static void reject(@Nullable View view) {
        if (view != null) {
            ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.REJECT);
        }
    }
}
