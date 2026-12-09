package com.xlythe.sms.view;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.xlythe.sms.R;
import com.xlythe.textmanager.text.Text;

/**
 * What a long-press on a message opens: the message lifted above the conversation, which blurs
 * behind it (or fades, before Android 12, which can't blur), and a card of what can be done with it.
 * A tap anywhere else, or back, closes it.
 */
@MainThread
public final class MessageActions {
    /** What the card's actions do to the message. */
    public interface Listener {
        /** Copies the message's text. */
        void onCopy(@NonNull Text text);

        /** Deletes the message. */
        void onDelete(@NonNull Text text);
    }

    // How far the conversation blurs behind the lifted message, in dp.
    private static final float BLUR_RADIUS_DP = 24;

    // The gap between the lifted message and the card, in dp.
    private static final float GAP_DP = 12;

    // The margin the card keeps from the window's edges and the system bars, in dp.
    private static final float MARGIN_DP = 16;

    private MessageActions() {}

    /**
     * Lifts the message out of the conversation and shows what can be done with it.
     *
     * @param bubble the message as the conversation draws it, where it is on screen
     * @param canDelete true if the message can be deleted, which only the default SMS app can do
     */
    public static Dialog show(@NonNull Activity activity, @NonNull View bubble, @NonNull Text text,
                              boolean canDelete, @NonNull Listener listener) {
        Dialog dialog = new Dialog(activity, R.style.MessageActions);
        dialog.setContentView(R.layout.message_actions);
        Window window = dialog.getWindow();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        // The card lines up with the message on screen, under the system bars too.
        WindowCompat.setDecorFitsSystemWindows(window, false);
        if (Build.VERSION.SDK_INT >= 28) {
            window.getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        // The veil reaches under the system bars, so their icons take its contrast: dark over the
        // light theme's veil, light over the dark theme's.
        boolean lightVeil = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(window, window.getDecorView());
        bars.setAppearanceLightStatusBars(lightVeil);
        bars.setAppearanceLightNavigationBars(lightVeil);

        View root = dialog.findViewById(R.id.message_actions);
        ImageView lifted = dialog.findViewById(R.id.message_actions_lifted);
        View card = dialog.findViewById(R.id.message_actions_card);
        View copy = dialog.findViewById(R.id.action_copy);
        View delete = dialog.findViewById(R.id.action_delete);

        lifted.setImageBitmap(snapshot(bubble));
        lifted.setContentDescription(text.getBody());
        lifted.setLayoutParams(new FrameLayout.LayoutParams(bubble.getWidth(), bubble.getHeight()));

        copy.setVisibility(TextUtils.isEmpty(text.getBody()) ? View.GONE : View.VISIBLE);
        copy.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onCopy(text);
        });
        delete.setVisibility(canDelete ? View.VISIBLE : View.GONE);
        delete.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onDelete(text);
        });
        root.setOnClickListener(v -> dialog.dismiss());

        View conversation = activity.findViewById(android.R.id.content);
        blur(conversation, root);
        dialog.setOnDismissListener(d -> unblur(conversation));

        // Once the window has its size, the message goes back where it was and the card beside it.
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                root.removeOnLayoutChangeListener(this);
                place(root, lifted, card, bubble, !text.isIncoming());
            }
        });
        dialog.show();
        return dialog;
    }

    /** Draws the message as it looks now, to lift it out of the conversation. */
    private static Bitmap snapshot(View bubble) {
        Bitmap bitmap = Bitmap.createBitmap(
                Math.max(1, bubble.getWidth()), Math.max(1, bubble.getHeight()), Bitmap.Config.ARGB_8888);
        bubble.draw(new Canvas(bitmap));
        return bitmap;
    }

    /** Blurs the conversation behind the card, or fades it further where blurring isn't possible. */
    private static void blur(View conversation, View veil) {
        if (Build.VERSION.SDK_INT >= 31) {
            float radius = BLUR_RADIUS_DP * conversation.getResources().getDisplayMetrics().density;
            conversation.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
            veil.setBackgroundColor(ContextCompat.getColor(veil.getContext(), R.color.message_actions_veil));
        } else {
            veil.setBackgroundColor(ContextCompat.getColor(veil.getContext(), R.color.message_actions_veil_opaque));
        }
    }

    private static void unblur(View conversation) {
        if (Build.VERSION.SDK_INT >= 31) {
            conversation.setRenderEffect(null);
        }
    }

    /**
     * Puts the lifted message where it is in the conversation, and the card under it, or over it if
     * there's no room under. The card lines up with the message's side: the end for messages sent,
     * the start for messages received.
     */
    @VisibleForTesting
    static void place(View root, View lifted, View card, View bubble, boolean sent) {
        int[] rootOnScreen = new int[2];
        int[] bubbleOnScreen = new int[2];
        root.getLocationOnScreen(rootOnScreen);
        bubble.getLocationOnScreen(bubbleOnScreen);
        float x = bubbleOnScreen[0] - rootOnScreen[0];
        float y = bubbleOnScreen[1] - rootOnScreen[1];
        lifted.setX(x);
        lifted.setY(y);

        float density = root.getResources().getDisplayMetrics().density;
        float gap = GAP_DP * density;
        float margin = MARGIN_DP * density;
        int width = root.getWidth();
        int height = root.getHeight();
        boolean rtl = root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean alignRight = sent != rtl;
        float cardX = alignRight ? x + bubble.getWidth() - card.getWidth() : x;
        card.setX(clamp(cardX, margin, width - margin - card.getWidth()));
        float below = y + bubble.getHeight() + gap;
        float above = y - gap - card.getHeight();
        float cardY;
        if (below + card.getHeight() <= height - margin) {
            cardY = below;
        } else if (above >= margin) {
            cardY = above;
        } else {
            // A message taller than the window leaves no room either side; the card covers its end.
            cardY = height - margin - card.getHeight();
        }
        card.setY(clamp(cardY, margin, height - margin - card.getHeight()));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, Math.max(min, max)));
    }
}
