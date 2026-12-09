package com.xlythe.messaging.theme;

import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.tabs.TabLayout;
import com.xlythe.sms.R;
import java.util.Objects;

public class ThemedMessagingActivity extends AppCompatActivity {
    // The least contrast text gets against the surface behind it; a theme colour that reads worse
    // gives way to black or white
    private static final double MIN_TEXT_CONTRAST = 4.5;

    private long conversation = -1;
    private boolean watching;
    private MessagingTheme messagingTheme;
    // Whether the window puts the theme's colours back on its text after each layout
    private boolean recoloringText;
    private final ContentObserver selectionObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { updateSelectedTheme(); }
    };

    @Override protected void onCreate(Bundle state) {
        messagingTheme = MessagingTheme.selected(this, conversation);
        super.onCreate(state);
    }

    protected final void useConversationTheme(long thread) {
        conversation = thread;
        messagingTheme = MessagingTheme.selected(this, thread);
        applyMessagingTheme();
    }

    public final MessagingTheme messagingTheme() { return messagingTheme; }

    @Override public void onContentChanged() {
        super.onContentChanged();
        View content = findViewById(android.R.id.content);
        if (content != null && messagingTheme != null) content.post(this::applyMessagingTheme);
    }

    @Override protected void onStart() {
        super.onStart();
        try {
            getContentResolver().registerContentObserver(MessagingTheme.SELECTIONS, true, selectionObserver);
            watching = true;
        } catch (SecurityException ignored) {
            watching = false;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        updateSelectedTheme();
        applyMessagingTheme();
    }

    @Override protected void onStop() {
        if (watching) {
            getContentResolver().unregisterContentObserver(selectionObserver);
            watching = false;
        }
        super.onStop();
    }

    private void updateSelectedTheme() {
        MessagingTheme next = MessagingTheme.selected(this, conversation);
        if (!Objects.equals(next == null ? null : next.id, messagingTheme == null ? null : messagingTheme.id)) {
            messagingTheme = next;
            if (!isFinishing() && !isDestroyed()) recreate();
        }
    }

    protected final void applyMessagingTheme() {
        MessagingTheme theme = messagingTheme;
        ViewGroup content = findViewById(android.R.id.content);
        if (theme == null || content == null || content.getChildCount() == 0) return;
        View root = content.getChildAt(0);
        root.setBackgroundColor(theme.color("background"));
        markSurface(root, theme, "background");
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(ColorUtils.calculateLuminance(theme.color("statusBar")) > .44);
        bars.setAppearanceLightNavigationBars(ColorUtils.calculateLuminance(theme.color("surface")) > .44);
        getWindow().setStatusBarColor(theme.color("statusBar"));
        getWindow().setNavigationBarColor(theme.color("surface"));
        decorate(root, theme);
        if (!recoloringText) {
            recoloringText = true;
            getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                ViewGroup current = findViewById(android.R.id.content);
                if (messagingTheme != null && current != null) recolorText(current);
            });
        }
    }

    /**
     * Puts the theme's colour back on text that the app has recoloured since, as an adapter does when
     * it rebinds a row in place: the row isn't attached again, so it isn't decorated again.
     */
    @VisibleForTesting
    static void recolorText(View view) {
        Object secondary = view.getTag(R.id.messaging_theme_text);
        if (secondary instanceof Boolean && view instanceof TextView) {
            colorText((TextView) view, (Boolean) secondary);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) recolorText(group.getChildAt(i));
        }
    }

    private String name(View view) {
        if (view.getId() == View.NO_ID) return "";
        try { return getResources().getResourceEntryName(view.getId()); }
        catch (android.content.res.Resources.NotFoundException missing) { return ""; }
    }

    private void decorate(View view, MessagingTheme theme) {
        String name = name(view);
        // Surfaces first, so the text on them is coloured for them.
        if (name.equals("text_composer") || name.equals("voice_container")) {
            Drawable composer = theme.image(this, "composer");
            if (composer != null) setArtworkBackground(view, composer);
            else view.setBackgroundColor(theme.color("composer"));
            markSurface(view, theme, "composer");
        } else if (name.equals("name_pill") || name.equals("composer_slot")) {
            view.setBackgroundTintList(ColorStateList.valueOf(theme.color("composer")));
            markSurface(view, theme, "composer");
        } else if (name.equals("attachments") || name.equals("composer_row")) {
            view.setBackgroundColor(theme.color("composer"));
            markSurface(view, theme, "composer");
        } else if (name.equals("status_bar_space")) {
            view.setBackgroundColor(theme.color("statusBar"));
        } else if (name.equals("band")) {
            view.setBackgroundColor(theme.color("primary"));
            markSurface(view, theme, "primary");
        } else if (name.equals("card") || name.equals("sheet") || name.equals("navigation_scrim")) {
            view.setBackgroundTintList(ColorStateList.valueOf(theme.color("surface")));
            markSurface(view, theme, "surface");
        }
        if (view instanceof CoordinatorLayout) {
            ((CoordinatorLayout) view).setStatusBarBackgroundColor(theme.color("statusBar"));
        }
        if (view instanceof AppBarLayout) {
            AppBarLayout appBar = (AppBarLayout) view;
            appBar.setStatusBarForegroundColor(theme.color("statusBar"));
            appBar.setBackgroundColor(theme.color("primary"));
            markSurface(appBar, theme, "primary");
        }
        if (view instanceof Toolbar) {
            Toolbar bar = (Toolbar) view;
            Drawable header = theme.image(this, conversation >= 0 ? "chatHeader" : "header");
            if (header == null) header = theme.image(this, "header");
            if (header != null) setArtworkBackground(bar, header);
            else bar.setBackgroundColor(theme.color("primary"));
            int onBar = readable(theme.color("onPrimary"), theme.color("primary"));
            bar.setTitleTextColor(onBar);
            bar.setSubtitleTextColor(onBar);
            if (bar.getNavigationIcon() != null) bar.getNavigationIcon().mutate().setTint(onBar);
            if (bar.getOverflowIcon() != null) bar.getOverflowIcon().mutate().setTint(onBar);
            for (int i = 0; i < bar.getMenu().size(); i++) {
                Drawable icon = bar.getMenu().getItem(i).getIcon();
                if (icon != null) icon.mutate().setTint(onBar);
            }
            return;
        }
        if (view instanceof RecyclerView) {
            RecyclerView list = (RecyclerView) view;
            if (conversation >= 0 && name.equals("list")) {
                Drawable art = theme.image(this, "background");
                list.setBackground(art instanceof BitmapDrawable
                        ? new ChatWallpaper(((BitmapDrawable) art).getBitmap(), theme.color("chatBackground"))
                        : new ColorDrawable(theme.color("chatBackground")));
                markSurface(list, theme, "chatBackground");
            } else {
                list.setBackgroundColor(theme.color("surface"));
                markSurface(list, theme, "surface");
            }
            if (list.getTag(R.id.messaging_theme_list) != this) {
                list.setTag(R.id.messaging_theme_list, this);
                // A row is bound before it's in the list, when the surface behind its text isn't
                // known yet, so every row is decorated again as it's attached.
                list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
                    @Override public void onChildViewAttachedToWindow(View child) {
                        if (messagingTheme == null) return;
                        decorateMessage(child, messagingTheme);
                        decorate(child, messagingTheme);
                    }
                    @Override public void onChildViewDetachedFromWindow(View child) {}
                });
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                decorateMessage(child, theme);
                decorate(child, theme);
            }
            return;
        }
        if (view instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) view;
            card.setCardBackgroundColor(theme.color("surface"));
            card.setStrokeColor(theme.color("divider"));
            markSurface(card, theme, "surface");
        }
        if (view instanceof TabLayout) {
            TabLayout tabs = (TabLayout) view;
            tabs.setBackgroundColor(theme.color("surface"));
            tabs.setTabTextColors(readable(theme.color("secondaryText"), theme.color("surface")),
                    readable(theme.color("text"), theme.color("surface")));
            tabs.setSelectedTabIndicatorColor(theme.color("accent"));
            return;
        }
        if (view instanceof FloatingActionButton) {
            FloatingActionButton button = (FloatingActionButton) view;
            button.setBackgroundTintList(ColorStateList.valueOf(theme.color("accent")));
            button.setImageTintList(ColorStateList.valueOf(readable(theme.color("onAccent"), theme.color("accent"))));
        } else if (view instanceof EditText) {
            EditText field = (EditText) view;
            // A field's own background is its underline, so the surface is what it sits on.
            Surface surface = field.getParent() instanceof View ? surfaceBehind((View) field.getParent()) : null;
            if (surface != null) {
                field.setTextColor(readable(surface.text, surface.color));
                field.setHintTextColor(readable(surface.secondary, surface.color));
            }
            field.setBackgroundTintList(ColorStateList.valueOf(theme.color("accent")));
        } else if (view instanceof Chip) {
            Chip chip = (Chip) view;
            chip.setChipBackgroundColor(ColorStateList.valueOf(theme.color("surface")));
            chip.setChipStrokeColor(ColorStateList.valueOf(theme.color("divider")));
            chip.setTextColor(readable(theme.color("text"), theme.color("surface")));
        } else if (view instanceof MaterialButton) {
            MaterialButton button = (MaterialButton) view;
            int onAccent = readable(theme.color("onAccent"), theme.color("accent"));
            button.setTextColor(onAccent);
            button.setIconTint(ColorStateList.valueOf(onAccent));
            button.setBackgroundTintList(ColorStateList.valueOf(theme.color("accent")));
        } else if (view instanceof CompoundButton) {
            CompoundButton button = (CompoundButton) view;
            colorText(button, /* secondary= */ false);
            button.setButtonTintList(ColorStateList.valueOf(theme.color("accent")));
        } else if (view instanceof TextView) {
            colorText((TextView) view, name.contains("date") || name.contains("time")
                    || name.contains("subtitle") || name.contains("status"));
        } else if (view instanceof ImageButton || view instanceof ImageView && isAction(name)) {
            ImageView icon = (ImageView) view;
            Drawable replacement = theme.image(this, iconRole(name));
            if (replacement != null) {
                icon.setImageTintList(null);
                icon.clearColorFilter();
                icon.setImageDrawable(replacement);
            } else {
                icon.setColorFilter(theme.color("accent"));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) decorate(group.getChildAt(i), theme);
        }
    }

    private static boolean isAction(String name) {
        return name.equals("send") || name.equals("attach") || name.equals("plus") || name.equals("sticker")
                || name.equals("gallery") || name.equals("camera") || name.equals("folder")
                || name.equals("mic") || name.equals("location") || name.equals("search");
    }

    private static String iconRole(String name) {
        if (name.equals("plus") || name.equals("attach")) return "attach";
        if (name.equals("sticker")) return "sticker";
        return name;
    }

    public final void styleMessage(View row, Boolean outgoing) {
        row.setTag(R.id.messaging_theme_message_direction, outgoing);
        if (messagingTheme == null) return;
        decorateMessage(row, messagingTheme);
        decorate(row, messagingTheme);
    }

    /**
     * Paints a message's bubble with the theme's art for its direction, then colours the text in it
     * for the bubble, for an app that draws its own bubbles rather than naming them for the theme.
     */
    public final void styleBubble(View bubble, boolean outgoing) {
        if (messagingTheme == null) return;
        setArtworkBackground(bubble, messagingTheme.bubble(this, outgoing));
        markSurface(bubble, messagingTheme, outgoing ? "outgoing" : "incoming");
        decorate(bubble, messagingTheme);
    }

    private void decorateMessage(View row, MessagingTheme theme) {
        Object direction = row.getTag(R.id.messaging_theme_message_direction);
        if (!(direction instanceof Boolean)) return;
        boolean outgoing = (Boolean) direction;
        if (!(row instanceof ViewGroup)) return;
        tintBubble((ViewGroup) row, theme, outgoing);
    }

    private void tintBubble(ViewGroup group, MessagingTheme theme, boolean outgoing) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            String id = name(child);
            if ((id.equals("message") || id.equals("body") || id.equals("text") || id.equals("bubble"))
                    && child.getBackground() != null) {
                setArtworkBackground(child, theme.bubble(this, outgoing));
                markSurface(child, theme, outgoing ? "outgoing" : "incoming");
            }
            if (child instanceof ViewGroup) tintBubble((ViewGroup) child, theme, outgoing);
        }
    }

    /**
     * Records that the theme painted a view with one of its surface colours, so the text on it takes
     * the theme's colours for that surface.
     */
    private static void markSurface(View view, MessagingTheme theme, String role) {
        int color = theme.color(role);
        switch (role) {
            case "primary":
                view.setTag(R.id.messaging_theme_surface, new Surface(color, theme.color("onPrimary"), theme.color("onPrimary")));
                break;
            case "incoming":
                view.setTag(R.id.messaging_theme_surface, new Surface(color, theme.color("onIncoming"), theme.color("onIncoming")));
                break;
            case "outgoing":
                view.setTag(R.id.messaging_theme_surface, new Surface(color, theme.color("onOutgoing"), theme.color("onOutgoing")));
                break;
            case "composer":
                view.setTag(R.id.messaging_theme_surface, new Surface(color, theme.color("composerText"), theme.color("secondaryText")));
                break;
            default:
                view.setTag(R.id.messaging_theme_surface, new Surface(color, theme.color("text"), theme.color("secondaryText")));
        }
    }

    /**
     * Colours text for the surface behind it. On a surface the theme painted, the text takes the
     * theme's colour for it; on one the app painted, it keeps the app's colour, which was chosen for
     * that surface, so a theme never puts its text on a surface it didn't choose.
     */
    @VisibleForTesting
    static void colorText(TextView view, boolean secondary) {
        Surface surface = surfaceBehind(view);
        if (surface != null) {
            view.setTextColor(readable(secondary ? surface.secondary : surface.text, surface.color));
        }
        view.setTag(R.id.messaging_theme_text, surface != null ? secondary : null);
    }

    /**
     * The theme's surface the view shows on: the nearest the view or one of its parents that the
     * theme painted, or null if a surface the app painted comes first.
     */
    @VisibleForTesting
    @Nullable
    static Surface surfaceBehind(View view) {
        for (View at = view; at != null; at = at.getParent() instanceof View ? (View) at.getParent() : null) {
            Object surface = at.getTag(R.id.messaging_theme_surface);
            if (surface instanceof Surface) return (Surface) surface;
            if (paints(at.getBackground())) return null;
        }
        return null;
    }

    /**
     * True if a background hides what's behind it, rather than being clear, an outline or only a
     * press ripple.
     */
    @VisibleForTesting
    static boolean paints(@Nullable Drawable background) {
        if (background == null) return false;
        Drawable shown = background.getCurrent();
        if (shown == null) return false;
        if (shown instanceof ColorDrawable) return Color.alpha(((ColorDrawable) shown).getColor()) > 0;
        if (shown instanceof LayerDrawable) {
            // A ripple's mask only bounds the ripple, so it's never seen.
            LayerDrawable layers = (LayerDrawable) shown;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                if (layers.getId(i) != android.R.id.mask && paints(layers.getDrawable(i))) return true;
            }
            return false;
        }
        if (shown instanceof DrawableWrapper) return paints(((DrawableWrapper) shown).getDrawable());
        if (shown instanceof GradientDrawable) {
            GradientDrawable shape = (GradientDrawable) shown;
            ColorStateList fill = shape.getColor();
            return fill != null ? Color.alpha(fill.getDefaultColor()) > 0 : shape.getColors() != null;
        }
        return true;
    }

    /** The colour, or black or white if it would read at less than 4.5:1 on the surface. */
    @VisibleForTesting
    @ColorInt
    static int readable(@ColorInt int color, @ColorInt int surface) {
        int behind = ColorUtils.setAlphaComponent(surface, 255);
        if (ColorUtils.calculateContrast(color, behind) >= MIN_TEXT_CONTRAST) return color;
        return ColorUtils.calculateContrast(Color.BLACK, behind) >= ColorUtils.calculateContrast(Color.WHITE, behind)
                ? Color.BLACK : Color.WHITE;
    }

    /** A surface the theme painted, and the colours of the text on it. */
    @VisibleForTesting
    static final class Surface {
        // The surface's colour, which the text's contrast is checked against
        @ColorInt final int color;
        // The colour of text on it
        @ColorInt final int text;
        // The colour of quieter text on it, such as a time
        @ColorInt final int secondary;

        Surface(@ColorInt int color, @ColorInt int text, @ColorInt int secondary) {
            this.color = color;
            this.text = text;
            this.secondary = secondary;
        }
    }

    public static void setArtworkBackground(View view, Drawable art) {
        int start = view.getPaddingStart();
        int top = view.getPaddingTop();
        int end = view.getPaddingEnd();
        int bottom = view.getPaddingBottom();
        view.setBackground(art);
        view.setBackgroundTintList(null);
        view.setPaddingRelative(start, top, end, bottom);
    }

    private static final class ChatWallpaper extends Drawable {
        private final Bitmap bitmap;
        private final int color;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF area = new RectF();

        ChatWallpaper(Bitmap bitmap, int color) {
            this.bitmap = bitmap;
            this.color = color;
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            paint.setColor(color);
            canvas.drawRect(bounds, paint);
            float scale = Math.max(bounds.width() / (float) bitmap.getWidth(),
                    bounds.height() / (float) bitmap.getHeight());
            float width = bitmap.getWidth() * scale;
            float height = bitmap.getHeight() * scale;
            float left = bounds.exactCenterX() - width / 2;
            area.set(left, bounds.bottom - height, left + width, bounds.bottom);
            canvas.drawBitmap(bitmap, null, area, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
