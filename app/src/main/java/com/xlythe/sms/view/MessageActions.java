package com.xlythe.sms.view;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.xlythe.sms.AttachmentSaver;
import com.xlythe.sms.R;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Status;
import com.xlythe.textmanager.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a long-press on a message opens: the message lifted above the conversation, which blurs
 * behind it (or fades, before Android 12, which can't blur), and a card of what can be done with it.
 * The card offers only what applies to the message. A tap anywhere else, or back, closes it.
 */
@MainThread
public final class MessageActions {
    /** What the card's actions do to the message. */
    public interface Listener {
        /** Copies the message's text. */
        void onCopy(@NonNull Text text);

        /** Chooses an emoji reaction to send over SMS. */
        void onReact(@NonNull Text text);

        /** Shares the message's photo or video. */
        void onShare(@NonNull Text text);

        /** Saves one of the message's available attachments. */
        void onSave(@NonNull Text text);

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
     * @param parts the message as the conversation draws it, where it is on screen: its bubble, or
     *              a photo and its caption
     * @param canDelete true if the message can be deleted, which only the default SMS app can do
     * @return the card, or null if nothing can be done with the message, in which case nothing lifts
     */
    @Nullable
    public static Dialog show(@NonNull Activity activity, @NonNull View[] parts, @NonNull Text text,
                              boolean canDelete, @NonNull Listener listener) {
        boolean canCopy = !TextUtils.isEmpty(text.getBody());
        boolean canReact = canCopy && canDelete && !text.isMms()
                && text.getStatus() != Status.PENDING && text.getStatus() != Status.FAILED;
        boolean canShare = canShare(text);
        boolean canSave = text.getAttachments().stream().anyMatch(AttachmentSaver::canSave);
        if (!canCopy && !canShare && !canSave && !canDelete) {
            return null;
        }
        Dialog dialog = new Dialog(activity, R.style.MessageActions);
        dialog.setContentView(R.layout.message_actions);
        Window window = dialog.getWindow();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        // The card lines up with the message on screen, under the system bars too.
        WindowCompat.setDecorFitsSystemWindows(window, false);
        SystemBars.protectLightNavigationButtons(window);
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
        View react = dialog.findViewById(R.id.action_react);
        View share = dialog.findViewById(R.id.action_share);
        View save = dialog.findViewById(R.id.action_save);
        View delete = dialog.findViewById(R.id.action_delete);

        Rect bounds = boundsOnScreen(parts);
        Bitmap drawn = snapshot(parts, bounds);
        lifted.setImageBitmap(drawn);
        lifted.setContentDescription(text.getBody());
        lifted.setLayoutParams(new FrameLayout.LayoutParams(bounds.width(), bounds.height()));

        copy.setVisibility(canCopy ? View.VISIBLE : View.GONE);
        copy.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onCopy(text);
        });
        react.setVisibility(canReact ? View.VISIBLE : View.GONE);
        react.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onReact(text);
        });
        share.setVisibility(canShare ? View.VISIBLE : View.GONE);
        share.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onShare(text);
        });
        save.setVisibility(canSave ? View.VISIBLE : View.GONE);
        save.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onSave(text);
        });
        delete.setVisibility(canDelete ? View.VISIBLE : View.GONE);
        delete.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onDelete(text);
        });
        root.setOnClickListener(v -> dialog.dismiss());

        // Once the window has its size, the message goes back where it was and the card beside it.
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                root.removeOnLayoutChangeListener(this);
                place(root, lifted, card, boundsOnScreen(parts), !text.isIncoming());
            }
        });

        View conversation = activity.findViewById(android.R.id.content);
        List<View> surfaces = surfaces(parts);
        if (surfaces.isEmpty()) {
            open(dialog, conversation, root);
        } else {
            // A video draws to a surface of its own, which the drawing above leaves blank. Its picture
            // comes from the screen, before the conversation blurs, so the card waits for it.
            copy(activity, parts, bounds, surfaces, drawn, copied -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                lifted.setImageBitmap(copied);
                open(dialog, conversation, root);
            });
        }
        return dialog;
    }

    /** Blurs the conversation and shows the card over it, until the card closes. */
    private static void open(Dialog dialog, View conversation, View veil) {
        blur(conversation, veil);
        dialog.setOnDismissListener(d -> unblur(conversation));
        dialog.show();
    }

    /** True for what the bubble's own share button sends: a photo or a video. */
    private static boolean canShare(Text text) {
        Attachment attachment = text.getAttachment();
        return attachment != null && (attachment.getType() == Attachment.Type.IMAGE
                || attachment.getType() == Attachment.Type.VIDEO);
    }

    /** Where the message's parts are on screen, taken together. */
    private static Rect boundsOnScreen(View[] parts) {
        Rect bounds = new Rect();
        int[] onScreen = new int[2];
        for (View part : parts) {
            part.getLocationOnScreen(onScreen);
            bounds.union(onScreen[0], onScreen[1], onScreen[0] + part.getWidth(), onScreen[1] + part.getHeight());
        }
        return bounds;
    }

    /**
     * Draws the message as it looks now, to lift it out of the conversation. Each part is drawn where
     * it is within the bounds; what lies between them, like the share button, is left out. A part
     * that clips to its outline, like a photo's rounded corners, is clipped here too, which a drawing
     * off screen doesn't do by itself.
     */
    private static Bitmap snapshot(View[] parts, Rect bounds) {
        Bitmap bitmap = Bitmap.createBitmap(
                Math.max(1, bounds.width()), Math.max(1, bounds.height()), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        for (View part : parts) {
            int saved = canvas.save();
            clipToOutline(canvas, bounds, part);
            int[] at = onScreen(part);
            canvas.translate(at[0] - bounds.left, at[1] - bounds.top);
            part.draw(canvas);
            canvas.restoreToCount(saved);
        }
        return bitmap;
    }

    /** The views in the message that show a surface of their own, like a video. */
    private static List<View> surfaces(View[] parts) {
        List<View> surfaces = new ArrayList<>();
        for (View part : parts) {
            addSurfaces(part, surfaces);
        }
        return surfaces;
    }

    private static void addSurfaces(View view, List<View> surfaces) {
        if (!view.isShown() || view.getWidth() == 0 || view.getHeight() == 0) {
            return;
        }
        if (view instanceof TextureView || view instanceof SurfaceView) {
            surfaces.add(view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                addSurfaces(group.getChildAt(i), surfaces);
            }
        }
    }

    /** Receives the lifted message once its surfaces are copied. */
    private interface OnCopied {
        void onCopied(@NonNull Bitmap lifted);
    }

    /**
     * Copies what the message's surfaces show. From Android 8, the message is copied from the
     * screen as it is, which has each TextureView's picture in its place, under whatever the message
     * draws over it. A SurfaceView lies under the window, so its picture is copied on its own. A
     * TextureView's picture is kept too, for before Android 8, or if the screen can't be copied.
     */
    private static void copy(Activity activity, View[] parts, Rect bounds, List<View> surfaces,
                             Bitmap drawn, OnCopied done) {
        Handler main = new Handler(Looper.getMainLooper());
        Map<View, Bitmap> pictures = new HashMap<>();
        Bitmap[] screen = new Bitmap[1];
        // The copies still to come back, and one more until they've all been asked for.
        int[] pending = {1};
        Runnable copied = () -> {
            if (--pending[0] == 0) {
                done.onCopied(compose(parts, bounds, drawn, screen[0], surfaces, pictures));
            }
        };
        if (Build.VERSION.SDK_INT >= 26) {
            View decor = activity.getWindow().getDecorView();
            int[] window = onScreen(decor);
            Rect inWindow = new Rect(bounds);
            inWindow.offset(-window[0], -window[1]);
            Rect shown = new Rect(inWindow);
            if (shown.intersect(0, 0, decor.getWidth(), decor.getHeight())) {
                Bitmap copy = Bitmap.createBitmap(shown.width(), shown.height(), Bitmap.Config.ARGB_8888);
                pending[0]++;
                PixelCopy.request(activity.getWindow(), shown, copy, result -> {
                    if (result == PixelCopy.SUCCESS) {
                        // Placed within the bounds; whatever is off the window stays clear.
                        screen[0] = Bitmap.createBitmap(drawn.getWidth(), drawn.getHeight(), Bitmap.Config.ARGB_8888);
                        new Canvas(screen[0]).drawBitmap(copy, shown.left - inWindow.left, shown.top - inWindow.top, null);
                    }
                    copied.run();
                }, main);
            }
        }
        for (View surface : surfaces) {
            if (surface instanceof TextureView) {
                Bitmap picture = ((TextureView) surface).getBitmap();
                if (picture != null) {
                    pictures.put(surface, picture);
                }
            } else {
                Bitmap picture = Bitmap.createBitmap(surface.getWidth(), surface.getHeight(), Bitmap.Config.ARGB_8888);
                pending[0]++;
                try {
                    PixelCopy.request((SurfaceView) surface, picture, result -> {
                        if (result == PixelCopy.SUCCESS) {
                            pictures.put(surface, picture);
                        }
                        copied.run();
                    }, main);
                } catch (IllegalArgumentException e) {
                    // The surface isn't showing anything yet, so there's nothing to copy.
                    pending[0]--;
                }
            }
        }
        copied.run();
    }

    /**
     * Puts the lifted message together from its drawing and the copies of its surfaces.
     *
     * @param drawn the message as {@link #snapshot} draws it, which leaves its surfaces blank
     * @param screen the screen within the bounds, or null if it couldn't be copied
     * @param pictures what each surface shows, where it could be copied
     */
    @VisibleForTesting
    static Bitmap compose(View[] parts, Rect bounds, Bitmap drawn, @Nullable Bitmap screen,
                          List<View> surfaces, Map<View, Bitmap> pictures) {
        Bitmap lifted = Bitmap.createBitmap(drawn.getWidth(), drawn.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(lifted);
        if (screen == null) {
            // Each picture goes over the drawing, so it covers whatever the message draws over it.
            canvas.drawBitmap(drawn, 0, 0, null);
            for (View surface : surfaces) {
                Bitmap picture = pictures.get(surface);
                if (picture != null) {
                    drawSurface(canvas, parts, bounds, surface, picture, null);
                }
            }
            return lifted;
        }
        // A SurfaceView shows through a clear hole in the window, so its picture goes under it.
        for (View surface : surfaces) {
            Bitmap picture = pictures.get(surface);
            if (surface instanceof SurfaceView && picture != null) {
                drawSurface(canvas, parts, bounds, surface, picture, null);
            }
        }
        canvas.drawBitmap(screen, 0, 0, null);
        // The screen has the conversation around the message too. Only the message is kept: the
        // shape it draws, and its surfaces within the outlines that clip them.
        Bitmap shape = drawn.copy(Bitmap.Config.ARGB_8888, true);
        Canvas shapeCanvas = new Canvas(shape);
        Paint opaque = new Paint();
        opaque.setColor(Color.BLACK);
        for (View surface : surfaces) {
            drawSurface(shapeCanvas, parts, bounds, surface, null, opaque);
        }
        Paint keep = new Paint();
        keep.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawBitmap(shape, 0, 0, keep);
        return lifted;
    }

    /**
     * Draws a surface's picture, or fills its place with the paint, where it is within the bounds,
     * clipped to the outlines it and the views around it, up to its part of the message, clip to.
     */
    private static void drawSurface(Canvas canvas, View[] parts, Rect bounds, View surface,
                                    @Nullable Bitmap picture, @Nullable Paint fill) {
        int saved = canvas.save();
        View view = surface;
        while (true) {
            clipToOutline(canvas, bounds, view);
            if (isPart(parts, view) || !(view.getParent() instanceof View)) {
                break;
            }
            view = (View) view.getParent();
        }
        int[] at = onScreen(surface);
        RectF place = new RectF(at[0] - bounds.left, at[1] - bounds.top,
                at[0] - bounds.left + surface.getWidth(), at[1] - bounds.top + surface.getHeight());
        if (picture != null) {
            canvas.drawBitmap(picture, null, place, null);
        } else if (fill != null) {
            canvas.drawRect(place, fill);
        }
        canvas.restoreToCount(saved);
    }

    private static boolean isPart(View[] parts, View view) {
        for (View part : parts) {
            if (part == view) {
                return true;
            }
        }
        return false;
    }

    /**
     * Clips to the view's outline, where it is within the bounds, if the view clips to one and the
     * outline is a rectangle or a rounded one.
     */
    private static void clipToOutline(Canvas canvas, Rect bounds, View view) {
        ViewOutlineProvider provider = view.getOutlineProvider();
        if (!view.getClipToOutline() || provider == null) {
            return;
        }
        Outline outline = new Outline();
        provider.getOutline(view, outline);
        Rect rect = new Rect();
        if (!outline.getRect(rect)) {
            return;
        }
        int[] at = onScreen(view);
        RectF shape = new RectF(rect);
        shape.offset(at[0] - bounds.left, at[1] - bounds.top);
        Path path = new Path();
        path.addRoundRect(shape, outline.getRadius(), outline.getRadius(), Path.Direction.CW);
        canvas.clipPath(path);
    }

    private static int[] onScreen(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at;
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
    static void place(View root, View lifted, View card, Rect message, boolean sent) {
        int[] rootOnScreen = new int[2];
        root.getLocationOnScreen(rootOnScreen);
        float x = message.left - rootOnScreen[0];
        float y = message.top - rootOnScreen[1];
        lifted.setX(x);
        lifted.setY(y);

        float density = root.getResources().getDisplayMetrics().density;
        float gap = GAP_DP * density;
        float margin = MARGIN_DP * density;
        int width = root.getWidth();
        int height = root.getHeight();
        boolean rtl = root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean alignRight = sent != rtl;
        float cardX = alignRight ? x + message.width() - card.getWidth() : x;
        card.setX(clamp(cardX, margin, width - margin - card.getWidth()));
        float below = y + message.height() + gap;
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
