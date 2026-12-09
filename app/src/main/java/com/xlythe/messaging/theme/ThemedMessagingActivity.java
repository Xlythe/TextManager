package com.xlythe.messaging.theme;

import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.CompoundButton;
import android.widget.TextView;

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
    private long conversation = -1;
    private boolean watching;
    private MessagingTheme messagingTheme;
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
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(ColorUtils.calculateLuminance(theme.color("statusBar")) > .44);
        bars.setAppearanceLightNavigationBars(ColorUtils.calculateLuminance(theme.color("surface")) > .44);
        getWindow().setStatusBarColor(theme.color("statusBar"));
        getWindow().setNavigationBarColor(theme.color("surface"));
        decorate(root, theme);
    }

    private String name(View view) {
        if (view.getId() == View.NO_ID) return "";
        try { return getResources().getResourceEntryName(view.getId()); }
        catch (android.content.res.Resources.NotFoundException missing) { return ""; }
    }

    private void decorate(View view, MessagingTheme theme) {
        String name = name(view);
        if (view instanceof CoordinatorLayout) {
            ((CoordinatorLayout) view).setStatusBarBackgroundColor(theme.color("statusBar"));
        }
        if (view instanceof AppBarLayout) {
            AppBarLayout appBar = (AppBarLayout) view;
            appBar.setStatusBarForegroundColor(theme.color("statusBar"));
            appBar.setBackgroundColor(theme.color("primary"));
        }
        if (view instanceof Toolbar) {
            Toolbar bar = (Toolbar) view;
            Drawable header = theme.image(this, conversation >= 0 ? "chatHeader" : "header");
            if (header == null) header = theme.image(this, "header");
            if (header != null) setArtworkBackground(bar, header);
            else bar.setBackgroundColor(theme.color("primary"));
            int onBar = theme.color("onPrimary");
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
            } else {
                list.setBackgroundColor(theme.color("surface"));
            }
            if (list.getTag(R.id.messaging_theme_list) != this) {
                list.setTag(R.id.messaging_theme_list, this);
                list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
                    @Override public void onChildViewAttachedToWindow(View child) {
                        if (child.getTag(R.id.messaging_theme_message_direction) instanceof Boolean
                                || !name.equals("list") || conversation < 0) {
                            decorate(child, theme);
                            decorateMessage(child, theme);
                        }
                    }
                    @Override public void onChildViewDetachedFromWindow(View child) {}
                });
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                if (child.getTag(R.id.messaging_theme_message_direction) instanceof Boolean || !name.equals("list") || conversation < 0) {
                    decorate(child, theme);
                    decorateMessage(child, theme);
                }
            }
            return;
        }
        if (view instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) view;
            card.setCardBackgroundColor(theme.color("surface"));
            card.setStrokeColor(theme.color("divider"));
        }
        if (view instanceof TabLayout) {
            TabLayout tabs = (TabLayout) view;
            tabs.setBackgroundColor(theme.color("surface"));
            tabs.setTabTextColors(theme.color("secondaryText"), theme.color("text"));
            tabs.setSelectedTabIndicatorColor(theme.color("accent"));
            return;
        }
        if (view instanceof FloatingActionButton) {
            FloatingActionButton button = (FloatingActionButton) view;
            button.setBackgroundTintList(ColorStateList.valueOf(theme.color("accent")));
            button.setImageTintList(ColorStateList.valueOf(theme.color("onAccent")));
        } else if (view instanceof EditText) {
            EditText field = (EditText) view;
            field.setTextColor(theme.color(conversation >= 0 ? "composerText" : "text"));
            field.setHintTextColor(theme.color("secondaryText"));
            field.setBackgroundTintList(ColorStateList.valueOf(theme.color("accent")));
        } else if (view instanceof Chip) {
            Chip chip = (Chip) view;
            chip.setChipBackgroundColor(ColorStateList.valueOf(theme.color("surface")));
            chip.setChipStrokeColor(ColorStateList.valueOf(theme.color("divider")));
            chip.setTextColor(theme.color("text"));
        } else if (view instanceof MaterialButton) {
            MaterialButton button = (MaterialButton) view;
            button.setTextColor(theme.color("onAccent"));
            button.setIconTint(ColorStateList.valueOf(theme.color("onAccent")));
            button.setBackgroundTintList(ColorStateList.valueOf(theme.color("accent")));
        } else if (view instanceof CompoundButton) {
            CompoundButton button = (CompoundButton) view;
            button.setTextColor(theme.color("text"));
            button.setButtonTintList(ColorStateList.valueOf(theme.color("accent")));
        } else if (view instanceof Button) {
            ((Button) view).setTextColor(theme.color("text"));
        } else if (view instanceof TextView) {
            ((TextView) view).setTextColor(theme.color(name.contains("date") || name.contains("time")
                    || name.contains("subtitle") || name.contains("status") ? "secondaryText" : "text"));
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
        if (name.equals("text_composer") || name.equals("voice_container")) {
            Drawable composer = theme.image(this, "composer");
            if (composer != null) setArtworkBackground(view, composer);
            else view.setBackgroundColor(theme.color("composer"));
        } else if (name.equals("name_pill") || name.equals("composer_slot")) {
            view.setBackgroundTintList(ColorStateList.valueOf(theme.color("composer")));
        } else if (name.equals("attachments") || name.equals("composer_row")) {
            view.setBackgroundColor(theme.color("composer"));
        } else if (name.equals("status_bar_space")) {
            view.setBackgroundColor(theme.color("statusBar"));
        } else if (name.equals("band")) {
            view.setBackgroundColor(theme.color("primary"));
        } else if (name.equals("card") || name.equals("sheet") || name.equals("navigation_scrim")) {
            view.setBackgroundTintList(ColorStateList.valueOf(theme.color("surface")));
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
        decorate(row, messagingTheme);
        decorateMessage(row, messagingTheme);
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
            if (id.equals("message") || id.equals("body") || id.equals("text") || id.equals("bubble")) {
                if (child instanceof TextView) {
                    ((TextView) child).setTextColor(theme.color(outgoing ? "onOutgoing" : "onIncoming"));
                }
                if (child.getBackground() != null) {
                    setArtworkBackground(child, theme.bubble(this, outgoing));
                }
            }
            if (child instanceof ViewGroup) tintBubble((ViewGroup) child, theme, outgoing);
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
