package com.xlythe.messaging.theme;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.xlythe.sms.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

public final class MessagingThemePicker {
    private MessagingThemePicker() {}

    /** Shows the picker once the installed themes are read, if the screen is still there by then. */
    @MainThread
    public static void show(ThemedMessagingActivity activity, long thread,
            @Nullable int[] colors, @Nullable String[] colorNames, int selectedColor,
            @Nullable IntConsumer selectColor) {
        MessagingTheme.loadInstalled(activity, themes -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            show(activity, themes, thread, colors, colorNames, selectedColor, selectColor);
        });
    }

    @MainThread
    private static void show(ThemedMessagingActivity activity, List<MessagingTheme> themes, long thread,
            @Nullable int[] colors, @Nullable String[] colorNames, int selectedColor,
            @Nullable IntConsumer selectColor) {
        String choice = MessagingTheme.conversationChoice(activity, thread);
        String selected = choice == null ? "" : choice;
        MessagingTheme active = activity.messagingTheme();
        int surface = active == null ? attribute(activity, android.R.attr.colorBackground) : active.color("surface");
        int text = active == null ? attribute(activity, android.R.attr.textColorPrimary) : active.color("text");
        int secondary = active == null ? attribute(activity, android.R.attr.textColorSecondary) : active.color("secondaryText");
        BottomSheetDialog sheet = new BottomSheetDialog(activity);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 8));
        content.setBackgroundColor(surface);

        View handle = new View(activity);
        handle.setBackground(shape(activity, secondary, 4));
        handle.setAlpha(.45f);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(handle, handleParams);
        TextView title = label(activity, activity.getString(R.string.messaging_theme_picker_title), 24, text, true);
        title.setPadding(0, dp(activity, 16), 0, dp(activity, 4));
        content.addView(title);
        content.addView(label(activity, activity.getString(R.string.messaging_theme_picker_subtitle), 14, secondary, false));

        if (!themes.isEmpty()) {
            String useAppTheme = activity.getString(R.string.messaging_theme_use_app_theme);
            TextView inherit = label(activity, selected.isEmpty()
                    ? activity.getString(R.string.messaging_theme_chosen, useAppTheme) : useAppTheme, 16, text, true);
            inherit.setGravity(Gravity.CENTER_VERTICAL);
            inherit.setMinHeight(dp(activity, 52));
            inherit.setBackgroundResource(selectable(activity));
            inherit.setOnClickListener(v -> select(activity, sheet, thread, ""));
            content.addView(inherit);
        }

        if (colors != null && colorNames != null && selectColor != null) {
            heading(content, R.string.messaging_theme_colors_heading, secondary);
            HorizontalScrollView horizontal = new HorizontalScrollView(activity);
            horizontal.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(activity);
            for (int i = 0; i < colors.length; i++) {
                final int index = i;
                LinearLayout tile = new LinearLayout(activity);
                tile.setGravity(Gravity.CENTER);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setPadding(0, dp(activity, 6), 0, dp(activity, 5));
                tile.setBackgroundResource(selectable(activity));
                TextView swatch = label(activity,
                        i == selectedColor ? activity.getString(R.string.messaging_theme_selected_mark) : "",
                        22, Color.WHITE, true);
                swatch.setGravity(Gravity.CENTER);
                swatch.setBackground(shape(activity, colors[i], 32));
                tile.addView(swatch, new LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)));
                TextView name = label(activity, colorNames[i], 11, text, false);
                name.setGravity(Gravity.CENTER);
                name.setPadding(0, dp(activity, 4), 0, 0);
                tile.addView(name);
                tile.setSelected(i == selectedColor);
                tile.setOnClickListener(v -> {
                    selectColor.accept(index);
                    select(activity, sheet, thread, MessagingTheme.NO_THEME);
                });
                row.addView(tile, new LinearLayout.LayoutParams(dp(activity, 69), dp(activity, 84)));
            }
            horizontal.addView(row);
            content.addView(horizontal);
        }
        List<MessagingTheme> results = new ArrayList<>(themes);
        EditText search = new EditText(activity);
        if (!themes.isEmpty()) {
            heading(content, R.string.messaging_theme_themes_heading, secondary);
            search.setSingleLine(true);
            search.setTextColor(text);
            search.setHintTextColor(secondary);
            search.setHint(R.string.messaging_theme_search_hint);
            content.addView(search);
        }
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        RecyclerView list = new RecyclerView(activity);
        list.setBackgroundColor(surface);
        list.setLayoutManager(new LinearLayoutManager(activity));
        RecyclerView.Adapter<RecyclerView.ViewHolder> adapter = new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public int getItemViewType(int position) { return position == 0 ? 0 : 1; }
            @Override public int getItemCount() { return results.size() + 1; }

            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                if (type == 0) {
                    content.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                    return new RecyclerView.ViewHolder(content) {};
                }
                return new ThemeRow(activity, text, secondary);
            }

            @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                if (!(holder instanceof ThemeRow)) return;
                MessagingTheme theme = results.get(position - 1);
                ((ThemeRow) holder).bind(theme, selected.equals(theme.id),
                        () -> select(activity, sheet, thread, theme.id));
            }
        };
        list.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String needle = s.toString().trim().toLowerCase(Locale.ROOT);
                int removed = results.size();
                results.clear();
                adapter.notifyItemRangeRemoved(1, removed);
                for (MessagingTheme theme : themes) {
                    if (theme.title.toLowerCase(Locale.ROOT).contains(needle)
                            || theme.artist.toLowerCase(Locale.ROOT).contains(needle)) results.add(theme);
                }
                adapter.notifyItemRangeInserted(1, results.size());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        sheet.setContentView(list);
        sheet.setOnShowListener(dialog -> {
            sheet.getBehavior().setSkipCollapsed(true);
            sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        });
        sheet.show();
    }

    private static final class ThemeRow extends RecyclerView.ViewHolder {
        // The theme's cover
        private final ImageView cover;
        // The theme's name
        private final TextView title;
        // Who made the theme
        private final TextView artist;
        // A check on the conversation's theme, or a dot of the theme's accent on the others
        private final TextView mark;
        // The colour of the picker's text, which the check takes
        private final int text;
        // The theme the row shows, so a cover that's read after the row moved on to another is dropped
        @Nullable private MessagingTheme bound;

        ThemeRow(Context context, int text, int secondary) {
            super(new LinearLayout(context));
            this.text = text;
            LinearLayout row = (LinearLayout) itemView;
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(context, 28), dp(context, 6), dp(context, 28), dp(context, 6));
            row.setBackgroundResource(selectable(context));
            cover = new ImageView(context);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setClipToOutline(true);
            row.addView(cover, new LinearLayout.LayoutParams(dp(context, 43), dp(context, 56)));
            LinearLayout labels = new LinearLayout(context);
            labels.setPadding(dp(context, 12), 0, dp(context, 12), 0);
            labels.setOrientation(LinearLayout.VERTICAL);
            title = label(context, "", 15, text, true);
            artist = label(context, "", 13, secondary, false);
            labels.addView(title);
            labels.addView(artist);
            row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            mark = label(context, "", 18, text, true);
            row.addView(mark);
        }

        @MainThread
        void bind(MessagingTheme theme, boolean selected, Runnable action) {
            Context context = itemView.getContext();
            bound = theme;
            // A cover read before shows at once; any other is read off the main thread.
            Bitmap known = theme.cachedCover();
            cover.setImageBitmap(known);
            if (known == null) {
                theme.loadCover(context, dp(context, 43), dp(context, 56), bitmap -> {
                    if (bound == theme && bitmap != null) cover.setImageBitmap(bitmap);
                });
            }
            cover.setBackground(shape(context, theme.color("chatBackground"), 9));
            title.setText(theme.title);
            artist.setText(theme.artist);
            mark.setText(selected ? R.string.messaging_theme_selected_mark : R.string.messaging_theme_unselected_mark);
            mark.setTextColor(selected ? text : theme.color("accent"));
            itemView.setSelected(selected);
            itemView.setOnClickListener(v -> action.run());
        }
    }

    /**
     * Records the conversation's choice and recreates the screen once its theme is loaded, so the
     * new screen shows the theme from its first frame.
     */
    @MainThread
    private static void select(ThemedMessagingActivity activity, BottomSheetDialog sheet, long thread, String id) {
        MessagingTheme.chooseConversation(activity, thread, id);
        sheet.dismiss();
        MessagingTheme.load(activity, thread, theme -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) activity.recreate();
        });
    }

    private static void heading(LinearLayout parent, @StringRes int title, int color) {
        Context context = parent.getContext();
        TextView label = label(context, context.getString(title), 13, color, true);
        label.setPadding(0, dp(context, 16), 0, dp(context, 6));
        parent.addView(label);
    }

    private static TextView label(Context context, String text, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private static int attribute(Context context, int id) {
        TypedValue value = new TypedValue();
        if (!context.getTheme().resolveAttribute(id, value, true)) return Color.GRAY;
        if (value.resourceId == 0) return value.data;
        ColorStateList colors = ContextCompat.getColorStateList(context, value.resourceId);
        return colors == null ? Color.GRAY : colors.getDefaultColor();
    }

    private static int selectable(Context context) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        return value.resourceId;
    }

    private static GradientDrawable shape(Context context, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        return shape;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
