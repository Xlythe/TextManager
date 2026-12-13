package com.xlythe.sms;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.xlythe.messaging.theme.MessagingTheme;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.LongConsumer;

/** The day and local time stay editable together until the user confirms. */
final class SchedulePicker {
    private final AppCompatActivity activity;
    private final BottomSheetDialog dialog;
    private final View root;
    private final LinearLayout days;
    private final Calendar date = Calendar.getInstance();
    private final Calendar month = Calendar.getInstance();
    private final Locale locale;
    private final boolean use24Hours;
    private final boolean exact;
    private final boolean compact;
    private boolean expanded;
    private boolean keyboard;
    private final int accent, ink, surface, field;
    private final EditText hour, minute;
    private final MaterialButtonToggleGroup period;
    private final MaterialButton confirm;
    private final TextView summary;

    SchedulePicker(AppCompatActivity activity, long initial, int accent, MessagingTheme theme,
            boolean exact, LongConsumer selected) {
        this.activity = activity;
        this.exact = exact;
        compact = activity.getResources().getConfiguration().screenHeightDp < 500;
        expanded = !compact;
        this.accent = accent;
        locale = activity.getResources().getConfiguration().getLocales().get(0);
        use24Hours = DateFormat.is24HourFormat(activity);
        ink = theme == null ? activity.getColor(R.color.scheme_on_surface) : theme.color("text");
        surface = theme == null ? activity.getColor(R.color.scheme_surface) : theme.color("surface");
        field = ColorUtils.blendARGB(surface, ink, .08f);
        date.setTimeInMillis(initial);
        month.setTimeInMillis(initial);

        dialog = new BottomSheetDialog(activity);
        root = activity.getLayoutInflater().inflate(R.layout.schedule_picker, null);
        dialog.setContentView(root);
        dialog.getBehavior().setMaxWidth(dp(480));
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        GradientDrawable background = new GradientDrawable();
        float radius = dp(28);
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        background.setColor(surface);
        sheet.setBackground(background);
        ViewCompat.setAccessibilityPaneTitle(root, activity.getString(R.string.schedule_title));
        for (int id : new int[]{R.id.schedule_title, R.id.schedule_month, R.id.schedule_separator,
                R.id.schedule_cancel}) {
            ((TextView) root.findViewById(id)).setTextColor(ink);
        }
        days = root.findViewById(R.id.schedule_days);
        hour = root.findViewById(R.id.schedule_hour);
        minute = root.findViewById(R.id.schedule_minute);
        period = root.findViewById(R.id.schedule_period);
        confirm = root.findViewById(R.id.schedule_confirm);
        summary = root.findViewById(R.id.schedule_summary);
        arrow(R.id.schedule_previous, -1);
        arrow(R.id.schedule_next, 1);
        setupTime();
        calendar();
        View.OnClickListener toggle = v -> {
            if (keyboard) {
                new WindowInsetsControllerCompat(dialog.getWindow(), root).hide(WindowInsetsCompat.Type.ime());
            }
            expanded = days.getVisibility() != View.VISIBLE;
            if (!expanded) month.setTimeInMillis(date.getTimeInMillis());
            calendar();
            update();
        };
        root.findViewById(R.id.schedule_expand).setOnClickListener(toggle);
        root.findViewById(R.id.schedule_month).setOnClickListener(toggle);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            boolean visible = insets.isVisible(WindowInsetsCompat.Type.ime());
            if (keyboard != visible) {
                keyboard = visible;
                if (visible) month.setTimeInMillis(date.getTimeInMillis());
                calendar();
                update();
            }
            return insets;
        });
        confirm.setOnClickListener(v -> {
            long when = update();
            if (when > 0) {
                dialog.dismiss();
                selected.accept(when);
            }
        });
        root.findViewById(R.id.schedule_cancel).setOnClickListener(v -> dialog.dismiss());
        update();
    }

    void show() {
        dialog.show();
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    private void arrow(int id, int amount) {
        ImageButton button = root.findViewById(id);
        button.setImageTintList(ColorStateList.valueOf(ink));
        button.setOnClickListener(v -> {
            month.add(Calendar.MONTH, amount);
            calendar();
            update();
        });
    }

    private void calendar() {
        month.set(Calendar.DAY_OF_MONTH, 1);
        month.set(Calendar.HOUR_OF_DAY, 12);
        Calendar today = Calendar.getInstance();
        TextView title = root.findViewById(R.id.schedule_month);
        boolean open = expanded && !keyboard;
        days.setVisibility(open ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.schedule_previous).setVisibility(open ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.schedule_next).setVisibility(open ? View.VISIBLE : View.GONE);
        ImageButton expand = root.findViewById(R.id.schedule_expand);
        expand.setVisibility(open ? View.GONE : View.VISIBLE);
        expand.setImageTintList(ColorStateList.valueOf(ink));
        if (!open) {
            title.setText(DateUtils.formatDateTime(activity, date.getTimeInMillis(),
                    DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_SHOW_YEAR));
            return;
        }
        title.setText(new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "yMMMM"),
                locale).format(month.getTime()));
        View previous = root.findViewById(R.id.schedule_previous);
        previous.setEnabled(month.after(today) && !sameMonth(month, today));
        previous.setAlpha(previous.isEnabled() ? 1f : .25f);
        days.removeAllViews();
        LinearLayout row = week();
        String[] names = DateFormatSymbols.getInstance(locale).getShortWeekdays();
        int first = month.getFirstDayOfWeek();
        for (int i = 0; i < 7; i++) {
            TextView label = cell(row, 12, 28);
            label.setText(names[(first - 1 + i) % 7 + 1]);
            label.setAlpha(.72f);
        }
        int offset = (month.get(Calendar.DAY_OF_WEEK) - first + 7) % 7;
        int count = month.getActualMaximum(Calendar.DAY_OF_MONTH);
        for (int i = 0; i < ((offset + count + 6) / 7) * 7; i++) {
            if (i % 7 == 0) row = week();
            TextView cell = cell(row, 15, 48);
            int day = i - offset + 1;
            if (day < 1 || day > count) continue;
            Calendar value = (Calendar) month.clone();
            value.set(Calendar.DAY_OF_MONTH, day);
            boolean current = sameDay(value, today);
            boolean chosen = sameDay(value, date);
            cell.setText(String.format(locale, "%d", day));
            cell.setContentDescription(DateUtils.formatDateTime(activity, value.getTimeInMillis(),
                    DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR));
            if (value.before(today) && !current) {
                cell.setEnabled(false);
                cell.setAlpha(.32f);
                continue;
            }
            cell.setSelected(chosen);
            if (chosen || current) {
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(chosen ? accent : Color.TRANSPARENT);
                if (current) circle.setStroke(dp(2), accent);
                LayerDrawable highlight = new LayerDrawable(new GradientDrawable[]{circle});
                highlight.setLayerGravity(0, Gravity.CENTER);
                highlight.setLayerSize(0, dp(40), dp(40));
                cell.setBackground(highlight);
                cell.setTypeface(Typeface.DEFAULT_BOLD);
                if (chosen) cell.setTextColor(Color.WHITE);
            }
            cell.setOnClickListener(v -> {
                date.setTimeInMillis(value.getTimeInMillis());
                if (compact) expanded = false;
                calendar();
                update();
            });
        }
    }

    private LinearLayout week() {
        LinearLayout row = new LinearLayout(activity);
        days.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        return row;
    }

    private TextView cell(LinearLayout row, int size, int height) {
        TextView text = new TextView(activity);
        text.setTextSize(size);
        text.setTextColor(ink);
        text.setGravity(Gravity.CENTER);
        text.setMinHeight(dp(height));
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return text;
    }

    private void setupTime() {
        int h = date.get(Calendar.HOUR_OF_DAY);
        ((TextView) root.findViewById(R.id.schedule_separator)).setText(":");
        hour.setText(String.format(locale, use24Hours ? "%02d" : "%d", use24Hours ? h : (h + 11) % 12 + 1));
        minute.setText(String.format(locale, "%02d", date.get(Calendar.MINUTE)));
        period.setVisibility(use24Hours ? View.GONE : View.VISIBLE);
        period.setSingleSelection(true);
        period.setSelectionRequired(true);
        String[] labels = DateFormatSymbols.getInstance(locale).getAmPmStrings();
        for (int i = 0; i < 2; i++) {
            MaterialButton button = (MaterialButton) period.getChildAt(i);
            button.setText(labels[i]);
            int[][] states = {{android.R.attr.state_checked}, {}};
            button.setBackgroundTintList(new ColorStateList(states, new int[]{accent, field}));
            button.setTextColor(new ColorStateList(states, new int[]{Color.WHITE, ink}));
            button.setStrokeWidth(0);
        }
        period.check(h < 12 ? R.id.schedule_am : R.id.schedule_pm);
        period.addOnButtonCheckedListener((group, id, checked) -> { if (checked) update(); });
        TextWatcher changed = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { update(); }
        };
        for (EditText input : new EditText[]{hour, minute}) {
            input.setTextColor(ink);
            GradientDrawable box = new GradientDrawable();
            box.setCornerRadius(dp(16));
            box.setColor(field);
            input.setBackground(box);
            input.setOnFocusChangeListener((v, focused) -> {
                box.setStroke(focused ? dp(2) : 0, accent);
                if (!focused && input == minute && input.length() == 1) {
                    input.setText("0" + input.getText());
                }
            });
            input.addTextChangedListener(changed);
        }
    }

    private long update() {
        long when = resolve(date, hour.getText().toString(), minute.getText().toString(),
                use24Hours, period.getCheckedButtonId() == R.id.schedule_pm);
        boolean pendingDay = !sameMonth(month, date);
        boolean valid = !pendingDay && when > System.currentTimeMillis();
        if (pendingDay) {
            TextView title = root.findViewById(R.id.schedule_month);
            summary.setText(activity.getString(R.string.schedule_day, title.getText()));
        } else if (valid) {
            String label = DateUtils.formatDateTime(activity, when, DateUtils.FORMAT_SHOW_WEEKDAY
                    | DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_ALL | DateUtils.FORMAT_SHOW_TIME);
            summary.setText(exact ? label : activity.getString(R.string.schedule_approximate, label));
        } else {
            summary.setText(when == -1 ? R.string.schedule_invalid : R.string.scheduled_message_future_time);
        }
        summary.setTextColor(valid || pendingDay ? ink : activity.getColor(R.color.scheme_error));
        confirm.setEnabled(valid);
        confirm.setTextColor(valid ? Color.WHITE : ColorUtils.blendARGB(surface, ink, .6f));
        confirm.setBackgroundTintList(ColorStateList.valueOf(valid ? accent : field));
        return valid ? when : -1;
    }

    // A non-lenient calendar rejects nonexistent local times during a daylight saving jump.
    static long resolve(Calendar date, String hour, String minute, boolean use24Hours, boolean pm) {
        try {
            int h = Integer.parseInt(hour);
            int m = Integer.parseInt(minute);
            if (!use24Hours) {
                if (h < 1 || h > 12) return -1;
                h = h % 12 + (pm ? 12 : 0);
            }
            Calendar result = (Calendar) date.clone();
            result.setLenient(false);
            result.set(Calendar.HOUR_OF_DAY, h);
            result.set(Calendar.MINUTE, m);
            result.set(Calendar.SECOND, 0);
            result.set(Calendar.MILLISECOND, 0);
            return result.getTimeInMillis();
        } catch (IllegalArgumentException invalid) {
            return -1;
        }
    }

    private static boolean sameMonth(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.MONTH) == b.get(Calendar.MONTH);
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return sameMonth(a, b) && a.get(Calendar.DAY_OF_MONTH) == b.get(Calendar.DAY_OF_MONTH);
    }

    private int dp(int value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }
}
