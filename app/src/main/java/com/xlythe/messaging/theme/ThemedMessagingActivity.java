package com.xlythe.messaging.theme;

import android.content.Intent;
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
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.tabs.TabLayout;
import com.xlythe.sms.R;
import com.xlythe.sms.util.SystemBars;
import java.lang.ref.WeakReference;
import java.util.Objects;

public class ThemedMessagingActivity extends AppCompatActivity {
    // The least contrast text gets against the surface behind it; a theme colour that reads worse
    // gives way to black or white
    private static final double MIN_TEXT_CONTRAST = 4.5;
    // How far the composer's field stands apart from the band behind it on a light band and on a
    // dark one: the design kit's field against its page in light and dark mode
    private static final double FIELD_CONTRAST_LIGHT = 1.17;
    private static final double FIELD_CONTRAST_DARK = 1.29;

    // The conversation whose theme the screen shows, or -1 for the app-wide theme
    private long conversation = -1;
    @Nullable private SelectionObserver selectionObserver;
    // The theme the screen shows, or null for the app's own look
    @Nullable private MessagingTheme messagingTheme;
    // How many loads the screen has asked for, so only the latest one's theme is shown
    private int loads;
    // Whether the window puts the theme's colours back on its text after each layout
    private boolean recoloringText;
    // The theme paints its status colour behind the transparent status bar.
    private final ColorDrawable statusBarStrip = new ColorDrawable();
    // Whether the strip is on the window yet
    private boolean stripShown;
    // Whether the screen has asked to be recreated, so a second ask before it goes is dropped
    private boolean recreating;
    // Whether the theme has set the system bars' icons. A recreated screen keeps the window, so
    // they go back to the app's when this screen goes
    private boolean barsSet;
    // Whether the app had dark status bar icons before the theme set them
    private boolean appLightStatusBars;
    // Whether the app had dark navigation bar icons before the theme set them
    private boolean appLightNavigationBars;
    // Puts the theme's colours back on the text, and refits the strip, after each layout
    private final ViewTreeObserver.OnGlobalLayoutListener recolorAfterLayout = () -> {
        ViewGroup current = findViewById(android.R.id.content);
        if (messagingTheme != null && current != null) recolorText(current);
        if (messagingTheme != null) fitStatusBarStrip();
    };
    // The system can retain the Binder transport even if registration was denied (for
    // example when the manager is absent). Neither the transport nor a queued change
    // should own the screen. Each start gets a new observer so old callbacks stay inert.
    private static final class SelectionObserver extends ContentObserver {
        private final WeakReference<ThemedMessagingActivity> owner;

        SelectionObserver(ThemedMessagingActivity screen) {
            super(new Handler(Looper.getMainLooper()));
            owner = new WeakReference<>(screen);
        }

        @Override public void onChange(boolean selfChange) {
            ThemedMessagingActivity screen = owner.get();
            if (screen != null && screen.selectionObserver == this) screen.loadSelectedTheme();
        }
    }

    @Override protected void onCreate(Bundle state) {
        conversation = conversationIn(getIntent());
        // The theme as far as it's known in memory, so a screen opened again shows it from its first
        // frame without waiting on the manager. Otherwise the load at onResume brings it.
        messagingTheme = MessagingTheme.cached(this, conversation);
        // A themed conversation is light or dark as its theme is, whatever the system's mode, so the
        // app's own colours around the theme suit it. Setting it before super.onCreate inflates the
        // screen in that mode rather than recreating it.
        if (conversation >= 0) getDelegate().setLocalNightMode(nightMode(messagingTheme));
        super.onCreate(state);
        SystemBars.enableOnOlderAndroid(getWindow(), navigationSurface(messagingTheme));
    }

    @ColorInt
    protected int navigationSurface(@Nullable MessagingTheme theme) {
        return theme == null ? getColor(R.color.scheme_surface) : theme.color("surface");
    }

    /**
     * The conversation the screen shows, from the intent that starts it, or -1 if it shows none. A
     * screen that says so starts in its theme's mode; one that doesn't is recreated in it.
     */
    protected long conversationIn(Intent intent) {
        return -1;
    }

    /** Shows the conversation's theme as far as it's known in memory, and loads it to be sure. */
    @MainThread
    protected final void useConversationTheme(long thread) {
        conversation = thread;
        messagingTheme = MessagingTheme.cached(this, thread);
        // Recreates the screen if the mode changes, which it doesn't when conversationIn said this.
        getDelegate().setLocalNightMode(nightMode(messagingTheme));
        applyMessagingTheme();
        loadSelectedTheme();
    }

    /**
     * The night mode for a conversation under the theme: light or dark as the theme's conversation
     * is, so its wallpaper's colour, or its surface without one. The app's own mode without a theme.
     */
    @VisibleForTesting
    static int nightMode(@Nullable MessagingTheme theme) {
        if (theme == null) return AppCompatDelegate.MODE_NIGHT_UNSPECIFIED;
        return nightModeOn(theme.color(theme.hasImage("background") ? "chatBackground" : "surface"));
    }

    /** Light mode on a colour dark text reads better on, else dark. */
    @VisibleForTesting
    static int nightModeOn(@ColorInt int color) {
        return darkReadsBetterOn(color) ? AppCompatDelegate.MODE_NIGHT_NO : AppCompatDelegate.MODE_NIGHT_YES;
    }

    public final MessagingTheme messagingTheme() { return messagingTheme; }

    @Override public void onContentChanged() {
        super.onContentChanged();
        View content = findViewById(android.R.id.content);
        if (content != null && messagingTheme != null) content.post(this::applyMessagingTheme);
    }

    @Override protected void onStart() {
        super.onStart();
        selectionObserver = new SelectionObserver(this);
        try {
            getContentResolver().registerContentObserver(MessagingTheme.SELECTIONS, true, selectionObserver);
        } catch (SecurityException unavailable) {
            stopWatching();
        }
    }

    private void stopWatching() {
        SelectionObserver observer = selectionObserver;
        selectionObserver = null;
        if (observer == null) return;
        // Unregister also releases the local transport created before the remote call.
        try {
            getContentResolver().unregisterContentObserver(observer);
        } catch (SecurityException unavailable) {
            // The provider may be missing or inaccessible.
        }
    }

    @Override protected void onResume() {
        super.onResume();
        loadSelectedTheme();
        // A screen on its way out keeps its look rather than show the new theme for a frame.
        if (!recreating) applyMessagingTheme();
    }

    @Override protected void onStop() {
        stopWatching();
        ++loads;
        super.onStop();
    }

    /** Asks the manager for the screen's theme off the main thread, and shows it if it changed. */
    @MainThread
    private void loadSelectedTheme() {
        int load = ++loads;
        long thread = conversation;
        WeakReference<ThemedMessagingActivity> owner = new WeakReference<>(this);
        MessagingTheme.load(this, thread, next -> {
            ThemedMessagingActivity screen = owner.get();
            if (screen == null || load != screen.loads || thread != screen.conversation
                    || screen.isFinishing() || screen.isDestroyed() || screen.recreating) return;
            screen.showSelectedTheme(next);
        });
    }

    @MainThread
    private void showSelectedTheme(@Nullable MessagingTheme next) {
        if (Objects.equals(next == null ? null : next.id, messagingTheme == null ? null : messagingTheme.id)) {
            onMessagingThemesChecked();
            return;
        }
        boolean late = messagingTheme == null;
        messagingTheme = next;
        // AppCompat hands this screen's mode to the new one, which is inflated in it, so the
        // mode is set first. AppCompat recreates the screen itself if the mode changes what
        // shows, and the ask below is then dropped.
        if (conversation >= 0) getDelegate().setLocalNightMode(nightMode(next));
        if (recreating) return;
        if (late) onLateMessagingTheme();
        else recreate();
    }

    /**
     * Shows a theme the manager gave after the screen was built without one, as on the first screen
     * a process opens. The screen is recreated, so whatever it built from messagingTheme() is built
     * again. A screen that can't stop for that, such as a call, applies the theme in place instead.
     */
    @MainThread
    protected void onLateMessagingTheme() {
        recreate();
    }

    /**
     * Called when the manager confirms the theme the screen shows, so a screen that offers the
     * installed themes can show them once they're known.
     */
    @MainThread
    protected void onMessagingThemesChecked() {}

    @Override protected void onDestroy() {
        // A recreated screen keeps the window, so what the theme put on it goes with this screen.
        View decor = getWindow().getDecorView();
        if (stripShown) decor.getOverlay().remove(statusBarStrip);
        ViewTreeObserver observer = decor.getViewTreeObserver();
        if (recoloringText && observer.isAlive()) observer.removeOnGlobalLayoutListener(recolorAfterLayout);
        if (barsSet) {
            WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), decor);
            bars.setAppearanceLightStatusBars(appLightStatusBars);
            bars.setAppearanceLightNavigationBars(appLightNavigationBars);
        }
        super.onDestroy();
    }

    /** Recreates the screen once, however often it's asked to before it goes. */
    @Override public void recreate() {
        if (recreating) return;
        recreating = true;
        super.recreate();
    }

    @MainThread
    protected final void applyMessagingTheme() {
        MessagingTheme theme = messagingTheme;
        ViewGroup content = findViewById(android.R.id.content);
        if (theme == null || content == null || content.getChildCount() == 0) return;
        View root = content.getChildAt(0);
        root.setBackgroundColor(theme.color("background"));
        markSurface(root, theme, "background");
        int statusBar = theme.color("statusBar");
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), root);
        if (!barsSet) {
            barsSet = true;
            appLightStatusBars = bars.isAppearanceLightStatusBars();
            appLightNavigationBars = bars.isAppearanceLightNavigationBars();
        }
        bars.setAppearanceLightStatusBars(darkReadsBetterOn(statusBar));
        bars.setAppearanceLightNavigationBars(darkReadsBetterOn(navigationSurface(theme)));
        statusBarStrip.setColor(statusBar);
        if (!stripShown) {
            stripShown = true;
            getWindow().getDecorView().getOverlay().add(statusBarStrip);
        }
        fitStatusBarStrip();
        decorate(root, theme);
        if (!recoloringText) {
            recoloringText = true;
            getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(recolorAfterLayout);
        }
    }

    /** Sizes the status-bar strip to the status bar, or to nothing while it's hidden. */
    private void fitStatusBarStrip() {
        View decor = getWindow().getDecorView();
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(decor);
        int top = insets == null ? 0 : insets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
        statusBarStrip.setBounds(0, 0, decor.getWidth(), top);
    }

    /**
     * Colours text again where the app has recoloured it since, as an adapter does when it rebinds a
     * row in place: the row isn't attached again, so it isn't decorated again.
     */
    @VisibleForTesting
    static void recolorText(View view) {
        Object role = view.getTag(R.id.messaging_theme_text);
        if (role instanceof TextRole && view instanceof TextView
                && ((TextView) view).getCurrentTextColor() != ((TextRole) role).color) {
            colorText((TextView) view, ((TextRole) role).secondary);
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
        boolean composerAction = view.getParent() instanceof View
                && ((View) view.getParent()).getId() == R.id.composer_action;
        // Surfaces first, so the text on them is coloured for them.
        if (name.equals("text_composer") || name.equals("voice_container")) {
            Drawable composer = theme.image(this, "composer");
            if (composer != null) setArtworkBackground(view, composer);
            else view.setBackgroundColor(theme.color("composer"));
            markSurface(view, theme, "composer");
        } else if (name.equals("name_pill")) {
            view.setBackgroundTintList(ColorStateList.valueOf(theme.color("composer")));
            markSurface(view, theme, "composer");
        } else if (name.equals("composer_slot")) {
            // The field sits on the composer's band, so it takes a shade of the band to show.
            int field = field(theme.color("composer"));
            view.setBackgroundTintList(ColorStateList.valueOf(field));
            view.setTag(R.id.messaging_theme_surface,
                    new Surface(field, theme.color("composerText"), theme.color("secondaryText")));
        } else if (name.equals("attachments") || name.equals("composer_row")) {
            view.setBackgroundColor(theme.color("composer"));
            markSurface(view, theme, "composer");
        } else if (name.equals("status_bar_space")) {
            view.setBackgroundColor(theme.color("statusBar"));
        } else if (name.equals("band")) {
            view.setBackgroundColor(theme.color("primary"));
            markSurface(view, theme, "primary");
        } else if (name.equals("inbox_search_bar")) {
            view.setBackgroundTintList(ColorStateList.valueOf(theme.color("surface")));
            markSurface(view, theme, "surface");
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
            View search = bar.findViewById(R.id.inbox_search_bar);
            if (search != null) decorate(search, theme);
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
            if (chip.getParent() instanceof View && ((View) chip.getParent()).getId() == R.id.inbox_filters) {
                int surface = theme.color("surface");
                int accent = theme.color("accent");
                int[][] states = {{android.R.attr.state_checked}, {}};
                ColorStateList ink = new ColorStateList(states,
                        new int[] {readable(theme.color("onAccent"), accent), readable(theme.color("text"), surface)});
                chip.setChipBackgroundColor(new ColorStateList(states, new int[] {accent, surface}));
                chip.setTextColor(ink);
                chip.setCheckedIconTint(ink);
            } else {
                chip.setChipBackgroundColor(ColorStateList.valueOf(theme.color("surface")));
                chip.setChipStrokeColor(ColorStateList.valueOf(theme.color("divider")));
                chip.setTextColor(readable(theme.color("text"), theme.color("surface")));
            }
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
            if (name.equals("inbox_search")) {
                TextView text = (TextView) view;
                text.setCompoundDrawableTintList(ColorStateList.valueOf(text.getCurrentTextColor()));
            }
        } else if (view instanceof ImageButton || view instanceof ImageView && (isAction(name) || composerAction)) {
            ImageView icon = (ImageView) view;
            if (name.equals("inbox_avatar")) {
                if (!(icon.getDrawable() instanceof com.xlythe.sms.drawable.ProfileDrawable)) {
                    icon.setImageTintList(ColorStateList.valueOf(
                            readable(theme.color("secondaryText"), theme.color("surface"))));
                }
                return;
            }
            Drawable replacement = theme.image(this, iconRole(name));
            if (composerAction) {
                icon.setBackgroundTintList(ColorStateList.valueOf(theme.color("accent")));
            }
            if (replacement != null) {
                icon.setImageTintList(null);
                icon.clearColorFilter();
                icon.setImageDrawable(replacement);
            } else if (composerAction) {
                int onAccent = readable(theme.color("onAccent"), theme.color("accent"));
                icon.clearColorFilter();
                icon.setImageTintList(new ColorStateList(
                        new int[][] {{-android.R.attr.state_enabled}, {}},
                        new int[] {ColorUtils.setAlphaComponent(onAccent, 97), onAccent}));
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
        if (name.equals("voice_shortcut")) return "mic";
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
    public final void styleBubble(View bubble, boolean outgoing, boolean keepCutout) {
        if (messagingTheme == null) return;
        String role = outgoing ? "outgoing" : "incoming";
        Drawable artwork = messagingTheme.bubble(this, outgoing);
        if (keepCutout && bubble.getBackground() instanceof GradientDrawable
                && artwork instanceof GradientDrawable) {
            ((GradientDrawable) bubble.getBackground()).setColor(messagingTheme.color(role));
        } else {
            setArtworkBackground(bubble, artwork);
        }
        markSurface(bubble, messagingTheme, role);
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
        if (surface == null) {
            view.setTag(R.id.messaging_theme_text, null);
            return;
        }
        // Text in the app's error red, such as a failed send's status, stays red, shaded until it reads.
        int error = ContextCompat.getColor(view.getContext(), R.color.messaging_theme_error);
        int color = view.getCurrentTextColor() == error
                ? legible(error, surface.color)
                : readable(secondary ? surface.secondary : surface.text, surface.color);
        view.setTextColor(color);
        view.setTag(R.id.messaging_theme_text, new TextRole(secondary, color));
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
        return darkReadsBetterOn(behind) ? Color.BLACK : Color.WHITE;
    }

    /**
     * The composer's field on a band of the given colour: the band shaded toward black on a light
     * band, or toward white on a dark one, until it stands apart as the design kit's field does.
     */
    @VisibleForTesting
    @ColorInt
    static int field(@ColorInt int band) {
        int behind = ColorUtils.setAlphaComponent(band, 255);
        boolean light = darkReadsBetterOn(behind);
        int toward = light ? Color.BLACK : Color.WHITE;
        double target = light ? FIELD_CONTRAST_LIGHT : FIELD_CONTRAST_DARK;
        for (int step = 1; step <= 50; step++) {
            int shade = ColorUtils.blendARGB(behind, toward, step / 100f);
            if (ColorUtils.calculateContrast(shade, behind) >= target) return shade;
        }
        return ColorUtils.blendARGB(behind, toward, .5f);
    }

    /**
     * The colour, shaded toward black or white until it reads at 4.5:1 on the surface, so it keeps
     * its hue where it can.
     */
    @VisibleForTesting
    @ColorInt
    static int legible(@ColorInt int color, @ColorInt int surface) {
        int behind = ColorUtils.setAlphaComponent(surface, 255);
        int toward = darkReadsBetterOn(behind) ? Color.BLACK : Color.WHITE;
        for (int step = 0; step <= 20; step++) {
            int shade = ColorUtils.blendARGB(color, toward, step / 20f);
            if (ColorUtils.calculateContrast(shade, behind) >= MIN_TEXT_CONTRAST) return shade;
        }
        return toward;
    }

    /** True if black reads better than white on the colour, as text or as the status bar's icons. */
    @VisibleForTesting
    static boolean darkReadsBetterOn(@ColorInt int color) {
        int behind = ColorUtils.setAlphaComponent(color, 255);
        return ColorUtils.calculateContrast(Color.BLACK, behind) >= ColorUtils.calculateContrast(Color.WHITE, behind);
    }

    /** How the theme coloured a piece of text, so a later change by the app can be told apart. */
    @VisibleForTesting
    static final class TextRole {
        // Whether it's quieter text, such as a time
        final boolean secondary;
        // The colour the theme gave it
        @ColorInt final int color;

        TextRole(boolean secondary, @ColorInt int color) {
            this.secondary = secondary;
            this.color = color;
        }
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
