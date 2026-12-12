package com.xlythe.sms;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.snackbar.Snackbar;
import com.xlythe.manager.notifications.messages.MessageBasedNotificationManager;
import com.xlythe.messaging.theme.MessagingTheme;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.sms.codes.CodeCleanupJob;
import com.xlythe.sms.util.SystemBars;
import com.xlythe.textmanager.text.MmsPhotoQuality;

public final class SettingsActivity extends ThemedMessagingActivity {
    // Retain the inbox prompt's dismissal across the move to Settings.
    private static final String BUBBLE_CARD_DISMISSED = "request_bubble_permissions";
    private View content;
    private TextView themeValue;
    private TextView bubbleValue;
    private TextView simValue;
    private SendSimPicker sim;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        content = findViewById(R.id.settings_content);
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(R.string.settings);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());
        SystemBars.pad(toolbar, false);
        SystemBars.pad(content, true);

        themeValue = row(R.id.settings_theme, R.string.settings_theme, this::openThemeManager);
        setUpTextSize();
        setUpMessages();
        setUpNotifications();
        row(R.id.show_blocked_numbers, R.string.blocked_numbers, () -> SpamActions.showBlockedNumbers(this));
    }

    @Override protected void onResume() {
        super.onResume();
        updateThemeName();
        updateBubbles();
    }

    @Override protected void onMessagingThemesChecked() {
        updateThemeName();
    }

    private TextView row(int id, @StringRes int label, Runnable action) {
        View row = findViewById(id);
        TextView title = row.findViewById(R.id.settings_row_label);
        title.setText(label);
        row.setOnClickListener(view -> action.run());
        return row.findViewById(R.id.settings_row_value);
    }

    private static void value(TextView view, CharSequence value) {
        view.setText(value);
        view.setVisibility(View.VISIBLE);
    }

    private void updateThemeName() {
        if (themeValue == null) return;
        MessagingTheme theme = messagingTheme();
        value(themeValue, theme == null ? getText(R.string.settings_theme_default) : theme.title);
    }

    private void openThemeManager() {
        Intent manager = getPackageManager().getLaunchIntentForPackage(MessagingTheme.MANAGER);
        if (manager != null && open(manager)) return;
        Snackbar.make(content, R.string.settings_theme_manager_unavailable, Snackbar.LENGTH_LONG).show();
    }

    private void setUpTextSize() {
        Slider slider = findViewById(R.id.settings_text_size);
        TextView percent = findViewById(R.id.settings_text_size_value);
        TextView preview = findViewById(R.id.settings_text_preview);
        float base = preview.getTextSize();
        slider.setValueFrom(MessageTextList.MIN_SCALE);
        slider.setValueTo(MessageTextList.MAX_SCALE);
        slider.setValue(MessageTextList.textScale(this));
        updateTextSize(percent, preview, base, slider.getValue());
        slider.addOnChangeListener((control, scale, fromUser) -> {
            if (fromUser) MessageTextList.setTextScale(this, scale);
            updateTextSize(percent, preview, base, scale);
        });
    }

    private void updateTextSize(TextView percent, TextView preview, float base, float scale) {
        percent.setText(getString(R.string.settings_text_size_percent, Math.round(scale * 100)));
        preview.setTextSize(TypedValue.COMPLEX_UNIT_PX, base * scale);
    }

    private void setUpMessages() {
        View swipeRow = findViewById(R.id.inbox_swipe_action);
        TextView swipe = row(R.id.inbox_swipe_action, R.string.inbox_swipe_action,
                () -> chooseSwipeAction(swipeRow.findViewById(R.id.settings_row_value)));
        value(swipe, getText(InboxSwipe.Action.selected(this).label));

        View photoRow = findViewById(R.id.settings_photo_quality);
        TextView photo = row(R.id.settings_photo_quality, R.string.settings_photo_quality,
                () -> choosePhotoQuality(photoRow.findViewById(R.id.settings_row_value)));
        value(photo, getText(photoQualityLabel(MmsPhotoQuality.selected(this))));

        View simRow = findViewById(R.id.settings_new_message_sim);
        simValue = row(R.id.settings_new_message_sim, R.string.settings_new_message_sim,
                () -> sim.pickPreference(simRow));
        sim = SendSimPicker.forSettings(this, () -> value(simValue, sim.preferenceLabel()));
        value(simValue, sim.preferenceLabel());

        MaterialSwitch autoDelete = findViewById(R.id.delete_verification_codes);
        autoDelete.setChecked(CodeCleanupJob.isEnabled(this));
        autoDelete.setOnCheckedChangeListener((button, checked) -> {
            if (CodeCleanupJob.setEnabled(this, checked)) return;
            button.setChecked(false);
            Snackbar.make(button, R.string.verification_code_auto_delete_unavailable, Snackbar.LENGTH_LONG).show();
        });
    }

    private void chooseSwipeAction(TextView summary) {
        InboxSwipe.Action[] actions = InboxSwipe.Action.values();
        String[] labels = new String[actions.length];
        for (int i = 0; i < actions.length; i++) labels[i] = getString(actions[i].label);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.inbox_swipe_action)
                .setSingleChoiceItems(labels, InboxSwipe.Action.selected(this).ordinal(), (dialog, which) -> {
                    actions[which].select(this);
                    value(summary, labels[which]);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void choosePhotoQuality(TextView summary) {
        MmsPhotoQuality[] choices = MmsPhotoQuality.values();
        String[] labels = new String[choices.length];
        for (int i = 0; i < choices.length; i++) labels[i] = getString(photoQualityLabel(choices[i]));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_photo_quality)
                .setSingleChoiceItems(labels, MmsPhotoQuality.selected(this).ordinal(), (dialog, which) -> {
                    choices[which].select(this);
                    value(summary, labels[which]);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @StringRes private int photoQualityLabel(MmsPhotoQuality quality) {
        return quality == MmsPhotoQuality.SMALLER ? R.string.settings_photos_smaller : R.string.settings_photos_automatic;
    }

    private void setUpNotifications() {
        row(R.id.settings_notification_controls, R.string.settings_notification_controls, this::openNotificationSettings);
        bubbleValue = row(R.id.settings_bubbles, R.string.settings_bubbles, this::openBubbleSettings);
        findViewById(R.id.settings_bubbles).setVisibility(Build.VERSION.SDK_INT >= 30 ? View.VISIBLE : View.GONE);
        findViewById(R.id.settings_enable_bubbles).setOnClickListener(view -> openBubbleSettings());
        findViewById(R.id.settings_dismiss_bubbles).setOnClickListener(view -> {
            bubblePreferences().edit().putBoolean(BUBBLE_CARD_DISMISSED, true).apply();
            updateBubbles();
        });
    }

    private SharedPreferences bubblePreferences() {
        return getSharedPreferences(MainActivity.class.getSimpleName(), MODE_PRIVATE);
    }

    private void updateBubbles() {
        if (bubbleValue == null || Build.VERSION.SDK_INT < 30) return;
        boolean allowed = MessageBasedNotificationManager.from(this).canDisplayBubbles();
        value(bubbleValue, getText(allowed ? R.string.settings_bubbles_allowed : R.string.settings_bubbles_off));
        boolean suggest = !allowed && !bubblePreferences().getBoolean(BUBBLE_CARD_DISMISSED, false);
        findViewById(R.id.settings_bubble_card).setVisibility(suggest ? View.VISIBLE : View.GONE);
    }

    private void openBubbleSettings() {
        if (Build.VERSION.SDK_INT >= 30 && open(new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))) return;
        openNotificationSettings();
    }

    private void openNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 26 && open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))) return;
        if (!open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)))) {
            Snackbar.make(content, R.string.settings_system_unavailable, Snackbar.LENGTH_SHORT).show();
        }
    }

    private boolean open(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException unavailable) {
            return false;
        }
    }
}
