package com.xlythe.sms;

import android.os.Bundle;

import androidx.appcompat.widget.Toolbar;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.xlythe.messaging.theme.ThemedMessagingActivity;
import com.xlythe.sms.codes.CodeCleanupJob;
import com.xlythe.sms.util.SystemBars;

public final class SettingsActivity extends ThemedMessagingActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(R.string.settings);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());
        SystemBars.pad(toolbar, false);
        SystemBars.pad(findViewById(R.id.settings_content), true);
        MaterialSwitch autoDelete = findViewById(R.id.delete_verification_codes);
        autoDelete.setChecked(CodeCleanupJob.isEnabled(this));
        autoDelete.setOnCheckedChangeListener((button, checked) -> {
            if (CodeCleanupJob.setEnabled(this, checked)) return;
            button.setChecked(false);
            Snackbar.make(button, R.string.verification_code_auto_delete_unavailable, Snackbar.LENGTH_LONG).show();
        });
        MaterialButton swipe = findViewById(R.id.inbox_swipe_action);
        swipe.setText(InboxSwipe.Action.selected(this).label);
        swipe.setOnClickListener(view -> {
            InboxSwipe.Action[] actions = InboxSwipe.Action.values();
            String[] labels = new String[actions.length];
            for (int i = 0; i < actions.length; i++) labels[i] = getString(actions[i].label);
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.inbox_swipe_action)
                    .setSingleChoiceItems(labels, InboxSwipe.Action.selected(this).ordinal(), (dialog, which) -> {
                        actions[which].select(this);
                        swipe.setText(actions[which].label);
                        dialog.dismiss();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        findViewById(R.id.show_blocked_numbers).setOnClickListener(view -> SpamActions.showBlockedNumbers(this));
    }
}
