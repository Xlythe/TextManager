package com.xlythe.sms.view;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;

import com.xlythe.swap.SwapEditText;

import java.util.List;

/** Keeps the picker in place if the IME takes time to claim the newly visible editor. */
public final class PickerImeHandoff {
    private static final long KEYBOARD_WAIT_MS = 3000;

    private final ViewGroup host;
    private final View panel;
    private final SwapEditText editor;
    private final Runnable timeout = this::finish;
    @Nullable private BitmapDrawable preview;
    @Nullable private WindowInsetsAnimationCompat animation;
    private int originalHeight;
    private int targetHeight;
    private final ViewTreeObserver.OnPreDrawListener beforeDraw = () -> {
        if (preview != null && animation == null && editorHasKeyboard()) finish();
        return true;
    };

    public PickerImeHandoff(ViewGroup host, View panel, SwapEditText editor) {
        this.host = host;
        this.panel = panel;
        this.editor = editor;
        host.getViewTreeObserver().addOnPreDrawListener(beforeDraw);
        // Swap can still receive the same IME animation on the child that it manages.
        ViewCompat.setWindowInsetsAnimationCallback(host, new WindowInsetsAnimationCompat.Callback(
                WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override
            public void onPrepare(@NonNull WindowInsetsAnimationCompat entering) {
                if (preview != null && (entering.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                    animation = entering;
                }
            }

            @NonNull
            @Override
            public WindowInsetsAnimationCompat.BoundsCompat onStart(
                    @NonNull WindowInsetsAnimationCompat entering,
                    @NonNull WindowInsetsAnimationCompat.BoundsCompat bounds) {
                if (entering == animation) {
                    WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(host);
                    int navigation = insets == null ? 0
                            : insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
                    int keyboard = bounds.getUpperBound().bottom - navigation;
                    targetHeight = keyboard > 0 ? Math.min(originalHeight, keyboard) : originalHeight;
                    host.removeCallbacks(timeout);
                }
                return bounds;
            }

            @NonNull
            @Override
            public WindowInsetsCompat onProgress(@NonNull WindowInsetsCompat insets,
                    @NonNull List<WindowInsetsAnimationCompat> running) {
                if (animation != null && running.contains(animation)) {
                    // A shorter keyboard takes over in these same frames. A taller keyboard
                    // increases the height through Swap as its bottom inset arrives.
                    float progress = animation.getInterpolatedFraction();
                    int minimum = Math.round(originalHeight + (targetHeight - originalHeight) * progress);
                    if (host.getMinimumHeight() != minimum) host.setMinimumHeight(minimum);
                }
                return insets;
            }

            @Override
            public void onEnd(@NonNull WindowInsetsAnimationCompat ended) {
                if (ended == animation) finish();
            }
        });
    }

    public void begin() {
        finish();
        originalHeight = panel.getHeight();
        if (originalHeight <= 0 || panel.getWidth() <= 0) return;
        Bitmap snapshot = Bitmap.createBitmap(panel.getWidth(), originalHeight, Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(snapshot));
        preview = new BitmapDrawable(host.getResources(), snapshot);
        preview.setBounds(0, 0, panel.getWidth(), originalHeight);
        host.setMinimumHeight(originalHeight);
        host.getOverlay().add(preview);
        host.postDelayed(timeout, KEYBOARD_WAIT_MS);
    }

    public void finish() {
        host.removeCallbacks(timeout);
        animation = null;
        if (preview == null) return;
        host.getOverlay().remove(preview);
        preview = null;
        host.setMinimumHeight(0);
    }

    public void destroy() {
        finish();
        ViewCompat.setWindowInsetsAnimationCallback(host, null);
        host.getViewTreeObserver().removeOnPreDrawListener(beforeDraw);
    }

    private boolean editorHasKeyboard() {
        return editor.getKeyboardVisibility();
    }
}
