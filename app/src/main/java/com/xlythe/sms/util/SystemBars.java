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
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.R;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Lets a window draw behind the system bars and keeps its controls clear of the insets. */
public final class SystemBars {
    /** The edge of the window a space view fills to the bar along it. */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({Gravity.TOP, Gravity.BOTTOM})
    public @interface Edge {}

    private SystemBars() {}

    @MainThread
    public static void enableOnOlderAndroid(Window window, @ColorInt int navigationSurface) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) return;
        WindowCompat.enableEdgeToEdge(window);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            // Keep the platform's protection for three-button navigation.
            window.setNavigationBarContrastEnforced(true);
        }
        protectLightNavigationButtons(window);
        WindowCompat.getInsetsController(window, window.getDecorView())
                .setAppearanceLightNavigationBars(ColorUtils.calculateLuminance(navigationSurface) > .18);
    }

    /** Android 7 only has light navigation buttons, so darken the content behind them. */
    @MainThread
    public static void protectLightNavigationButtons(Window window) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            window.setNavigationBarColor(0x99000000);
        }
    }

    /** The system bars and display cutout the window reaches under, on each side. */
    public static Insets of(WindowInsetsCompat insets) {
        return insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
    }

    /** Adds the system bars on the view's sides, and below it if asked, to the padding it has now. */
    @MainThread
    public static void pad(View view, boolean bottom) {
        pad(view, bottom, false);
    }

    /** Pads a scrollable area above the keyboard in an edge-to-edge window. */
    @MainThread
    public static void padForIme(View view) {
        pad(view, true, true);
    }

    private static void pad(View view, boolean bottom, boolean ime) {
        int left = view.getPaddingLeft();
        int right = view.getPaddingRight();
        int below = view.getPaddingBottom();
        view.setTag(R.id.system_bars_padding_bottom, below);
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = of(insets);
            int keyboard = ime ? insets.getInsets(WindowInsetsCompat.Type.ime()).bottom : 0;
            int paddingBottom = bottom ? below + Math.max(bars.bottom, keyboard) : below;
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

    /**
     * Lets a list's rows reach both sides of the window, under the bars and any display cutout there,
     * and pads each row's content clear of them instead, on top of the padding its layout gives it.
     * The list keeps clear of the bar below it, as {@link #pad} does. {@code onSidesChanged} runs
     * when the sides change, such as when a phone turns from one landscape to the other, for views the
     * list draws that aren't its rows; those pad themselves with {@link #padRow}.
     */
    @MainThread
    public static void padRows(RecyclerView list, @Nullable Runnable onSidesChanged) {
        int below = list.getPaddingBottom();
        list.setTag(R.id.system_bars_padding_bottom, below);
        list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(@NonNull View row) {
                padRow(row, list);
            }

            @Override
            public void onChildViewDetachedFromWindow(@NonNull View row) {}
        });
        ViewCompat.setOnApplyWindowInsetsListener(list, (v, insets) -> {
            Insets bars = of(insets);
            int paddingBottom = below + bars.bottom;
            v.setTag(R.id.system_bars_padding_bottom, paddingBottom);
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(),
                    paddingBottom + tagOf(v, R.id.system_bars_overlap));
            Insets sides = Insets.of(bars.left, 0, bars.right, 0);
            if (!sides.equals(v.getTag(R.id.system_bars_sides))) {
                v.setTag(R.id.system_bars_sides, sides);
                for (int i = 0; i < list.getChildCount(); i++) {
                    padRow(list.getChildAt(i), list);
                }
                if (onSidesChanged != null) {
                    onSidesChanged.run();
                }
            }
            return insets;
        });
    }

    /**
     * Pads a row's content clear of the bars and cutout at the sides of a list set up with
     * {@link #padRows}, on top of the padding its layout gives it. A list without them leaves the
     * row as its layout made it.
     */
    @MainThread
    public static void padRow(View row, RecyclerView list) {
        Object sides = list.getTag(R.id.system_bars_sides);
        Insets inset = sides instanceof Insets ? (Insets) sides : Insets.NONE;
        Object own = row.getTag(R.id.system_bars_row_padding);
        if (!(own instanceof Insets)) {
            own = Insets.of(row.getPaddingLeft(), 0, row.getPaddingRight(), 0);
            row.setTag(R.id.system_bars_row_padding, own);
        }
        Insets padding = (Insets) own;
        row.setPadding(padding.left + inset.left, row.getPaddingTop(), padding.right + inset.right, row.getPaddingBottom());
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
     * again once it closes.
     */
    @MainThread
    public static void setActionModeShowing(Window window, boolean showing) {
        // The selection bar is a light surface only in the light theme; the dark one keeps light icons.
        int night = window.getContext().getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        WindowCompat.getInsetsController(window, window.getDecorView())
                .setAppearanceLightStatusBars(showing && night != Configuration.UI_MODE_NIGHT_YES);
    }
}
