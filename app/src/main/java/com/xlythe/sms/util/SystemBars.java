package com.xlythe.sms.util;

import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.ColorInt;
import androidx.annotation.IntDef;
import androidx.annotation.MainThread;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.xlythe.sms.R;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Keeps views clear of the system bars. From Android 15 the window reaches under the status bar, the
 * navigation bar and any display cutout; before that the window stops at them, and the insets these
 * listeners see are 0.
 */
public final class SystemBars {
    /** The edge of the window a space view fills to the bar along it. */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({Gravity.TOP, Gravity.BOTTOM})
    public @interface Edge {}

    private SystemBars() {}

    /** The system bars and display cutout the window reaches under, on each side. */
    public static Insets of(WindowInsetsCompat insets) {
        return insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
    }

    /** Adds the system bars on the view's sides, and below it if asked, to the padding it has now. */
    @MainThread
    public static void pad(View view, boolean bottom) {
        int left = view.getPaddingLeft();
        int right = view.getPaddingRight();
        int below = view.getPaddingBottom();
        view.setTag(R.id.system_bars_padding_bottom, below);
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = of(insets);
            int paddingBottom = bottom ? below + bars.bottom : below;
            v.setTag(R.id.system_bars_padding_bottom, paddingBottom);
            v.setPadding(left + bars.left, v.getPaddingTop(), right + bars.right, paddingBottom + tagOf(v, R.id.system_bars_overlap));
            return insets;
        });
    }

    /**
     * Adds room below a view's content, on top of the bottom padding {@link #pad} gives it, for
     * something drawn over its bottom edge such as a snackbar. A list with clipToPadding off can then
     * scroll its last row above that. 0 takes the room away.
     */
    @MainThread
    public static void setBottomOverlap(View view, int overlap) {
        view.setTag(R.id.system_bars_overlap, overlap);
        view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(),
                tagOf(view, R.id.system_bars_padding_bottom) + overlap);
    }

    /** The number {@link #pad} or {@link #setBottomOverlap} kept on the view under the key, or 0. */
    private static int tagOf(View view, int key) {
        Object value = view.getTag(key);
        return value instanceof Integer ? (Integer) value : 0;
    }

    /** Makes the view as tall as the bar along the given edge of the window: 0 where the window stops at it. */
    @MainThread
    public static void fill(View space, @Edge int edge) {
        ViewCompat.setOnApplyWindowInsetsListener(space, (v, insets) -> {
            Insets bars = of(insets);
            ViewGroup.LayoutParams params = v.getLayoutParams();
            params.height = edge == Gravity.TOP ? bars.top : bars.bottom;
            v.setLayoutParams(params);
            return insets;
        });
    }

    /**
     * Makes the view as tall as the bar along the bottom of the window, as {@link #fill} does, and
     * gives it {@code scrim} while gesture navigation leaves only a handle there. Content scrolling
     * under the handle is then veiled instead of crossed by it. Three buttons get the system's own
     * scrim, so the view stays clear behind them.
     */
    @MainThread
    public static void fillBottomWithScrim(View space, @ColorInt int scrim) {
        ViewCompat.setOnApplyWindowInsetsListener(space, (v, insets) -> {
            Insets bars = of(insets);
            ViewGroup.LayoutParams params = v.getLayoutParams();
            params.height = bars.bottom;
            v.setLayoutParams(params);
            boolean handleOnly = insets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom == 0;
            v.setBackgroundColor(handleOnly ? scrim : Color.TRANSPARENT);
            return insets;
        });
    }

    /**
     * Gives the status bar dark icons while a light contextual action bar shows, and light icons
     * again once it closes. From Android 15 the action bar reaches under the transparent status bar;
     * before that the status bar keeps its own dark colour above the action bar.
     */
    @MainThread
    public static void setActionModeShowing(Window window, boolean showing) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return;
        }
        // The selection bar is a light surface only in the light theme; the dark one keeps light icons.
        int night = window.getContext().getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        WindowCompat.getInsetsController(window, window.getDecorView())
                .setAppearanceLightStatusBars(showing && night != Configuration.UI_MODE_NIGHT_YES);
    }
}
